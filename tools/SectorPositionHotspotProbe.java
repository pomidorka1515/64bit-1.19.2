package net.minecraft.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.SectorAABB;
import net.minecraft.world.phys.SectorPhysicsOrigin;
import net.minecraft.world.phys.SectorVec3;
import net.minecraft.world.phys.Vec3;

/** Camera-relative conversion, entity interpolation and movement normalization. */
public final class SectorPositionHotspotProbe {
    public static void main(String[] args) {
        int count = ClientHotspotPerformanceProbe.OPERATIONS;
        PoseStack poses = new PoseStack();
        ClientHotspotPerformanceProbe.measure(
                "pose push/pop depth=8",
                () -> {
                    long sum = 0;
                    for (int i = 0; i < count; ++i) {
                        for (int depth = 0; depth < 8; ++depth) {
                            poses.pushPose();
                            poses.translate(1, 2, 3);
                        }
                        sum += poses.last().pose().hashCode();
                        for (int depth = 0; depth < 8; ++depth) poses.popPose();
                    }
                    return sum;
                });
        for (int bits : new int[] {0, 160, 1024})
            for (int sign : new int[] {-1, 1}) {
                Int1088 base = bits == 0 ? Int1088.ZERO : Int1088.ONE.shiftLeftSaturated(bits).multiplySaturated(sign);
                SectorVec3 camera = SectorVec3.fromBlockAndFraction(base, 0.5, 80, base.negate(), 0.5);
                SectorVec3[] positions = new SectorVec3[1024];
                for (int i = 0; i < positions.length; ++i) positions[i] = SectorVec3.fromBlockAndFraction(base.addSaturated((i & 31) - 16), 0.75, 64 + (i & 15), base.negate().addSaturated((i >>> 5) - 16), 0.25);
                String label = "sector bits=" + bits + " sign=" + sign;
                BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
                ClientHotspotPerformanceProbe.measure(
                        label + " moving section+snapshot",
                        () -> {
                            long sum = 0;
                            for (int i = 0; i < count; ++i) {
                                SectorVec3 p = positions[i & 1023];
                                cursor.set(p.blockX(), (int) p.y(), p.blockZ());
                                sum += cursor.immutable().hashCode();
                                sum += SectionPos.getZeroNode(SectionPos.of(cursor)).hashCode();
                            }
                            return sum;
                        });
                ClientHotspotPerformanceProbe.measure(
                        label + " bounds",
                        () -> {
                            double sum = 0;
                            for (int i = 0; i < count; ++i) {
                                SectorAABB box = SectorAABB.around(positions[i & 1023], 0.6, 1.8);
                                sum += box.getXsize() + box.getZsize();
                            }
                            return Double.doubleToLongBits(sum);
                        });
                Vec3 ordinary = new Vec3(12.25, 65, -23.75);
                ClientHotspotPerformanceProbe.measure(
                        label + " scalar distance",
                        () -> {
                            double sum = 0;
                            for (int i = 0; i < count; ++i) sum += positions[i & 1023].distanceToSqr(camera);
                            return Double.doubleToLongBits(sum);
                        });
                ClientHotspotPerformanceProbe.measure(
                        label + " physics origin",
                        () -> {
                            long sum = 0;
                            for (int i = 0; i < count; ++i) sum += SectorPhysicsOrigin.from(positions[i & 1023]).originBlockY();
                            return sum;
                        });
                ClientHotspotPerformanceProbe.measure(
                        label + " ordinary distance",
                        () -> {
                            long sum = 0;
                            for (int i = 0; i < count; ++i) {
                                if (ordinary.closerThan(new Vec3(i & 31, 64, -(i & 15)), 20))
                                    ++sum;
                            }
                            return sum;
                        });
                ClientHotspotPerformanceProbe.measure(
                        label + " relativeTo",
                        () -> {
                            double sum = 0;
                            for (int i = 0; i < count; ++i) {
                                Vec3 p = positions[i & 1023].relativeTo(camera);
                                sum += p.x + p.y + p.z;
                            }
                            return Double.doubleToLongBits(sum);
                        });
                long worldInterpolation =
                        ClientHotspotPerformanceProbe.measure(
                                label + " lerpTo",
                                () -> {
                                    double sum = 0;
                                    for (int i = 0; i < count; ++i) {
                                        SectorVec3 p = positions[i & 1023].lerpTo(positions[(i + 1) & 1023], (i & 15) / 16.0);
                                        sum += p.relativeX(camera) + p.relativeZ(camera) + p.y();
                                    }
                                    return Double.doubleToLongBits(sum);
                                });
                long localInterpolation =
                        ClientHotspotPerformanceProbe.measure(
                                label + " lerpRelative",
                                () -> {
                                    double sum = 0;
                                    for (int i = 0; i < count; ++i) {
                                        SectorVec3 start = positions[i & 1023];
                                        SectorVec3 end = positions[(i + 1) & 1023];
                                        double amount = (i & 15) / 16.0;
                                        sum += start.lerpRelativeX(end, amount, camera) + start.lerpRelativeZ(end, amount, camera) + (start.y() + end.relativeY(start) * amount);
                                    }
                                    return Double.doubleToLongBits(sum);
                                });
                if (worldInterpolation != localInterpolation)
                    throw new AssertionError("Interpolation checksum mismatch");
                for (double step : new double[] {0.125, 17.25}) {
                    ClientHotspotPerformanceProbe.measure(
                            label + " add step=" + step,
                            () -> {
                                double sum = 0;
                                for (int i = 0; i < count; ++i) {
                                    SectorVec3 p = positions[i & 1023].add(step, -0.25, -step);
                                    sum += p.relativeX(camera) - p.relativeZ(camera) + p.y();
                                }
                                return Double.doubleToLongBits(sum);
                            });
                }
                ClientHotspotPerformanceProbe.measure(
                        label + " blockPosition",
                        () -> {
                            long sum = 0;
                            for (int i = 0; i < count; ++i) sum += positions[i & 1023].blockPosition().hashCode();
                            return sum;
                        });
                ClientHotspotPerformanceProbe.measure(
                        label + " traversal scratch",
                        () -> {
                            long sum = 0;
                            for (int i = 0; i < count; ++i) {
                                positions[i & 1023].blockPositionAfterOffset((i & 15) * 0.25, -0.75, -(i & 15) * 0.25, cursor);
                                sum += cursor.xLow() ^ cursor.zLow() ^ cursor.getY();
                            }
                            return sum;
                        });
            }
    }
}
