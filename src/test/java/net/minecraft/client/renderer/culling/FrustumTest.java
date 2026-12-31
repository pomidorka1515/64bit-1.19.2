package net.minecraft.client.renderer.culling;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.math.Matrix4f;
import com.mojang.math.Vector3f;
import com.mojang.math.Vector4f;
import java.util.Random;
import net.minecraft.client.Camera;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.util.Mth;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.SectorAABB;
import net.minecraft.world.phys.SectorVec3;
import org.junit.jupiter.api.Test;

class FrustumTest {
    private static Matrix4f identity() {
        Matrix4f matrix = new Matrix4f();
        matrix.setIdentity();
        return matrix;
    }

    private static Matrix4f[] projections() {
        return new Matrix4f[] {identity(), Matrix4f.createScaleMatrix(0.002F, 0.004F, 0.003F), Matrix4f.perspective(73.0D, 1.7F, 0.05F, 512.0F)};
    }

    private static Int1088[] bases() {
        return new Int1088[] {
                Int1088.ZERO,
                Int1088.fromLong(-4096),
                Int1088.ONE.shiftLeftSaturated(160),
                Int1088.ONE.shiftLeftSaturated(160).negate(),
                Int1088.ONE.shiftLeftSaturated(1024),
                Int1088.ONE.shiftLeftSaturated(1024).negate(),
                Int1088.MIN.addSaturated(Int1088.fromLong(4096)),
                Int1088.MAX.subtractSaturated(Int1088.fromLong(4095))};
    }

    private static void prepare(Frustum frustum, Int1088 base) {
        SectorVec3 position = SectorVec3.fromBlockAndFraction(base, 0.5D, 8.5D, base, 0.5D);
        frustum.prepare(
                new Camera() {
                    @Override
                    public SectorVec3 getExactPosition() {
                        return position;
                    }
                });
    }

    // Independently construct the frozen six planes, then test all eight corners.
    // Never call the optimized plane helper or coordinate conversion in the oracle.
    private static Vector4f[] planes(Matrix4f projection, Matrix4f view) {
        Matrix4f matrix = view.copy();
        matrix.multiply(projection);
        matrix.transpose();
        Vector4f[] planes = {new Vector4f(-1, 0, 0, 1), new Vector4f(1, 0, 0, 1), new Vector4f(0, -1, 0, 1), new Vector4f(0, 1, 0, 1), new Vector4f(0, 0, -1, 1), new Vector4f(0, 0, 1, 1)};
        for (Vector4f plane : planes) {
            plane.transform(matrix);
            plane.normalize();
        }
        return planes;
    }

    private static boolean reference(Vector4f[] planes, double x, double y, double z, double xx, double yy, double zz) {
        for (Vector4f plane : planes) {
            boolean inside = false;
            for (int corner = 0; corner < 8; ++corner) {
                float a = (float) ((corner & 1) == 0 ? x : xx);
                float b = (float) ((corner & 2) == 0 ? y : yy);
                float c = (float) ((corner & 4) == 0 ? z : zz);
                inside |= plane.x() * a + plane.y() * b + plane.z() * c + plane.w() > 0.0F;
            }
            if (!inside)
                return false;
        }
        return true;
    }

    // Independent Gaussian elimination, not the production cross-product solver.
    private static double[][] corners(Vector4f[] planes) {
        double[][] result = new double[8][3];
        for (int corner = 0; corner < 8; ++corner) {
            Vector4f[] selected = {planes[corner & 1], planes[2 + ((corner >> 1) & 1)], planes[4 + (corner >> 2)]};
            double[][] rows = new double[3][4];
            for (int row = 0; row < 3; ++row) {
                Vector4f p = selected[row];
                rows[row] = new double[] {p.x(), p.y(), p.z(), -p.w()};
            }
            for (int column = 0; column < 3; ++column) {
                int pivot = column;
                for (int row = column + 1; row < 3; ++row)
                    if (Math.abs(rows[row][column]) > Math.abs(rows[pivot][column])) pivot = row;
                double[] swap = rows[column];
                rows[column] = rows[pivot];
                rows[pivot] = swap;
                double divisor = rows[column][column];
                for (int i = column; i < 4; ++i) rows[column][i] /= divisor;
                for (int row = 0; row < 3; ++row) {
                    if (row == column) continue;
                    double factor = rows[row][column];
                    for (int i = column; i < 4; ++i) rows[row][i] -= factor * rows[column][i];
                }
            }
            for (int axis = 0; axis < 3; ++axis) result[corner][axis] = rows[axis][3];
        }
        return result;
    }

    private static boolean separated(double[][] corners, double a, double b, double c, double x, double y, double z, double xx, double yy, double zz) {
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
        for (double[] corner : corners) {
            double dot = a * corner[0] + b * corner[1] + c * corner[2];
            min = Math.min(min, dot);
            max = Math.max(max, dot);
        }
        double near = a * (a >= 0 ? x : xx) + b * (b >= 0 ? y : yy) + c * (c >= 0 ? z : zz);
        double far = a * (a >= 0 ? xx : x) + b * (b >= 0 ? yy : y) + c * (c >= 0 ? zz : z);
        return far < min || near > max;
    }

    private static boolean intersects(Vector4f[] planes, double[][] corners, double x, double y, double z, double xx, double yy, double zz) {
        if (!reference(planes, x, y, z, xx, yy, zz)) return false;
        if (separated(corners, 1, 0, 0, x, y, z, xx, yy, zz) || separated(corners, 0, 1, 0, x, y, z, xx, yy, zz) || separated(corners, 0, 0, 1, x, y, z, xx, yy, zz)) return false;
        for (int i = 0; i < 8; ++i) {
            for (int edge = 1; edge <= 4; edge <<= 1) {
                if ((i & edge) != 0) continue;
                double a = corners[i | edge][0] - corners[i][0], b = corners[i | edge][1] - corners[i][1], c = corners[i | edge][2] - corners[i][2];
                if (separated(corners, 0, -c, b, x, y, z, xx, yy, zz) || separated(corners, c, 0, -a, x, y, z, xx, yy, zz) || separated(corners, -b, a, 0, x, y, z, xx, yy, zz)) return false;
            }
        }
        return true;
    }

    @Test
    void randomizedPublicPathsMatchSatAcrossExactWorldTranslations() {
        Random random = new Random(0x25f12a57L);
        for (Matrix4f projection : projections()) {
            Matrix4f view = Matrix4f.createTranslateMatrix(0.125F, -0.25F, 0.5F);
            Vector4f[] planes = planes(projection, view);
            double[][] corners = corners(planes);
            for (Int1088 base : bases()) {
                Frustum frustum = new Frustum(projection, view);
                prepare(frustum, base);
                for (int i = 0; i < 1000; ++i) {
                    int x = random.nextInt(2049) - 1024;
                    int y = random.nextInt(513) - 256;
                    int z = random.nextInt(2049) - 1024;
                    int width = random.nextInt(65);
                    int height = random.nextInt(65);
                    int depth = random.nextInt(65);
                    Int1088 bx = base.addSaturated(Int1088.fromLong(x));
                    Int1088 bz = base.addSaturated(Int1088.fromLong(z));
                    SectorAABB box = new SectorAABB(bx, 0.25D, y + 0.25D, bz, 0.25D, bx.addSaturated(Int1088.fromLong(width)), 0.75D, y + height + 0.75D, bz.addSaturated(Int1088.fromLong(depth)), 0.75D);
                    boolean expected = intersects(planes, corners, x - 0.25D, y - 8.25D, z - 0.25D, x + width + 0.25D, y + height - 7.75D, z + depth + 0.25D);
                    assertEquals(expected, frustum.isVisible(box));
                    assertEquals(expected, frustum.isVisible(AABB.fromSectorBounds(box)));
                    assertEquals(expected, frustum.isVisible(new BlockPos(bx, y, bz), new AABB(0.25D, 0.25D, 0.25D, width + 0.75D, height + 0.75D, depth + 0.75D)));
                    // Aligned exact section origins, never world-space floating point.
                    int sx = x & -16;
                    int sz = z & -16;
                    BlockPos origin = new BlockPos(base.addSaturated(Int1088.fromLong(sx)), y, base.addSaturated(Int1088.fromLong(sz)));
                    boolean section = intersects(planes, corners, sx - 0.5D, y - 8.5D, sz - 0.5D, sx + 15.5D, y + 7.5D, sz + 15.5D);
                    assertEquals(section, frustum.isRenderSectionVisible(origin));
                    assertEquals(section, frustum.isChunkVisible(origin.getX().shiftRight(4), y, origin.getZ().shiftRight(4)));
                }
            }
        }
    }

    @Test
    void rotatedPerspectiveRejectsPlaneOnlyFalsePositivesWithoutLosingIntersections() {
        Matrix4f view = identity();
        view.multiply(Vector3f.YP.rotationDegrees(37));
        view.multiply(Vector3f.XP.rotationDegrees(19));
        Matrix4f projection = Matrix4f.perspective(73, 1.7F, 0.05F, 256);
        Vector4f[] planes = planes(view, projection);
        double[][] corners = corners(planes);
        Frustum frustum = new Frustum(view, projection);
        frustum.prepare(0.5, 128.5, 0.5);
        int removed = 0;
        for (int z = -18; z <= 18; ++z)
            for (int x = -18; x <= 18; ++x)
                for (int y = -4; y < 20; ++y) {
                    double a = x * 16 - 0.5, b = y * 16 - 128.5, c = z * 16 - 0.5;
                    boolean old = reference(planes, a, b, c, a + 16, b + 16, c + 16);
                    boolean exact = intersects(planes, corners, a, b, c, a + 16, b + 16, c + 16);
                    BlockPos position = new BlockPos(x * 16, y * 16, z * 16);
                    boolean actual = frustum.isRenderSectionVisible(position);
                    assertEquals(actual, frustum.isRenderSectionVisible(frustum.createSectionBounds(position)));
                    if (exact) assertTrue(actual, "intersecting section was culled: " + position);
                    if (!old) assertFalse(actual);
                    if (old && !actual) {
                        assertFalse(exact);
                        ++removed;
                    }
                }
        assertTrue(removed > 0, "tighter culling must reject six-plane false positives");
    }

    @Test
    void randomizedRotationsAndPerspectiveVolumesNeverCullIntersectingBoxes() {
        Random random = new Random(0x5a7ed9eL);
        for (int frame = 0; frame < 24; ++frame) {
            Matrix4f view = identity();
            view.multiply(Vector3f.YP.rotationDegrees(random.nextFloat() * 360));
            view.multiply(Vector3f.XP.rotationDegrees(random.nextFloat() * 180 - 90));
            view.multiply(Vector3f.ZP.rotationDegrees(random.nextFloat() * 90));
            Matrix4f projection = Matrix4f.perspective(30 + random.nextInt(100), 0.5F + random.nextFloat() * 2, 0.05F, 128 + random.nextInt(2048));
            Vector4f[] planes = planes(view, projection);
            double[][] corners = corners(planes);
            Frustum frustum = new Frustum(view, projection);
            frustum.prepare(0, 0, 0);
            for (int i = 0; i < 1000; ++i) {
                float x = random.nextInt(4096) - 2048, y = random.nextInt(4096) - 2048, z = random.nextInt(4096) - 2048;
                AABB box = new AABB(x, y, z, x + random.nextInt(257), y + random.nextInt(257), z + random.nextInt(257));
                boolean exact = intersects(planes, corners, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
                boolean actual = frustum.isVisible(box);
                if (exact) assertTrue(actual, "frame=" + frame + " box=" + box);
                if (!reference(planes, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ)) assertFalse(actual);
            }
        }
    }

    @Test
    void legacyBoxesPreserveStrictBoundariesAndExceptionalInputs() {
        double[] values = {0.0D, -0.0D, -1.0D, 1.0D, Math.nextDown(1.0D), Math.nextUp(1.0D), -512.25D, 512.25D, Float.MAX_VALUE, -Float.MAX_VALUE, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NaN};
        for (Matrix4f projection : projections()) {
            Frustum frustum = new Frustum(projection, identity());
            frustum.prepare(0, 0, 0);
            Vector4f[] planes = planes(projection, identity());
            for (double a : values)
                for (double b : values) {
                    AABB box = new AABB(a, -0.5D, b, b, 0.5D, a);
                    // Frozen legacy endpoint conversion, including its non-finite behavior.
                    double minX = legacyHorizontal(box.minX);
                    double maxX = legacyHorizontal(box.maxX);
                    double minZ = legacyHorizontal(box.minZ);
                    double maxZ = legacyHorizontal(box.maxZ);
                    assertEquals(reference(planes, minX, box.minY, minZ, maxX, box.maxY, maxZ), frustum.isVisible(box));
                }
        }
    }

    private static double legacyHorizontal(double coordinate) {
        long block = Mth.lfloor(coordinate);
        return (double) block + coordinate - (double) block;
    }

    @Test
    void legacyBoxesMatchExactConversionsBesideBothSignedLongEndpoints() {
        Matrix4f projection = Matrix4f.createScaleMatrix(0.001F, 0.001F, 0.001F);
        Vector4f[] planes = planes(identity(), projection);
        for (Int1088 edge : new Int1088[] {Int1088.fromLong(Long.MIN_VALUE), Int1088.fromLong(Long.MAX_VALUE)}) {
            for (int shift : new int[] {-4096, -1, 0, 1, 4096}) {
                Int1088 base = edge.addSaturated(shift);
                SectorVec3 position = SectorVec3.fromBlockAndFraction(base, 0.5, 0.5, base, 0.5);
                Camera camera = new Camera() {
                    @Override
                    public SectorVec3 getExactPosition() {
                        return position;
                    }
                };
                Frustum frustum = new Frustum(identity(), projection);
                frustum.prepare(camera);
                for (double coordinate : new double[] {-0x1.0p63, Math.nextUp(-0x1.0p63), Math.nextDown(0x1.0p63), 0x1.0p63}) {
                    AABB box = new AABB(coordinate, 0, coordinate, coordinate, 1, coordinate);
                    long block = Mth.lfloor(coordinate);
                    double relative = ((double) WorldBounds.signedDifferenceAsLong(Int1088.fromLong(block), base) - 0.5) + coordinate - (double) block;
                    assertEquals(reference(planes, relative, -0.5, relative, relative, 0.5, relative), frustum.isVisible(box));
                }
            }
        }
    }

    @Test
    void copyPrepareAndNoOpOffsetKeepIndependentCameraSnapshots() {
        for (Int1088 base : bases()) {
            Frustum original = new Frustum(identity(), identity());
            prepare(original, base);
            Frustum copy = new Frustum(original);
            BlockPos origin = new BlockPos(base, 8, base);
            AABB local = new AABB(0.25D, 0.25D, 0.25D, 0.75D, 0.75D, 0.75D);
            assertEquals(true, copy.isVisible(origin, local));
            for (int step : new int[] {0, -1, 1, 8, 16, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
                assertSame(copy, copy.offsetToFullyIncludeCameraCube(step));
                assertEquals(true, copy.isVisible(origin, local));
            }
            original.prepare(2048, 2048, 2048);
            assertEquals(false, original.isVisible(origin, local));
            assertEquals(true, copy.isVisible(origin, local));
            copy.prepare(-2048, -2048, -2048);
            prepare(original, base);
            assertEquals(true, original.isVisible(origin, local));
            assertEquals(false, copy.isVisible(origin, local));
        }
    }
}
