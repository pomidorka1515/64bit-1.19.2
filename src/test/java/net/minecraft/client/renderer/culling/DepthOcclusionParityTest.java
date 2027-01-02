package net.minecraft.client.renderer.culling;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.math.Matrix4f;
import com.mojang.math.Vector3f;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Golden digests pinning depth, budget and visibility behavior against drift.
 * Re-baselined when the angle-dependent floor-culling fixes landed (per-texel
 * affine depth, contributing-only occluder radius, recycled boundary records,
 * per-section radial test), and again for front-facing-only rectangle
 * charging with nearest-plane-first processing (a section's camera-facing
 * surface must not starve behind its own back faces in mesh order), and
 * again for the exact-coverage rewrite (per-texel uncovered-region subtraction
 * for seams and exact silhouette-polygon section queries replacing the
 * bounding-box test and corner early-exit, which leaked sections at angled
 * views); update them only for intentional behavior changes covered by the
 * oracle tests in DepthOcclusionCullerTest.
 */
class DepthOcclusionParityTest {
    private static final long[] EXPECTED_RESULTS = {0xed97c3e472a56629L, 0x55d1b9e5c7c890bfL, 0xbc9ff1d3e8db8008L, 0x48dbc7d281137e92L};
    private static final Field DEPTH = field("depth");
    private static final Field RECTANGLES = field("rectanglesRemaining");
    private static final Field TEXELS = field("texelsRemaining");
    private static final Field UNCOVERED = field("uncoveredTexels");
    private static final Field BOUNDARIES = field("seamUsed");

    private static Field field(String name) {
        try {
            Field field = DepthOcclusionCuller.class.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    private static Matrix4f identity() {
        Matrix4f matrix = new Matrix4f();
        matrix.setIdentity();
        return matrix;
    }

    private static void face(ByteBuffer vertices, int axis, int side, float plane, float u0, float v0, float u1, float v1) {
        for (int vertex = 0; vertex < 4; ++vertex) {
            int corner = side == 1 ? vertex : 3 - vertex;
            float u = corner == 1 || corner == 2 ? u1 : u0;
            float v = corner >= 2 ? v1 : v0;
            vertices.putFloat(axis == 0 ? plane : axis == 1 ? v : u);
            vertices.putFloat(axis == 0 ? u : axis == 1 ? plane : v);
            vertices.putFloat(axis == 0 ? v : axis == 1 ? u : plane);
        }
    }

    private static OcclusionMesh mesh(int scene) {
        ByteBuffer vertices = ByteBuffer.allocate(6 * 16 * 16 * 48).order(ByteOrder.nativeOrder());
        if (scene < 2) {
            face(vertices, 2, 1, 16, 0, 0, scene == 0 ? 16 : 7, 16);
            if (scene == 1) face(vertices, 2, 1, 16, 8, 0, 16, 16);
        } else if (scene == 2) {
            for (int x = 0; x < 16; ++x)
                for (int z = 0; z < 16; ++z) face(vertices, 1, 1, 4 + (x * 3 + z * 5) % 8, z, x, z + 1, x + 1);
        } else {
            // Inward faces of the one-by-two cell exercise exact edge/vertex unions.
            for (int axis = 0; axis < 3; ++axis)
                for (int side = 0; side < 2; ++side)
                    face(vertices, axis, 1 - side, side * (axis == 1 ? 2 : 1), 0, 0, axis == 0 ? 2 : 1, axis == 2 ? 2 : 1);
        }
        return OcclusionMesh.build(vertices, vertices.position() / 12, 12);
    }

    private static final class Digest {
        private long value = 0xcbf29ce484222325L;

        void add(int value) {
            this.value = (this.value ^ Integer.toUnsignedLong(value)) * 0x100000001b3L;
        }

        void capture(DepthOcclusionCuller culler) throws IllegalAccessException {
            for (float value : (float[]) DEPTH.get(culler)) this.add(Float.floatToIntBits(value));
            this.add(RECTANGLES.getInt(culler));
            this.add(TEXELS.getInt(culler));
            this.add(UNCOVERED.getInt(culler));
            this.add(BOUNDARIES.getInt(culler));
        }
    }

    @Test
    void matchesDepthAndPerSectionVisibilityBaseline() throws Exception {
        for (int scene = 0; scene < 4; ++scene) {
            Digest digest = new Digest();
            Random random = new Random(0xc0111de + scene);
            OcclusionMesh mesh = mesh(scene);
            DepthOcclusionCuller culler = new DepthOcclusionCuller();
            for (int frame = 0; frame < 48; ++frame) {
                Matrix4f view = identity();
                view.multiply(Vector3f.XP.rotationDegrees(frame % 3 == 0 ? 0 : random.nextFloat() * 150 - 75));
                view.multiply(Vector3f.YP.rotationDegrees(frame % 3 == 0 ? 0 : random.nextFloat() * 360));
                view.multiply(Vector3f.ZP.rotationDegrees(frame % 4 == 0 ? random.nextFloat() * 360 : 0));
                Matrix4f projection = Matrix4f.perspective(50 + frame % 5 * 15, 1.6F, 0.05F, 1024);
                int sections = 384;
                culler.begin(view, projection, sections);
                float[] origins = culler.sectionOrigins();
                origins[0] = scene == 3 ? -0.5F : -8 + (frame % 7 - 3) * 0.125F;
                origins[1] = scene == 3 ? -1.5F : -8;
                origins[2] = scene == 3 ? -0.5F : -16.01F - frame % 9 * 4;
                for (int i = 1; i < sections; ++i) {
                    origins[i * 4] = random.nextInt(32) * 16 - 256.125F;
                    origins[i * 4 + 1] = random.nextInt(16) * 16 - 128.25F;
                    origins[i * 4 + 2] = random.nextInt(32) * 16 - 256.5F;
                }
                culler.sortSections();
                for (int candidate = 0; candidate < 64 && culler.hasRasterizationBudget(); ++candidate) {
                    int index = culler.nextSection(), offset = index * 4;
                    digest.add(index);
                    boolean visible = culler.isSectionVisible(origins[offset], origins[offset + 1], origins[offset + 2]);
                    digest.add(visible ? 1 : 0);
                    if (visible) culler.rasterize(mesh, origins[offset], origins[offset + 1], origins[offset + 2]);
                    digest.capture(culler);
                }
                for (int i = 0; i < sections; ++i) {
                    int offset = i * 4;
                    digest.add(culler.isSectionVisible(origins[offset], origins[offset + 1], origins[offset + 2]) ? 1 : 0);
                }
                digest.capture(culler);
            }
            assertEquals(EXPECTED_RESULTS[scene], digest.value, "depth, budget or section visibility changed in scene " + scene);
        }
    }

    @Test
    void exhaustingTexelsMidSpanKeepsOriginalDepthAndVisibility() throws Exception {
        // One rectangle per submission, each nearer than the last: nearest-first
        // processing within a single mesh would let its closest rectangle cover
        // the screen and skip the rest, so texel exhaustion is reached across
        // submissions instead. Each nearer wall re-charges its screen texels
        // until the texel budget runs out mid-span.
        ByteBuffer vertices = ByteBuffer.allocate(48).order(ByteOrder.nativeOrder());
        face(vertices, 2, 1, 16, 0, 0, 16, 16);
        OcclusionMesh mesh = OcclusionMesh.build(vertices, 4, 12);
        Digest digest = new Digest();
        DepthOcclusionCuller culler = new DepthOcclusionCuller();
        for (int frame = 0; frame < 24; ++frame) {
            Matrix4f view = identity();
            view.multiply(Vector3f.ZP.rotationDegrees(frame * 15));
            culler.begin(view, Matrix4f.perspective(70, 1.6F, 0.05F, 1024), 0);
            for (int i = 0; i < 24; ++i) culler.rasterize(mesh, -8.125F, -8.25F, -42 + i);
            assertTrue(TEXELS.getInt(culler) <= 0, "must exhaust texels rather than rectangles");
            assertTrue(RECTANGLES.getInt(culler) > 0);
            assertFalse(culler.hasRasterizationBudget());
            digest.capture(culler);
            // An exhausted frame cannot gain depth from a later submission.
            culler.rasterize(mesh, -8, -8, -17);
            digest.capture(culler);
            for (int z = -16; z >= -256; z -= 16)
                for (int y = -32; y <= 32; y += 16)
                    for (int x = -64; x <= 64; x += 16) digest.add(culler.isSectionVisible(x, y, z) ? 1 : 0);
        }
        assertEquals(0xb981c1dce22fa62dL, digest.value, "mid-span exhaustion must preserve the original frame");
    }
}
