package net.minecraft.client.renderer.culling;

import com.mojang.math.Matrix4f;
import java.util.Arrays;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Conservative software depth rasterizer. A texel stores an upper bound on
 * opaque depth over its ENTIRE area, not a point sample. Uncovered texels stay
 * at infinity. All projection, clipping and section tests use local floats.
 */
@OnlyIn(Dist.CLIENT)
public final class DepthOcclusionCuller {
    private static final int WIDTH = 128;
    private static final int HEIGHT = 96;
    private static final int TEXELS = WIDTH * HEIGHT;
    private static final int TILE_SIZE = 8;
    private static final int TILES_X = WIDTH / TILE_SIZE;
    private static final float BIAS = 0.000002F;
    // Occlusion is optional: exhausted work budgets leave additional geometry visible.
    private static final int RECTANGLE_BUDGET = 128;
    private static final int TEXEL_BUDGET = TEXELS * 8;
    // Seam-texel records. One record per texel holding the convex pieces of
    // its still-uncovered region; capacity exhaustion fails open (the texel
    // simply stays uncovered), never culls incorrectly.
    private static final int SEAM_CAPACITY = 6144;
    private static final int SEAM_MAX_PIECES = 6;
    private static final int SEAM_MAX_VERTS = 12;
    private static final int SEAM_RECORD_FLOATS = SEAM_MAX_PIECES * SEAM_MAX_VERTS * 2;
    // Fragment edges are dilated by this many texels (in edge-function units
    // scaled by edge length) so that two faces sharing an edge, whose lines
    // differ only by float rounding, overlap instead of leaving a crack.
    private static final float SEAM_EDGE_EPS = 0.00005F;
    // Uncovered pieces thinner than this (texels) are roundoff slivers on a
    // shared edge, not holes.
    private static final float SEAM_THICKNESS_EPS = 0.00005F;
    private final float[] depth = new float[TEXELS];
    private final float[] tileDepth = new float[TEXELS / (TILE_SIZE * TILE_SIZE)];
    private final boolean[] tileDirty = new boolean[this.tileDepth.length];
    private final byte[] tileUncovered = new byte[this.tileDepth.length];
    private final int[] seamHead = new int[TEXELS];
    private final int[] seamNext = new int[SEAM_CAPACITY];
    private final byte[] seamPieceCount = new byte[SEAM_CAPACITY];
    private final byte[] seamVertCount = new byte[SEAM_CAPACITY * SEAM_MAX_PIECES];
    private final float[] seamCoords = new float[SEAM_CAPACITY * SEAM_RECORD_FLOATS];
    private final float[] seamDepth = new float[SEAM_CAPACITY];
    private int seamUsed;
    private int seamFree = -1;
    // Clip-space vertex: X, Y, Z, W followed by the world-space position, so
    // the occluder radius bound can use the clipped (not submitted) polygon.
    private static final int CLIP_STRIDE = 7;
    private static final int MAX_CLIP_VERTS = 12;
    private final Matrix4f matrix = new Matrix4f();
    private final float[] clipA = new float[MAX_CLIP_VERTS * CLIP_STRIDE];
    private final float[] clipB = new float[MAX_CLIP_VERTS * CLIP_STRIDE];
    private final float[] clipDistances = new float[MAX_CLIP_VERTS];
    private final int[] idsA = new int[MAX_CLIP_VERTS];
    private final int[] idsB = new int[MAX_CLIP_VERTS];
    private int[] clippedIds;
    private final float[] screenX = new float[MAX_CLIP_VERTS];
    private final float[] screenY = new float[MAX_CLIP_VERTS];
    private final float[] vertZ = new float[MAX_CLIP_VERTS];
    private final float[] edgeX = new float[MAX_CLIP_VERTS];
    private final float[] edgeY = new float[MAX_CLIP_VERTS];
    private final float[] edgeC = new float[MAX_CLIP_VERTS];
    private final float[] edgeRow = new float[MAX_CLIP_VERTS];
    private final float[] edgeBase = new float[MAX_CLIP_VERTS];
    // Per-edge texel min/max of the edge function, row-independent (see the
    // per-row dense copies in rasterizeQuad). edgeLen is lazy: Float.NaN
    // until subtractFragment first needs the true length.
    private final float[] edgeMin = new float[MAX_CLIP_VERTS];
    private final float[] edgeMax = new float[MAX_CLIP_VERTS];
    private final float[] edgeLen = new float[MAX_CLIP_VERTS];
    private final int[] rowEdges = new int[MAX_CLIP_VERTS];
    private final float[] clipPoint = new float[4];
    private final float[] boxScreenX = new float[8];
    private final float[] boxScreenY = new float[8];
    private final float[] sortX = new float[8];
    private final float[] sortY = new float[8];
    private final float[] hullX = new float[16];
    private final float[] hullY = new float[16];
    private final float[] polyInvDy = new float[16];
    private final float[] polyDx = new float[16];
    private final float[] polyLo = new float[16];
    private final float[] polyHi = new float[16];
    // Seam subtraction scratch: destination piece set and working polygons.
    private final float[] subDst = new float[SEAM_RECORD_FLOATS];
    private final byte[] subDstVerts = new byte[SEAM_MAX_PIECES];
    private final float[] clipRem = new float[(SEAM_MAX_VERTS + 4) * 2];
    private final float[] clipIn = new float[(SEAM_MAX_VERTS + 4) * 2];
    private final float[] clipOut = new float[(SEAM_MAX_VERTS + 4) * 2];
    private final int[] failedEdges = new int[MAX_CLIP_VERTS];
    private final float[] rowEdgeA = new float[MAX_CLIP_VERTS];
    private final float[] rowEdgeBase = new float[MAX_CLIP_VERTS];
    private final float[] rowEdgeMin = new float[MAX_CLIP_VERTS];
    private final float[] rowEdgeMax = new float[MAX_CLIP_VERTS];
    private float[] origins = new float[0];
    private int[] heap = new int[0];
    private int heapSize;
    private float occluderRadiusSquared;
    private int rectanglesRemaining;
    private int texelsRemaining;
    private boolean hasDepth;
    private int uncoveredTexels;
    private boolean coverageInitialized;
    private float minX, minY, maxX, maxY, minDepth, maxDepth;
    // Affine NDC depth over the current polygon in texel coordinates:
    // z(x, y) = depthGradX*x + depthGradY*y + depthConst, exact for planar
    // geometry under perspective projection. depthPosX/PosY fold in the
    // texel-corner maximum so a texel stores the bound over its whole area.
    private float depthGradX, depthGradY, depthConst, depthPosX, depthPosY;

    public void begin(Matrix4f view, Matrix4f projection, int sections) {
        this.matrix.load(projection);
        this.matrix.multiply(view);
        Arrays.fill(this.depth, Float.POSITIVE_INFINITY);
        // Empty, back-facing and fully clipped meshes need no coverage state.
        // Keep the public depth frame empty, but defer seam/tile scratch clears
        // until a polygon actually reaches the rasterizer.
        this.coverageInitialized = false;
        this.seamUsed = 0;
        this.seamFree = -1;
        this.occluderRadiusSquared = 0;
        this.rectanglesRemaining = RECTANGLE_BUDGET;
        this.texelsRemaining = TEXEL_BUDGET;
        this.hasDepth = false;
        this.uncoveredTexels = TEXELS;
        if (this.heap.length < sections) {
            int capacity = Math.max(sections, this.heap.length * 2);
            this.heap = new int[capacity];
            this.origins = new float[capacity * 4];
        }
        this.heapSize = sections;
    }

    /** Four floats per section: local XYZ followed by the heap's distance key. */
    public float[] sectionOrigins() {
        return this.origins;
    }

    public void sortSections() {
        float[] origins = this.origins;
        int[] heap = this.heap;
        int size = this.heapSize;
        for (int i = 0; i < size; ++i) {
            int p = i * 4;
            float x = nearest(origins[p]), y = nearest(origins[p + 1]), z = nearest(origins[p + 2]);
            origins[p + 3] = x * x + y * y + z * z;
            heap[i] = i;
        }
        for (int i = size / 2 - 1; i >= 0; --i) this.siftDown(i, heap[i]);
    }

    private static float nearest(float min) {
        return min > 0 ? min : Math.min(0, min + 16);
    }

    public int nextSection() {
        if (this.heapSize == 0) return -1;
        int result = this.heap[0];
        int last = this.heap[--this.heapSize];
        if (this.heapSize != 0) this.siftDown(0, last);
        return result;
    }

    private void siftDown(int parent, int value) {
        float[] origins = this.origins;
        int[] heap = this.heap;
        int size = this.heapSize;
        float key = origins[value * 4 + 3];
        while (parent < size / 2) {
            int child = parent * 2 + 1;
            int childValue = heap[child];
            float childKey = origins[childValue * 4 + 3];
            if (child + 1 < size) {
                int otherValue = heap[child + 1];
                float otherKey = origins[otherValue * 4 + 3];
                if (otherKey < childKey) {
                    ++child;
                    childValue = otherValue;
                    childKey = otherKey;
                }
            }
            if (key <= childKey) break;
            heap[parent] = childValue;
            parent = child;
        }
        heap[parent] = value;
    }

    public boolean isSectionVisible(float x, float y, float z) {
        if (!this.hasDepth) return true;
        boolean beyond = this.beyondOccluders(x, y, z);
        if (this.uncoveredTexels == 0 && beyond) return false;
        // Expand occludees; contraction is reserved for occluder coverage.
        float pad = 0.001F;
        float minDepth = Float.POSITIVE_INFINITY;
        for (int corner = 0; corner < 8; ++corner) {
            float a = x + ((corner & 1) == 0 ? -pad : 16 + pad);
            float b = y + ((corner & 2) == 0 ? -pad : 16 + pad);
            float c = z + ((corner & 4) == 0 ? -pad : 16 + pad);
            this.matrix.transformPosition(a, b, c, this.clipPoint, 0);
            float w = this.clipPoint[3];
            float depth = this.clipPoint[2];
            // Near-plane intersections fail open unless complete screen coverage
            // and a radial distance bound independently prove occlusion.
            if (!(w > 0 && depth + w > 0)) return !this.enclosedBeyondOccluders(x, y, z);
            float texelX = (this.clipPoint[0] / w + 1) * (WIDTH * 0.5F);
            float texelY = (this.clipPoint[1] / w + 1) * (HEIGHT * 0.5F);
            this.boxScreenX[corner] = texelX;
            this.boxScreenY[corner] = texelY;
            // Sound fast exit: this corner's own ray is provably unoccluded
            // when its texel is uncovered at the corner point itself (whole
            // texel open, or the exact uncovered seam pieces of the texel
            // contain the point). The previous corner test used the texel
            // alone, which falsely proved visibility at angled views.
            int pixelX = floorInt(texelX), pixelY = floorInt(texelY);
            if (pixelX >= 0 && pixelX < WIDTH && pixelY >= 0 && pixelY < HEIGHT) {
                int pixel = pixelY * WIDTH + pixelX;
                if (this.depth[pixel] == Float.POSITIVE_INFINITY) {
                    int record = this.seamHead[pixel];
                    if (record < 0 || this.pointInUncovered(record, texelX - pixelX, texelY - pixelY)) return true;
                }
            }
            // Deferred past the fast exit: a corner that proves visibility
            // never needs its depth division.
            float screenDepth = depth / w;
            if (screenDepth < minDepth) minDepth = screenDepth;
        }
        // The silhouette of a box fully in front of the near plane is the
        // convex hull of its projected corners. Testing that polygon (rather
        // than its bounding box) keeps culling independent of view angle: the
        // bounding box's empty corners contain texels outside the box that
        // must not veto occlusion.
        if (this.buildHull() < 3) return true;
        // Beyond the occluder sphere, any finite depth in the silhouette is a
        // nearer occluder along that ray, regardless of the depth values.
        return !this.polygonCovered(this.hullX, this.hullY, this.hullCount,
                beyond ? Float.POSITIVE_INFINITY : minDepth - BIAS);
    }

    private boolean enclosedBeyondOccluders(float x, float y, float z) {
        return this.uncoveredTexels == 0 && this.beyondOccluders(x, y, z);
    }

    private boolean beyondOccluders(float x, float y, float z) {
        float a = nearest(x), b = nearest(y), c = nearest(z);
        // A sphere enclosing every submitted occluder also encloses every
        // ray/depth intersection represented by the screen buffer. This bound
        // remains valid for boxes straddling the view's near plane.
        float radius = this.occluderRadiusSquared;
        return a * a + b * b + c * c > radius * 1.0001F + 0.01F;
    }

    /** True when the texel-local point lies in one of the record's uncovered pieces. */
    private boolean pointInUncovered(int record, float u, float v) {
        float[] coords = this.seamCoords;
        byte[] vertCount = this.seamVertCount;
        int base = record * SEAM_RECORD_FLOATS;
        int vertBase = record * SEAM_MAX_PIECES;
        int pieces = this.seamPieceCount[record];
        for (int piece = 0; piece < pieces; ++piece) {
            int verts = vertCount[vertBase + piece];
            int off = base + piece * SEAM_MAX_VERTS * 2;
            boolean positive = false, negative = false;
            for (int i = 0, j = verts - 1; i < verts; j = i++) {
                float cross = (coords[j * 2 + off] - coords[i * 2 + off]) * (v - coords[i * 2 + 1 + off])
                        - (coords[j * 2 + 1 + off] - coords[i * 2 + 1 + off]) * (u - coords[i * 2 + off]);
                if (cross > 0) positive = true;
                else if (cross < 0) negative = true;
                if (positive && negative) break;
            }
            if (!(positive && negative)) return true;
        }
        return false;
    }

    private int hullCount;

    /** Convex hull of the eight projected box corners into hullX/hullY. */
    private int buildHull() {
        float[] sortX = this.sortX, sortY = this.sortY, hullX = this.hullX, hullY = this.hullY;
        System.arraycopy(this.boxScreenX, 0, sortX, 0, 8);
        System.arraycopy(this.boxScreenY, 0, sortY, 0, 8);
        for (int i = 1; i < 8; ++i) {
            float x = sortX[i], y = sortY[i];
            int j = i - 1;
            while (j >= 0 && (sortX[j] > x || (sortX[j] == x && sortY[j] > y))) {
                sortX[j + 1] = sortX[j];
                sortY[j + 1] = sortY[j];
                --j;
            }
            sortX[j + 1] = x;
            sortY[j + 1] = y;
        }
        int m = 0;
        for (int i = 0; i < 8; ++i) {
            if (m == 0 || sortX[i] != sortX[m - 1] || sortY[i] != sortY[m - 1]) {
                sortX[m] = sortX[i];
                sortY[m] = sortY[i];
                ++m;
            }
        }
        int h = 0;
        for (int i = 0; i < m; ++i) {
            while (h >= 2 && cross(hullX[h - 2], hullY[h - 2], hullX[h - 1], hullY[h - 1], sortX[i], sortY[i]) <= 0) --h;
            hullX[h] = sortX[i];
            hullY[h] = sortY[i];
            ++h;
        }
        int lower = h;
        for (int i = m - 2; i >= 0; --i) {
            while (h > lower && cross(hullX[h - 2], hullY[h - 2], hullX[h - 1], hullY[h - 1], sortX[i], sortY[i]) <= 0) --h;
            hullX[h] = sortX[i];
            hullY[h] = sortY[i];
            ++h;
        }
        this.hullCount = Math.max(0, h - 1);
        return this.hullCount;
    }

    private static float cross(float ax, float ay, float bx, float by, float cx, float cy) {
        return (bx - ax) * (cy - ay) - (by - ay) * (cx - ax);
    }

    /** {@code (int) Math.floor(v)} without the floor intrinsic: same result for
     * finite values (truncation corrected on negatives), NaN (0) and infinities
     * (saturated cast). */
    private static int floorInt(float v) {
        int result = (int) v;
        if (v < 0 && result > v && result != Integer.MIN_VALUE) --result;
        return result;
    }

    /**
     * True when every texel intersecting the convex screen polygon stores a
     * depth below {@code threshold}. Texels merely touching the polygon are
     * included (conservative). Fully covered tiles are skipped wholesale.
     */
    private boolean polygonCovered(float[] px, float[] py, int count, float threshold) {
        float[] depth = this.depth, tileDepth = this.tileDepth;
        boolean[] tileDirty = this.tileDirty;
        float[] invDy = this.polyInvDy, polyDx = this.polyDx, polyLo = this.polyLo, polyHi = this.polyHi;
        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
        for (int i = 0, j = count - 1; i < count; j = i++) {
            float x = px[i], y = py[i];
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
            float dy = y - py[j];
            invDy[i] = dy != 0 ? 1.0F / dy : 0;
            polyDx[i] = x - px[j];
            polyLo[i] = Math.min(py[j], y);
            polyHi[i] = Math.max(py[j], y);
        }
        if (maxX < 0 || minX >= WIDTH || maxY < 0 || minY >= HEIGHT) return true;
        int y0 = Math.max(0, floorInt(minY));
        int y1 = Math.min(HEIGHT - 1, floorInt(maxY));
        for (int row = y0; row <= y1; ++row) {
            // Union of the polygon's slices over this texel row band. Slice
            // extrema over a band occur at band boundaries or at vertices
            // inside the band; collect all of them.
            float left = Float.POSITIVE_INFINITY, right = Float.NEGATIVE_INFINITY;
            float bandLo = row, bandHi = row + 1;
            for (int i = 0, j = count - 1; i < count; j = i++) {
                float x1 = px[j], yTop = py[j];
                if (yTop >= bandLo && yTop <= bandHi) {
                    left = Math.min(left, x1);
                    right = Math.max(right, x1);
                }
                if (yTop == py[i]) continue;
                float lo = polyLo[i], hi = polyHi[i];
                if (bandLo >= lo && bandLo <= hi) {
                    float xv = x1 + (bandLo - yTop) * polyDx[i] * invDy[i];
                    left = Math.min(left, xv);
                    right = Math.max(right, xv);
                }
                if (bandHi >= lo && bandHi <= hi) {
                    float xv = x1 + (bandHi - yTop) * polyDx[i] * invDy[i];
                    left = Math.min(left, xv);
                    right = Math.max(right, xv);
                }
            }
            if (!(left <= right)) continue;
            int x0 = Math.max(0, floorInt(left));
            int x1 = Math.min(WIDTH - 1, floorInt(right));
            int rowOffset = row * WIDTH;
            int x = x0;
            while (x <= x1) {
                int tileEnd = (x / TILE_SIZE + 1) * TILE_SIZE - 1;
                if (x % TILE_SIZE == 0 && tileEnd <= x1) {
                    int tile = (row / TILE_SIZE) * TILES_X + x / TILE_SIZE;
                    if (tileDirty[tile]) this.updateTile(tile, x / TILE_SIZE, row / TILE_SIZE);
                    if (tileDepth[tile] < threshold) {
                        x = tileEnd + 1;
                        continue;
                    }
                }
                int end = Math.min(x1, tileEnd);
                for (int pixel = rowOffset + x; pixel <= rowOffset + end; ++pixel) {
                    if (!(depth[pixel] < threshold)) return false;
                }
                x = end + 1;
            }
        }
        return true;
    }

    private void updateTile(int tile, int tx, int ty) {
        float far = Float.NEGATIVE_INFINITY;
        for (int y = ty * TILE_SIZE; y < (ty + 1) * TILE_SIZE; ++y) {
            for (int x = tx * TILE_SIZE; x < (tx + 1) * TILE_SIZE; ++x) far = Math.max(far, this.depth[y * WIDTH + x]);
        }
        this.tileDepth[tile] = far;
        this.tileDirty[tile] = false;
    }

    private void initializeCoverage() {
        if (this.coverageInitialized) return;
        Arrays.fill(this.tileDepth, Float.POSITIVE_INFINITY);
        Arrays.fill(this.tileDirty, false);
        Arrays.fill(this.tileUncovered, (byte) (TILE_SIZE * TILE_SIZE));
        Arrays.fill(this.seamHead, -1);
        this.coverageInitialized = true;
    }

    private void resetBounds() {
        this.minX = this.minY = this.minDepth = Float.POSITIVE_INFINITY;
        this.maxX = this.maxY = this.maxDepth = Float.NEGATIVE_INFINITY;
    }

    // Front-facing rectangles whose plane passes nearest the camera are
    // processed first (see rasterize). Back-facing rectangles are discarded
    // by an O(1) plane test before any projection work, so they are not
    // charged to the rectangle budget: charging them lets the underside and
    // far-side faces of the first section (mesh order is west, east, down,
    // up, ...) exhaust the budget before its camera-facing surface or any
    // neighbouring section is ever projected.
    private static final float[] PLANE_PASSES = {4.0F, 12.0F, 32.0F, Float.POSITIVE_INFINITY};
    /** Plane distance covered by the near pass in LevelRenderer's two-phase rasterization. */
    public static final float NEAR_PLANE_PASS = 4.0F;

    public void rasterize(OcclusionMesh mesh, float x, float y, float z) {
        this.rasterize(mesh, x, y, z, 0.0F, Float.POSITIVE_INFINITY);
    }

    /** Rasterize only front-facing rectangles whose plane distance from the camera is in (minPlane, maxPlane]. */
    public void rasterize(OcclusionMesh mesh, float x, float y, float z, float minPlane, float maxPlane) {
        int[] rectangles = mesh.rectangles;
        float bucketMin = 0.0F;
        for (float bucketMax : PLANE_PASSES) {
            float lo = Math.max(minPlane, bucketMin), hi = Math.min(maxPlane, bucketMax);
            bucketMin = bucketMax;
            if (!(hi > lo)) continue;
            for (int rectangle : rectangles) {
                int face = rectangle >>> 25, axis = face >>> 1;
                float plane = (rectangle & 31) + (axis == 0 ? x : axis == 1 ? y : z);
                float planeDist = Math.abs(plane);
                if (planeDist <= lo || planeDist > hi) continue;
                if ((face & 1) != 0 ? plane >= 0 : plane <= 0) continue;
                if (!this.hasRasterizationBudget()) return;
                --this.rectanglesRemaining;
                float uBase = axis == 0 ? y : axis == 1 ? z : x;
                float vBase = axis == 0 ? z : axis == 1 ? x : y;
                float u0 = (rectangle >>> 5 & 31) + uBase;
                float v0 = (rectangle >>> 10 & 31) + vBase;
                float u1 = (rectangle >>> 15 & 31) + uBase;
                float v1 = (rectangle >>> 20 & 31) + vBase;
                this.project(0, axis, plane, u0, v0);
                this.project(1, axis, plane, u1, v0);
                this.project(2, axis, plane, u1, v1);
                this.project(3, axis, plane, u0, v1);
                this.rasterizeQuad();
            }
        }
    }

    public boolean hasRasterizationBudget() {
        return this.rectanglesRemaining > 0 && this.texelsRemaining > 0;
    }

    public boolean hasDepth() {
        return this.hasDepth;
    }

    private void project(int vertex, int axis, float plane, float u, float v) {
        int i = vertex * CLIP_STRIDE;
        float x = axis == 0 ? plane : axis == 1 ? v : u;
        float y = axis == 0 ? u : axis == 1 ? plane : v;
        float z = axis == 0 ? v : axis == 1 ? u : plane;
        this.matrix.transformPosition(x, y, z, this.clipA, i);
        this.clipA[i + 4] = x;
        this.clipA[i + 5] = y;
        this.clipA[i + 6] = z;
        this.idsA[vertex] = vertex;
    }

    private void rasterizeQuad() {
        float[] input = this.clipA, output = this.clipB;
        int[] inputIds = this.idsA, outputIds = this.idsB;
        int count = 4;
        // Fully-inside fast path: the same distance expressions as the clip
        // loop below (sign is +/-1, extent is 1 on the depth axis). When no
        // vertex is outside any plane the loop leaves the polygon untouched,
        // so prove that in one pass without storing per-plane distances; any
        // outside vertex falls through to the unchanged loop.
        float extentX = 1 + 4.0F / WIDTH, extentY = 1 + 4.0F / HEIGHT;
        boolean fullyInside = true;
        for (int vertex = 0; vertex < count && fullyInside; ++vertex) {
            int current = vertex * CLIP_STRIDE;
            float w = input[current + 3];
            fullyInside = extentX * w + input[current] >= 0
                    && extentX * w - input[current] >= 0
                    && extentY * w + input[current + 1] >= 0
                    && extentY * w - input[current + 1] >= 0
                    && w + input[current + 2] >= 0
                    && w - input[current + 2] >= 0;
        }
        // Clip in homogeneous space; dropping near-plane vertices would leave
        // holes exactly where the camera is closest to a wall.
        for (int plane = 0; plane < 6 && !fullyInside; ++plane) {
            int axis = plane >>> 1;
            float sign = (plane & 1) == 0 ? 1 : -1;
            // Clip two texels outside the viewport. This lets screen-boundary
            // texels receive full coverage despite roundoff at a clipped edge.
            float extent = axis == 0 ? 1 + 4.0F / WIDTH : axis == 1 ? 1 + 4.0F / HEIGHT : 1;
            int outside = 0;
            for (int vertex = 0; vertex < count; ++vertex) {
                int current = vertex * CLIP_STRIDE;
                float distance = extent * input[current + 3] + sign * input[current + axis];
                this.clipDistances[vertex] = distance;
                if (!(distance >= 0)) ++outside;
            }
            // An unchanged polygon needs no copying or edge-ID propagation.
            if (outside == 0) continue;
            if (outside == count) return;
            int written = 0, previous = (count - 1) * CLIP_STRIDE;
            float previousDistance = this.clipDistances[count - 1];
            for (int vertex = 0; vertex < count; ++vertex) {
                int current = vertex * CLIP_STRIDE;
                float distance = this.clipDistances[vertex];
                if ((distance >= 0) != (previousDistance >= 0)) {
                    float t = previousDistance / (previousDistance - distance);
                    outputIds[written / CLIP_STRIDE] = distance >= 0 ? -1 : inputIds[vertex];
                    for (int component = 0; component < CLIP_STRIDE; ++component) output[written++] = input[previous + component] + t * (input[current + component] - input[previous + component]);
                }
                if (distance >= 0) {
                    outputIds[written / CLIP_STRIDE] = inputIds[vertex];
                    for (int component = 0; component < CLIP_STRIDE; ++component) output[written++] = input[current + component];
                }
                previous = current;
                previousDistance = distance;
            }
            count = written / CLIP_STRIDE;
            if (count < 3) return;
            float[] swap = input; input = output; output = swap;
            int[] swapIds = inputIds; inputIds = outputIds; outputIds = swapIds;
        }
        this.clippedIds = inputIds;
        this.resetBounds();
        float clippedRadiusSquared = 0;
        for (int vertex = 0; vertex < count; ++vertex) {
            int i = vertex * CLIP_STRIDE;
            float w = input[i + 3];
            if (!(w > 0)) return;
            float x = input[i] / w, y = input[i + 1] / w;
            float z = input[i + 2] / w;
            this.vertZ[vertex] = z;
            float texelX = (x + 1) * (WIDTH * 0.5F), texelY = (y + 1) * (HEIGHT * 0.5F);
            this.minX = Math.min(this.minX, texelX); this.maxX = Math.max(this.maxX, texelX);
            this.minY = Math.min(this.minY, texelY); this.maxY = Math.max(this.maxY, texelY);
            this.minDepth = Math.min(this.minDepth, z); this.maxDepth = Math.max(this.maxDepth, z);
            this.screenX[vertex] = texelX;
            this.screenY[vertex] = texelY;
            float wx = input[i + 4], wy = input[i + 5], wz = input[i + 6];
            clippedRadiusSquared = Math.max(clippedRadiusSquared, wx * wx + wy * wy + wz * wz);
        }
        // Already hidden behind nearer depth over its exact screen polygon:
        // contributes nothing and must not widen the occluder sphere.
        if (this.coverageInitialized && this.polygonCovered(this.screenX, this.screenY, count, this.minDepth - BIAS)) return;
        float area = 0;
        for (int i = 0, j = count - 1; i < count; j = i++) area += this.screenX[j] * this.screenY[i] - this.screenY[j] * this.screenX[i];
        if (!(Math.abs(area) > 0.0001F) || !Float.isFinite(this.maxDepth)) return;
        // The sphere bound uses clipped vertices only; submitted corners far
        // off-screen would inflate it and disable radial culling.
        this.occluderRadiusSquared = Math.max(this.occluderRadiusSquared, clippedRadiusSquared);
        this.initializeCoverage();
        float sign = area > 0 ? 1 : -1;
        for (int i = 0, j = count - 1; i < count; j = i++) {
            float dx = (this.screenX[i] - this.screenX[j]) * sign;
            float dy = (this.screenY[i] - this.screenY[j]) * sign;
            this.edgeX[i] = -dy;
            this.edgeY[i] = dx;
            float minX = Math.min(0, dx), minY = Math.min(0, -dy);
            // Minimum edge function over all four corners of a unit texel.
            this.edgeC[i] = dy * this.screenX[j] - dx * this.screenY[j] + minY + minX;
            // Uncontracted constant (texel-corner point) for seam half-planes.
            this.edgeBase[i] = this.edgeC[i] - minY - minX;
            this.edgeMin[i] = minY + minX;
            this.edgeMax[i] = Math.max(0, -dy) + Math.max(0, dx);
            // Lazy: computed by subtractFragment only for edges that fail a
            // boundary texel, instead of a square root per edge per quad.
            this.edgeLen[i] = Float.NaN;
        }
        this.fitDepthPlane(count);
        // No margin texels: bounds and edge functions come from the same
        // projected floats, and the seam dilation absorbs their rounding gap.
        int x0 = Math.max(0, floorInt(this.minX)), x1 = Math.min(WIDTH - 1, floorInt(this.maxX));
        int y0 = Math.max(0, floorInt(this.minY)), y1 = Math.min(HEIGHT - 1, floorInt(this.maxY));
        for (int y = y0; y <= y1; ++y) {
            int rowEdgeCount = 0;
            for (int edge = 0; edge < count; ++edge) {
                float a = this.edgeX[edge], b = this.edgeY[edge] * y;
                this.edgeRow[edge] = b;
                // The minimum endpoint bounds this edge over the entire row.
                // Dense per-edge data is filled in the same pass for both
                // boundary segments of this row.
                if (!(a * (a >= 0 ? x0 : x1) + b + this.edgeC[edge] >= 0.0001F)) {
                    this.rowEdges[rowEdgeCount] = edge;
                    this.rowEdgeA[rowEdgeCount] = a;
                    this.rowEdgeBase[rowEdgeCount] = b + this.edgeBase[edge];
                    this.rowEdgeMin[rowEdgeCount] = this.edgeMin[edge];
                    this.rowEdgeMax[rowEdgeCount] = this.edgeMax[edge];
                    ++rowEdgeCount;
                }
            }
            // Find a run whose texels pass every edge. Only the boundary needs
            // per-texel edge classification and seam-union processing.
            int insideLeft = x1 + 1, insideRight = x1;
            if (x1 - x0 >= 16) {
                insideLeft = x0;
                for (int edge = 0; edge < count && insideLeft <= insideRight; ++edge) {
                    float a = this.edgeX[edge], b = this.edgeRow[edge], c = this.edgeC[edge];
                    if (a > 0 && a * insideLeft + b + c < 0.0001F) {
                        int low = insideLeft, high = insideRight + 1;
                        while (low < high) {
                            int middle = (low + high) >>> 1;
                            if (a * middle + b + c < 0.0001F) low = middle + 1;
                            else high = middle;
                        }
                        insideLeft = low;
                    } else if (a < 0 && a * insideRight + b + c < 0.0001F) {
                        int low = insideLeft, high = insideRight + 1;
                        while (low < high) {
                            int middle = (low + high) >>> 1;
                            if (a * middle + b + c < 0.0001F) high = middle;
                            else low = middle + 1;
                        }
                        insideRight = low - 1;
                    } else if (a == 0 && b + c < 0.0001F) {
                        insideRight = insideLeft - 1;
                    }
                }
            }
            if (!this.rasterizeBoundary(y, x0, Math.min(x1, insideLeft - 1), rowEdgeCount)) return;
            if (insideLeft <= insideRight) {
                int length = insideRight - insideLeft + 1;
                int available = Math.min(length, this.texelsRemaining);
                this.rasterizeInterior(y, insideLeft, insideLeft + available - 1);
                this.texelsRemaining -= available;
                // Charge exactly the same left-to-right texels as the boundary
                // path. Faster spans must not change which later faces fit.
                if (available < length) { --this.texelsRemaining; return; }
            }
            if (!this.rasterizeBoundary(y, Math.max(insideLeft, insideRight + 1), x1, rowEdgeCount)) return;
        }
    }

    private void fitDepthPlane(int count) {
        // Fallback: constant polygon-maximum depth for degenerate slivers.
        this.depthGradX = 0;
        this.depthGradY = 0;
        this.depthConst = this.maxDepth;
        this.depthPosX = 0;
        this.depthPosY = 0;
        float bestArea = 0.001F;
        // Any non-degenerate triple defines the exact plane; stop once one is
        // well-conditioned relative to the polygon bounds instead of searching
        // every triple of clipped vertices on every rectangle.
        float goodArea = 0.25F * (this.maxX - this.minX) * (this.maxY - this.minY);
        outer:
        for (int i = 0; i < count; ++i) {
            float zi = this.vertZ[i];
            for (int j = i + 1; j < count; ++j) {
                float ax = this.screenX[j] - this.screenX[i], ay = this.screenY[j] - this.screenY[i];
                float dzj = this.vertZ[j] - zi;
                for (int k = j + 1; k < count; ++k) {
                    float bx = this.screenX[k] - this.screenX[i], by = this.screenY[k] - this.screenY[i];
                    float denom = ax * by - bx * ay;
                    if (!(Math.abs(denom) > bestArea)) continue;
                    bestArea = Math.abs(denom);
                    float dzk = this.vertZ[k] - zi;
                    this.depthGradX = (dzj * by - dzk * ay) / denom;
                    this.depthGradY = (ax * dzk - bx * dzj) / denom;
                    this.depthConst = zi - this.depthGradX * this.screenX[i] - this.depthGradY * this.screenY[i];
                    if (bestArea >= goodArea) break outer;
                }
            }
        }
        this.depthPosX = Math.max(0, this.depthGradX);
        this.depthPosY = Math.max(0, this.depthGradY);
    }

    private float texelDepth(int x, int y) {
        return this.depthGradX * x + this.depthGradY * y + this.depthConst + this.depthPosX + this.depthPosY + BIAS;
    }

    /** Interior runs need neither edge classification nor seam-union state. */
    private void rasterizeInterior(int y, int left, int right) {
        float[] depth = this.depth;
        byte[] tileUncovered = this.tileUncovered;
        boolean[] tileDirty = this.tileDirty;
        float gradX = this.depthGradX;
        int row = y * WIDTH;
        int rowTile = (y / TILE_SIZE) * TILES_X;
        float z = this.texelDepth(left, y);
        for (int x = left; x <= right;) {
            int end = Math.min(right + 1, (x / TILE_SIZE + 1) * TILE_SIZE);
            int tile = rowTile + x / TILE_SIZE;
            int uncovered = 0;
            boolean changed = false;
            for (int pixel = row + x; pixel < row + end; ++pixel, z += gradX) {
                float previous = depth[pixel];
                if (z < previous) {
                    if (previous == Float.POSITIVE_INFINITY) {
                        ++uncovered;
                        this.freeSeam(pixel);
                    }
                    depth[pixel] = z;
                    changed = true;
                }
            }
            if (changed) {
                this.uncoveredTexels -= uncovered;
                tileUncovered[tile] -= uncovered;
                tileDirty[tile] = tileUncovered[tile] == 0;
                this.hasDepth = true;
            }
            x = end;
        }
    }

    private boolean rasterizeBoundary(int y, int left, int right, int edges) {
        float[] depth = this.depth;
        float[] rowEdgeA = this.rowEdgeA, rowEdgeBase = this.rowEdgeBase;
        float[] rowEdgeMin = this.rowEdgeMin, rowEdgeMax = this.rowEdgeMax;
        int[] rowEdges = this.rowEdges, failedEdges = this.failedEdges;
        for (int x = left; x <= right; ++x) {
            if (this.texelsRemaining-- <= 0) return false;
            int pixel = y * WIDTH + x;
            float far = this.texelDepth(x, y);
            float stored = depth[pixel];
            if (stored <= far) continue;
            int failed = 0;
            boolean outside = false;
            for (int i = 0; i < edges; ++i) {
                float origin = rowEdgeA[i] * x + rowEdgeBase[i];
                if (origin + rowEdgeMin[i] < 0.0001F) failedEdges[failed++] = rowEdges[i];
                // Texel entirely beyond one edge: the fragment is empty, so
                // seam state must not change (and need not be touched), and
                // the remaining edges cannot change that.
                if (origin + rowEdgeMax[i] < 0) {
                    outside = true;
                    break;
                }
            }
            if (outside) continue;
            // A finite texel is already fully covered; its stored depth is an
            // upper bound on the nearest surface including this fragment, so
            // seam-union tightening here could only lower it marginally.
            // (failed == 0 below still applies nearer full coverage.)
            if (failed != 0 && stored != Float.POSITIVE_INFINITY) continue;
            if (failed == 0) {
                this.coverTexel(pixel, far, x, y);
                continue;
            }
            int record = this.seamHead[pixel];
            if (record < 0) {
                record = this.allocSeam();
                if (record < 0) continue;
                this.seamHead[pixel] = record;
                this.initSeam(record);
                this.seamDepth[record] = far;
            }
            int result = this.subtractFragment(record, x, y, failed);
            if (result < 0) {
                // Piece/vertex caps exceeded: abandoning fails open. The
                // record is dropped so a later fragment covering the whole
                // texel on its own can still cover it soundly.
                this.freeSeamRecord(record);
                this.seamHead[pixel] = -1;
                continue;
            }
            this.seamDepth[record] = Math.max(this.seamDepth[record], far);
            if (result == 1) this.coverTexel(pixel, this.seamDepth[record], x, y);
        }
        return true;
    }

    private void coverTexel(int pixel, float value, int x, int y) {
        int tile = (y / TILE_SIZE) * TILES_X + x / TILE_SIZE;
        if (this.depth[pixel] == Float.POSITIVE_INFINITY) {
            --this.uncoveredTexels;
            --this.tileUncovered[tile];
        }
        if (value < this.depth[pixel]) this.depth[pixel] = value;
        this.freeSeam(pixel);
        this.hasDepth = true;
        // A tile with any uncovered texels has an infinite maximum.
        this.tileDirty[tile] = this.tileUncovered[tile] == 0;
    }

    private int allocSeam() {
        if (this.seamFree >= 0) {
            int record = this.seamFree;
            this.seamFree = this.seamNext[record];
            return record;
        }
        if (this.seamUsed >= SEAM_CAPACITY) return -1;
        return this.seamUsed++;
    }

    private void freeSeam(int pixel) {
        int record = this.seamHead[pixel];
        if (record >= 0) {
            this.seamHead[pixel] = -1;
            this.freeSeamRecord(record);
        }
    }

    private void freeSeamRecord(int record) {
        this.seamNext[record] = this.seamFree;
        this.seamFree = record;
    }

    private void initSeam(int record) {
        int base = record * SEAM_RECORD_FLOATS;
        this.seamCoords[base] = 0;
        this.seamCoords[base + 1] = 0;
        this.seamCoords[base + 2] = 1;
        this.seamCoords[base + 3] = 0;
        this.seamCoords[base + 4] = 1;
        this.seamCoords[base + 5] = 1;
        this.seamCoords[base + 6] = 0;
        this.seamCoords[base + 7] = 1;
        this.seamVertCount[record * SEAM_MAX_PIECES] = 4;
        this.seamPieceCount[record] = 1;
    }

    /**
     * Subtracts the current fragment (texel intersected with the failed
     * edges' inner half-planes, dilated by {@link #SEAM_EDGE_EPS}) from the
     * record's uncovered pieces. Returns 1 when nothing remains (texel fully
     * covered), 0 when pieces remain, -1 when caps were exceeded.
     */
    private int subtractFragment(int record, int x, int y, int failed) {
        int srcCount = this.seamPieceCount[record];
        int recordBase = record * SEAM_RECORD_FLOATS;
        // With one source piece its data is copied to scratch first, so
        // result pieces can be written straight back into the record.
        boolean direct = srcCount == 1;
        float[] dstCoords = direct ? this.seamCoords : this.subDst;
        int dstBase = direct ? recordBase : 0;
        byte[] dstVerts = direct ? this.seamVertCount : this.subDstVerts;
        int dstVertsBase = direct ? record * SEAM_MAX_PIECES : 0;
        int dstCount = 0;
        for (int piece = 0; piece < srcCount; ++piece) {
            int verts = this.seamVertCount[record * SEAM_MAX_PIECES + piece];
            float[] rem = this.clipRem;
            float[] inBuf = this.clipIn;
            System.arraycopy(this.seamCoords, recordBase + piece * SEAM_MAX_VERTS * 2, rem, 0, verts * 2);
            int remCount = verts;
            for (int f = 0; f < failed; ++f) {
                int edge = this.failedEdges[f];
                float a = this.edgeX[edge], b = this.edgeY[edge];
                float len = this.edgeLen[edge];
                if (len != len) {
                    len = (float) Math.sqrt(a * a + b * b);
                    this.edgeLen[edge] = len;
                }
                float c = this.edgeBase[edge] + a * x + this.edgeRow[edge] + SEAM_EDGE_EPS * len;
                int encoded = clipBoth(rem, remCount, a, b, c, inBuf, this.clipOut);
                if (encoded < 0) return -1;
                int inCount = encoded & 0xFFFF;
                int outCount = encoded >>> 16;
                if (outCount >= 3 && pieceThickness(this.clipOut, outCount) >= SEAM_THICKNESS_EPS) {
                    if (dstCount >= SEAM_MAX_PIECES) return -1;
                    if (outCount > SEAM_MAX_VERTS) return -1;
                    System.arraycopy(this.clipOut, 0, dstCoords, dstBase + dstCount * SEAM_MAX_VERTS * 2, outCount * 2);
                    dstVerts[dstVertsBase + dstCount++] = (byte) outCount;
                }
                if (inCount < 3) {
                    remCount = 0;
                    break;
                }
                // Ping-pong the remainder buffers instead of copying.
                float[] swap = rem;
                rem = inBuf;
                inBuf = swap;
                remCount = inCount;
            }
        }
        if (dstCount == 0) return 1;
        if (!direct) {
            System.arraycopy(this.subDst, 0, this.seamCoords, recordBase, dstCount * SEAM_MAX_VERTS * 2);
            System.arraycopy(this.subDstVerts, 0, this.seamVertCount, record * SEAM_MAX_PIECES, dstCount);
        }
        this.seamPieceCount[record] = (byte) dstCount;
        return 0;
    }

    /**
     * Sutherland-Hodgman clip by a*u + b*v + c, producing both sides in one
     * pass. Returns inCount | outCount&lt;&lt;16, or -1 on scratch overflow.
     */
    private static int clipBoth(float[] input, int count, float a, float b, float c, float[] in, float[] out) {
        if (count == 0) return 0;
        int inLength = in.length, outLength = out.length;
        int inWritten = 0, outWritten = 0;
        float prevU = input[(count - 1) * 2], prevV = input[(count - 1) * 2 + 1];
        float prevD = a * prevU + b * prevV + c;
        for (int i = 0; i < count; ++i) {
            float u = input[i * 2], v = input[i * 2 + 1];
            float d = a * u + b * v + c;
            boolean inside = d >= 0;
            if (inside != (prevD >= 0)) {
                float t = prevD / (prevD - d);
                float iu = prevU + t * (u - prevU), iv = prevV + t * (v - prevV);
                if (inWritten + 2 > inLength || outWritten + 2 > outLength) return -1;
                in[inWritten++] = iu;
                in[inWritten++] = iv;
                out[outWritten++] = iu;
                out[outWritten++] = iv;
            }
            if (inside) {
                if (inWritten + 2 > inLength) return -1;
                in[inWritten++] = u;
                in[inWritten++] = v;
            } else {
                if (outWritten + 2 > outLength) return -1;
                out[outWritten++] = u;
                out[outWritten++] = v;
            }
            prevU = u;
            prevV = v;
            prevD = d;
        }
        return inWritten / 2 | (outWritten / 2) << 16;
    }

    /**
     * Minimum width of a convex piece: 2*area/perimeter. Bounds on the
     * perimeter (max(|dx|,|dy|) &lt;= len &lt;= |dx|+|dy|) decide most pieces
     * without square roots; only borderline pieces pay for the exact value.
     */
    private static float pieceThickness(float[] poly, int count) {
        float area2 = 0;
        float perLo = 0;
        float perHi = 0;
        for (int i = 0, j = count - 1; i < count; j = i++) {
            float dx = Math.abs(poly[i * 2] - poly[j * 2]), dy = Math.abs(poly[i * 2 + 1] - poly[j * 2 + 1]);
            perLo += Math.max(dx, dy);
            perHi += dx + dy;
            area2 += poly[j * 2] * poly[i * 2 + 1] - poly[i * 2] * poly[j * 2 + 1];
        }
        float area = Math.abs(area2);
        if (area == 0 || perHi == 0) return 0;
        if (area >= SEAM_THICKNESS_EPS * perHi) return area / perLo;
        if (area < SEAM_THICKNESS_EPS * perLo) return area / perHi;
        float perimeter = 0;
        for (int i = 0, j = count - 1; i < count; j = i++) {
            float dx = poly[i * 2] - poly[j * 2], dy = poly[i * 2 + 1] - poly[j * 2 + 1];
            perimeter += (float) Math.sqrt(dx * dx + dy * dy);
        }
        return perimeter > 0 ? area / perimeter : 0;
    }
}
