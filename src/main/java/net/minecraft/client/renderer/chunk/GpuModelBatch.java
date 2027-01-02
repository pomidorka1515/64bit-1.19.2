package net.minecraft.client.renderer.chunk;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Matrix3f;
import com.mojang.math.Matrix4f;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.function.Function;
import javax.annotation.Nullable;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.Material;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.opengl.GL42C;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/** Render-thread batch for opaque/cutout ModelParts. Legacy renderers still own animation and side effects. */
public final class GpuModelBatch implements AutoCloseable {
    private static final int SSBO = GL43C.GL_SHADER_STORAGE_BUFFER;
    private static final int INDIRECT = GL43C.GL_DRAW_INDIRECT_BUFFER;
    private static final int GROUP_SIZE = 64;
    private static final int INSTANCE_BYTES = 48;
    private static final int STATIC_BYTES = 16;
    private static final int PART_BYTES = 96;
    private static final int COMMAND_BYTES = 20;
    private static final int INSTANCE_BIN = 36;

    private final ModelMeshArena arena = new ModelMeshArena();
    private final int[] buffers = new int[5]; // dynamic instances, pose palette, compact indices, indirect commands, static instances
    private final IdentityHashMap<RenderType, Group> groupsByType = new IdentityHashMap<>();
    private final ArrayList<Group> groups = new ArrayList<>();
    private final ArrayList<Bin> bins = new ArrayList<>();
    private final IdentityHashMap<Object, StaticInstance> staticInstances = new IdentityHashMap<>();
    private final ArrayList<StaticInstance> slots = new ArrayList<>();
    private final IntArrayList freeSlots = new IntArrayList();
    private final BitSet dirtyStatic = new BitSet();
    private final int maxInstances;
    private final long maxStorage = GL32C.glGetInteger64(GL43C.GL_MAX_SHADER_STORAGE_BLOCK_SIZE);
    private final PoseStack partPose = new PoseStack();
    private final float[] bounds = new float[6];
    private final FloatBuffer affineScratch = FloatBuffer.allocate(16);
    private final Matrix4f identity = new Matrix4f();
    private final Matrix4f clipProjection = new Matrix4f();
    private ByteBuffer instances, poses, commands;
    private ByteBuffer staticData;
    private int staticCapacity, sweepCursor;
    private long frame;
    private int visibleCapacity;
    private int compute, draw;
    private int[] cu, du;
    private final Source source = new Source();

    public GpuModelBatch() {
        try {
            if (GL11C.glGetInteger(GL43C.GL_MAX_VERTEX_SHADER_STORAGE_BLOCKS) < 3) {
                throw new IllegalStateException("Vertex shaders need three shader storage bindings");
            }
            this.identity.setIdentity();
            this.compute = GpuRenderProgram.link("model_cull.comp", GL43C.GL_COMPUTE_SHADER);
            this.draw = GpuRenderProgram.link("model.vert", GL20C.GL_VERTEX_SHADER, "model.frag", GL20C.GL_FRAGMENT_SHADER);
            this.cu = locations(this.compute, "InstanceCount", "Projection", "ScreenSize", "TopMip");
            this.du = locations(this.draw, "Projection", "ModelView", "IViewRotMat", "FogShape", "Light0", "Light1",
                    "Cutout", "ColorModulator", "FogColor", "FogStart", "FogEnd");
            this.maxInstances = (int) Math.min(this.maxStorage / INSTANCE_BYTES,
                    (long) GROUP_SIZE * GL30C.glGetIntegeri(GL43C.GL_MAX_COMPUTE_WORK_GROUP_COUNT, 0));
            GL15C.glGenBuffers(this.buffers);
            this.staticData = ensure(null, STATIC_BYTES);
            this.staticData.putFloat(0).putFloat(0).putFloat(1).putFloat(1); // un-atlased models
            this.dirtyStatic.set(0);
        } catch (RuntimeException | Error failure) {
            this.close();
            throw failure;
        }
    }

    private static int[] locations(int program, String... names) {
        return Arrays.stream(names).mapToInt(name -> GL20C.glGetUniformLocation(program, name)).toArray();
    }

    public void beginFrame() {
        ++this.frame;
        // Sweep incrementally, including actors that never enter the visible list again.
        int count = this.slots.size();
        for (int i = 0, budget = Math.min(64, count); i < budget; ++i) {
            if (this.sweepCursor == count) this.sweepCursor = 0;
            int slot = this.sweepCursor++;
            StaticInstance instance = this.slots.get(slot);
            if (instance != null && (this.frame - instance.frame > 240 || isRemoved(instance.owner))) {
                this.staticInstances.remove(instance.owner);
                this.slots.set(slot, null);
                this.freeSlots.add(slot);
            }
        }
        this.source.owner = null;
    }

    private static boolean isRemoved(Object owner) {
        return owner instanceof Entity entity && entity.isRemoved() || owner instanceof BlockEntity block && block.isRemoved();
    }

    public MultiBufferSource wrap(MultiBufferSource fallback, Object owner) {
        this.source.fallback = fallback;
        this.source.owner = owner;
        return this.source;
    }

    public static boolean supports(MultiBufferSource buffers) {
        return buffers instanceof Source;
    }

    public static boolean tryRenderEntity(MultiBufferSource buffers, ModelPart root, RenderType type, ResourceLocation texture,
            PoseStack pose, int light, int overlay) {
        if (!(buffers instanceof Source source) || !(source.owner instanceof Entity)) return false;
        boolean cutout = type == RenderType.entityCutoutNoCull(texture) || type == RenderType.entityCutout(texture);
        return (cutout || type == RenderType.entitySolid(texture)) && source.batch().submit(root, type, cutout, null, pose.last(), light, overlay);
    }

    public static void renderAtlasModel(MultiBufferSource buffers, ModelPart root, Material material,
            Function<ResourceLocation, RenderType> type, boolean cutout, PoseStack pose, int light, int overlay) {
        if (!tryRenderAtlas(buffers, root, material, type, cutout, pose, light, overlay)) {
            root.render(pose, material.buffer(buffers, type), light, overlay);
        }
    }

    public static boolean tryRenderAtlas(MultiBufferSource buffers, ModelPart root, Material material,
            Function<ResourceLocation, RenderType> type, boolean cutout, PoseStack pose, int light, int overlay) {
        return buffers instanceof Source source && source.owner instanceof BlockEntity
                && source.batch().submit(root, material.renderType(type), cutout, material.sprite(), pose.last(), light, overlay);
    }

    /** Called instead of ModelPart.render, with the same world/view pose and vanilla light and overlay. */
    boolean submit(ModelPart root, RenderType type, boolean cutout, @Nullable TextureAtlasSprite sprite,
            PoseStack.Pose rootPose, int light, int overlay) {
        if (this.instanceCount() >= this.maxInstances) return false;
        ModelMeshArena.Mesh mesh = this.arena.mesh(root);
        int poseStart = this.poses == null ? 0 : this.poses.position();
        long poseEnd = (long) poseStart + (long) mesh.parts.length * PART_BYTES;
        if (poseEnd > this.maxStorage || poseEnd > Integer.MAX_VALUE / 2) return false;
        if (mesh.indexCount == 0 || !root.visible) return true;
        int staticSlot = this.staticSlot(sprite);
        if (staticSlot < 0) return false;
        this.poses = ensure(this.poses, (int) poseEnd);
        Arrays.fill(this.bounds, 0, 3, Float.POSITIVE_INFINITY);
        Arrays.fill(this.bounds, 3, 6, Float.NEGATIVE_INFINITY);
        this.partPose.last().pose().load(rootPose.pose());
        this.partPose.last().normal().load(rootPose.normal());
        this.writeParts(mesh.parts, 0);
        if (!Float.isFinite(this.bounds[0] + this.bounds[1] + this.bounds[2] + this.bounds[3] + this.bounds[4] + this.bounds[5])) {
            this.poses.position(poseStart);
            return this.bounds[0] == Float.POSITIVE_INFINITY; // empty animation pose
        }

        Bin bin = mesh.bins.get(type);
        if (bin == null) {
            Group group = this.groupsByType.get(type);
            if (group == null) {
                group = new Group(type, cutout);
                this.groupsByType.put(type, group);
            }
            bin = new Bin(mesh, group);
            mesh.bins.put(type, bin);
        }
        if (bin.count++ == 0) {
            bin.ordinal = this.bins.size();
            this.bins.add(bin);
            if (bin.group.bins.isEmpty()) this.groups.add(bin.group);
            bin.group.bins.add(bin);
        }

        this.instances = ensure(this.instances, (this.instanceCount() + 1) * INSTANCE_BYTES);
        this.instances.putFloat(this.bounds[0]).putFloat(this.bounds[1]).putFloat(this.bounds[2]).putInt(staticSlot);
        this.instances.putFloat(this.bounds[3]).putFloat(this.bounds[4]).putFloat(this.bounds[5]).putFloat(0);
        this.instances.putInt(poseStart / PART_BYTES).putInt(bin.ordinal).putInt(light).putInt(overlay);
        return true;
    }

    private int staticSlot(@Nullable TextureAtlasSprite sprite) {
        Object owner = this.source.owner;
        if (owner == null) return sprite == null ? 0 : -1;
        StaticInstance instance = this.staticInstances.get(owner);
        if (instance != null && instance.sprite == sprite) {
            instance.frame = this.frame;
            return instance.index;
        }
        if (instance == null) {
            int slot;
            if (this.freeSlots.isEmpty()) {
                slot = this.slots.size();
                long bytes = (slot + 2L) * STATIC_BYTES;
                if (bytes > this.maxStorage || bytes > Integer.MAX_VALUE / 2) return -1;
                this.staticData = ensure(this.staticData, (int) bytes);
                this.staticData.position((int) bytes);
                instance = new StaticInstance(owner, slot + 1);
                this.slots.add(instance);
            } else {
                slot = this.freeSlots.popInt();
                instance = new StaticInstance(owner, slot + 1);
                this.slots.set(slot, instance);
            }
            this.staticInstances.put(owner, instance);
        } else if (instance.frame == this.frame) {
            // One world model per owner. Do not alter a descriptor already referenced by this frame.
            return -1;
        }
        instance.sprite = sprite;
        instance.frame = this.frame;
        int index = instance.index;
        int at = index * STATIC_BYTES;
        float u = sprite == null ? 0 : sprite.getU0(), v = sprite == null ? 0 : sprite.getV0();
        this.staticData.putFloat(at, u).putFloat(at + 4, v);
        this.staticData.putFloat(at + 8, sprite == null ? 1 : sprite.getU1() - u).putFloat(at + 12, sprite == null ? 1 : sprite.getV1() - v);
        this.dirtyStatic.set(index);
        return index;
    }

    private int writeParts(ModelMeshArena.Part[] parts, int index) {
        ModelMeshArena.Part part = parts[index];
        ModelPart model = part.model();
        if (!model.visible) {
            for (int i = index; i < part.end(); ++i) this.writeDisabledPart();
            return part.end();
        }
        this.partPose.pushPose();
        model.translateAndRotate(this.partPose);
        if (part.hasMesh() && !model.skipDraw) {
            this.writePart(part, this.partPose.last());
        } else {
            this.writeDisabledPart();
        }
        for (int i = index + 1; i < part.end(); ) i = this.writeParts(parts, i);
        this.partPose.popPose();
        return part.end();
    }

    private void writeDisabledPart() {
        int offset = this.poses.position();
        this.poses.putFloat(offset + 60, 0);
        this.poses.position(offset + PART_BYTES);
    }

    private void writePart(ModelMeshArena.Part part, PoseStack.Pose pose) {
        Matrix4f m = pose.pose();
        Matrix3f n = pose.normal();
        int offset = this.poses.position();
        // Store three affine rows and three normal rows. Also transform the part's
        // local AABB (not its vertices) to conservatively bound the animated model.
        FloatBuffer matrix = this.affineScratch;
        m.storeTransposed(matrix);
        for (int row = 0; row < 3; ++row) {
            float x = matrix.get(row * 4), y = matrix.get(row * 4 + 1), z = matrix.get(row * 4 + 2), w = matrix.get(row * 4 + 3);
            this.poses.putFloat(x).putFloat(y).putFloat(z).putFloat(w);
            float lo = x * (x >= 0 ? part.minX() : part.maxX()) + y * (y >= 0 ? part.minY() : part.maxY())
                    + z * (z >= 0 ? part.minZ() : part.maxZ()) + w;
            float hi = x * (x >= 0 ? part.maxX() : part.minX()) + y * (y >= 0 ? part.maxY() : part.minY())
                    + z * (z >= 0 ? part.maxZ() : part.minZ()) + w;
            this.bounds[row] = Math.min(this.bounds[row], lo - 0.001F);
            this.bounds[row + 3] = Math.max(this.bounds[row + 3], hi + 0.001F);
        }
        this.poses.putFloat(n.transformX(1, 0, 0)).putFloat(n.transformX(0, 1, 0)).putFloat(n.transformX(0, 0, 1)).putFloat(1);
        this.poses.putFloat(n.transformY(1, 0, 0)).putFloat(n.transformY(0, 1, 0)).putFloat(n.transformY(0, 0, 1)).putFloat(0);
        this.poses.putFloat(n.transformZ(1, 0, 0)).putFloat(n.transformZ(0, 1, 0)).putFloat(n.transformZ(0, 0, 1)).putFloat(0);
        assert this.poses.position() == offset + PART_BYTES;
    }

    private int instanceCount() {
        return this.instances == null ? 0 : this.instances.position() / INSTANCE_BYTES;
    }

    public void flush(Matrix4f projection, @Nullable GpuTerrainPipeline terrain) {
        int count = this.instanceCount();
        if (count == 0) return;
        this.commands = ensure(this.commands, this.bins.size() * COMMAND_BYTES);
        int firstInstance = 0, command = 0;
        for (int i = 0; i < this.groups.size(); ++i) {
            Group group = this.groups.get(i);
            group.firstCommand = command;
            for (int j = 0; j < group.bins.size(); ++j) {
                Bin bin = group.bins.get(j);
                bin.command = command++;
                this.commands.putInt(bin.mesh.indexCount).putInt(0).putInt(bin.mesh.firstIndex).putInt(bin.mesh.baseVertex).putInt(firstInstance);
                firstInstance += bin.count;
            }
        }
        for (int i = 0; i < count; ++i) {
            int at = i * INSTANCE_BYTES + INSTANCE_BIN;
            this.instances.putInt(at, this.bins.get(this.instances.getInt(at)).command);
        }

        Matrix4f modelView = RenderSystem.getModelViewMatrix();
        this.clipProjection.load(projection);
        this.clipProjection.multiply(modelView);
        int hiZ = terrain != null && modelView.equals(this.identity) ? terrain.hiZTexture() : 0;
        int activeTexture = GlStateManager._getActiveTexture();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            this.upload(0, this.instances);
            this.upload(1, this.poses);
            this.upload(3, this.commands);
            this.uploadStaticInstances();
            if (count > this.visibleCapacity) this.visibleCapacity = capacity(count);
            GL15C.glBindBuffer(SSBO, this.buffers[2]);
            GL15C.glBufferData(SSBO, (long) this.visibleCapacity * Integer.BYTES, GL15C.GL_STREAM_DRAW);
            for (int i = 0; i < this.buffers.length; ++i) GL30C.glBindBufferBase(SSBO, i, this.buffers[i]);
            FloatBuffer matrix = stack.mallocFloat(16);
            GL20C.glUseProgram(this.compute);
            GL30C.glUniform1ui(this.cu[0], count);
            this.clipProjection.store(matrix);
            GL20C.glUniformMatrix4fv(this.cu[1], false, matrix);
            GL20C.glUniform2i(this.cu[2], hiZ != 0 ? terrain.hiZWidth() : 0, hiZ != 0 ? terrain.hiZHeight() : 0);
            GL20C.glUniform1i(this.cu[3], hiZ != 0 ? terrain.hiZTopMip() : -1);
            this.dispatch(count, hiZ, activeTexture);
            GL42C.glMemoryBarrier(GL42C.GL_COMMAND_BARRIER_BIT | GL42C.GL_VERTEX_ATTRIB_ARRAY_BARRIER_BIT);
            this.arena.bind(this.buffers[2]);
            GL15C.glBindBuffer(INDIRECT, this.buffers[3]);
            GL20C.glUseProgram(this.draw);
            this.clipProjection.store(matrix);
            GL20C.glUniformMatrix4fv(this.du[0], false, matrix);
            modelView.store(matrix);
            GL20C.glUniformMatrix4fv(this.du[1], false, matrix);
            FloatBuffer rotation = stack.mallocFloat(9);
            RenderSystem.getInverseViewRotationMatrix().store(rotation);
            GL20C.glUniformMatrix3fv(this.du[2], false, rotation);
            GL20C.glUniform1i(this.du[3], RenderSystem.getShaderFogShape().getIndex());
            RenderSystem.uploadShaderLights(this.du[4], this.du[5]);
            GL20C.glUniform4fv(this.du[8], RenderSystem.getShaderFogColor());
            GL20C.glUniform1f(this.du[9], RenderSystem.getShaderFogStart());
            GL20C.glUniform1f(this.du[10], RenderSystem.getShaderFogEnd());
            for (int i = 0; i < this.groups.size(); ++i) this.drawGroup(this.groups.get(i), activeTexture);
        } finally {
            GL20C.glUseProgram(0);
            for (int i = 0; i < this.buffers.length; ++i) GL30C.glBindBufferBase(SSBO, i, 0);
            GL15C.glBindBuffer(INDIRECT, 0);
            ModelMeshArena.unbind();
            this.reset();
        }
    }

    private void dispatch(int count, int hiZ, int activeTexture) {
        if (hiZ == 0) {
            GL43C.glDispatchCompute((count + GROUP_SIZE - 1) / GROUP_SIZE, 1, 1);
            return;
        }
        GlStateManager._activeTexture(GL13C.GL_TEXTURE0);
        int texture = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        int sampler = GL30C.glGetIntegeri(GL33C.GL_SAMPLER_BINDING, 0);
        GL33C.glBindSampler(0, 0);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, hiZ);
        try {
            GL43C.glDispatchCompute((count + GROUP_SIZE - 1) / GROUP_SIZE, 1, 1);
        } finally {
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, texture);
            GL33C.glBindSampler(0, sampler);
            GlStateManager._activeTexture(activeTexture);
        }
    }

    private void drawGroup(Group group, int activeTexture) {
        group.type.setupRenderState();
        try {
            ShaderInstance shader = RenderSystem.getShader();
            if (shader != null) shader.applyBlendMode();
            for (int slot = 0; slot < 3; ++slot) {
                GlStateManager._activeTexture(GL13C.GL_TEXTURE0 + slot);
                GlStateManager._bindTexture(RenderSystem.getShaderTexture(slot));
            }
            GlStateManager._activeTexture(activeTexture);
            GL20C.glUniform1i(this.du[6], group.cutout ? 1 : 0);
            GL20C.glUniform4fv(this.du[7], RenderSystem.getShaderColor());
            GL43C.glMultiDrawElementsIndirect(GL11C.GL_TRIANGLES, GL11C.GL_UNSIGNED_INT,
                    (long) group.firstCommand * COMMAND_BYTES, group.bins.size(), COMMAND_BYTES);
        } finally {
            for (int slot = 0; slot < 3; ++slot) {
                GlStateManager._activeTexture(GL13C.GL_TEXTURE0 + slot);
                GlStateManager._bindTexture(0);
            }
            GlStateManager._activeTexture(activeTexture);
            group.type.clearRenderState();
        }
    }

    private void upload(int index, ByteBuffer data) {
        GL15C.glBindBuffer(SSBO, this.buffers[index]);
        // Orphan the stream stores: never wait for a previous frame to finish reading them.
        GL15C.glBufferData(SSBO, Math.min(this.maxStorage, data.capacity()), GL15C.GL_STREAM_DRAW);
        GL15C.glBufferSubData(SSBO, 0, data.flip());
    }

    private void uploadStaticInstances() {
        int start = this.dirtyStatic.nextSetBit(0);
        if (start < 0) return;
        int end = this.staticData.position();
        GL15C.glBindBuffer(SSBO, this.buffers[4]);
        if (end > this.staticCapacity) {
            this.staticCapacity = (int) Math.min(this.maxStorage, this.staticData.capacity());
            GL15C.glBufferData(SSBO, this.staticCapacity, GL15C.GL_DYNAMIC_DRAW);
            GL15C.glBufferSubData(SSBO, 0, this.staticData.flip());
        } else {
            while (start >= 0) {
                int next = this.dirtyStatic.nextClearBit(start);
                this.staticData.limit(next * STATIC_BYTES).position(start * STATIC_BYTES);
                GL15C.glBufferSubData(SSBO, (long) start * STATIC_BYTES, this.staticData);
                start = this.dirtyStatic.nextSetBit(next);
            }
        }
        this.staticData.limit(this.staticData.capacity()).position(end);
        this.dirtyStatic.clear();
    }

    private void reset() {
        this.instances.clear();
        this.poses.clear();
        this.commands.clear();
        for (int i = 0; i < this.bins.size(); ++i) this.bins.get(i).count = 0;
        for (int i = 0; i < this.groups.size(); ++i) this.groups.get(i).bins.clear();
        this.bins.clear();
        this.groups.clear();
    }

    private static int capacity(int bytes) {
        return bytes <= 4096 ? 4096 : Integer.highestOneBit(bytes - 1) * 2;
    }

    private static ByteBuffer ensure(@Nullable ByteBuffer buffer, int bytes) {
        if (buffer != null && buffer.capacity() >= bytes) return buffer;
        int position = buffer == null ? 0 : buffer.position();
        return MemoryUtil.memRealloc(buffer, capacity(bytes)).order(ByteOrder.nativeOrder()).position(position);
    }

    @Override
    public void close() {
        this.arena.close();
        GL15C.glDeleteBuffers(this.buffers);
        if (this.compute != 0) GL20C.glDeleteProgram(this.compute);
        if (this.draw != 0) GL20C.glDeleteProgram(this.draw);
        MemoryUtil.memFree(this.instances);
        MemoryUtil.memFree(this.poses);
        MemoryUtil.memFree(this.commands);
        MemoryUtil.memFree(this.staticData);
        this.staticInstances.clear();
        this.slots.clear();
    }

    private static final class Group {
        final RenderType type;
        final boolean cutout;
        final ArrayList<Bin> bins = new ArrayList<>();
        int firstCommand;

        Group(RenderType type, boolean cutout) {
            this.type = type;
            this.cutout = cutout;
        }
    }

    static final class Bin {
        final ModelMeshArena.Mesh mesh;
        final Group group;
        int count, ordinal, command;

        Bin(ModelMeshArena.Mesh mesh, Group group) {
            this.mesh = mesh;
            this.group = group;
        }
    }

    private final class Source implements MultiBufferSource {
        private MultiBufferSource fallback;
        private Object owner;

        private GpuModelBatch batch() {
            return GpuModelBatch.this;
        }

        @Override
        public VertexConsumer getBuffer(RenderType type) {
            return this.fallback.getBuffer(type);
        }
    }

    private static final class StaticInstance {
        final Object owner;
        final int index;
        TextureAtlasSprite sprite;
        long frame;

        StaticInstance(Object owner, int index) {
            this.owner = owner;
            this.index = index;
        }
    }
}
