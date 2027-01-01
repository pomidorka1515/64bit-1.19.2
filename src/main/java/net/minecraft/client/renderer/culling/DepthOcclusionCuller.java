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
    private static final int TILE_SIZE = 8;
    private static final int TILES_X = WIDTH / TILE_SIZE;
    private static final float BIAS = 0.000002F;
    // Occlusion is optional: exhausted work budgets leave additional geometry visible.
    // Charged only for front-facing rectangles (see rasterize), processed
    // nearest-plane first, so 128 buys more useful coverage than the previous
    // 256 charged in mesh order including back faces.
    private static final int RECTANGLE_BUDGET = 128;
    private static final int TEXEL_BUDGET = WIDTH * HEIGHT * 8;
    private final float[] depth = new float[WIDTH * HEIGHT];
    private final float[] tileDepth = new float[WIDTH * HEIGHT / (TILE_SIZE * TILE_SIZE)];
    private final boolean[] tileDirty = new boolean[this.tileDepth.length];
    private final byte[] tileUncovered = new byte[this.tileDepth.length];
    // One half-covered texel can pair with the opposite side of the EXACT
    // same world-space edge. No rounded screen-space edge keys or gap filling.
    private final int[] partialEdge = new int[WIDTH * HEIGHT];
    private final float[] partialU = new float[WIDTH * HEIGHT];
    private final float[] partialV = new float[WIDTH * HEIGHT];
    private final float[] partialDepth = new float[WIDTH * HEIGHT];
    // Sparse boundary-only coverage records handle three faces meeting at a
    // corner. Fixed capacity: exhaustion just leaves additional texels open.
    private static final int BOUNDARY_CAPACITY = 8192;
    private static final int BOUNDARY_EDGE_SIZE = 5;
    private final int[] boundaryHead = new int[WIDTH * HEIGHT];
    private final byte[] boundaryCount = new byte[WIDTH * HEIGHT];
    private final int[] boundaryNext = new int[BOUNDARY_CAPACITY];
    private final int[] boundaryKeys = new int[BOUNDARY_CAPACITY * 2];
    private final float[] boundaryData = new float[BOUNDARY_CAPACITY * 2 * BOUNDARY_EDGE_SIZE];
    private final float[] boundaryFar = new float[BOUNDARY_CAPACITY];
    private final boolean[] boundaryShared = new boolean[BOUNDARY_CAPACITY];
    private int boundarySize;
    // Nodes freed when their texel is finally covered; long perimeters otherwise
    // exhaust the fixed capacity with records for texels that no longer need them.
    private int boundaryFree = -1;
    // Reference immutable boundary records instead of copying their edge data.
    private final int[] unionEdges = new int[8];
    private final int[] unionSizes = new int[4];
    private final int[] chosenEdges = new int[4];
    private final float[] unionPolygons = new float[5 * 24];
    private final Matrix4f matrix = new Matrix4f();
    private final float[] clipA = new float[48];
    private final float[] clipB = new float[48];
    private final float[] clipDistances = new float[12];
    private final int[] idsA = new int[12];
    private final int[] idsB = new int[12];
    private final float[] worldVertices = new float[12];
    private final int[] lineAxis = new int[4];
    private final float[] lineU = new float[4];
    private final float[] lineV = new float[4];
    private int[] clippedIds;
    private final float[] screenX = new float[12];
    private final float[] screenY = new float[12];
    private final float[] edgeX = new float[12];
    private final float[] edgeY = new float[12];
    private final float[] edgeC = new float[12];
    private final float[] edgeRow = new float[12];
    private final int[] edgeKey = new int[12];
    private final float[] edgeU = new float[12];
    private final float[] edgeV = new float[12];
    private final float[] edgeBase = new float[12];
    private final int[] rowEdges = new int[12];
    private float[] origins = new float[0];
    private int[] heap = new int[0];
    private int heapSize;
    private float occluderRadiusSquared;
    // Radius of the polygon currently being projected; merged into
    // occluderRadiusSquared only if the polygon actually contributes depth.
    // Counting every submitted polygon lets one distant candidate inflate the
    // bound until radial culling is useless.
    private float polygonRadiusSquared;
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
        this.boundarySize = 0;
        this.boundaryFree = -1;
        this.occluderRadiusSquared = 0;
        this.rectanglesRemaining = RECTANGLE_BUDGET;
        this.texelsRemaining = TEXEL_BUDGET;
        this.hasDepth = false;
        this.uncoveredTexels = WIDTH * HEIGHT;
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
        for (int i = 0; i < this.heapSize; ++i) {
            int p = i * 4;
            float x = nearest(this.origins[p]), y = nearest(this.origins[p + 1]), z = nearest(this.origins[p + 2]);
            this.origins[p + 3] = x * x + y * y + z * z;
            this.heap[i] = i;
        }
        for (int i = this.heapSize / 2 - 1; i >= 0; --i) this.siftDown(i, this.heap[i]);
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
        float key = this.origins[value * 4 + 3];
        while (parent < this.heapSize / 2) {
            int child = parent * 2 + 1;
            if (child + 1 < this.heapSize && this.origins[this.heap[child + 1] * 4 + 3] < this.origins[this.heap[child] * 4 + 3]) ++child;
            if (key <= this.origins[this.heap[child] * 4 + 3]) break;
            this.heap[parent] = this.heap[child];
            parent = child;
        }
        this.heap[parent] = value;
    }

    public boolean isSectionVisible(float x, float y, float z) {
        if (!this.hasDepth) return true;
        boolean beyond = this.beyondOccluders(x, y, z);
        if (this.uncoveredTexels == 0 && beyond) return false;
        // Expand occludees; contraction is reserved for occluder coverage.
        float pad = 0.001F;
        this.resetBounds();
        for (int corner = 0; corner < 8; ++corner) {
            float a = x + ((corner & 1) == 0 ? -pad : 16 + pad);
            float b = y + ((corner & 2) == 0 ? -pad : 16 + pad);
            float c = z + ((corner & 4) == 0 ? -pad : 16 + pad);
            float w = this.matrix.transformPositionW(a, b, c);
            float depth = this.matrix.transformPositionZ(a, b, c);
            // Near-plane intersections fail open unless complete screen coverage
            // and a radial distance bound independently prove occlusion.
            if (!(w > 0 && depth + w > 0)) return !this.enclosedBeyondOccluders(x, y, z);
            float screenX = this.matrix.transformPositionX(a, b, c) / w;
            float screenY = this.matrix.transformPositionY(a, b, c) / w;
            float screenDepth = depth / w;
            // Each projected corner belongs to the eventual screen rectangle.
            // An open corner texel proves the bounds visible without projecting
            // the remaining corners or traversing the depth hierarchy. Sections
            // beyond every occluder only take the uncovered-texel exit: their
            // stored depths saturate near the far plane and would otherwise
            // veto the radial proof below.
            if (screenX >= -1 && screenX < 1 && screenY >= -1 && screenY < 1) {
                int pixelX = Math.min(WIDTH - 1, (int) ((screenX + 1) * (WIDTH * 0.5F)));
                int pixelY = Math.min(HEIGHT - 1, (int) ((screenY + 1) * (HEIGHT * 0.5F)));
                float stored = this.depth[pixelY * WIDTH + pixelX];
                if (beyond ? stored == Float.POSITIVE_INFINITY : !(stored < screenDepth - BIAS)) return true;
            }
            this.include(screenX, screenY, screenDepth);
        }
        // Beyond the occluder sphere, any finite depth in the screen rectangle
        // is a nearer occluder along that ray, regardless of uncovered texels
        // elsewhere on screen. One seam hole must not disable all radial culling.
        return beyond ? !this.covered(Float.POSITIVE_INFINITY) : !this.covered(this.minDepth - BIAS);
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

    private void resetBounds() {
        this.minX = this.minY = this.minDepth = Float.POSITIVE_INFINITY;
        this.maxX = this.maxY = this.maxDepth = Float.NEGATIVE_INFINITY;
    }

    private void initializeCoverage() {
        if (this.coverageInitialized) return;
        Arrays.fill(this.tileDepth, Float.POSITIVE_INFINITY);
        Arrays.fill(this.tileDirty, false);
        Arrays.fill(this.tileUncovered, (byte) (TILE_SIZE * TILE_SIZE));
        Arrays.fill(this.partialEdge, -1);
        Arrays.fill(this.boundaryHead, -1);
        Arrays.fill(this.boundaryCount, (byte) 0);
        this.coverageInitialized = true;
    }

    private void include(float x, float y, float z) {
        x = (x + 1) * (WIDTH * 0.5F);
        y = (y + 1) * (HEIGHT * 0.5F);
        this.minX = Math.min(this.minX, x); this.maxX = Math.max(this.maxX, x);
        this.minY = Math.min(this.minY, y); this.maxY = Math.max(this.maxY, y);
        this.minDepth = Math.min(this.minDepth, z); this.maxDepth = Math.max(this.maxDepth, z);
    }

    private boolean covered(float near) {
        if (!(this.minX <= this.maxX && this.minY <= this.maxY && Float.isFinite(this.minDepth))) return false;
        int x0 = Math.max(0, (int) Math.floor(this.minX)), x1 = Math.min(WIDTH - 1, (int) Math.floor(this.maxX));
        int y0 = Math.max(0, (int) Math.floor(this.minY)), y1 = Math.min(HEIGHT - 1, (int) Math.floor(this.maxY));
        if (x0 > x1 || y0 > y1) return false;
        // Most visible bounds hit an open texel. Reject these before rebuilding
        // tile maxima or walking the rest of a large screen rectangle.
        if (!(this.depth[y0 * WIDTH + x0] < near && this.depth[y0 * WIDTH + x1] < near
                && this.depth[y1 * WIDTH + x0] < near && this.depth[y1 * WIDTH + x1] < near)) return false;
        for (int ty = y0 / TILE_SIZE; ty <= y1 / TILE_SIZE; ++ty) {
            for (int tx = x0 / TILE_SIZE; tx <= x1 / TILE_SIZE; ++tx) {
                int tile = ty * TILES_X + tx;
                if (this.tileDirty[tile]) this.updateTile(tile, tx, ty);
                if (this.tileDepth[tile] < near) continue;
                int left = Math.max(x0, tx * TILE_SIZE), right = Math.min(x1, tx * TILE_SIZE + TILE_SIZE - 1);
                int bottom = Math.max(y0, ty * TILE_SIZE), top = Math.min(y1, ty * TILE_SIZE + TILE_SIZE - 1);
                if (right - left == TILE_SIZE - 1 && top - bottom == TILE_SIZE - 1) return false;
                for (int y = bottom; y <= top; ++y)
                    for (int x = left; x <= right; ++x) if (!(this.depth[y * WIDTH + x] < near)) return false;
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
                this.polygonRadiusSquared = 0;
                float u0 = (rectangle >>> 5 & 31) + (axis == 0 ? y : axis == 1 ? z : x);
                float v0 = (rectangle >>> 10 & 31) + (axis == 0 ? z : axis == 1 ? x : y);
                float u1 = (rectangle >>> 15 & 31) + (axis == 0 ? y : axis == 1 ? z : x);
                float v1 = (rectangle >>> 20 & 31) + (axis == 0 ? z : axis == 1 ? x : y);
                this.project(0, axis, plane, u0, v0);
                this.project(4, axis, plane, u1, v0);
                this.project(8, axis, plane, u1, v1);
                this.project(12, axis, plane, u0, v1);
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

    private void project(int i, int axis, float plane, float u, float v) {
        float x = axis == 0 ? plane : axis == 1 ? v : u;
        float y = axis == 0 ? u : axis == 1 ? plane : v;
        float z = axis == 0 ? v : axis == 1 ? u : plane;
        this.clipA[i] = this.matrix.transformPositionX(x, y, z);
        this.clipA[i + 1] = this.matrix.transformPositionY(x, y, z);
        this.clipA[i + 2] = this.matrix.transformPositionZ(x, y, z);
        this.clipA[i + 3] = this.matrix.transformPositionW(x, y, z);
        int vertex = i / 4;
        this.worldVertices[vertex * 3] = x;
        this.worldVertices[vertex * 3 + 1] = y;
        this.worldVertices[vertex * 3 + 2] = z;
        this.polygonRadiusSquared = Math.max(this.polygonRadiusSquared, x * x + y * y + z * z);
        this.idsA[vertex] = vertex;
    }

    private void rasterizeQuad() {
        float[] input = this.clipA, output = this.clipB;
        int[] inputIds = this.idsA, outputIds = this.idsB;
        for (int i = 0, j = 3; i < 4; j = i++) {
            int a = i * 3, b = j * 3;
            int axis = this.worldVertices[a] != this.worldVertices[b] ? 0 : this.worldVertices[a + 1] != this.worldVertices[b + 1] ? 1 : 2;
            this.lineAxis[i] = axis;
            this.lineU[i] = this.worldVertices[a + (axis + 1) % 3];
            this.lineV[i] = this.worldVertices[a + (axis + 2) % 3];
        }
        int count = 4;
        // Clip in homogeneous space; dropping near-plane vertices would leave
        // holes exactly where the camera is closest to a wall.
        for (int plane = 0; plane < 6; ++plane) {
            int axis = plane >>> 1;
            float sign = (plane & 1) == 0 ? 1 : -1;
            // Clip two texels outside the viewport. This lets screen-boundary
            // texels receive full coverage despite roundoff at a clipped edge.
            float extent = axis == 0 ? 1 + 4.0F / WIDTH : axis == 1 ? 1 + 4.0F / HEIGHT : 1;
            int outside = 0;
            for (int vertex = 0; vertex < count; ++vertex) {
                int current = vertex * 4;
                float distance = extent * input[current + 3] + sign * input[current + axis];
                this.clipDistances[vertex] = distance;
                if (!(distance >= 0)) ++outside;
            }
            // An unchanged polygon needs no copying or edge-ID propagation.
            if (outside == 0) continue;
            if (outside == count) return;
            int written = 0, previous = (count - 1) * 4;
            float previousDistance = this.clipDistances[count - 1];
            for (int vertex = 0; vertex < count; ++vertex) {
                int current = vertex * 4;
                float distance = this.clipDistances[vertex];
                if ((distance >= 0) != (previousDistance >= 0)) {
                    float t = previousDistance / (previousDistance - distance);
                    outputIds[written / 4] = distance >= 0 ? -1 : inputIds[vertex];
                    for (int component = 0; component < 4; ++component) output[written++] = input[previous + component] + t * (input[current + component] - input[previous + component]);
                }
                if (distance >= 0) {
                    outputIds[written / 4] = inputIds[vertex];
                    for (int component = 0; component < 4; ++component) output[written++] = input[current + component];
                }
                previous = current;
                previousDistance = distance;
            }
            count = written / 4;
            if (count < 3) return;
            float[] swap = input; input = output; output = swap;
            int[] swapIds = inputIds; inputIds = outputIds; outputIds = swapIds;
        }
        this.clippedIds = inputIds;
        this.resetBounds();
        for (int vertex = 0; vertex < count; ++vertex) {
            int i = vertex * 4;
            float w = input[i + 3];
            if (!(w > 0)) return;
            float x = input[i] / w, y = input[i + 1] / w;
            this.include(x, y, input[i + 2] / w);
            this.screenX[vertex] = (x + 1) * (WIDTH * 0.5F);
            this.screenY[vertex] = (y + 1) * (HEIGHT * 0.5F);
        }
        if (this.hasDepth && this.covered(this.minDepth - BIAS)) return;
        float area = 0;
        for (int i = 0, j = count - 1; i < count; j = i++) area += this.screenX[j] * this.screenY[i] - this.screenY[j] * this.screenX[i];
        if (!(Math.abs(area) > 0.0001F) || !Float.isFinite(this.maxDepth)) return;
        this.occluderRadiusSquared = Math.max(this.occluderRadiusSquared, this.polygonRadiusSquared);
        this.initializeCoverage();
        float sign = area > 0 ? 1 : -1;
        for (int i = 0, j = count - 1; i < count; j = i++) {
            float dx = (this.screenX[i] - this.screenX[j]) * sign;
            float dy = (this.screenY[i] - this.screenY[j]) * sign;
            this.edgeX[i] = -dy;
            this.edgeY[i] = dx;
            // Minimum edge function over all four corners of a unit texel.
            this.edgeC[i] = dy * this.screenX[j] - dx * this.screenY[j] + Math.min(0, -dy) + Math.min(0, dx);
            int line = this.clippedIds[i];
            if (line >= 0) {
                // Shared-edge keys and the uncontracted constant are invariant
                // across every boundary texel touched by this polygon.
                this.edgeKey[i] = this.lineAxis[line] | (-dy != 0 ? (-dy > 0 ? 4 : 0) : (dx > 0 ? 4 : 0));
                this.edgeU[i] = this.lineU[line];
                this.edgeV[i] = this.lineV[line];
                this.edgeBase[i] = this.edgeC[i] - Math.min(0, -dy) - Math.min(0, dx);
            }
        }
        this.fitDepthPlane(input, count);
        int x0 = Math.max(0, (int) Math.floor(this.minX) - 1), x1 = Math.min(WIDTH - 1, (int) Math.floor(this.maxX));
        int y0 = Math.max(0, (int) Math.floor(this.minY) - 1), y1 = Math.min(HEIGHT - 1, (int) Math.floor(this.maxY));
        for (int y = y0; y <= y1; ++y) {
            int rowEdgeCount = 0;
            for (int edge = 0; edge < count; ++edge) {
                float a = this.edgeX[edge], b = this.edgeY[edge] * y;
                this.edgeRow[edge] = b;
                // The minimum endpoint bounds this edge over the entire row.
                // Keep the original multiply/add order at boundary texels.
                if (!(a * (a >= 0 ? x0 : x1) + b + this.edgeC[edge] >= 0.0001F)) this.rowEdges[rowEdgeCount++] = edge;
            }
            // Find a run whose texels pass every edge. Only the boundary needs
            // per-texel edge classification and shared-edge union processing.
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

    private void fitDepthPlane(float[] input, int count) {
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
            for (int j = i + 1; j < count; ++j) {
                for (int k = j + 1; k < count; ++k) {
                    float ax = this.screenX[j] - this.screenX[i], ay = this.screenY[j] - this.screenY[i];
                    float bx = this.screenX[k] - this.screenX[i], by = this.screenY[k] - this.screenY[i];
                    float denom = ax * by - bx * ay;
                    if (!(Math.abs(denom) > bestArea)) continue;
                    bestArea = Math.abs(denom);
                    float zi = input[i * 4 + 2] / input[i * 4 + 3];
                    float dzj = input[j * 4 + 2] / input[j * 4 + 3] - zi;
                    float dzk = input[k * 4 + 2] / input[k * 4 + 3] - zi;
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

    /** Interior runs need neither edge classification nor boundary-union state. */
    private void rasterizeInterior(int y, int left, int right) {
        int row = y * WIDTH;
        float z = this.texelDepth(left, y);
        for (int x = left; x <= right;) {
            int end = Math.min(right + 1, (x / TILE_SIZE + 1) * TILE_SIZE);
            int tile = (y / TILE_SIZE) * TILES_X + x / TILE_SIZE;
            int uncovered = 0;
            boolean changed = false;
            for (int pixel = row + x; pixel < row + end; ++pixel, z += this.depthGradX) {
                float previous = this.depth[pixel];
                if (z < previous) {
                    if (previous == Float.POSITIVE_INFINITY) {
                        ++uncovered;
                        this.releaseBoundary(pixel);
                    }
                    this.depth[pixel] = z;
                    changed = true;
                }
            }
            if (changed) {
                this.uncoveredTexels -= uncovered;
                this.tileUncovered[tile] -= uncovered;
                this.tileDirty[tile] = this.tileUncovered[tile] == 0;
                this.hasDepth = true;
            }
            x = end;
        }
    }

    private boolean rasterizeBoundary(int y, int left, int right, int edges) {
        for (int x = left; x <= right; ++x) {
            if (this.texelsRemaining-- <= 0) return false;
            int pixel = y * WIDTH + x;
            float far = this.texelDepth(x, y);
            if (this.depth[pixel] <= far) continue;
            int failed = -1, second = -1;
            for (int i = 0; i < edges; ++i) {
                int edge = this.rowEdges[i];
                if (this.edgeX[edge] * x + this.edgeRow[edge] + this.edgeC[edge] < 0.0001F) {
                    if (second >= 0) { failed = -2; break; }
                    if (failed >= 0) second = edge;
                    else failed = edge;
                }
            }
            float coveredDepth = far;
            boolean inside = failed == -1;
            if (failed >= 0 && second < 0 && this.clippedIds[failed] >= 0) {
                int key = this.edgeKey[failed];
                if (this.partialEdge[pixel] == (key ^ 4) && this.partialU[pixel] == this.edgeU[failed] && this.partialV[pixel] == this.edgeV[failed]) {
                    inside = true;
                    coveredDepth = Math.max(far, this.partialDepth[pixel]);
                } else {
                    this.partialEdge[pixel] = key;
                    this.partialU[pixel] = this.edgeU[failed];
                    this.partialV[pixel] = this.edgeV[failed];
                    this.partialDepth[pixel] = far;
                }
            }
            if (!inside && failed >= 0 && this.clippedIds[failed] >= 0 && (second < 0 || this.clippedIds[second] >= 0)) {
                float unionDepth = this.mergeBoundary(pixel, x, failed, second, far);
                if (Float.isFinite(unionDepth)) { inside = true; coveredDepth = unionDepth; }
            }
            if (inside && coveredDepth < this.depth[pixel]) {
                int tile = (y / TILE_SIZE) * TILES_X + x / TILE_SIZE;
                if (this.depth[pixel] == Float.POSITIVE_INFINITY) {
                    --this.uncoveredTexels;
                    --this.tileUncovered[tile];
                }
                this.depth[pixel] = coveredDepth;
                this.releaseBoundary(pixel);
                this.hasDepth = true;
                // A tile with any uncovered texels has an infinite maximum.
                this.tileDirty[tile] = this.tileUncovered[tile] == 0;
            }
        }
        return true;
    }

    private void releaseBoundary(int pixel) {
        int node = this.boundaryHead[pixel];
        if (node < 0) return;
        int next;
        do {
            next = this.boundaryNext[node];
            this.boundaryNext[node] = this.boundaryFree;
            this.boundaryFree = node;
            node = next;
        } while (node >= 0);
        this.boundaryHead[pixel] = -1;
        this.boundaryCount[pixel] = 0;
    }

    private float mergeBoundary(int pixel, int x, int first, int second, float far) {
        if (this.boundaryCount[pixel] == 4) return Float.POSITIVE_INFINITY;
        final int node;
        if (this.boundaryFree >= 0) {
            node = this.boundaryFree;
            this.boundaryFree = this.boundaryNext[node];
        } else if (this.boundarySize < BOUNDARY_CAPACITY) {
            node = this.boundarySize++;
        } else {
            return Float.POSITIVE_INFINITY;
        }
        this.boundaryNext[node] = this.boundaryHead[pixel];
        this.boundaryHead[pixel] = node;
        ++this.boundaryCount[pixel];
        this.boundaryFar[node] = far;
        this.storeBoundaryEdge(node * 2, first, x);
        if (second >= 0) this.storeBoundaryEdge(node * 2 + 1, second, x);
        else this.boundaryKeys[node * 2 + 1] = -1;
        int previous = this.boundaryNext[node];
        boolean shared = second >= 0 && this.oppositeBoundaryEdges(node * 2, node * 2 + 1);
        if (previous < 0) {
            this.boundaryShared[node] = shared;
            return Float.POSITIVE_INFINITY;
        }
        shared |= this.boundaryShared[previous];
        // Most boundary records have no exact partner. Check their compact
        // world-space keys before assembling or testing their polygon union.
        for (int record = previous; record >= 0 && !shared; record = this.boundaryNext[record]) {
            for (int edge = node * 2; edge <= node * 2 + (second < 0 ? 0 : 1) && !shared; ++edge) {
                for (int other = record * 2; other < record * 2 + 2; ++other) {
                    if (this.oppositeBoundaryEdges(edge, other)) {
                        shared = true;
                        break;
                    }
                }
            }
        }
        this.boundaryShared[node] = shared;
        if (!shared) return Float.POSITIVE_INFINITY;
        int edges = 0, polygons = 0;
        for (int record = this.boundaryHead[pixel]; record >= 0; record = this.boundaryNext[record]) {
            far = Math.max(far, this.boundaryFar[record]);
            int size = this.boundaryKeys[record * 2 + 1] < 0 ? 1 : 2;
            this.unionSizes[polygons++] = size;
            for (int edge = 0; edge < size; ++edge) {
                this.unionEdges[edges++] = record * 2 + edge;
            }
        }
        // Other edges need not have partners when their uncovered intersection
        // is already empty; only one exact shared line is required above.
        float[] polygon = this.unionPolygons;
        polygon[0] = 0; polygon[1] = 0;
        polygon[2] = 1; polygon[3] = 0;
        polygon[4] = 1; polygon[5] = 1;
        polygon[6] = 0; polygon[7] = 1;
        return this.hasUncoveredArea(0, polygons, 0, 4) ? Float.POSITIVE_INFINITY : far;
    }

    private void storeBoundaryEdge(int slot, int edge, int x) {
        float a = this.edgeX[edge], b = this.edgeY[edge];
        this.boundaryKeys[slot] = this.edgeKey[edge];
        int start = slot * BOUNDARY_EDGE_SIZE;
        this.boundaryData[start] = this.edgeU[edge];
        this.boundaryData[start + 1] = this.edgeV[edge];
        this.boundaryData[start + 2] = a;
        this.boundaryData[start + 3] = b;
        this.boundaryData[start + 4] = this.edgeBase[edge] + a * x + this.edgeRow[edge];
    }

    private boolean oppositeEdges(int i, int j) {
        return this.oppositeBoundaryEdges(this.unionEdges[i], this.unionEdges[j]);
    }

    private boolean oppositeBoundaryEdges(int a, int b) {
        return this.boundaryKeys[a] == (this.boundaryKeys[b] ^ 4)
                && this.boundaryData[a * BOUNDARY_EDGE_SIZE] == this.boundaryData[b * BOUNDARY_EDGE_SIZE]
                && this.boundaryData[a * BOUNDARY_EDGE_SIZE + 1] == this.boundaryData[b * BOUNDARY_EDGE_SIZE + 1];
    }

    /** Try each outside half-plane of each convex polygon. Any positive-area
     * intersection is a hole in their union, so the texel must remain open. */
    private boolean hasUncoveredArea(int polygon, int polygons, int firstEdge, int vertices) {
        if (polygon == polygons) {
            int start = polygon * 24;
            float area = 0, x = this.unionPolygons[start], y = this.unionPolygons[start + 1];
            for (int i = 1; i + 1 < vertices; ++i) {
                area += (this.unionPolygons[start + i * 2] - x) * (this.unionPolygons[start + i * 2 + 3] - y)
                        - (this.unionPolygons[start + i * 2 + 1] - y) * (this.unionPolygons[start + i * 2 + 2] - x);
            }
            return area != 0;
        }
        for (int edge = firstEdge; edge < firstEdge + this.unionSizes[polygon]; ++edge) {
            boolean lineOnly = false;
            for (int previous = 0; previous < polygon; ++previous) {
                if (this.oppositeEdges(edge, this.chosenEdges[previous])) { lineOnly = true; break; }
            }
            if (lineOnly) continue;
            this.chosenEdges[polygon] = edge;
            boolean vertexOnly = false;
            for (int i = 0; i < polygon && !vertexOnly; ++i)
                for (int j = i + 1; j < polygon; ++j)
                    if (this.enclosesSharedVertex(edge, this.chosenEdges[i], this.chosenEdges[j])) { vertexOnly = true; break; }
            if (vertexOnly) continue;
            int count = this.clipUncovered(polygon, vertices, edge);
            if (count >= 3 && this.hasUncoveredArea(polygon + 1, polygons, firstEdge + this.unionSizes[polygon], count)) return true;
        }
        return false;
    }

    private boolean enclosesSharedVertex(int a, int b, int c) {
        a = this.unionEdges[a];
        b = this.unionEdges[b];
        c = this.unionEdges[c];
        int aa = this.boundaryKeys[a] & 3, ba = this.boundaryKeys[b] & 3, ca = this.boundaryKeys[c] & 3;
        if (aa == ba || aa == ca || ba == ca) return false;
        int xLine = aa == 0 ? a : ba == 0 ? b : c;
        int yLine = aa == 1 ? a : ba == 1 ? b : c;
        int zLine = aa == 2 ? a : ba == 2 ? b : c;
        // X line fixes Y/Z, Y line fixes Z/X, Z line fixes X/Y.
        if (this.boundaryData[xLine * BOUNDARY_EDGE_SIZE] != this.boundaryData[zLine * BOUNDARY_EDGE_SIZE + 1]
                || this.boundaryData[xLine * BOUNDARY_EDGE_SIZE + 1] != this.boundaryData[yLine * BOUNDARY_EDGE_SIZE]
                || this.boundaryData[yLine * BOUNDARY_EDGE_SIZE + 1] != this.boundaryData[zLine * BOUNDARY_EDGE_SIZE]) return false;
        float ax = this.boundaryData[a * BOUNDARY_EDGE_SIZE + 2], ay = this.boundaryData[a * BOUNDARY_EDGE_SIZE + 3];
        float bx = this.boundaryData[b * BOUNDARY_EDGE_SIZE + 2], by = this.boundaryData[b * BOUNDARY_EDGE_SIZE + 3];
        float cx = this.boundaryData[c * BOUNDARY_EDGE_SIZE + 2], cy = this.boundaryData[c * BOUNDARY_EDGE_SIZE + 3];
        float ab = ax * by - ay * bx, bc = bx * cy - by * cx, caCross = cx * ay - cy * ax;
        // Their outward half-planes intersect only at the exact common vertex
        // when the three normals surround it. Avoid a roundoff-sized fake hole.
        return ab > 0 && bc > 0 && caCross > 0 || ab < 0 && bc < 0 && caCross < 0;
    }

    private int clipUncovered(int polygon, int vertices, int edge) {
        int start = polygon * 24, out = start + 24, written = 0;
        int slot = this.unionEdges[edge] * BOUNDARY_EDGE_SIZE;
        float a = this.boundaryData[slot + 2], b = this.boundaryData[slot + 3], c = this.boundaryData[slot + 4];
        int previous = start + (vertices - 1) * 2;
        float previousDistance = a * this.unionPolygons[previous] + b * this.unionPolygons[previous + 1] + c;
        for (int i = 0; i < vertices; ++i) {
            int current = start + i * 2;
            float distance = a * this.unionPolygons[current] + b * this.unionPolygons[current + 1] + c;
            if ((distance <= 0) != (previousDistance <= 0)) {
                float t = previousDistance / (previousDistance - distance);
                this.unionPolygons[out + written++] = this.unionPolygons[previous] + t * (this.unionPolygons[current] - this.unionPolygons[previous]);
                this.unionPolygons[out + written++] = this.unionPolygons[previous + 1] + t * (this.unionPolygons[current + 1] - this.unionPolygons[previous + 1]);
            }
            if (distance <= 0) {
                this.unionPolygons[out + written++] = this.unionPolygons[current];
                this.unionPolygons[out + written++] = this.unionPolygons[current + 1];
            }
            previous = current;
            previousDistance = distance;
        }
        return written / 2;
    }
}
