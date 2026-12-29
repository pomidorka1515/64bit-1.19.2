package net.minecraft.client.renderer;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Actual face-occlusion, boolean-overlap and entity collision shape routines. */
public final class VoxelShapeHotspotProbe {
    public static void main(String[] args) {
        VoxelShape[] shapes = {Shapes.empty(), Shapes.block(), Shapes.box(0, 0, 0, 1, 0.5, 1), Shapes.or(Shapes.box(0, 0, 0, 1, 0.5, 1), Shapes.box(0, 0.5, 0.5, 1, 1, 1)), Shapes.box(0.375, 0, 0.375, 0.625, 1, 0.625)};
        Direction[] directions = Direction.values();
        Direction.Axis[] axes = Direction.Axis.values();
        AABB[] boxes = new AABB[256];
        for (int i = 0; i < boxes.length; ++i) {
            double x = (i & 15) / 16.0 - 0.5, z = (i >>> 4) / 16.0 - 0.5;
            boxes[i] = new AABB(x, 0.25, z, x + 0.6, 2.05, z + 0.6);
        }
        int count = HotspotMeasurement.OPERATIONS;
        HotspotMeasurement.measure(
                "shape mergedFaceOccludes mixed",
                () -> {
                    long sum = 0;
                    for (int i = 0; i < count; ++i)
                        if (Shapes.mergedFaceOccludes(shapes[i % 5], shapes[(i / 5) % 5], directions[i % 6]))
                            ++sum;
                    return sum;
                });
        HotspotMeasurement.measure(
                "shape joinIsNotEmpty AND mixed",
                () -> {
                    long sum = 0;
                    for (int i = 0; i < count; ++i)
                        if (Shapes.joinIsNotEmpty(shapes[i % 5], shapes[(i / 5) % 5], BooleanOp.AND))
                            ++sum;
                    return sum;
                });
        HotspotMeasurement.measure(
                "shape collide mixed axes",
                () -> {
                    double sum = 0;
                    for (int i = 0; i < count; ++i) sum += shapes[i % 5].collide(axes[i % 3], boxes[i & 255], (i & 1) == 0 ? 0.75 : -0.75);
                    return Double.doubleToLongBits(sum);
                });
        HotspotMeasurement.measure(
                "shape move+bounds mixed",
                () -> {
                    double sum = 0;
                    for (int i = 0; i < count; ++i) sum += shapes[1 + i % 4].move(i & 15, 64, (i >>> 4) & 15).bounds().maxX;
                    return Double.doubleToLongBits(sum);
                });
    }
}
