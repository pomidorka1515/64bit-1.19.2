package net.minecraft.client.renderer.culling;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.math.Matrix4f;
import com.mojang.math.Vector3f;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.client.Camera;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.world.phys.SectorVec3;
import org.junit.jupiter.api.Test;

class DepthOcclusionCullerTest {
    private static Matrix4f identity() {
        Matrix4f result = new Matrix4f();
        result.setIdentity();
        return result;
    }

    private static DepthOcclusionCuller culler() {
        DepthOcclusionCuller result = new DepthOcclusionCuller();
        result.begin(identity(), Matrix4f.perspective(70, 1.6F, 0.05F, 1024), 0);
        return result;
    }

    private static void quad(ByteBuffer buffer, float x0, float y0, float x1, float y1, float z) {
        buffer.putFloat(x0).putFloat(y0).putFloat(z);
        buffer.putFloat(x1).putFloat(y0).putFloat(z);
        buffer.putFloat(x1).putFloat(y1).putFloat(z);
        buffer.putFloat(x0).putFloat(y1).putFloat(z);
    }

    private static OcclusionMesh wall() {
        ByteBuffer buffer = ByteBuffer.allocate(48).order(ByteOrder.nativeOrder());
        quad(buffer, 0, 0, 16, 16, 16);
        return OcclusionMesh.build(buffer, 4, 12);
    }

    @Test
    void exhaustedRasterizationBudgetFailsOpenAndResetsNextFrame() {
        DepthOcclusionCuller culler = culler();
        // Off-screen submissions still consume the rectangle work budget.
        for (int i = 0; i < 3000; ++i) culler.rasterize(wall(), 10000, -8, -32);
        assertFalse(culler.hasRasterizationBudget());
        culler.rasterize(wall(), -8, -8, -18);
        assertTrue(culler.isSectionVisible(-8, -8, -64));
        culler.begin(identity(), Matrix4f.perspective(70, 1.6F, 0.05F, 1024), 0);
        assertTrue(culler.hasRasterizationBudget());
        culler.rasterize(wall(), -8, -8, -18);
        assertFalse(culler.isSectionVisible(-8, -8, -64));
    }

    @Test
    void frustumVersionTracksActualCameraAndProjectionChanges() {
        Matrix4f view = identity();
        Matrix4f projection = Matrix4f.perspective(70, 1.6F, 0.05F, 1024);
        Frustum frustum = new Frustum(view, projection);
        frustum.prepare(0, 0, 0);
        long version = frustum.version();
        frustum.update(view, projection.copy());
        frustum.prepare(0, 0, 0);
        assertEquals(version, frustum.version());
        frustum.prepare(0.125, 0, 0);
        assertTrue(frustum.version() > version, "sub-block movement must invalidate cached visibility");
        version = frustum.version();
        frustum.update(view, Matrix4f.perspective(71, 1.6F, 0.05F, 1024));
        assertTrue(frustum.version() > version, "FOV changes must invalidate cached visibility");
        version = frustum.version();
        view.multiply(Vector3f.YP.rotationDegrees(0.01F));
        frustum.update(view, projection);
        assertTrue(frustum.version() > version, "small rotations must invalidate cached visibility");
    }

    @Test
    void wallCullsThousandsOfSectionsIncludingViewportEdges() {
        DepthOcclusionCuller culler = culler();
        Frustum frustum = new Frustum(identity(), Matrix4f.perspective(70, 1.6F, 0.05F, 1024));
        frustum.prepare(0, 0, 0);
        int before = 0, after = 0;
        for (int z = -16; z >= -1024; z -= 16)
            for (int y = -8; y <= 8; y += 16)
                for (int x = -256; x < 256; x += 16) if (frustum.isRenderSectionVisible(new BlockPos(x, y, z)) && culler.isSectionVisible(x, y, z)) ++before;
        culler.rasterize(wall(), -8, -8, -18);
        for (int z = -16; z >= -1024; z -= 16)
            for (int y = -8; y <= 8; y += 16)
                for (int x = -256; x < 256; x += 16) if (frustum.isRenderSectionVisible(new BlockPos(x, y, z)) && culler.isSectionVisible(x, y, z)) ++after;
        assertTrue(before >= 1000);
        assertTrue(after <= 30, "only sections crossing the camera plane stay visible: " + after);
        assertTrue(culler.isSectionVisible(-8, -8, -1), "camera/near plane intersection must fail open");
        assertTrue(culler.isSectionVisible(-8, -8, 1), "behind-camera boxes must fail open");
        culler.begin(identity(), Matrix4f.perspective(70, 1.6F, 0.05F, 1024), 0);
        assertTrue(culler.isSectionVisible(-8, -8, -48), "no stale depth after removing the wall");
    }

    @Test
    void doorwayAndSubTexelSlitsNeverBecomeOccluders() {
        ByteBuffer buffer = ByteBuffer.allocate(96).order(ByteOrder.nativeOrder());
        quad(buffer, 0, 0, 7, 16, 16);
        quad(buffer, 8, 0, 16, 16, 16);
        OcclusionMesh mesh = OcclusionMesh.build(buffer, 8, 12);
        DepthOcclusionCuller culler = culler();
        culler.rasterize(mesh, -8, -8, -32);
        assertTrue(culler.isSectionVisible(-8, -8, -80));
        assertFalse(culler.isSectionVisible(-24, -8, -96));
        // This slit projects to far less than a texel. Partial geometry is
        // deliberately excluded rather than rounded into an opaque rectangle.
        buffer.clear();
        quad(buffer, 0, 0, 7.9999F, 16, 16);
        quad(buffer, 8.0001F, 0, 16, 16, 16);
        culler = culler();
        culler.rasterize(OcclusionMesh.build(buffer, 8, 12), -8, -8, -32);
        assertTrue(culler.isSectionVisible(-8, -8, -80));
    }

    @Test
    void mergesAdjacentFacesWithoutFillingHolesOrAcceptingBackFaces() {
        ByteBuffer buffer = ByteBuffer.allocate(256 * 48).order(ByteOrder.nativeOrder());
        for (int y = 0; y < 16; ++y)
            for (int x = 0; x < 16; ++x) quad(buffer, x, y, x + 1, y + 1, 16);
        OcclusionMesh mesh = OcclusionMesh.build(buffer, 1024, 12);
        assertEquals(1, mesh.rectangles.length);
        DepthOcclusionCuller culler = culler();
        culler.rasterize(mesh, -8, -8, -18);
        assertFalse(culler.isSectionVisible(-8, -8, -48));
        culler = culler();
        culler.rasterize(mesh, -8, -8, 2);
        assertTrue(culler.isSectionVisible(-8, -8, -48));
    }

    @Test
    void nearPlaneClippingAndRotatedViewsRemainConservative() {
        Matrix4f projection = Matrix4f.perspective(70, 1.6F, 0.05F, 1024);
        for (int angle = -45; angle <= 45; angle += 15) {
            Matrix4f view = identity();
            view.multiply(Vector3f.YP.rotationDegrees(angle));
            DepthOcclusionCuller culler = new DepthOcclusionCuller();
            culler.begin(view, projection, 0);
            culler.rasterize(wall(), -8, -8, -18);
            assertFalse(culler.isSectionVisible(-8, -8, -64), "angle=" + angle);
            assertTrue(culler.isSectionVisible(-8, -8, -1));
        }
        // With pitch, the wall intersects the near plane but still encloses
        // the entire forward view. Homogeneous clipping must keep its coverage.
        Matrix4f view = identity();
        view.multiply(Vector3f.XP.rotationDegrees(40));
        DepthOcclusionCuller culler = new DepthOcclusionCuller();
        culler.begin(view, projection, 0);
        culler.rasterize(wall(), -8, -8, -16.1F);
        assertFalse(culler.isSectionVisible(-8, -8, -64));
    }

    @Test
    void heapOrdersByNearestSectionDistanceAndReusesItsStorage() {
        DepthOcclusionCuller culler = new DepthOcclusionCuller();
        culler.begin(identity(), identity(), 4096);
        float[] origins = culler.sectionOrigins();
        Random random = new Random(19);
        for (int i = 0; i < 4096 * 4; ++i) origins[i] = random.nextFloat() * 4096 - 2048;
        culler.sortSections();
        float previous = -1;
        int index, count = 0;
        while ((index = culler.nextSection()) >= 0) {
            assertTrue(origins[index * 4 + 3] >= previous);
            previous = origins[index * 4 + 3];
            ++count;
        }
        assertEquals(4096, count);
        culler.begin(identity(), identity(), 2048);
        assertTrue(origins == culler.sectionOrigins());
    }

    @Test
    void meshScratchDoesNotCarryOccupiedPlanesAcrossBuilds() {
        ByteBuffer buffer = ByteBuffer.allocate(48).order(ByteOrder.nativeOrder());
        for (int plane = 0; plane <= 16; ++plane) {
            buffer.clear();
            quad(buffer, 0, 0, 16, 16, plane);
            OcclusionMesh mesh = OcclusionMesh.build(buffer, 4, 12);
            assertEquals(1, mesh.rectangles.length);
            assertEquals(plane, mesh.rectangles[0] & 31);
            assertTrue(OcclusionMesh.build(buffer, 0, 12) == OcclusionMesh.EMPTY);
        }
    }

    @Test
    void rectanglePerimeterValidationPreservesEveryCornerOrderAndWinding() {
        ByteBuffer vertices = ByteBuffer.allocate(48).order(ByteOrder.nativeOrder());
        for (int axis = 0; axis < 3; ++axis) {
            for (int order = 0; order < 256; ++order) {
                vertices.clear();
                int corners = 0;
                float[] u = new float[4], v = new float[4];
                for (int vertex = 0; vertex < 4; ++vertex) {
                    int corner = order >>> (vertex * 2) & 3;
                    corners |= 1 << corner;
                    u[vertex] = (corner & 1) == 0 ? 2 : 13;
                    v[vertex] = (corner & 2) == 0 ? 3 : 15;
                    vertices.putFloat(axis == 0 ? 7 : axis == 1 ? v[vertex] : u[vertex]);
                    vertices.putFloat(axis == 0 ? u[vertex] : axis == 1 ? 7 : v[vertex]);
                    vertices.putFloat(axis == 0 ? v[vertex] : axis == 1 ? u[vertex] : 7);
                }
                float normal = (u[1] - u[0]) * (v[2] - v[1]) - (v[1] - v[0]) * (u[2] - u[1]);
                float other = (u[2] - u[0]) * (v[3] - v[2]) - (v[2] - v[0]) * (u[3] - u[2]);
                boolean accepted = corners == 15 && normal * other > 0;
                OcclusionMesh mesh = OcclusionMesh.build(vertices, 4, 12);
                assertEquals(accepted ? 1 : 0, mesh.rectangles.length, "axis=" + axis + " order=" + order);
                if (accepted) {
                    int face = axis * 2 + (normal > 0 ? 1 : 0);
                    assertEquals(7 | 2 << 5 | 3 << 10 | 13 << 15 | 15 << 20 | face << 25, mesh.rectangles[0]);
                }
            }
        }
    }

    @Test
    void deferredCoverageClearDoesNotReuseSeamsFromAnEarlierFrame() throws Exception {
        DepthOcclusionCuller culler = culler();
        culler.rasterize(wall(), -16, -8, -18);
        culler.rasterize(wall(), 0, -8, -18);
        Field depth = DepthOcclusionCuller.class.getDeclaredField("depth");
        depth.setAccessible(true);
        culler.begin(identity(), Matrix4f.perspective(70, 1.6F, 0.05F, 1024), 0);
        // Exercise empty and fully clipped frames before the next real polygon.
        culler.rasterize(OcclusionMesh.EMPTY, 0, 0, 0);
        culler.rasterize(wall(), 10000, -8, -32);
        assertFalse(culler.hasDepth());
        for (float value : (float[]) depth.get(culler)) assertEquals(Float.POSITIVE_INFINITY, value);
        culler.rasterize(wall(), -16, -8, -18);
        DepthOcclusionCuller fresh = culler();
        fresh.rasterize(wall(), -16, -8, -18);
        assertArrayEquals((float[]) depth.get(fresh), (float[]) depth.get(culler));
    }

    @Test
    void scanlineInteriorMatchesIndependentTexelCornerCoverage() throws Exception {
        Field field = DepthOcclusionCuller.class.getDeclaredField("depth");
        field.setAccessible(true);
        Random random = new Random(0x5ca11);
        Matrix4f projection = Matrix4f.perspective(70, 1.6F, 0.05F, 1024);
        DepthOcclusionCuller culler = new DepthOcclusionCuller();
        for (int frame = 0; frame < 100; ++frame) {
            Matrix4f view = identity();
            view.multiply(Vector3f.ZP.rotationDegrees(random.nextFloat() * 360));
            float x = -8 + random.nextFloat() * 2 - 1, y = -8 + random.nextFloat() * 2 - 1;
            culler.begin(view, projection, 0);
            assertFalse(culler.hasDepth());
            culler.rasterize(wall(), x, y, -40);
            assertTrue(culler.hasDepth());
            float[] depth = (float[]) field.get(culler);
            Matrix4f transform = projection.copy();
            transform.multiply(view);
            float[] sx = new float[4], sy = new float[4];
            for (int corner = 0; corner < 4; ++corner) {
                float a = x + (corner == 1 || corner == 2 ? 16 : 0), b = y + (corner >= 2 ? 16 : 0);
                float w = transform.transformPositionW(a, b, -24);
                sx[corner] = (transform.transformPositionX(a, b, -24) / w + 1) * 64;
                sy[corner] = (transform.transformPositionY(a, b, -24) / w + 1) * 48;
            }
            for (int py = 0; py < 96; ++py) {
                for (int px = 0; px < 128; ++px) {
                    float minimum = Float.POSITIVE_INFINITY;
                    for (int edge = 0; edge < 4; ++edge) {
                        int next = (edge + 1) % 4;
                        float dx = sx[next] - sx[edge], dy = sy[next] - sy[edge];
                        for (int corner = 0; corner < 4; ++corner) {
                            float a = px + (corner & 1), b = py + (corner >>> 1);
                            minimum = Math.min(minimum, dx * (b - sy[edge]) - dy * (a - sx[edge]));
                        }
                    }
                    // The oracle uses a different evaluation order, so leave
                    // only roundoff-close edge cases to the other seam tests.
                    if (Math.abs(minimum) > 0.01F) assertEquals(minimum > 0, Float.isFinite(depth[py * 128 + px]));
                }
            }
        }
    }

    @Test
    void exactWorldTranslationKeepsIdenticalCameraRelativeFloats() {
        for (int bits : new int[] {0, 160, 1024}) {
            for (int sign : new int[] {-1, 1}) {
                Int1088 base = bits == 0 ? Int1088.ZERO : Int1088.ONE.shiftLeftSaturated(bits);
                if (sign < 0) base = base.negate();
                SectorVec3 position = SectorVec3.fromBlockAndFraction(base, 0.25, 8.5, base, 0.75);
                Camera camera = new Camera() {
                    @Override
                    public SectorVec3 getExactPosition() { return position; }
                };
                Frustum frustum = new Frustum(identity(), identity());
                frustum.prepare(camera);
                BlockPos section = new BlockPos(base.add(Int1088.fromLong(-16)), 16, base.add(Int1088.fromLong(-64)));
                float[] relative = new float[3];
                frustum.writeRelativeOrigin(frustum.createSectionBounds(section), relative, 0);
                assertEquals(-16.25F, relative[0]);
                assertEquals(7.5F, relative[1]);
                assertEquals(-64.75F, relative[2]);
            }
        }
    }

    @Test
    void randomizedViewsNeverRejectASectionWithAnUnblockedSightLine() {
        ByteBuffer buffer = ByteBuffer.allocate(96).order(ByteOrder.nativeOrder());
        quad(buffer, 0, 0, 7, 16, 16);
        quad(buffer, 9, 0, 16, 16, 16);
        OcclusionMesh mesh = OcclusionMesh.build(buffer, 8, 12);
        Matrix4f projection = Matrix4f.perspective(90, 1.6F, 0.05F, 1024);
        Random random = new Random(0x0cc1de);
        int checked = 0, rejected = 0;
        for (int frame = 0; frame < 50; ++frame) {
            Matrix4f view = identity();
            view.multiply(Vector3f.YP.rotationDegrees(random.nextFloat() * 160 - 80));
            view.multiply(Vector3f.XP.rotationDegrees(random.nextFloat() * 100 - 50));
            float wallX = random.nextFloat() * 16 - 16;
            float wallY = random.nextFloat() * 16 - 16;
            float wallZ = -0.1F - random.nextFloat() * 48;
            DepthOcclusionCuller culler = new DepthOcclusionCuller();
            culler.begin(view, projection, 0);
            culler.rasterize(mesh, wallX, wallY, wallZ - 16);
            Matrix4f transform = projection.copy();
            transform.multiply(view);
            for (int section = 0; section < 500; ++section) {
                float x = random.nextInt(16) * 16 - 128;
                float y = random.nextInt(16) * 16 - 128;
                float z = -16 - random.nextInt(16) * 16;
                boolean visible = culler.isSectionVisible(x, y, z);
                if (!visible) ++rejected;
                for (int sample = 0; sample < 27; ++sample) {
                    float px = x + (sample % 3) * 8;
                    float py = y + (sample / 3 % 3) * 8;
                    float pz = z + (sample / 9) * 8;
                    // Independent ray/plane oracle in camera-relative world axes.
                    float w = transform.transformPositionW(px, py, pz);
                    float cx = transform.transformPositionX(px, py, pz);
                    float cy = transform.transformPositionY(px, py, pz);
                    float cz = transform.transformPositionZ(px, py, pz);
                    if (!(w > 0 && Math.abs(cx) < w && Math.abs(cy) < w && Math.abs(cz) < w)) continue;
                    float t = wallZ / pz;
                    float hitU = px * t - wallX, hitV = py * t - wallY;
                    boolean blocked = t > 0 && t < 1 && hitV >= 0 && hitV <= 16 && (hitU >= 0 && hitU <= 7 || hitU >= 9 && hitU <= 16);
                    if (!blocked) {
                        assertTrue(visible, "visible ray lost in frame " + frame + " section " + section);
                        ++checked;
                    }
                }
            }
        }
        assertTrue(checked > 1000);
        assertTrue(rejected > 0);
    }

    @Test
    void adjoiningSectionsCoverTheirSharedWallEdge() {
        for (float shift : new float[] {-0.5F, -0.125F, 0, 0.125F, 0.5F}) {
            DepthOcclusionCuller culler = culler();
            culler.rasterize(wall(), shift - 16, -8, -18);
            culler.rasterize(wall(), shift, -8, -18);
            assertFalse(culler.isSectionVisible(-8, -8, -64), "wall seam at " + shift);
        }
    }

    @Test
    void enclosedOneByTwoCellCullsInEveryViewDirection() {
        ByteBuffer vertices = ByteBuffer.allocate(6 * 48).order(ByteOrder.nativeOrder());
        for (int axis = 0; axis < 3; ++axis) {
            for (int side = 0; side < 2; ++side) {
                float plane = side * (axis == 1 ? 2 : 1);
                float width = axis == 0 ? 2 : 1, height = axis == 2 ? 2 : 1;
                for (int vertex = 0; vertex < 4; ++vertex) {
                    int corner = side == 0 ? vertex : 3 - vertex;
                    float u = corner == 1 || corner == 2 ? width : 0;
                    float v = corner >= 2 ? height : 0;
                    vertices.putFloat(axis == 0 ? plane : axis == 1 ? v : u);
                    vertices.putFloat(axis == 0 ? u : axis == 1 ? plane : v);
                    vertices.putFloat(axis == 0 ? v : axis == 1 ? u : plane);
                }
            }
        }
        OcclusionMesh cell = OcclusionMesh.build(vertices, 24, 12);
        assertEquals(6, cell.rectangles.length);
        Matrix4f projection = Matrix4f.perspective(90, 1.6F, 0.05F, 512);
        for (int yaw = 0; yaw < 360; yaw += 30) {
            for (int pitch : new int[] {-75, -30, 0, 30, 75}) {
                Matrix4f view = identity();
                view.multiply(Vector3f.XP.rotationDegrees(pitch));
                view.multiply(Vector3f.YP.rotationDegrees(yaw));
                Frustum frustum = new Frustum(view, projection);
                frustum.prepare(0, 0, 0);
                DepthOcclusionCuller culler = new DepthOcclusionCuller();
                culler.begin(view, projection, 0);
                culler.rasterize(cell, -0.5F, -1.5F, -0.5F);
                int remaining = 0;
                for (int z = -128; z < 128; z += 16)
                    for (int y = -128; y < 128; y += 16)
                        for (int x = -128; x < 128; x += 16)
                            if (frustum.isRenderSectionVisible(new BlockPos(x, y, z)) && culler.isSectionVisible(x, y, z)) ++remaining;
                assertTrue(remaining <= 30, "yaw=" + yaw + " pitch=" + pitch + " visible=" + remaining);
            }
        }
    }

    @Test
    void floorOccludesSectionsBelowAtEveryAngle() {
        // Camera ~1.6 blocks above a complete flat floor (e.g. standing on the
        // nether roof looking down): every section below the floor must cull,
        // whatever the yaw/pitch. Regression: seam texels at the meeting point
        // of the four nearest sections used to disable radial culling entirely
        // at some angles, leaving ~1000 sections visible.
        ByteBuffer buffer = ByteBuffer.allocate(48).order(ByteOrder.nativeOrder());
        buffer.putFloat(0).putFloat(15).putFloat(0);
        buffer.putFloat(0).putFloat(15).putFloat(16);
        buffer.putFloat(16).putFloat(15).putFloat(16);
        buffer.putFloat(16).putFloat(15).putFloat(0);
        OcclusionMesh floor = OcclusionMesh.build(buffer, 4, 12);
        assertEquals(1, floor.rectangles.length);
        Matrix4f projection = Matrix4f.perspective(70, 1920F / 1080F, 0.05F, 1024);
        for (float pitch : new float[] {80, 85, 87.82F, 89.67F, 92, 95}) {
            for (float yaw = 0; yaw < 360; yaw += 30) {
                Matrix4f view = identity();
                view.multiply(Vector3f.XP.rotationDegrees(pitch));
                view.multiply(Vector3f.YP.rotationDegrees(yaw));
                java.util.List<float[]> sections = new java.util.ArrayList<>();
                for (int x = -128; x < 128; x += 16) {
                    for (int z = -128; z < 128; z += 16) {
                        sections.add(new float[] {x, -2, z});
                        sections.add(new float[] {x, -18, z});
                        for (int y = -34; y >= -130; y -= 16) sections.add(new float[] {x, y, z});
                    }
                }
                DepthOcclusionCuller culler = new DepthOcclusionCuller();
                culler.begin(view, projection, sections.size());
                float[] origins = culler.sectionOrigins();
                for (int i = 0; i < sections.size(); ++i) System.arraycopy(sections.get(i), 0, origins, i * 4, 3);
                culler.sortSections();
                int rasterized = 0, index;
                for (int popped = 0; popped < 512 && rasterized < 64 && culler.hasRasterizationBudget()
                        && (index = culler.nextSection()) >= 0; ++popped) {
                    int off = index * 4;
                    if (origins[off + 1] == -18 && culler.isSectionVisible(origins[off], origins[off + 1], origins[off + 2])) {
                        culler.rasterize(floor, origins[off], origins[off + 1], origins[off + 2]);
                        ++rasterized;
                    }
                }
                int belowVisible = 0;
                for (float[] s : sections) {
                    if (s[1] <= -34 && culler.isSectionVisible(s[0], s[1], s[2])) ++belowVisible;
                }
                assertTrue(belowVisible <= 4, "yaw=" + yaw + " pitch=" + pitch + " belowVisible=" + belowVisible);
            }
        }
    }

    @Test
    void neighbouringFloorSurfacesAreNotStarvedByFirstSectionDeepFaces() {
        // Regression (nether roof, looking down): a roof section's mesh holds
        // hundreds of rectangles for faces below its top surface. Rasterizing
        // the first section whole burned the entire rectangle budget before
        // the neighbouring sections covering the rest of the screen were
        // reached, so a few uncovered texels left ~1000 sections below the
        // floor visible. The two-phase loop below mirrors LevelRenderer:
        // near-plane rectangles of every popped candidate first, then the rest.
        Random random = new Random(42);
        List<float[]> quads = new ArrayList<>();
        quads.add(new float[] {1, 16, 0, 0, 16, 16});
        quads.add(new float[] {1, 15, 0, 0, 16, 16});
        for (int i = 0; i < 300; ++i) {
            int u0 = random.nextInt(14), v0 = random.nextInt(14);
            quads.add(new float[] {random.nextInt(3), 1 + random.nextInt(14), u0, v0,
                    u0 + 1 + random.nextInt(2), v0 + 1 + random.nextInt(2)});
        }
        ByteBuffer buffer = ByteBuffer.allocate(quads.size() * 48).order(ByteOrder.nativeOrder());
        for (float[] quad : quads) {
            int axis = (int) quad[0];
            float[][] corners = {{quad[2], quad[3]}, {quad[4], quad[3]}, {quad[4], quad[5]}, {quad[2], quad[5]}};
            for (float[] corner : corners) {
                buffer.putFloat(axis == 0 ? quad[1] : axis == 1 ? corner[1] : corner[0]);
                buffer.putFloat(axis == 0 ? corner[0] : axis == 1 ? quad[1] : corner[1]);
                buffer.putFloat(axis == 0 ? corner[1] : axis == 1 ? corner[0] : quad[1]);
            }
        }
        OcclusionMesh roof = OcclusionMesh.build(buffer, quads.size() * 4, 12);
        assertTrue(roof.rectangles.length > 128, "mesh must exceed one section's share of the rectangle budget");
        Matrix4f projection = Matrix4f.perspective(70, 1920F / 1080F, 0.05F, 1024);
        for (float pitch : new float[] {67.6F, 90}) {
            for (float yaw : new float[] {112.5F, 153.1F}) {
                Matrix4f view = identity();
                view.multiply(Vector3f.XP.rotationDegrees(pitch));
                view.multiply(Vector3f.YP.rotationDegrees(yaw));
                List<float[]> sections = new ArrayList<>();
                List<OcclusionMesh> meshes = new ArrayList<>();
                for (int cx = -8; cx < 8; ++cx) {
                    for (int cz = -8; cz < 8; ++cz) {
                        float sx = cx * 16 - 3.88F, sz = cz * 16 - 12.71F;
                        // Roof section top is 1.62 blocks below the camera.
                        sections.add(new float[] {sx, -17.62F, sz});
                        meshes.add(roof);
                        sections.add(new float[] {sx, -1.62F, sz});
                        meshes.add(OcclusionMesh.EMPTY);
                        for (int row = 1; row <= 6; ++row) {
                            sections.add(new float[] {sx, -17.62F - 16 * row, sz});
                            meshes.add(OcclusionMesh.EMPTY);
                        }
                    }
                }
                DepthOcclusionCuller culler = new DepthOcclusionCuller();
                culler.begin(view, projection, sections.size());
                float[] origins = culler.sectionOrigins();
                for (int i = 0; i < sections.size(); ++i) System.arraycopy(sections.get(i), 0, origins, i * 4, 3);
                culler.sortSections();
                List<Integer> recorded = new ArrayList<>();
                int index;
                while (recorded.size() < 512 && culler.hasRasterizationBudget() && (index = culler.nextSection()) >= 0) {
                    recorded.add(index);
                    OcclusionMesh mesh = meshes.get(index);
                    if (mesh == OcclusionMesh.EMPTY) continue;
                    int off = index * 4;
                    if (culler.isSectionVisible(origins[off], origins[off + 1], origins[off + 2]))
                        culler.rasterize(mesh, origins[off], origins[off + 1], origins[off + 2], 0.0F, DepthOcclusionCuller.NEAR_PLANE_PASS);
                }
                for (int candidate : recorded) {
                    if (!culler.hasRasterizationBudget()) break;
                    OcclusionMesh mesh = meshes.get(candidate);
                    if (mesh == OcclusionMesh.EMPTY) continue;
                    int off = candidate * 4;
                    if (culler.isSectionVisible(origins[off], origins[off + 1], origins[off + 2]))
                        culler.rasterize(mesh, origins[off], origins[off + 1], origins[off + 2], DepthOcclusionCuller.NEAR_PLANE_PASS, Float.POSITIVE_INFINITY);
                }
                assertTrue(culler.hasDepth());
                int belowVisible = 0;
                for (float[] section : sections) {
                    if (section[1] < -17.62F && culler.isSectionVisible(section[0], section[1], section[2])) ++belowVisible;
                }
                assertTrue(belowVisible <= 4, "yaw=" + yaw + " pitch=" + pitch + " belowVisible=" + belowVisible);
            }
        }
    }
}
