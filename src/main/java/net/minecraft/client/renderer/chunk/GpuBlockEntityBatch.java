package net.minecraft.client.renderer.chunk;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Matrix4f;
import com.mojang.math.Vector3f;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import javax.annotation.Nullable;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.lwjgl.opengl.ARBIndirectParameters;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.opengl.GL42C;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.opengl.GL46C;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/** Retains section-owned instances and shared model/bone templates on the render thread. */
public final class GpuBlockEntityBatch implements AutoCloseable {
    private static final int SSBO = GL43C.GL_SHADER_STORAGE_BUFFER;
    private static final int INDIRECT = GL43C.GL_DRAW_INDIRECT_BUFFER;
    private static final int INSTANCE_BYTES = 64, BONE_BYTES = 144, COMMAND_BYTES = 20, GROUP_SIZE = 64;
    private static final int[] BINDINGS = {0, 1, 2, 3, 4, 5, 7};

    public enum Motion { STATIC, CHEST, SHULKER, BELL, BANNER }

    private final ModelMeshArena arena = new ModelMeshArena();
    private final GpuTerrainPipeline.DrawCount drawCount;
    private final int maxBones = (int) (Math.min(Integer.MAX_VALUE / 2, GL32C.glGetInteger64(GL43C.GL_MAX_SHADER_STORAGE_BLOCK_SIZE)) / BONE_BYTES);
    private final int maxInstances = (int) Math.min((long) GROUP_SIZE * GL30C.glGetIntegeri(GL43C.GL_MAX_COMPUTE_WORK_GROUP_COUNT, 0),
            Math.min(Integer.MAX_VALUE / 2, GL32C.glGetInteger64(GL43C.GL_MAX_SHADER_STORAGE_BLOCK_SIZE)) / INSTANCE_BYTES);
    private final IdentityHashMap<ModelPart, Map<Integer, Template>> templates = new IdentityHashMap<>();
    // Layer zero writes depth. Each following layer preserves banner pattern blend order.
    private final TreeMap<Integer, IdentityHashMap<RenderType, Pool>> pools = new TreeMap<>();
    private final IdentityHashMap<BlockEntity, ArrayList<Instance>> instances = new IdentityHashMap<>();
    private final IdentityHashMap<BlockEntity, ChestAnimation> chests = new IdentityHashMap<>();
    private final IdentityHashMap<BlockEntity, ArrayList<ChestAnimation>> partners = new IdentityHashMap<>();
    private final Matrix4f clip = new Matrix4f();
    private ByteBuffer bones;
    private int boneBuffer, boneCapacity, boneUploaded;
    private int cull, draw;
    private int[] cu, du;

    public GpuBlockEntityBatch() {
        this(GpuTerrainPipeline.defaultDrawCount());
    }

    GpuBlockEntityBatch(GpuTerrainPipeline.DrawCount drawCount) {
        this.drawCount = drawCount;
        try {
            if (GL11C.glGetInteger(GL43C.GL_MAX_VERTEX_SHADER_STORAGE_BLOCKS) < 3) {
                throw new IllegalStateException("Block entity shaders need three vertex SSBOs");
            }
            this.boneBuffer = GL15C.glGenBuffers();
            this.cull = GpuRenderProgram.link("block_entity_cull.comp", GL43C.GL_COMPUTE_SHADER);
            this.draw = GpuRenderProgram.link("block_entity.vert", GL20C.GL_VERTEX_SHADER, "model.frag", GL20C.GL_FRAGMENT_SHADER);
            this.cu = locations(this.cull, "InstanceCount", "FixedCount");
            this.du = locations(this.draw, "Projection", "View", "ModelView", "IViewRotMat", "FogShape", "Light0", "Light1",
                    "PartialTick", "BannerTime", "Cutout", "ColorModulator", "FogColor", "FogStart", "FogEnd");
        } catch (RuntimeException | Error failure) {
            this.close();
            throw failure;
        }
    }

    private static int[] locations(int program, String... names) {
        return Arrays.stream(names).mapToInt(name -> GL20C.glGetUniformLocation(program, name)).toArray();
    }

    /** orientationKey distinguishes fixed transforms of the same mesh (e.g. each sign rotation). */
    @Nullable
    public Template template(ModelPart root, int orientationKey, PoseStack pose, Motion motion, @Nullable ModelPart joint,
            @Nullable ModelPart secondJoint, @Nullable ModelPart omitted) {
        Map<Integer, Template> variants = this.templates.computeIfAbsent(root, key -> new HashMap<>());
        Template cached = variants.get(orientationKey);
        if (cached != null) return cached;
        ModelMeshArena.Mesh mesh = this.arena.mesh(root);
        int start = this.bones == null ? 0 : this.bones.position();
        if ((long) start / BONE_BYTES + mesh.parts.length > this.maxBones || mesh.indexCount == 0) return null;
        this.bones = ensure(this.bones, start + mesh.parts.length * BONE_BYTES, this.maxBones * BONE_BYTES).position(start);
        this.writeBone(mesh.parts, 0, pose.last().pose(), null, motion, joint, secondJoint, omitted, false, FloatBuffer.allocate(16));
        Template template = new Template(mesh, start / BONE_BYTES);
        variants.put(orientationKey, template);
        return template;
    }

    private int writeBone(ModelMeshArena.Part[] parts, int i, Matrix4f parent, @Nullable Matrix4f rest,
            Motion motion, @Nullable ModelPart joint, @Nullable ModelPart secondJoint, @Nullable ModelPart omitted,
            boolean disabled, FloatBuffer scratch) {
        ModelMeshArena.Part part = parts[i];
        ModelPart model = part.model();
        PartPose initial = model.getInitialPose();
        boolean moving = model == joint || model == secondJoint;
        disabled |= model == omitted;
        Matrix4f relative = (rest == null ? parent : rest).copy();
        relative.multiplyWithTranslation(initial.x / 16, (moving && motion == Motion.BANNER ? -32 : initial.y) / 16, initial.z / 16);
        if (!moving) {
            if (initial.zRot != 0) relative.multiply(Vector3f.ZP.rotation(initial.zRot));
            if (initial.yRot != 0) relative.multiply(Vector3f.YP.rotation(initial.yRot));
            if (initial.xRot != 0) relative.multiply(Vector3f.XP.rotation(initial.xRot));
        }
        if (moving) {
            parent = relative;
            rest = new Matrix4f();
            rest.setIdentity();
        } else if (rest != null) {
            rest = relative;
        } else {
            parent = relative;
        }
        int at = this.bones.position();
        putMatrix(this.bones, parent, scratch);
        if (rest == null) {
            for (int j = 0; j < 16; ++j) this.bones.putFloat(j % 5 == 0 ? 1 : 0);
        } else putMatrix(this.bones, rest, scratch);
        this.bones.putInt(disabled ? -1 : rest == null ? 0 : motion.ordinal());
        this.bones.position(at + BONE_BYTES);
        for (int child = i + 1; child < part.end(); ) {
            child = this.writeBone(parts, child, parent, rest, motion, joint, secondJoint, omitted, disabled, scratch);
        }
        return part.end();
    }

    private static void putMatrix(ByteBuffer target, Matrix4f matrix, FloatBuffer scratch) {
        matrix.store(scratch);
        for (int i = 0; i < 16; ++i) target.putFloat(scratch.get(i));
    }

    public boolean add(BlockEntity entity, int section, @Nullable Template template, Material material, RenderType type,
            boolean cutout, int layer, int light, int tint, float a, float b, float c, float d) {
        if (template == null) return false;
        return this.addSprite(entity, section, template, material.sprite(), type, cutout, layer, light, tint, a, b, c, d);
    }

    boolean addSprite(BlockEntity entity, int section, Template template, @Nullable TextureAtlasSprite sprite, RenderType type,
            boolean cutout, int layer, int light, int tint, float a, float b, float c, float d) {
        Pool pool = this.pools.computeIfAbsent(layer, key -> new IdentityHashMap<>())
                .computeIfAbsent(type, key -> new Pool(type, cutout));
        int slot = pool.entries.size();
        if (slot == this.maxInstances) return false;
        Instance instance = new Instance(pool, slot);
        pool.entries.add(instance);
        this.instances.computeIfAbsent(entity, key -> new ArrayList<>(1)).add(instance);
        pool.data = ensure(pool.data, (slot + 1) * INSTANCE_BYTES, this.maxInstances * INSTANCE_BYTES);
        BlockPos pos = entity.getBlockPos();
        int local = ((int) pos.xLow() & 15) | ((pos.getY() & 15) << 4) | (((int) pos.zLow() & 15) << 8);
        ModelMeshArena.Mesh mesh = template.mesh;
        float u = sprite == null ? 0 : sprite.getU0(), v = sprite == null ? 0 : sprite.getV0();
        pool.data.position(slot * INSTANCE_BYTES).putInt(section).putInt(local).putInt(light).putInt(template.firstBone)
                .putInt(mesh.indexCount).putInt(mesh.firstIndex).putInt(mesh.baseVertex).putInt(tint)
                .putFloat(u).putFloat(v).putFloat(sprite == null ? 1 : sprite.getU1() - u).putFloat(sprite == null ? 1 : sprite.getV1() - v);
        instance.animation(a, b, c, d);
        return true;
    }

    public void trackChest(BlockEntity entity, @Nullable BlockEntity partner, float previous, float current, float otherPrevious, float otherCurrent) {
        ChestAnimation animation = new ChestAnimation(this.instances.get(entity).get(0), partner, previous, current, otherPrevious, otherCurrent);
        this.chests.put(entity, animation);
        if (partner != null) this.partners.computeIfAbsent(partner, key -> new ArrayList<>(1)).add(animation);
    }

    public void updateChest(BlockEntity entity, float previous, float current) {
        ChestAnimation chest = this.chests.get(entity);
        if (chest != null) {
            chest.previous = previous;
            chest.current = current;
            chest.write();
        }
        ArrayList<ChestAnimation> others = this.partners.get(entity);
        if (others != null) for (ChestAnimation other : others) {
            other.otherPrevious = previous;
            other.otherCurrent = current;
            other.write();
        }
    }

    public void updateAnimation(BlockEntity entity, float a, float b, float c) {
        ArrayList<Instance> entries = this.instances.get(entity);
        if (entries != null) for (Instance entry : entries) entry.animation(a, b, c, 0);
    }

    public boolean remove(BlockEntity entity) {
        List<Instance> entries = this.instances.remove(entity);
        if (entries == null) return false;
        ChestAnimation chest = this.chests.remove(entity);
        if (chest != null && chest.partner != null) {
            ArrayList<ChestAnimation> others = this.partners.get(chest.partner);
            others.remove(chest);
            if (others.isEmpty()) this.partners.remove(chest.partner);
        }
        for (Instance entry : entries) entry.pool.remove(entry);
        return true;
    }

    public void draw(GpuTerrainPipeline terrain, Matrix4f view, Matrix4f projection, float partialTick, long gameTime) {
        int visibility = terrain.blockEntityVisibilityBuffer();
        if (visibility == 0 || this.instances.isEmpty()) return;
        int activeTexture = GlStateManager._getActiveTexture();
        int parameter = ARBIndirectParameters.GL_PARAMETER_BUFFER_ARB;
        boolean fixed = this.drawCount == GpuTerrainPipeline.DrawCount.FIXED;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            GL42C.glMemoryBarrier(GL42C.GL_BUFFER_UPDATE_BARRIER_BIT);
            this.uploadBones();
            GL30C.glBindBufferBase(SSBO, 2, terrain.sectionOffsetBuffer());
            GL30C.glBindBufferBase(SSBO, 4, this.boneBuffer);
            GL30C.glBindBufferBase(SSBO, 7, visibility);

            GL20C.glUseProgram(this.draw);
            FloatBuffer matrix = stack.mallocFloat(16);
            Matrix4f modelView = RenderSystem.getModelViewMatrix();
            this.clip.load(projection);
            this.clip.multiply(modelView);
            this.clip.store(matrix);
            GL20C.glUniformMatrix4fv(this.du[0], false, matrix);
            view.store(matrix);
            GL20C.glUniformMatrix4fv(this.du[1], false, matrix);
            modelView.store(matrix);
            GL20C.glUniformMatrix4fv(this.du[2], false, matrix);
            FloatBuffer rotation = stack.mallocFloat(9);
            RenderSystem.getInverseViewRotationMatrix().store(rotation);
            GL20C.glUniformMatrix3fv(this.du[3], false, rotation);
            GL20C.glUniform1i(this.du[4], RenderSystem.getShaderFogShape().getIndex());
            RenderSystem.uploadShaderLights(this.du[5], this.du[6]);
            GL20C.glUniform1f(this.du[7], partialTick);
            GL20C.glUniform1f(this.du[8], Math.floorMod(gameTime, 100L) + partialTick);
            GL20C.glUniform4fv(this.du[11], RenderSystem.getShaderFogColor());
            GL20C.glUniform1f(this.du[12], RenderSystem.getShaderFogStart());
            GL20C.glUniform1f(this.du[13], RenderSystem.getShaderFogEnd());
            for (var groups : this.pools.values()) for (Pool pool : groups.values()) {
                int count = pool.entries.size();
                if (count == 0) continue;
                pool.upload();
                GL30C.glBindBufferBase(SSBO, 0, pool.buffers[0]);
                GL30C.glBindBufferBase(SSBO, 1, pool.buffers[1]);
                GL30C.glBindBufferBase(SSBO, 3, pool.buffers[2]);
                GL30C.glBindBufferBase(SSBO, 5, pool.buffers[3]);
                if (!fixed) {
                    GL43C.glClearBufferData(SSBO, GL30C.GL_R32UI, GL30C.GL_RED_INTEGER, GL11C.GL_UNSIGNED_INT, (IntBuffer) null);
                }
                GL20C.glUseProgram(this.cull);
                GL30C.glUniform1ui(this.cu[0], count);
                GL20C.glUniform1i(this.cu[1], fixed ? 1 : 0);
                GL43C.glDispatchCompute((count + GROUP_SIZE - 1) / GROUP_SIZE, 1, 1);
                GL42C.glMemoryBarrier(GL42C.GL_COMMAND_BARRIER_BIT | GL42C.GL_VERTEX_ATTRIB_ARRAY_BARRIER_BIT);

                this.arena.bind(pool.buffers[2]);
                GL15C.glBindBuffer(INDIRECT, pool.buffers[1]);
                if (!fixed) GL15C.glBindBuffer(parameter, pool.buffers[3]);
                GL20C.glUseProgram(this.draw);
                this.drawPool(pool, count, activeTexture);
            }
        } finally {
            GL20C.glUseProgram(0);
            for (int binding : BINDINGS) GL30C.glBindBufferBase(SSBO, binding, 0);
            GL15C.glBindBuffer(INDIRECT, 0);
            if (!fixed) GL15C.glBindBuffer(parameter, 0);
            ModelMeshArena.unbind();
        }
    }

    private void drawPool(Pool pool, int count, int activeTexture) {
        pool.type.setupRenderState();
        try {
            ShaderInstance shader = RenderSystem.getShader();
            if (shader != null) shader.applyBlendMode();
            for (int slot = 0; slot < 3; slot += 2) {
                GlStateManager._activeTexture(GL13C.GL_TEXTURE0 + slot);
                GlStateManager._bindTexture(RenderSystem.getShaderTexture(slot));
            }
            GlStateManager._activeTexture(activeTexture);
            GL20C.glUniform1i(this.du[9], pool.cutout ? 1 : 0);
            GL20C.glUniform4fv(this.du[10], RenderSystem.getShaderColor());
            switch (this.drawCount) {
                case CORE -> GL46C.glMultiDrawElementsIndirectCount(GL11C.GL_TRIANGLES, GL11C.GL_UNSIGNED_INT, 0, 0, count, COMMAND_BYTES);
                case ARB -> ARBIndirectParameters.glMultiDrawElementsIndirectCountARB(GL11C.GL_TRIANGLES, GL11C.GL_UNSIGNED_INT, 0, 0, count, COMMAND_BYTES);
                case FIXED -> GL43C.glMultiDrawElementsIndirect(GL11C.GL_TRIANGLES, GL11C.GL_UNSIGNED_INT, 0L, count, COMMAND_BYTES);
            }
        } finally {
            for (int slot = 0; slot < 3; slot += 2) {
                GlStateManager._activeTexture(GL13C.GL_TEXTURE0 + slot);
                GlStateManager._bindTexture(0);
            }
            GlStateManager._activeTexture(activeTexture);
            pool.type.clearRenderState();
        }
    }

    private void uploadBones() {
        int end = this.bones.position();
        if (this.boneUploaded == end) return;
        GL15C.glBindBuffer(SSBO, this.boneBuffer);
        if (end > this.boneCapacity) {
            this.boneCapacity = this.bones.capacity();
            GL15C.glBufferData(SSBO, this.boneCapacity, GL15C.GL_STATIC_DRAW);
            this.boneUploaded = 0;
        }
        GL15C.glBufferSubData(SSBO, this.boneUploaded, this.bones.limit(end).position(this.boneUploaded));
        this.boneUploaded = end;
        this.bones.limit(this.bones.capacity()).position(end);
    }

    private static ByteBuffer ensure(@Nullable ByteBuffer data, int bytes, int max) {
        if (data != null && data.capacity() >= bytes) return data;
        int capacity = (int) Math.min(max, Math.max(4096L, (long) Integer.highestOneBit(bytes - 1) * 2));
        return MemoryUtil.memRealloc(data, capacity).order(ByteOrder.nativeOrder()).clear();
    }

    @Override
    public void close() {
        this.arena.close();
        for (var groups : this.pools.values()) for (Pool pool : groups.values()) pool.close();
        GL15C.glDeleteBuffers(this.boneBuffer);
        if (this.cull != 0) GL20C.glDeleteProgram(this.cull);
        if (this.draw != 0) GL20C.glDeleteProgram(this.draw);
        MemoryUtil.memFree(this.bones);
    }

    public static final class Template {
        private final ModelMeshArena.Mesh mesh;
        private final int firstBone;

        private Template(ModelMeshArena.Mesh mesh, int firstBone) {
            this.mesh = mesh;
            this.firstBone = firstBone;
        }
    }

    private static final class Pool {
        final RenderType type;
        final boolean cutout;
        final int[] buffers = new int[4]; // instances, commands, visible indices, command count
        final ArrayList<Instance> entries = new ArrayList<>();
        final BitSet dirty = new BitSet();
        ByteBuffer data;
        int capacity;

        Pool(RenderType type, boolean cutout) {
            this.type = type;
            this.cutout = cutout;
            GL15C.glGenBuffers(this.buffers);
            GL15C.glBindBuffer(SSBO, this.buffers[3]);
            GL15C.glBufferData(SSBO, Integer.BYTES, GL15C.GL_DYNAMIC_DRAW);
            GL15C.glBindBuffer(SSBO, 0);
        }

        void remove(Instance entry) {
            // Keep compute input dense; owners hold Instance handles, never raw slots.
            int last = this.entries.size() - 1, slot = entry.slot;
            Instance tail = this.entries.remove(last);
            this.dirty.clear(last);
            if (slot == last) return;
            for (int word = 0; word < INSTANCE_BYTES; word += Integer.BYTES) {
                this.data.putInt(slot * INSTANCE_BYTES + word, this.data.getInt(last * INSTANCE_BYTES + word));
            }
            this.entries.set(slot, tail);
            tail.slot = slot;
            this.dirty.set(slot);
        }

        void upload() {
            if (this.dirty.isEmpty()) return;
            int count = this.entries.size();
            if (count > this.capacity) {
                this.capacity = this.data.capacity() / INSTANCE_BYTES;
                GL15C.glBindBuffer(SSBO, this.buffers[1]);
                GL15C.glBufferData(SSBO, (long) this.capacity * COMMAND_BYTES, GL15C.GL_DYNAMIC_DRAW);
                GL15C.glBindBuffer(SSBO, this.buffers[2]);
                GL15C.glBufferData(SSBO, (long) this.capacity * Integer.BYTES, GL15C.GL_DYNAMIC_DRAW);
                GL15C.glBindBuffer(SSBO, this.buffers[0]);
                GL15C.glBufferData(SSBO, (long) this.capacity * INSTANCE_BYTES, GL15C.GL_DYNAMIC_DRAW);
                GL15C.glBufferSubData(SSBO, 0, this.data.limit(count * INSTANCE_BYTES).position(0));
            } else {
                GL15C.glBindBuffer(SSBO, this.buffers[0]);
                for (int start = this.dirty.nextSetBit(0); start >= 0; ) {
                    int end = this.dirty.nextClearBit(start);
                    GL15C.glBufferSubData(SSBO, (long) start * INSTANCE_BYTES, this.data.limit(end * INSTANCE_BYTES).position(start * INSTANCE_BYTES));
                    start = this.dirty.nextSetBit(end);
                }
            }
            this.data.clear();
            this.dirty.clear();
        }

        void close() {
            GL15C.glDeleteBuffers(this.buffers);
            MemoryUtil.memFree(this.data);
        }
    }

    private static final class Instance {
        final Pool pool;
        int slot;

        Instance(Pool pool, int slot) {
            this.pool = pool;
            this.slot = slot;
        }

        void animation(float a, float b, float c, float d) {
            int at = this.slot * INSTANCE_BYTES + 48;
            this.pool.data.putFloat(at, a).putFloat(at + 4, b).putFloat(at + 8, c).putFloat(at + 12, d);
            this.pool.dirty.set(this.slot);
        }
    }

    private static final class ChestAnimation {
        final Instance instance;
        @Nullable final BlockEntity partner;
        float previous, current, otherPrevious, otherCurrent;

        ChestAnimation(Instance instance, @Nullable BlockEntity partner, float previous, float current, float otherPrevious, float otherCurrent) {
            this.instance = instance;
            this.partner = partner;
            this.previous = previous;
            this.current = current;
            this.otherPrevious = otherPrevious;
            this.otherCurrent = otherCurrent;
        }

        void write() { this.instance.animation(this.previous, this.current, this.otherPrevious, this.otherCurrent); }
    }
}
