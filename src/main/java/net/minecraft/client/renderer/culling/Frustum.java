package net.minecraft.client.renderer.culling;

import com.mojang.math.Matrix4f;
import com.mojang.math.Vector4f;
import java.nio.FloatBuffer;
import java.util.IdentityHashMap;
import net.minecraft.client.Camera;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.util.Mth;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.SectorAABB;
import net.minecraft.world.phys.SectorVec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class Frustum {
    public static final int OFFSET_STEP = 4;
    // Bits 0..5: faces, 6: box axes, 7..42: edge axes, 43: safe local span.
    private static final long FACE_MASK = 63;
    private static final long BOX_MASK = 64;
    private static final int EDGE_AXIS_START = 7;
    private static final long RANGE_MASK = 1L << 43;
    private final float[] sectionPlanes = new float[24];
    private final float[] corners = new float[24];
    private final float[] edgeAxes = new float[36 * 5];
    private int edgeAxisCount;
    private long allAxes = FACE_MASK | BOX_MASK;
    private final Matrix4f matrix = new Matrix4f();
    private final Matrix4f lastView = new Matrix4f();
    private final Matrix4f lastProjection = new Matrix4f();
    private boolean matricesInitialized;
    private SectorVec3 preparedPosition;
    private final Vector4f vector = new Vector4f();
    private float frustumMinX, frustumMinY, frustumMinZ;
    private float frustumMaxX, frustumMaxY, frustumMaxZ;
    private Int1088 baseX = Int1088.ZERO;
    private Int1088 baseZ = Int1088.ZERO;
    private Int1088 chunkBaseX;
    private Int1088 chunkBaseZ;
    private Int1088 chunkCameraX;
    private Int1088 chunkCameraZ;
    private int baseY;
    private double fractionX, fractionY, fractionZ;
    private double camY;
    private RenderOrigin renderOrigin = new RenderOrigin(SectorVec3.fromApproximate(0.0D, 0.0D, 0.0D));
    private final IdentityHashMap<RenderOrigin, OriginOffset> originOffsets = new IdentityHashMap<>();
    private RenderOrigin lastOrigin;
    private OriginOffset lastOffset;
    private long classificationVersion;

    // Subtract exact camera bases before narrowing local distances to float.

    public Frustum(Matrix4f view, Matrix4f projection) {
        this.update(view, projection);
    }

    public Frustum(Frustum pOther) {
        System.arraycopy(pOther.sectionPlanes, 0, this.sectionPlanes, 0, 24);
        System.arraycopy(pOther.edgeAxes, 0, this.edgeAxes, 0, this.edgeAxes.length);
        this.edgeAxisCount = pOther.edgeAxisCount;
        this.allAxes = pOther.allAxes;
        this.frustumMinX = pOther.frustumMinX;
        this.frustumMinY = pOther.frustumMinY;
        this.frustumMinZ = pOther.frustumMinZ;
        this.frustumMaxX = pOther.frustumMaxX;
        this.frustumMaxY = pOther.frustumMaxY;
        this.frustumMaxZ = pOther.frustumMaxZ;
        this.baseX = pOther.baseX;
        this.baseY = pOther.baseY;
        this.baseZ = pOther.baseZ;
        this.fractionX = pOther.fractionX;
        this.fractionY = pOther.fractionY;
        this.fractionZ = pOther.fractionZ;
        this.camY = pOther.camY;
        this.preparedPosition = pOther.preparedPosition;
        this.renderOrigin = pOther.renderOrigin;
    }

    public Frustum offsetToFullyIncludeCameraCube(int p_194442_) {
        // Deliberately do not expand the frustum around the camera.
        return this;
    }

    /** Reuses the plane/corner scratch storage instead of rebuilding a frustum every frame. */
    public void update(Matrix4f view, Matrix4f projection) {
        if (this.matricesInitialized && this.lastView.equals(view) && this.lastProjection.equals(projection)) return;
        this.lastView.load(view);
        this.lastProjection.load(projection);
        this.matricesInitialized = true;
        this.calculateFrustum(view, projection);
        this.resetOriginOffsets();
    }

    public void prepare(double pCamX, double pCamY, double pCamZ) {
        SectorVec3 position = SectorVec3.fromApproximate(pCamX, pCamY, pCamZ);
        if (position.equals(this.preparedPosition)) return;
        this.preparePosition(position);
        if (!this.renderOrigin.contains(position)) this.renderOrigin = new RenderOrigin(position);
        this.resetOriginOffsets();
    }

    /** Prepares the frustum from the exact camera position. The legacy double overload remains for ordinary cameras, while sector cameras retain their integral X/Z coordinates all the way through culling. */
    public void prepare(Camera camera) {
        if (camera == null) throw new NullPointerException("camera");
        SectorVec3 position = camera.getExactPosition();
        if (position != null) {
            RenderOrigin origin = camera.getFrustumOrigin(position);
            if (position.equals(this.preparedPosition) && this.renderOrigin == origin) return;
            this.preparePosition(position);
            this.renderOrigin = origin;
            this.resetOriginOffsets();
        } else {
            this.prepare(camera.getPosition().x, camera.getPosition().y, camera.getPosition().z);
        }
    }

    private void preparePosition(SectorVec3 position) {
        this.preparedPosition = position;
        double blockY = Math.floor(position.y());
        if (blockY < Integer.MIN_VALUE || blockY > Integer.MAX_VALUE) throw new IllegalStateException("Y coordinate is outside BlockPos's integer range: " + position.y());
        this.baseX = position.blockX();
        this.baseY = (int) blockY;
        this.baseZ = position.blockZ();
        this.fractionX = position.subX();
        this.fractionY = position.y() - this.baseY;
        this.fractionZ = position.subZ();
        this.camY = position.y();
    }

    private void resetOriginOffsets() {
        ++this.classificationVersion;
        // Retain mutable offsets across frames, but not every origin ever visited.
        if (this.originOffsets.size() > 64) this.originOffsets.clear();
        this.lastOrigin = null;
        this.lastOffset = null;
    }

    /** Changes only when the camera position or view/projection matrices change. */
    public long version() {
        return this.classificationVersion;
    }

    public SectorVec3 terrainCamera() {
        return this.preparedPosition;
    }

    public void putTerrainPlanes(FloatBuffer buffer) {
        buffer.put(this.sectionPlanes);
    }

    /** Immutable primitive bounds. Rebuild only when a view-ring slot changes origin. */
    public static final class SectionBounds {
        private final RenderOrigin origin;
        private final BlockPos position;
        private final long x;
        private final int y;
        private final long z;
        private final RenderOrigin.Tile tile;

        private SectionBounds(RenderOrigin origin, BlockPos position, long x, int y, long z) {
            this.origin = origin;
            this.position = position.immutable();
            this.x = x;
            this.y = y;
            this.z = z;
            this.tile = origin.tile(x, y, z);
        }
    }

    public SectionBounds createSectionBounds(BlockPos position) {
        return new SectionBounds(this.renderOrigin, position, WorldBounds.signedDifferenceAsLong(position.getX(), this.renderOrigin.x()), position.getY(), WorldBounds.signedDifferenceAsLong(position.getZ(), this.renderOrigin.z()));
    }

    /** Shares the frustum's cached exact-origin subtraction with depth culling. */
    public void writeRelativeOrigin(SectionBounds bounds, float[] target, int index) {
        OriginOffset offset = this.originOffset(bounds.origin);
        if (bounds.tile != null && offset.safe) {
            target[index] = (float) ((double) (bounds.x + offset.x) - this.fractionX);
            target[index + 2] = (float) ((double) (bounds.z + offset.z) - this.fractionZ);
        } else {
            target[index] = (float) this.relativeX(bounds.position.getX(), 0);
            target[index + 2] = (float) this.relativeZ(bounds.position.getZ(), 0);
        }
        target[index + 1] = (float) this.relativeY(bounds.y);
    }

    private static final class OriginOffset {
        private long version = -1;
        private long x;
        private long z;
        private boolean safe;
    }

    private OriginOffset originOffset(RenderOrigin origin) {
        if (this.lastOrigin == origin) return this.lastOffset;
        OriginOffset offset = this.originOffsets.get(origin);
        if (offset == null) {
            offset = new OriginOffset();
            this.originOffsets.put(origin, offset);
        }
        if (offset.version != this.classificationVersion) {
            offset.x = WorldBounds.signedDifferenceAsLong(origin.x(), this.baseX);
            offset.z = WorldBounds.signedDifferenceAsLong(origin.z(), this.baseZ);
            long span = WorldBounds.MAX_SAFE_LOCAL_SPAN * 2;
            offset.safe = offset.x >= -span && offset.x <= span && offset.z >= -span && offset.z <= span;
            offset.version = this.classificationVersion;
        }
        this.lastOrigin = origin;
        this.lastOffset = offset;
        return offset;
    }

    /** No exact coordinates, shifts or allocations in the warmed section-culling loop. */
    public boolean isRenderSectionVisible(SectionBounds bounds) {
        OriginOffset offset = this.originOffset(bounds.origin);
        // Out-of-range differences saturate to long extrema. Check before adding
        // local bounds to avoid overflow. Unusual distant caches use the exact
        // fallback so that a later teleport can still bring them into view.
        RenderOrigin.Tile tile = bounds.tile;
        if (tile == null || !offset.safe) return this.isRenderSectionVisible(bounds.position);
        if (tile.classificationOwner != this.sectionPlanes || tile.classificationVersion != this.classificationVersion) {
            tile.classification = this.classifyTile(tile, offset);
            tile.classificationOwner = this.sectionPlanes;
            tile.classificationVersion = this.classificationVersion;
        }
        long mask = tile.classification;
        if (mask <= 0) return mask == 0;
        long dx = bounds.x + offset.x;
        long dz = bounds.z + offset.z;
        if ((mask & RANGE_MASK) != 0 && (dx < -WorldBounds.MAX_SAFE_LOCAL_SPAN || dx > WorldBounds.MAX_SAFE_LOCAL_SPAN || dz < -WorldBounds.MAX_SAFE_LOCAL_SPAN || dz > WorldBounds.MAX_SAFE_LOCAL_SPAN)) return false;
        double x = (double) dx - this.fractionX;
        double y = this.relativeY(bounds.y);
        double z = (double) dz - this.fractionZ;
        // Narrow each endpoint independently; adding 16 after narrowing loses edge precision.
        return this.sectionInFrustum(mask, (float) x, (float) y, (float) z, (float) (x + 16), (float) (y + 16), (float) (z + 16));
    }

    private long classifyTile(RenderOrigin.Tile tile, OriginOffset offset) {
        long dx = tile.x + offset.x, dz = tile.z + offset.z;
        long span = WorldBounds.MAX_SAFE_LOCAL_SPAN;
        int lastOrigin = RenderOrigin.TILE_SIZE - 1;
        if (dx + lastOrigin < -span || dx > span || dz + lastOrigin < -span || dz > span) return -1;
        long mask = dx < -span || dx + lastOrigin > span || dz < -span || dz + lastOrigin > span ? RANGE_MASK : 0;
        double x = (double) dx - this.fractionX;
        double y = this.relativeY(tile.y);
        double z = (double) dz - this.fractionZ;
        // Include unaligned origins as well as their full 16-block extent.
        float minX = (float) x, minY = (float) y, minZ = (float) z;
        float maxX = (float) (x + lastOrigin + 16), maxY = (float) (y + lastOrigin + 16), maxZ = (float) (z + lastOrigin + 16);
        if (!this.overlapsFrustumBounds(minX, minY, minZ, maxX, maxY, maxZ)) return -1;
        for (int i = 0; i < 24; i += 4) {
            float a = this.sectionPlanes[i], b = this.sectionPlanes[i + 1];
            float c = this.sectionPlanes[i + 2], d = this.sectionPlanes[i + 3];
            float far = a * (a >= 0 ? maxX : minX) + b * (b >= 0 ? maxY : minY) + c * (c >= 0 ? maxZ : minZ) + d;
            if (!(far > 0)) return -1;
            float near = a * (a >= 0 ? minX : maxX) + b * (b >= 0 ? minY : maxY) + c * (c >= 0 ? minZ : maxZ) + d;
            if (!(near > 0)) mask |= 1 << (i >> 2);
        }
        // With at most one intersected face, its support point is also inside
        // every other face. Edge/box separating axes cannot reject this tile.
        long faces = mask & FACE_MASK;
        if ((faces & (faces - 1)) == 0) return mask;
        if (minX < this.frustumMinX || maxX > this.frustumMaxX || minY < this.frustumMinY || maxY > this.frustumMaxY || minZ < this.frustumMinZ || maxZ > this.frustumMaxZ) mask |= BOX_MASK;
        for (int axis = 0; axis < this.edgeAxisCount; ++axis) {
            int i = axis * 5;
            float a = this.edgeAxes[i], b = this.edgeAxes[i + 1], c = this.edgeAxes[i + 2];
            float near = a * (a >= 0 ? minX : maxX) + b * (b >= 0 ? minY : maxY) + c * (c >= 0 ? minZ : maxZ);
            float far = a * (a >= 0 ? maxX : minX) + b * (b >= 0 ? maxY : minY) + c * (c >= 0 ? maxZ : minZ);
            if (far < this.edgeAxes[i + 3] || near > this.edgeAxes[i + 4]) return -1;
            if (near < this.edgeAxes[i + 3] || far > this.edgeAxes[i + 4]) mask |= 1L << (axis + EDGE_AXIS_START);
        }
        return mask;
    }

    private boolean sectionInFrustum(long mask, float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        // Cached section bounds are ordered and finite. Unlike arbitrary legacy
        // AABBs they need neither eight-corner fallbacks nor finiteness checks.
        float[] p = this.sectionPlanes;
        return ((mask & BOX_MASK) == 0 || this.overlapsFrustumBounds(minX, minY, minZ, maxX, maxY, maxZ))
                && ((mask & 1) == 0 || sectionPlane(p, 0, minX, minY, minZ, maxX, maxY, maxZ))
                && ((mask & 2) == 0 || sectionPlane(p, 4, minX, minY, minZ, maxX, maxY, maxZ))
                && ((mask & 4) == 0 || sectionPlane(p, 8, minX, minY, minZ, maxX, maxY, maxZ))
                && ((mask & 8) == 0 || sectionPlane(p, 12, minX, minY, minZ, maxX, maxY, maxZ))
                && ((mask & 16) == 0 || sectionPlane(p, 16, minX, minY, minZ, maxX, maxY, maxZ))
                && ((mask & 32) == 0 || sectionPlane(p, 20, minX, minY, minZ, maxX, maxY, maxZ))
                && this.edgeAxesIntersect(mask, minX, minY, minZ, maxX, maxY, maxZ);
    }

    private boolean edgeAxesIntersect(long mask, float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        mask &= this.allAxes & ~(FACE_MASK | BOX_MASK);
        while (mask != 0) {
            int bit = Long.numberOfTrailingZeros(mask);
            int i = (bit - EDGE_AXIS_START) * 5;
            float a = this.edgeAxes[i], b = this.edgeAxes[i + 1], c = this.edgeAxes[i + 2];
            float near = a * (a >= 0 ? minX : maxX) + b * (b >= 0 ? minY : maxY) + c * (c >= 0 ? minZ : maxZ);
            float far = a * (a >= 0 ? maxX : minX) + b * (b >= 0 ? maxY : minY) + c * (c >= 0 ? maxZ : minZ);
            if (far < this.edgeAxes[i + 3] || near > this.edgeAxes[i + 4]) return false;
            mask &= mask - 1;
        }
        return true;
    }

    private static boolean sectionPlane(float[] p, int i, float x, float y, float z, float xx, float yy, float zz) {
        return p[i] * (p[i] >= 0 ? xx : x) + p[i + 1] * (p[i + 1] >= 0 ? yy : y) + p[i + 2] * (p[i + 2] >= 0 ? zz : z) + p[i + 3] > 0.0F;
    }

    private void calculateFrustum(Matrix4f view, Matrix4f projection) {
        Matrix4f matrix4f = this.matrix;
        matrix4f.load(projection);
        matrix4f.multiply(view);
        matrix4f.transpose();
        this.getPlane(matrix4f, -1, 0, 0, 0);
        this.getPlane(matrix4f, 1, 0, 0, 1);
        this.getPlane(matrix4f, 0, -1, 0, 2);
        this.getPlane(matrix4f, 0, 1, 0, 3);
        this.getPlane(matrix4f, 0, 0, -1, 4);
        this.getPlane(matrix4f, 0, 0, 1, 5);
        this.calculateFrustumBounds();
    }

    private void getPlane(Matrix4f pFrustrumMatrix, int pX, int pY, int pZ, int pId) {
        Vector4f vector4f = this.vector;
        vector4f.set(pX, pY, pZ, 1.0F);
        vector4f.transform(pFrustrumMatrix);
        vector4f.normalize();
        int index = pId * 4;
        this.sectionPlanes[index] = vector4f.x();
        this.sectionPlanes[index + 1] = vector4f.y();
        this.sectionPlanes[index + 2] = vector4f.z();
        this.sectionPlanes[index + 3] = vector4f.w();
    }

    private void calculateFrustumBounds() {
        this.frustumMinX = this.frustumMinY = this.frustumMinZ = Float.NEGATIVE_INFINITY;
        this.frustumMaxX = this.frustumMaxY = this.frustumMaxZ = Float.POSITIVE_INFINITY;
        this.edgeAxisCount = 0;
        this.allAxes = FACE_MASK | BOX_MASK;
        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (int corner = 0; corner < 8; ++corner) {
            int i = (corner & 1) * 4, j = (2 + ((corner >> 1) & 1)) * 4, k = (4 + (corner >> 2)) * 4;
            // Solve three planes once per update. Double intermediates avoid
            // cancellation at the far plane; every per-box test remains float.
            double a = this.sectionPlanes[i], b = this.sectionPlanes[i + 1], c = this.sectionPlanes[i + 2], d = this.sectionPlanes[i + 3];
            double e = this.sectionPlanes[j], f = this.sectionPlanes[j + 1], g = this.sectionPlanes[j + 2], h = this.sectionPlanes[j + 3];
            double l = this.sectionPlanes[k], m = this.sectionPlanes[k + 1], n = this.sectionPlanes[k + 2], o = this.sectionPlanes[k + 3];
            double nx = f * n - g * m, ny = g * l - e * n, nz = e * m - f * l;
            double determinant = a * nx + b * ny + c * nz;
            if (determinant == 0 || !Double.isFinite(determinant)) return;
            float x = (float) ((-d * nx - h * (m * c - n * b) - o * (b * g - c * f)) / determinant);
            float y = (float) ((-d * ny - h * (n * a - l * c) - o * (c * e - a * g)) / determinant);
            float z = (float) ((-d * nz - h * (l * b - m * a) - o * (a * f - b * e)) / determinant);
            if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)) return;
            // Degenerate/infinite/projectively inverted volumes retain plane-only culling.
            for (int plane = 0; plane < 24; plane += 4) {
                float ax = this.sectionPlanes[plane] * x, by = this.sectionPlanes[plane + 1] * y, cz = this.sectionPlanes[plane + 2] * z;
                float distance = ax + by + cz + this.sectionPlanes[plane + 3];
                float tolerance = (Math.abs(ax) + Math.abs(by) + Math.abs(cz) + Math.abs(this.sectionPlanes[plane + 3])) * 0.00001F;
                if (!(distance >= -tolerance)) return;
            }
            this.corners[corner * 3] = x;
            this.corners[corner * 3 + 1] = y;
            this.corners[corner * 3 + 2] = z;
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            maxZ = Math.max(maxZ, z);
        }
        // Round outwards, never shrink the visible volume to get extra rejections.
        float extent = Math.max(Math.max(Math.abs(minX), Math.abs(maxX)), Math.max(Math.max(Math.abs(minY), Math.abs(maxY)), Math.max(Math.abs(minZ), Math.abs(maxZ))));
        float padding = Math.max(0.0001F, extent * 0.00001F);
        this.frustumMinX = minX - padding;
        this.frustumMinY = minY - padding;
        this.frustumMinZ = minZ - padding;
        this.frustumMaxX = maxX + padding;
        this.frustumMaxY = maxY + padding;
        this.frustumMaxZ = maxZ + padding;
        // The remaining SAT axes are cross products of box axes and frustum
        // edges. Cache projection intervals and skip parallel/duplicate axes.
        for (int corner = 0; corner < 8; ++corner) {
            for (int edge = 1; edge <= 4; edge <<= 1) {
                if ((corner & edge) != 0) continue;
                int i = corner * 3, j = (corner | edge) * 3;
                float x = this.corners[j] - this.corners[i];
                float y = this.corners[j + 1] - this.corners[i + 1];
                float z = this.corners[j + 2] - this.corners[i + 2];
                this.addEdgeAxis(0, -z, y, padding);
                this.addEdgeAxis(z, 0, -x, padding);
                this.addEdgeAxis(-y, x, 0, padding);
            }
        }
        this.allAxes = (1L << (this.edgeAxisCount + EDGE_AXIS_START)) - 1;
    }

    private void addEdgeAxis(float x, float y, float z, float padding) {
        float scale = Math.max(Math.abs(x), Math.max(Math.abs(y), Math.abs(z)));
        if (!(scale > 0) || !Float.isFinite(scale)) return;
        scale = Math.copySign(scale, x != 0 ? x : y != 0 ? y : z);
        x /= scale;
        y /= scale;
        z /= scale;
        if ((x == 0 ? 0 : 1) + (y == 0 ? 0 : 1) + (z == 0 ? 0 : 1) <= 1) return;
        for (int i = 0; i < this.edgeAxisCount * 5; i += 5) {
            if (Math.abs(x - this.edgeAxes[i]) < 0.00001F && Math.abs(y - this.edgeAxes[i + 1]) < 0.00001F && Math.abs(z - this.edgeAxes[i + 2]) < 0.00001F) return;
        }
        float min = Float.POSITIVE_INFINITY, max = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < 24; i += 3) {
            float projection = x * this.corners[i] + y * this.corners[i + 1] + z * this.corners[i + 2];
            min = Math.min(min, projection);
            max = Math.max(max, projection);
        }
        int i = this.edgeAxisCount++ * 5;
        this.edgeAxes[i] = x;
        this.edgeAxes[i + 1] = y;
        this.edgeAxes[i + 2] = z;
        float tolerance = padding * (Math.abs(x) + Math.abs(y) + Math.abs(z));
        this.edgeAxes[i + 3] = min - tolerance;
        this.edgeAxes[i + 4] = max + tolerance;
    }

    private boolean overlapsFrustumBounds(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        // The box axes supply separating axes missing from the six plane tests.
        return !(maxX < this.frustumMinX || minX > this.frustumMaxX || maxY < this.frustumMinY || minY > this.frustumMaxY || maxZ < this.frustumMinZ || minZ > this.frustumMaxZ);
    }

    public boolean isVisible(AABB pAabb) {
        if (pAabb.getSectorBounds() != null) return this.isVisible(pAabb.getSectorBounds());
        long minBlockX = Mth.lfloor(pAabb.minX);
        int minBlockY = Mth.floor(pAabb.minY);
        long minBlockZ = Mth.lfloor(pAabb.minZ);
        long maxBlockX = Mth.lfloor(pAabb.maxX);
        int maxBlockY = Mth.floor(pAabb.maxY);
        long maxBlockZ = Mth.lfloor(pAabb.maxZ);
        return this.cubeInFrustumLocal(
                relativeLong(minBlockX, this.baseX, this.fractionX) + pAabb.minX - (double) minBlockX,
                this.relativeY(minBlockY) + pAabb.minY - (double) minBlockY,
                relativeLong(minBlockZ, this.baseZ, this.fractionZ) + pAabb.minZ - (double) minBlockZ,
                relativeLong(maxBlockX, this.baseX, this.fractionX) + pAabb.maxX - (double) maxBlockX,
                this.relativeY(maxBlockY) + pAabb.maxY - (double) maxBlockY,
                relativeLong(maxBlockZ, this.baseZ, this.fractionZ) + pAabb.maxZ - (double) maxBlockZ);
    }

    /** Tests an exact X/Z box without reconstructing its endpoints as doubles. */
    public boolean isVisible(SectorAABB box) {
        if (box == null) throw new NullPointerException("box");
        return this.cubeInFrustumLocal(
                relativeX(box.minBlockX(), box.minSubX()), box.minY() - this.camY, relativeZ(box.minBlockZ(), box.minSubZ()), relativeX(box.maxBlockX(), box.maxSubX()), box.maxY() - this.camY, relativeZ(box.maxBlockZ(), box.maxSubZ()));
    }

    /** Tests the usual half-block entity margin without materializing an inflated world box. */
    public boolean isVisibleWithEntityMargin(SectorAABB box) {
        return this.cubeInFrustumLocal(
                relativePadded(box.minBlockX(), box.minSubX() - 0.5D, this.baseX, this.fractionX), (box.minY() - 0.5D) - this.camY,
                relativePadded(box.minBlockZ(), box.minSubZ() - 0.5D, this.baseZ, this.fractionZ),
                relativePadded(box.maxBlockX(), box.maxSubX() + 0.5D, this.baseX, this.fractionX), (box.maxY() + 0.5D) - this.camY,
                relativePadded(box.maxBlockZ(), box.maxSubZ() + 0.5D, this.baseZ, this.fractionZ));
    }

    private static double relativePadded(Int1088 block, double local, Int1088 base, double cameraFraction) {
        long difference = WorldBounds.signedDifferenceAsLong(block, base);
        if (local < 0.0D) {
            if (block.equals(Int1088.MIN)) return (double) difference - cameraFraction;
            local = Math.min(local + 1.0D, Math.nextDown(1.0D));
            // A carry cannot affect the rounded double at either saturation limit.
            if (difference != Long.MIN_VALUE && difference != Long.MAX_VALUE) --difference;
        } else if (local >= 1.0D) {
            if (block.equals(Int1088.MAX)) return ((double) difference - cameraFraction) + Math.nextDown(1.0D);
            local -= 1.0D;
            if (difference != Long.MIN_VALUE && difference != Long.MAX_VALUE) ++difference;
        }
        return ((double) difference - cameraFraction) + local;
    }

    /** Tests a block-local shape at an exact block position. */
    public boolean isVisible(BlockPos blockPos, AABB localShape) {
        if (blockPos == null) throw new NullPointerException("blockPos");
        if (localShape == null) throw new NullPointerException("localShape");
        double x = this.relativeX(blockPos.getX(), 0);
        double y = relativeY(blockPos.getY());
        double z = this.relativeZ(blockPos.getZ(), 0);
        return this.cubeInFrustumLocal(x + localShape.minX, y + localShape.minY, z + localShape.minZ, x + localShape.maxX, y + localShape.maxY, z + localShape.maxZ);
    }

    public boolean isChunkVisible(Int1088 chunkX, int originBlockY, Int1088 chunkZ) {
        // Shift the camera once, not both full-width coordinates for every chunk.
        if (this.chunkCameraX != this.baseX) {
            this.chunkBaseX = this.baseX.shiftRight(4);
            this.chunkCameraX = this.baseX;
        }
        if (this.chunkCameraZ != this.baseZ) {
            this.chunkBaseZ = this.baseZ.shiftRight(4);
            this.chunkCameraZ = this.baseZ;
        }
        long x = WorldBounds.signedDifferenceAsLong(WorldBounds.clampChunk(chunkX), this.chunkBaseX);
        long z = WorldBounds.signedDifferenceAsLong(WorldBounds.clampChunk(chunkZ), this.chunkBaseZ);
        long span = (WorldBounds.MAX_SAFE_LOCAL_SPAN >> 4) + 1;
        if (x < -span || x > span || z < -span || z > span) return false;
        return this.sectionAtRelativeOrigin((x << 4) - (this.baseX.lowLimb() & 15), originBlockY, (z << 4) - (this.baseZ.lowLimb() & 15));
    }

    /** A render section already has an exact block origin; do not shift it out and back. */
    public boolean isRenderSectionVisible(BlockPos origin) {
        return this.isRenderSectionVisible(origin.getX(), origin.getY(), origin.getZ());
    }

    private boolean isRenderSectionVisible(Int1088 blockMinX, int originBlockY, Int1088 blockMinZ) {

        long dx = WorldBounds.signedDifferenceAsLong(blockMinX, this.baseX);
        long dz = WorldBounds.signedDifferenceAsLong(blockMinZ, this.baseZ);
        return this.sectionAtRelativeOrigin(dx, originBlockY, dz);
    }

    private boolean sectionAtRelativeOrigin(long dx, int originBlockY, long dz) {
        if (dx < -WorldBounds.MAX_SAFE_LOCAL_SPAN || dx > WorldBounds.MAX_SAFE_LOCAL_SPAN || dz < -WorldBounds.MAX_SAFE_LOCAL_SPAN || dz > WorldBounds.MAX_SAFE_LOCAL_SPAN) {
            return false;
        }

        double minX = (double) dx - this.fractionX;
        double minY = this.relativeY(originBlockY);
        double minZ = (double) dz - this.fractionZ;

        double maxX = minX + 16.0D;
        double maxY = minY + 16.0D;
        double maxZ = minZ + 16.0D;

        return this.sectionInFrustum(this.allAxes, (float) minX, (float) minY, (float) minZ, (float) maxX, (float) maxY, (float) maxZ);
    }

    private double relativeX(Int1088 block, double fraction) {
        return ((double) WorldBounds.signedDifferenceAsLong(block, this.baseX) - this.fractionX) + fraction;
    }

    private double relativeZ(Int1088 block, double fraction) {
        return ((double) WorldBounds.signedDifferenceAsLong(block, this.baseZ) - this.fractionZ) + fraction;
    }

    private double relativeY(int block) {
        return ((double) block - this.baseY) - this.fractionY;
    }

    private static double relativeLong(long block, Int1088 base, double fraction) {
        // Avoid constructing Int1088 carriers for ordinary AABBs.
        long difference;
        if (base.fitsLong()) {
            long origin = base.lowLimb();
            difference = block - origin;
            if (((block ^ origin) & (block ^ difference)) < 0) difference = block < 0 ? Long.MIN_VALUE : Long.MAX_VALUE;
        } else {
            // A two-limb base can still be adjacent to a signed-long endpoint.
            // Subtract sign-extended words directly, without allocating a carrier.
            difference = block - base.lowLimb();
            long high = (block >> 63) - base.limb(1) - (Long.compareUnsigned(block, base.lowLimb()) < 0 ? 1 : 0);
            if (base.limbCount() != 2 || high != (difference >> 63)) difference = base.signum() > 0 ? Long.MIN_VALUE : Long.MAX_VALUE;
        }
        return (double) difference - fraction;
    }

    private boolean cubeInFrustumLocal(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        return this.cubeInFrustum((float) minX, (float) minY, (float) minZ, (float) maxX, (float) maxY, (float) maxZ);
    }

    private boolean cubeInFrustum(float pMinX, float pMinY, float pMinZ, float pMaxX, float pMaxY, float pMaxZ) {
        // Normalized planes cannot overflow on this range. Exceptional boxes
        // retain the original eight-corner arithmetic, including NaN behavior.
        float limit = Float.MAX_VALUE / 4;
        if (pMinX <= pMaxX && pMinY <= pMaxY && pMinZ <= pMaxZ && pMinX >= -limit && pMinY >= -limit && pMinZ >= -limit && pMaxX <= limit && pMaxY <= limit && pMaxZ <= limit) {
            return this.sectionInFrustum(this.allAxes, pMinX, pMinY, pMinZ, pMaxX, pMaxY, pMaxZ);
        }
        for (int i = 0; i < 24; i += 4) {
            if (!planeCorners(this.sectionPlanes[i], this.sectionPlanes[i + 1], this.sectionPlanes[i + 2], this.sectionPlanes[i + 3], pMinX, pMinY, pMinZ, pMaxX, pMaxY, pMaxZ)) return false;
        }
        return true;
    }

    static boolean planeIntersectsBox(Vector4f plane, float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        // The support vertex maximizes the dot product. Retain the eight-corner
        // path for non-finite inputs/NaN arithmetic and inverted legacy boxes.
        if (minX <= maxX && minY <= maxY && minZ <= maxZ && Float.isFinite(minX) && Float.isFinite(minY) && Float.isFinite(minZ) && Float.isFinite(maxX) && Float.isFinite(maxY) && Float.isFinite(maxZ)) {
            float distance = dotPoint(plane, plane.x() >= 0 ? maxX : minX, plane.y() >= 0 ? maxY : minY, plane.z() >= 0 ? maxZ : minZ);
            if (!Float.isNaN(distance)) return distance > 0.0F;
        }
        return planeCorners(plane.x(), plane.y(), plane.z(), plane.w(), minX, minY, minZ, maxX, maxY, maxZ);
    }

    private static boolean planeCorners(float a, float b, float c, float d, float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        return a * minX + b * minY + c * minZ + d > 0.0F
                || a * maxX + b * minY + c * minZ + d > 0.0F
                || a * minX + b * maxY + c * minZ + d > 0.0F
                || a * maxX + b * maxY + c * minZ + d > 0.0F
                || a * minX + b * minY + c * maxZ + d > 0.0F
                || a * maxX + b * minY + c * maxZ + d > 0.0F
                || a * minX + b * maxY + c * maxZ + d > 0.0F
                || a * maxX + b * maxY + c * maxZ + d > 0.0F;
    }

    private static float dotPoint(Vector4f plane, float x, float y, float z) {
        return plane.x() * x + plane.y() * y + plane.z() * z + plane.w();
    }
}
