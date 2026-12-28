package net.minecraft.world.phys.shapes;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;
import java.lang.management.ManagementFactory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class LocalShapeClipTest {
    @Test
    void directClippingDoesNotAllocatePerShape() {
        com.sun.management.ThreadMXBean bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        org.junit.jupiter.api.Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        VoxelShape shape = Shapes.or(Shapes.box(0, 0, 0, 1, 0.5, 1), Shapes.box(0, 0.5, 0, 0.5, 1, 1));
        VoxelShape.RayClip result = new VoxelShape.RayClip();
        for (int i = 0; i < 30000; ++i)
            shape.clipLocal(-1, 0.75, 0.5, 3, 0, 0, 0, 0, 0, result);
        long thread = Thread.currentThread().getId();
        long before = bean.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 10000; ++i)
            shape.clipLocal(-1, 0.75, 0.5, 3, 0, 0, 0, 0, 0, result);
        long allocated = bean.getThreadAllocatedBytes(thread) - before;
        assertEquals(Direction.WEST, result.direction);
        assertTrue(allocated <= 512, "Allocated " + allocated + " bytes for primitive clipping");
    }

    @Test
    void primitiveClipMatchesTranslatedBoxClip() {
        Random random = new Random(0x5ec70L);
        VoxelShape.RayClip result = new VoxelShape.RayClip();
        for (int sample = 0; sample < 40; ++sample) {
            BitSetDiscreteVoxelShape cells = new BitSetDiscreteVoxelShape(4, 4, 4);
            for (int x = 0; x < 4; ++x)
                for (int y = 0; y < 4; ++y)
                    for (int z = 0; z < 4; ++z)
                        if (random.nextBoolean()) cells.fill(x, y, z);
            VoxelShape shape = new CubeVoxelShape(cells);
            double ox = sample - 20, oy = -3, oz = 7;
            VoxelShape translated = shape.move(ox, oy, oz);
            for (int ray = 0; ray < 250; ++ray) {
                Vec3 from = new Vec3(ox - 1 + random.nextDouble() * 3,
                        oy - 1 + random.nextDouble() * 3, oz - 1 + random.nextDouble() * 3);
                Vec3 to = new Vec3(ox - 1 + random.nextDouble() * 3,
                        oy - 1 + random.nextDouble() * 3, oz - 1 + random.nextDouble() * 3);
                compare(shape, translated, from, to, ox, oy, oz, result);
            }
        }
    }

    @Test
    void boundariesParallelComponentsAndScratchReuse() {
        VoxelShape shape = Shapes.or(Shapes.box(0, 0, 0, 1, 0.5, 1),
                Shapes.box(0, 0.5, 0, 0.5, 1, 1));
        VoxelShape.RayClip result = new VoxelShape.RayClip();
        for (double y : new double[] {-1.0E-8, 0, 0.5, 1, 1 + 1.0E-8}) {
            compare(shape, shape, new Vec3(-1, y, 0.5), new Vec3(2, y, 0.5), 0, 0, 0, result);
            compare(shape, shape, new Vec3(2, y, 0.5), new Vec3(-1, y, 0.5), 0, 0, 0, result);
        }
        compare(shape, shape, new Vec3(-1, -1, -1), new Vec3(2, 2, 2), 0, 0, 0, result);
        assertEquals(Direction.WEST, result.direction);
        compare(shape, shape, Vec3.ZERO, Vec3.ZERO, 0, 0, 0, result);
        assertNull(result.direction);
        compare(Shapes.empty(), Shapes.empty(), Vec3.ZERO, new Vec3(2, 0, 0), 0, 0, 0, result);
    }

    private static void compare(VoxelShape shape, VoxelShape translated, Vec3 from, Vec3 to,
            double ox, double oy, double oz, VoxelShape.RayClip result) {
        BlockHitResult expected = translated.clip(from, to, BlockPos.ZERO);
        shape.clipLocal(from.x, from.y, from.z, to.x - from.x, to.y - from.y, to.z - from.z,
                ox, oy, oz, result);
        if (expected == null) {
            assertNull(result.direction);
        } else {
            assertEquals(expected.getDirection(), result.direction);
            assertEquals(expected.isInside(), result.inside);
            assertEquals(expected.getLocation().x, from.x + result.fraction * (to.x - from.x), 1.0E-12);
            assertEquals(expected.getLocation().y, from.y + result.fraction * (to.y - from.y), 1.0E-12);
            assertEquals(expected.getLocation().z, from.z + result.fraction * (to.z - from.z), 1.0E-12);
        }
    }
}
