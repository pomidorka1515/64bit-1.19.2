package net.minecraft.client.renderer.culling;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.math.Matrix4f;
import com.mojang.math.Vector3f;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;


class DepthOcclusionAngleTest {
    private static Matrix4f identity() {
        Matrix4f result = new Matrix4f();
        result.setIdentity();
        return result;
    }

    private static OcclusionMesh wallMesh() {
        ByteBuffer buffer = ByteBuffer.allocate(48).order(ByteOrder.nativeOrder());
        buffer.putFloat(0).putFloat(0).putFloat(16);
        buffer.putFloat(16).putFloat(0).putFloat(16);
        buffer.putFloat(16).putFloat(16).putFloat(16);
        buffer.putFloat(0).putFloat(16).putFloat(16);
        return OcclusionMesh.build(buffer, 4, 12);
    }

    private static Matrix4f view(float yaw, float pitch) {
        Matrix4f view = identity();
        view.multiply(Vector3f.XP.rotationDegrees(pitch));
        view.multiply(Vector3f.YP.rotationDegrees(yaw));
        return view;
    }

    @Test
    void adjacentWallSectionsLeaveNoSeamHolesAtAnyAngle() throws Exception {
        OcclusionMesh mesh = wallMesh();
        Matrix4f projection = Matrix4f.perspective(70, 1920F / 1080F, 0.05F, 1024);
        Field depthField = DepthOcclusionCuller.class.getDeclaredField("depth");
        depthField.setAccessible(true);
        for (float yaw = 0; yaw < 360; yaw += 15) {
            for (float pitch : new float[] {-60, -30, 0, 30, 60}) {
                Matrix4f view = view(yaw, pitch);
                DepthOcclusionCuller culler = new DepthOcclusionCuller();
                culler.begin(view, projection, 0);
                for (int x = -80; x <= 64; x += 16)
                    for (int y = -48; y <= 32; y += 16) culler.rasterize(mesh, x, y, -32);
                float[] depth = (float[]) depthField.get(culler);
                // Count uncovered texels whose centre ray hits the wall well
                // inside its bounds (6 blocks clear of every silhouette edge,
                // beyond any texel footprint at these grazing angles).
                Matrix4f inverse = projection.copy();
                inverse.multiply(view);
                inverse.invert();
                int holes = 0;
                for (int py = 0; py < 96; ++py) {
                    for (int px = 0; px < 128; ++px) {
                        float nx = ((px + 0.5F) / 128) * 2 - 1, ny = ((py + 0.5F) / 96) * 2 - 1;
                        float ox = inverse.transformPositionX(nx, ny, -1), oy = inverse.transformPositionY(nx, ny, -1);
                        float oz = inverse.transformPositionZ(nx, ny, -1), ow = inverse.transformPositionW(nx, ny, -1);
                        float dz = oz / ow;
                        if (!(dz < -1e-6F)) continue;
                        float t = -16 / dz;
                        float hx = ox / ow * t, hy = oy / ow * t;
                        if (hx >= -74 && hx <= 74 && hy >= -42 && hy <= 42 && depth[py * 128 + px] == Float.POSITIVE_INFINITY) ++holes;
                    }
                }
                assertEquals(0, holes, "seam holes inside wall at yaw=" + yaw + " pitch=" + pitch);
            }
        }
    }

    @Test
    void wallHidesSectionsBehindItAtEveryAngle() {
        OcclusionMesh mesh = wallMesh();
        Matrix4f projection = Matrix4f.perspective(70, 1920F / 1080F, 0.05F, 1024);
        for (float yaw : new float[] {-45, 0, 45}) {
            for (float pitch : new float[] {-30, 0, 30}) {
                Matrix4f view = view(yaw, pitch);
                Frustum frustum = new Frustum(view, projection);
                frustum.prepare(0, 0, 0);
                List<float[]> sections = new ArrayList<>();
                List<OcclusionMesh> meshes = new ArrayList<>();
                for (int x = -80; x <= 64; x += 16)
                    for (int y = -48; y <= 32; y += 16) {
                        sections.add(new float[] {x, y, -32});
                        meshes.add(mesh);
                    }
                for (int x = -16; x <= 0; x += 16)
                    for (int y = -16; y <= 0; y += 16)
                        for (int z = -16; z <= 0; z += 16) {
                            sections.add(new float[] {x, y, z});
                            meshes.add(OcclusionMesh.EMPTY);
                        }
                int behindStart = sections.size();
                for (int z = -48; z >= -512; z -= 16)
                    for (int y = -48; y <= 32; y += 16)
                        for (int x = -128; x <= 112; x += 16) {
                            sections.add(new float[] {x, y, z});
                            meshes.add(OcclusionMesh.EMPTY);
                        }
                DepthOcclusionCuller culler = new DepthOcclusionCuller();
                culler.begin(view, projection, sections.size());
                float[] origins = culler.sectionOrigins();
                for (int i = 0; i < sections.size(); ++i) System.arraycopy(sections.get(i), 0, origins, i * 4, 3);
                culler.sortSections();
                // Mirror LevelRenderer's two-phase candidate rasterization.
                List<Integer> recorded = new ArrayList<>();
                int index;
                while (recorded.size() < 512 && culler.hasRasterizationBudget() && (index = culler.nextSection()) >= 0) {
                    recorded.add(index);
                    if (meshes.get(index) == OcclusionMesh.EMPTY) continue;
                    int off = index * 4;
                    if (culler.isSectionVisible(origins[off], origins[off + 1], origins[off + 2]))
                        culler.rasterize(meshes.get(index), origins[off], origins[off + 1], origins[off + 2], 0.0F, DepthOcclusionCuller.NEAR_PLANE_PASS);
                }
                for (int candidate : recorded) {
                    if (!culler.hasRasterizationBudget() || meshes.get(candidate) == OcclusionMesh.EMPTY) continue;
                    int off = candidate * 4;
                    if (culler.isSectionVisible(origins[off], origins[off + 1], origins[off + 2]))
                        culler.rasterize(meshes.get(candidate), origins[off], origins[off + 1], origins[off + 2], DepthOcclusionCuller.NEAR_PLANE_PASS, Float.POSITIVE_INFINITY);
                }
                int visibleBehind = 0;
                for (int i = behindStart; i < sections.size(); ++i) {
                    float[] s = sections.get(i);
                    if (frustum.isRenderSectionVisible(new BlockPos((int) s[0], (int) s[1], (int) s[2]))
                            && culler.isSectionVisible(s[0], s[1], s[2])) ++visibleBehind;
                }
                assertTrue(visibleBehind <= 8, "yaw=" + yaw + " pitch=" + pitch + " visibleBehind=" + visibleBehind);
            }
        }
    }
}
