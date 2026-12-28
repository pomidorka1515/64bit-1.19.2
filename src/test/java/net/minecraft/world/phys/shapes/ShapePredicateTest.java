package net.minecraft.world.phys.shapes;

import com.google.common.math.DoubleMath;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ShapePredicateTest {
    @Test
    void primitiveOverlapAndAxisResolutionMatchBoxReference() {
        Random random = new Random(981122);
        for (int i = 0; i < 5000; ++i) {
            VoxelShape shape = Shapes.or(randomBox(random), randomBox(random));
            if ((i & 1) == 0) shape = shape.move(-0.25, 1, 0.5);
            double x = random.nextInt(17) / 8.0 - 0.5;
            double y = random.nextInt(17) / 8.0;
            double z = random.nextInt(17) / 8.0 - 0.5;
            double perturb = new double[] {0, 0.5E-7, -0.5E-7, 2E-7}[i & 3];
            var box = new net.minecraft.world.phys.AABB(x + perturb, y, z, x + 0.5, y + 0.75, z + 0.25);
            assertEquals(Shapes.joinIsNotEmpty(shape, Shapes.create(box), BooleanOp.AND),
                    shape.intersects(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ), "query " + i);
            for (Direction.Axis axis : Direction.Axis.values()) {
                double delta = random.nextDouble() * 4 - 2;
                assertEquals(shape.collide(axis, box, delta), shape.collide(axis,
                        box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ, delta));
            }
        }
    }

    @Test
    void predicatesMatchConstructiveReference() {
        Random random = new Random(310719);
        List<VoxelShape> shapes = new ArrayList<>();
        shapes.add(Shapes.empty());
        shapes.add(Shapes.block());
        for (int i = 0; i < 40; ++i) {
            VoxelShape shape = randomBox(random);
            if ((i & 1) == 0) shape = Shapes.or(shape, randomBox(random));
            shapes.add(shape);
        }
        // Non-grid coordinates, overhanging shapes, and epsilon boundaries must
        // continue to use exactly the old face-boundary semantics.
        shapes.add(Shapes.box(-0.2, 0, 0, 1.2, 1, 1));
        shapes.add(Shapes.box(0.13, 0, 0, 0.81, 1, 1));
        shapes.add(Shapes.box(0, 0, 0, 1 - 0.5E-7, 0.47, 1));
        BooleanOp[] operations = {BooleanOp.AND, BooleanOp.OR, BooleanOp.ONLY_FIRST,
                BooleanOp.ONLY_SECOND, BooleanOp.NOT_SAME, BooleanOp.SAME};
        for (int repeat = 0; repeat < 2; ++repeat) {
            for (VoxelShape first : shapes) {
                for (VoxelShape second : shapes) {
                    for (BooleanOp operation : operations) {
                        if (!operation.apply(false, false)) {
                            assertEquals(!Shapes.joinUnoptimized(first, second, operation).isEmpty(),
                                    Shapes.joinIsNotEmpty(first, second, operation));
                        }
                    }
                    for (Direction side : Direction.values()) {
                        assertEquals(referenceFace(first, second, side), Shapes.mergedFaceOccludes(first, second, side));
                    }
                }
            }
        }
    }

    @Test
    void translatedLeasesNeverReuseStalePairResults() {
        VoxelShape.TranslationPool pool = new VoxelShape.TranslationPool();
        for (int i = 0; i < 20; ++i) {
            VoxelShape first = pool.move(Shapes.block(), (i & 1) == 0 ? 0 : 2, 0, 0);
            VoxelShape second = pool.move(Shapes.box(0, 0, 0, 1, 0.5, 1), 0, 0, 0);
            for (Direction side : Direction.values()) {
                assertEquals(referenceFace(first, second, side), Shapes.mergedFaceOccludes(first, second, side));
            }
            pool.clear();
        }
    }

    private static VoxelShape randomBox(Random random) {
        int x = random.nextInt(8), y = random.nextInt(8), z = random.nextInt(8);
        return Shapes.box(x / 8.0, y / 8.0, z / 8.0,
                (x + 1 + random.nextInt(8 - x)) / 8.0,
                (y + 1 + random.nextInt(8 - y)) / 8.0,
                (z + 1 + random.nextInt(8 - z)) / 8.0);
    }

    private static boolean referenceFace(VoxelShape first, VoxelShape second, Direction side) {
        if (first == Shapes.block() || second == Shapes.block()) return true;
        Direction.Axis axis = side.getAxis();
        VoxelShape positive = side.getAxisDirection() == Direction.AxisDirection.POSITIVE ? first : second;
        VoxelShape negative = side.getAxisDirection() == Direction.AxisDirection.POSITIVE ? second : first;
        if (!DoubleMath.fuzzyEquals(positive.max(axis), 1, Shapes.EPSILON)) positive = Shapes.empty();
        if (!DoubleMath.fuzzyEquals(negative.min(axis), 0, Shapes.EPSILON)) negative = Shapes.empty();
        VoxelShape union = Shapes.joinUnoptimized(new SliceShape(positive, axis, positive.shape.getSize(axis) - 1),
                new SliceShape(negative, axis, 0), BooleanOp.OR);
        return Shapes.joinUnoptimized(Shapes.block(), union, BooleanOp.ONLY_FIRST).isEmpty();
    }
}
