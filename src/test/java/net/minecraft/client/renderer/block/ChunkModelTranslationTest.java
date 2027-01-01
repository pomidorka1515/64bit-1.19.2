package net.minecraft.client.renderer.block;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.client.AmbientOcclusionStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;
import sun.misc.Unsafe;

class ChunkModelTranslationTest {
    @Test
    void aoAndFlatMeshingMatchOldPosePathIncludingOffsetsTintCullingAndWideCoordinates() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Field unsafeField = Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        Unsafe unsafe = (Unsafe) unsafeField.get(null);
        Field instanceField = Minecraft.class.getDeclaredField("instance");
        instanceField.setAccessible(true);
        Object previous = instanceField.get(null);
        Minecraft minecraft = (Minecraft) unsafe.allocateInstance(Minecraft.class);
        Options options = (Options) unsafe.allocateInstance(Options.class);
        Field optionsField = Minecraft.class.getDeclaredField("options");
        optionsField.setAccessible(true);
        optionsField.set(minecraft, options);
        Field aoField = Options.class.getDeclaredField("ambientOcclusion");
        aoField.setAccessible(true);
        @SuppressWarnings("unchecked")
        OptionInstance<AmbientOcclusionStatus> ao = (OptionInstance<AmbientOcclusionStatus>) unsafe.allocateInstance(OptionInstance.class);
        aoField.set(options, ao);
        Field valueField = OptionInstance.class.getDeclaredField("value");
        valueField.setAccessible(true);
        instanceField.set(null, minecraft);

        BufferBuilder actual = new BufferBuilder(16384);
        BufferBuilder reference = new BufferBuilder(16384);
        try {
            BlockColors colors = new BlockColors();
            colors.register((state, level, pos, tint) -> 0x7fa53d, Blocks.STONE, Blocks.GRASS);
            ModelBlockRenderer renderer = new ModelBlockRenderer(colors);
            BlockAndTintGetter level = new TestLevel();
            PoseStack pose = new PoseStack();
            RandomSource random = RandomSource.create(123);
            Int1088 high = Int1088.ONE.shiftLeftSaturated(1024);
            BlockPos[] positions = {
                    new BlockPos(0, 64, 0), new BlockPos(-1, -1, -17), new BlockPos(31, 79, 47),
                    new BlockPos(high.addSaturated(7), 64, high.negate().addSaturated(13)),
                    new BlockPos(Int1088.MIN, 64, Int1088.MAX)};
            for (AmbientOcclusionStatus mode : new AmbientOcclusionStatus[] {AmbientOcclusionStatus.OFF, AmbientOcclusionStatus.MAX}) {
                valueField.set(ao, mode);
                for (boolean modelAo : new boolean[] {false, true}) {
                    BakedModel model = new TestModel(modelAo);
                    for (BlockState state : new BlockState[] {Blocks.STONE.defaultBlockState(), Blocks.GRASS.defaultBlockState()}) {
                        for (boolean cull : new boolean[] {false, true}) {
                            for (BlockPos pos : positions) {
                                int x = (int) (pos.xLow() & 15);
                                int y = pos.getY() & 15;
                                int z = (int) (pos.zLow() & 15);
                                actual.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
                                reference.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
                                pose.setIdentity();
                                pose.pushPose();
                                pose.translate(x, y, z);
                                renderer.tesselateBlock(level, model, state, pos, pose, reference, cull, random, 42, 17);
                                pose.popPose();
                                renderer.tesselateBlock(level, model, state, pos, actual, cull, random, 42, 17, x, y, z);
                                BufferBuilder.RenderedBuffer expected = reference.end();
                                BufferBuilder.RenderedBuffer found = actual.end();
                                try {
                                    assertEquals(expected.drawState(), found.drawState());
                                    assertTrue(found.drawState().vertexCount() > 0);
                                    assertArrayEquals(vertices(expected), vertices(found), "mode=" + mode + ", modelAO=" + modelAo + ", cull=" + cull + ", pos=" + pos);
                                } finally {
                                    expected.release();
                                    found.release();
                                }
                            }
                        }
                    }
                }
            }
        } finally {
            instanceField.set(null, previous);
            free(actual);
            free(reference);
        }
    }

    private static byte[] vertices(BufferBuilder.RenderedBuffer batch) {
        ByteBuffer data = batch.vertexBuffer();
        byte[] bytes = new byte[data.remaining()];
        data.get(bytes);
        // Padding is intentionally left untouched by both writers.
        for (int i = 31; i < bytes.length; i += 32) bytes[i] = 0;
        return bytes;
    }

    private static void free(BufferBuilder builder) throws Exception {
        Field field = BufferBuilder.class.getDeclaredField("buffer");
        field.setAccessible(true);
        MemoryUtil.memFree((ByteBuffer) field.get(builder));
    }

    private static final class TestModel implements BakedModel {
        private final boolean ao;
        private final List<List<BakedQuad>> faces = new ArrayList<>();
        private final List<BakedQuad> unculled = new ArrayList<>();

        TestModel(boolean ao) {
            this.ao = ao;
            for (Direction face : Direction.values()) {
                int[] data = new int[32];
                for (int vertex = 0; vertex < 4; ++vertex) {
                    float a = vertex == 1 || vertex == 2 ? 1 : 0;
                    float b = vertex >= 2 ? 1 : 0;
                    float edge = face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
                    float x = face.getAxis() == Direction.Axis.X ? edge : a;
                    float y = face.getAxis() == Direction.Axis.Y ? edge : face.getAxis() == Direction.Axis.X ? a : b;
                    float z = face.getAxis() == Direction.Axis.Z ? edge : b;
                    int offset = vertex * 8;
                    data[offset] = Float.floatToRawIntBits(x);
                    data[offset + 1] = Float.floatToRawIntBits(y);
                    data[offset + 2] = Float.floatToRawIntBits(z);
                    data[offset + 3] = 0xff9f7f5f;
                    data[offset + 4] = Float.floatToRawIntBits(a);
                    data[offset + 5] = Float.floatToRawIntBits(b);
                }
                BakedQuad quad = new BakedQuad(data, face.ordinal() % 2 == 0 ? 0 : -1, face, null, true);
                this.faces.add(List.of(quad));
                this.unculled.add(quad);
            }
        }

        public List<BakedQuad> getQuads(BlockState state, Direction direction, RandomSource random) { return direction == null ? this.unculled : this.faces.get(direction.ordinal()); }
        public boolean useAmbientOcclusion() { return this.ao; }
        public boolean isGui3d() { return true; }
        public boolean usesBlockLight() { return true; }
        public boolean isCustomRenderer() { return false; }
        public TextureAtlasSprite getParticleIcon() { return null; }
        public ItemTransforms getTransforms() { return ItemTransforms.NO_TRANSFORMS; }
        public ItemOverrides getOverrides() { return ItemOverrides.EMPTY; }
    }

    private static final class TestLevel implements BlockAndTintGetter {
        public float getShade(Direction direction, boolean shade) { return shade ? 0.4F + direction.ordinal() * 0.1F : 1; }
        public LevelLightEngine getLightEngine() { throw new AssertionError("Use the fixture brightness lookup"); }
        public int getBlockTint(BlockPos pos, ColorResolver resolver) { return 0x7fa53d; }
        public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        public BlockState getBlockState(BlockPos pos) { return ((pos.xLow() ^ pos.getY() ^ pos.zLow()) & 1) == 0 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(); }
        public FluidState getFluidState(BlockPos pos) { return this.getBlockState(pos).getFluidState(); }
        public int getHeight() { return 384; }
        public int getMinBuildHeight() { return -64; }
        public int getBrightness(LightLayer layer, BlockPos pos) { return (int) ((pos.xLow() * 3 + pos.getY() * 5 + pos.zLow() * 7 + layer.ordinal()) & 15); }
    }
}
