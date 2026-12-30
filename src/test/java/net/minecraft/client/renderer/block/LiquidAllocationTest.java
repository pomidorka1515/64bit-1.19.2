package net.minecraft.client.renderer.block;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.util.Arrays;
import net.minecraft.SharedConstants;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.Shapes;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

class LiquidAllocationTest {
    @Test
    void submergedBlocksEmitNothingWithoutSamplingBiomeTint() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        World world = new World() {
            @Override
            public BlockState getBlockState(BlockPos pos) {
                return this.water;
            }

            @Override
            public int getBlockTint(BlockPos pos, ColorResolver resolver) {
                throw new AssertionError("Invisible water should not sample biome tint");
            }
        };
        Int1088 origin = Int1088.ONE.shiftLeftSaturated(1024);
        Vertices vertices = new Vertices();
        new LiquidBlockRenderer().tesselate(world, new BlockPos(origin, 64, origin.negate()), vertices, world.water, world.water.getFluidState());
        assertEquals(0, vertices.count);
    }

    @Test
    void waterMeshesStayLocalAndAllocationFreeAfterWarmup() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        LiquidBlockRenderer renderer = renderer();
        World world = new World();
        Vertices vertices = new Vertices();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        bean.setThreadAllocatedMemoryEnabled(true);
        for (boolean shore : new boolean[] {false, true}) {
            world.shore = shore;
            long expected = 0;
            for (Int1088 base : new Int1088[] {Int1088.ZERO, Int1088.ONE.shiftLeftSaturated(160), Int1088.ONE.shiftLeftSaturated(1024).negate()}) {
                world.base = base;
                for (int i = 0; i < 20000; ++i) {
                    pos.set(base, 64, base);
                    renderer.tesselate(world, pos, vertices, Blocks.WATER.defaultBlockState(), world.water.getFluidState());
                }
                vertices.hash = 1;
                vertices.count = 0;
                long before = bean.getThreadAllocatedBytes(Thread.currentThread().getId());
                for (int i = 0; i < 10000; ++i) renderer.tesselate(world, pos, vertices, world.water, world.water.getFluidState());
                long bytes = bean.getThreadAllocatedBytes(Thread.currentThread().getId()) - before;
                System.out.printf("liquid shore=%s limbs=%d: %.2f B/block, vertices=%d hash=%d%n", shore, base.limbCount(), bytes / 10000.0, vertices.count, vertices.hash);
                if (!Boolean.getBoolean("liquid.baseline"))
                    assertTrue(bytes < 10000 * 8L, "liquid query allocations: " + bytes);
                assertTrue(vertices.count > 0);
                assertEquals(shore ? 8135174647812538369L : 3673197669826146305L, vertices.hash, "vertex/UV checksum differs from commit 626587d");
                if (expected == 0)
                    expected = vertices.hash;
                else
                    assertEquals(expected, vertices.hash, "mesh changed at wide coordinates");
                assertEquals(base, pos.getX(), "input cursor was modified");
            }
        }
    }

    @Test
    void fullBlockOcclusionShortcutMatchesGeneralShapeMath() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var method = LiquidBlockRenderer.class.getDeclaredMethod("isFaceOccludedByState", BlockGetter.class, Direction.class, float.class, BlockPos.class, BlockState.class);
        method.setAccessible(true);
        World world = new World();
        for (Direction direction : Direction.values()) {
            for (float height : new float[] {1 / 9.0F, 0.5F, 0.8F, 0.8888889F, 0.99999994F, 1}) {
                var shape = Shapes.box(0, 0, 0, 1, height, 1);
                boolean expected = Shapes.blockOccudes(shape, Shapes.block(), direction);
                assertEquals(expected, method.invoke(null, world, direction, height, BlockPos.ZERO, Blocks.STONE.defaultBlockState()));
            }
        }
    }

    @Test
    void nestedTessellationDoesNotOverwriteOuterQueryCursors() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        LiquidBlockRenderer renderer = renderer();
        World world = new World();
        world.base = Int1088.ONE.shiftLeftSaturated(160);
        world.shore = true;
        BlockPos pos = new BlockPos(world.base, 64, world.base);
        Vertices expected = new Vertices();
        renderer.tesselate(world, pos, expected, world.water, world.water.getFluidState());
        world.callback = () -> renderer.tesselate(world, pos, new Vertices(), world.water, world.water.getFluidState());
        Vertices actual = new Vertices();
        renderer.tesselate(world, pos, actual, world.water, world.water.getFluidState());
        assertEquals(expected.hash, actual.hash);
        assertEquals(expected.count, actual.count);
    }

    private static LiquidBlockRenderer renderer() throws Exception {
        Field f = Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        var unsafe = (Unsafe) f.get(null);
        TextureAtlasSprite sprite = (TextureAtlasSprite) unsafe.allocateInstance(TextureAtlasSprite.class);
        for (String name : new String[] {"width", "height", "u1", "v1"}) {
            Field field = TextureAtlasSprite.class.getDeclaredField(name);
            field.setAccessible(true);
            if (field.getType() == int.class)
                field.setInt(sprite, 16);
            else
                field.setFloat(sprite, 1);
        }
        LiquidBlockRenderer renderer = new LiquidBlockRenderer();
        for (String name : new String[] {"lavaIcons", "waterIcons"}) {
            Field field = LiquidBlockRenderer.class.getDeclaredField(name);
            field.setAccessible(true);
            Arrays.fill((TextureAtlasSprite[]) field.get(renderer), sprite);
        }
        return renderer;
    }

    private static class World implements BlockAndTintGetter {
        final BlockState water = Blocks.WATER.defaultBlockState();
        Int1088 base;
        boolean shore;
        Runnable callback;

        public BlockState getBlockState(BlockPos pos) {
            if (callback != null) {
                Runnable run = callback;
                callback = null;
                run.run();
            }
            if (pos.getY() > 64)
                return Blocks.AIR.defaultBlockState();
            if (pos.getY() < 64)
                return Blocks.STONE.defaultBlockState();
            return shore && pos.xLow() - base.lowLimb() > 0 ? Blocks.AIR.defaultBlockState() : water;
        }

        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        public BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        public int getHeight() {
            return 384;
        }

        public int getMinBuildHeight() {
            return -64;
        }

        public float getShade(Direction direction, boolean shade) {
            return 1;
        }

        public LevelLightEngine getLightEngine() {
            throw new AssertionError();
        }

        public int getBrightness(LightLayer layer, BlockPos pos) {
            return 15;
        }

        public int getBlockTint(BlockPos pos, ColorResolver resolver) {
            return 0x3f76e4;
        }
    }

    private static class Vertices implements VertexConsumer {
        long hash;
        int count;

        public VertexConsumer vertex(double x, double y, double z) {
            hash = 31 * hash + Double.doubleToLongBits(x);
            hash = 31 * hash + Double.doubleToLongBits(y);
            hash = 31 * hash + Double.doubleToLongBits(z);
            return this;
        }

        public VertexConsumer color(int r, int g, int b, int a) {
            return this;
        }

        public VertexConsumer uv(float u, float v) {
            hash = 31 * hash + Float.floatToIntBits(u);
            hash = 31 * hash + Float.floatToIntBits(v);
            return this;
        }

        public VertexConsumer overlayCoords(int u, int v) {
            return this;
        }

        public VertexConsumer uv2(int u, int v) {
            return this;
        }

        public VertexConsumer normal(float x, float y, float z) {
            return this;
        }

        public void endVertex() {
            ++count;
        }

        public void defaultColor(int r, int g, int b, int a) {}

        public void unsetDefaultColor() {}
    }
}
