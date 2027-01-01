package com.mojang.blaze3d.vertex;

import com.google.common.collect.ImmutableList;
import com.mojang.blaze3d.platform.MemoryTracker;
import com.mojang.logging.LogUtils;
import com.mojang.math.Matrix4f;
import com.mojang.math.Matrix3f;

import it.unimi.dsi.fastutil.ints.IntArrays;
import it.unimi.dsi.fastutil.ints.IntComparator;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;

import javax.annotation.Nullable;

@OnlyIn(Dist.CLIENT)
public class BufferBuilder extends DefaultedVertexConsumer implements BufferVertexConsumer {
    private static final int GROWTH_SIZE = 2097152;
    private static final int MAX_SORT_SCRATCH_QUADS = 16384;
    private static final Logger LOGGER = LogUtils.getLogger();
    private ByteBuffer buffer;
    private int renderedBufferCount;
    private int renderedBufferPointer;
    private int nextElementByte;
    private int vertices;
    @Nullable private VertexFormatElement currentElement;
    private int elementIndex;
    private VertexFormat format;
    private VertexFormat.Mode mode;
    private boolean fastFormat;
    private boolean fullFormat;
    private boolean building;
    private boolean sortingEnabled;
    private int sortingPointCount;
    @Nullable private float[] sortingPoints;
    @Nullable private float[] sortingDistances;
    @Nullable private int[] sortingIndices;
    @Nullable private int[] sortingSupport;
    @Nullable private IntComparator sortingComparator;
    private float sortX = Float.NaN;
    private float sortY = Float.NaN;
    private float sortZ = Float.NaN;
    private boolean indexOnly;

    public BufferBuilder(int pCapacity) {
        this.buffer = MemoryTracker.create(pCapacity * 6);
    }

    private void ensureVertexCapacity() {
        this.ensureCapacity(this.format.getVertexSize());
    }

    private void ensureCapacity(int pIncreaseAmount) {
        if (this.nextElementByte + pIncreaseAmount > this.buffer.capacity()) {
            int i = this.buffer.capacity();
            int j = i + roundUp(pIncreaseAmount);
            LOGGER.debug("Needed to grow BufferBuilder buffer: Old size {} bytes, new size {} bytes.", i, j);
            ByteBuffer bytebuffer = MemoryTracker.resize(this.buffer, j);
            bytebuffer.rewind();
            this.buffer = bytebuffer;
        }
    }

    private static int roundUp(int pX) {
        int i = 2097152;
        if (pX == 0) {
            return i;
        } else {
            if (pX < 0) {
                i *= -1;
            }

            int j = pX % i;
            return j == 0 ? pX : pX + i - j;
        }
    }

    public void setQuadSortOrigin(float pSortX, float pSortY, float pSortZ) {
        if (this.mode == VertexFormat.Mode.QUADS) {
            if (this.sortX != pSortX || this.sortY != pSortY || this.sortZ != pSortZ) {
                this.sortX = pSortX;
                this.sortY = pSortY;
                this.sortZ = pSortZ;
                if (!this.sortingEnabled) {
                    // Sorting has always captured the quads present at the first
                    // sort-origin call, even if more vertices are appended later.
                    this.sortingPointCount = this.vertices / this.mode.primitiveStride;
                    this.sortingEnabled = true;
                }
            }
        }
    }

    public BufferBuilder.SortState getSortState() {
        if (this.sortingEnabled && this.sortingPoints == null) {
            // Only persistent sort snapshots need centers on the Java heap.
            // Immediate batches read the same centers from the vertex bytes.
            this.sortingPoints = this.makeQuadSortingPoints();
        }
        return new BufferBuilder.SortState(this.mode, this.vertices, this.sortingPoints, this.sortX, this.sortY, this.sortZ);
    }

    public void restoreSortState(BufferBuilder.SortState pSortState) {
        this.buffer.rewind();
        this.mode = pSortState.mode;
        this.vertices = pSortState.vertices;
        this.nextElementByte = this.renderedBufferPointer;
        this.sortingPoints = pSortState.sortingPoints;
        this.sortX = pSortState.sortX;
        this.sortY = pSortState.sortY;
        this.sortZ = pSortState.sortZ;
        this.sortingEnabled = pSortState.sortingPoints != null;
        this.sortingPointCount = pSortState.sortingPoints == null ? 0 : pSortState.sortingPoints.length / 3;
        this.indexOnly = true;
    }

    public void begin(VertexFormat.Mode pMode, VertexFormat pFormat) {
        if (this.building) {
            throw new IllegalStateException("Already building!");
        } else {
            this.building = true;
            this.mode = pMode;
            this.switchFormat(pFormat);
            this.currentElement = pFormat.getElements().get(0);
            this.elementIndex = 0;
            this.buffer.rewind();
        }
    }

    private void switchFormat(VertexFormat pFormat) {
        if (this.format != pFormat) {
            this.format = pFormat;
            boolean flag = pFormat == DefaultVertexFormat.NEW_ENTITY;
            boolean flag1 = pFormat == DefaultVertexFormat.BLOCK;
            this.fastFormat = flag || flag1;
            this.fullFormat = flag;
        }
    }

    private float[] makeQuadSortingPoints() {
        int start = this.renderedBufferPointer / Float.BYTES * Float.BYTES;
        int vertexSize = this.format.getIntegerSize() * Float.BYTES;
        int stride = vertexSize * this.mode.primitiveStride;
        int secondVertex = vertexSize * 2;
        int count = this.sortingPointCount;
        int size = count * 3;
        // SortState snapshots own these centers, so this array cannot be reused.
        float[] points = new float[size];

        for (int i = 0; i < count; ++i) {
            int offset = start + i * stride;
            float f = this.buffer.getFloat(offset);
            float f1 = this.buffer.getFloat(offset + 4);
            float f2 = this.buffer.getFloat(offset + 8);
            float f3 = this.buffer.getFloat(offset + secondVertex);
            float f4 = this.buffer.getFloat(offset + secondVertex + 4);
            float f5 = this.buffer.getFloat(offset + secondVertex + 8);
            float f6 = (f + f3) / 2.0F;
            float f7 = (f1 + f4) / 2.0F;
            float f8 = (f2 + f5) / 2.0F;
            points[i * 3] = f6;
            points[i * 3 + 1] = f7;
            points[i * 3 + 2] = f8;
        }

        return points;
    }

    private void putSortedQuadIndices(VertexFormat.IndexType pIndexType) {
        int count = this.sortingPoints == null ? this.sortingPointCount : this.sortingPoints.length / 3;
        if (count == 0) {
            return;
        }

        if (count <= MAX_SORT_SCRATCH_QUADS) {
            if (this.sortingDistances == null || this.sortingDistances.length < count) {
                int capacity = Integer.highestOneBit(Math.max(1, count) - 1) << 1;
                capacity = Math.max(1, capacity);
                this.sortingDistances = new float[capacity];
                this.sortingIndices = new int[capacity];
                this.sortingSupport = new int[capacity];
            }
            if (this.sortingComparator == null) {
                // Capture the builder, not the current array: scratch may grow.
                this.sortingComparator = (first, second) -> Float.compare(this.sortingDistances[second], this.sortingDistances[first]);
            }
            float[] distances = this.sortingDistances;
            int[] indices = this.sortingIndices;
            int[] support = this.sortingSupport;
            for (int i = 0; i < count; i++) {
                distances[i] = this.quadDistance(i);
                indices[i] = i;
                support[i] = i;
            }

            IntArrays.mergeSort(indices, 0, count, this.sortingComparator, support);
            this.writeSortedQuadIndices(indices, count, pIndexType);
        } else {
            // Sort in the reserved index output area instead of allocating large
            // per-builder scratch arrays for an unusually large translucent batch.
            this.sortQuadIndicesInBuffer(count, pIndexType);
        }
    }

    private float quadDistance(int pQuad) {
        float x;
        float y;
        float z;
        if (this.sortingPoints != null) {
            x = this.sortingPoints[pQuad * 3] - this.sortX;
            y = this.sortingPoints[pQuad * 3 + 1] - this.sortY;
            z = this.sortingPoints[pQuad * 3 + 2] - this.sortZ;
        } else {
            int vertexSize = this.format.getIntegerSize() * Float.BYTES;
            int offset = this.renderedBufferPointer / Float.BYTES * Float.BYTES + pQuad * vertexSize * this.mode.primitiveStride;
            int opposite = offset + vertexSize * 2;
            x = (this.buffer.getFloat(offset) + this.buffer.getFloat(opposite)) / 2.0F - this.sortX;
            y = (this.buffer.getFloat(offset + 4) + this.buffer.getFloat(opposite + 4)) / 2.0F - this.sortY;
            z = (this.buffer.getFloat(offset + 8) + this.buffer.getFloat(opposite + 8)) / 2.0F - this.sortZ;
        }
        return x * x + y * y + z * z;
    }

    private void writeSortedQuadIndices(int[] pIndices, int pCount, VertexFormat.IndexType pIndexType) {
        int offset = this.nextElementByte;
        int stride = this.mode.primitiveStride;
        for (int i = 0; i < pCount; i++) {
            int vertex = pIndices[i] * stride;
            offset = this.putIndex(offset, vertex, pIndexType);
            offset = this.putIndex(offset, vertex + 1, pIndexType);
            offset = this.putIndex(offset, vertex + 2, pIndexType);
            offset = this.putIndex(offset, vertex + 2, pIndexType);
            offset = this.putIndex(offset, vertex + 3, pIndexType);
            offset = this.putIndex(offset, vertex, pIndexType);
        }
    }

    private void sortQuadIndicesInBuffer(int pCount, VertexFormat.IndexType pIndexType) {
        int bytes = pIndexType.bytes;
        int start = this.nextElementByte;
        int source = start + pCount * Float.BYTES;
        int destination = source + pCount * bytes;
        for (int i = 0; i < pCount; i++) {
            this.buffer.putFloat(start + i * Float.BYTES, this.quadDistance(i));
            this.putIndex(source + i * bytes, i, pIndexType);
        }

        // Distances plus two compact index arrays fit in the reserved triangle
        // output: (4 + 2 * bytes) <= 6 * bytes. Cache each distance just once.
        for (int width = 1; width < pCount; width *= 2) {
            for (int from = 0; from < pCount; from += width * 2) {
                int middle = Math.min(from + width, pCount);
                int end = Math.min(from + width * 2, pCount);
                int left = from;
                int right = middle;
                int output = from;
                while (left < middle && right < end) {
                    int leftIndex = this.getIndex(source + left * bytes, pIndexType);
                    int rightIndex = this.getIndex(source + right * bytes, pIndexType);
                    if (Float.compare(this.buffer.getFloat(start + leftIndex * Float.BYTES), this.buffer.getFloat(start + rightIndex * Float.BYTES)) >= 0) {
                        this.putIndex(destination + output++ * bytes, leftIndex, pIndexType);
                        left++;
                    } else {
                        this.putIndex(destination + output++ * bytes, rightIndex, pIndexType);
                        right++;
                    }
                }
                while (left < middle) {
                    this.putIndex(destination + output++ * bytes, this.getIndex(source + left++ * bytes, pIndexType), pIndexType);
                }
                while (right < end) {
                    this.putIndex(destination + output++ * bytes, this.getIndex(source + right++ * bytes, pIndexType), pIndexType);
                }
            }
            int swap = source;
            source = destination;
            destination = swap;
        }

        // Copy backwards to the start of the reserved output area, then expand
        // backwards. This avoids a temporary array and keeps all unread indices.
        for (int quad = pCount - 1; quad >= 0; quad--) {
            this.putIndex(start + quad * bytes, this.getIndex(source + quad * bytes, pIndexType), pIndexType);
        }
        int stride = this.mode.primitiveStride;
        for (int quad = pCount - 1; quad >= 0; quad--) {
            int vertex = this.getIndex(start + quad * bytes, pIndexType) * stride;
            int output = start + quad * 6 * bytes;
            this.putIndex(output + 5 * bytes, vertex, pIndexType);
            this.putIndex(output + 4 * bytes, vertex + 3, pIndexType);
            this.putIndex(output + 3 * bytes, vertex + 2, pIndexType);
            this.putIndex(output + 2 * bytes, vertex + 2, pIndexType);
            this.putIndex(output + bytes, vertex + 1, pIndexType);
            this.putIndex(output, vertex, pIndexType);
        }
    }

    private int getIndex(int pOffset, VertexFormat.IndexType pIndexType) {
        return switch (pIndexType) {
            case BYTE -> this.buffer.get(pOffset) & 255;
            case SHORT -> this.buffer.getShort(pOffset) & 65535;
            case INT -> this.buffer.getInt(pOffset);
        };
    }

    private int putIndex(int pOffset, int pIndex, VertexFormat.IndexType pIndexType) {
        switch (pIndexType) {
            case BYTE -> this.buffer.put(pOffset, (byte) pIndex);
            case SHORT -> this.buffer.putShort(pOffset, (short) pIndex);
            case INT -> this.buffer.putInt(pOffset, pIndex);
        }

        return pOffset + pIndexType.bytes;
    }

    public boolean isCurrentBatchEmpty() {
        return this.vertices == 0;
    }

    @Nullable
    public BufferBuilder.RenderedBuffer endOrDiscardIfEmpty() {
        this.ensureDrawing();
        if (this.isCurrentBatchEmpty()) {
            this.reset();
            return null;
        } else {
            BufferBuilder.RenderedBuffer bufferbuilder$renderedbuffer = this.storeRenderedBuffer();
            this.reset();
            return bufferbuilder$renderedbuffer;
        }
    }

    public BufferBuilder.RenderedBuffer end() {
        this.ensureDrawing();
        BufferBuilder.RenderedBuffer bufferbuilder$renderedbuffer = this.storeRenderedBuffer();
        this.reset();
        return bufferbuilder$renderedbuffer;
    }

    private void ensureDrawing() {
        if (!this.building) {
            throw new IllegalStateException("Not building!");
        }
    }

    private BufferBuilder.RenderedBuffer storeRenderedBuffer() {
        int i = this.mode.indexCount(this.vertices);
        int j = !this.indexOnly ? this.vertices * this.format.getVertexSize() : 0;
        VertexFormat.IndexType vertexformat$indextype = VertexFormat.IndexType.least(i);
        boolean flag;
        int k;
        if (this.sortingEnabled) {
            int l = Mth.roundToward(i * vertexformat$indextype.bytes, 4);
            this.ensureCapacity(l);
            this.putSortedQuadIndices(vertexformat$indextype);
            flag = false;
            this.nextElementByte += l;
            k = j + l;
        } else {
            flag = true;
            k = j;
        }

        int i1 = this.renderedBufferPointer;
        this.renderedBufferPointer += k;
        ++this.renderedBufferCount;
        return new BufferBuilder.RenderedBuffer(i1, this.format, this.vertices, i, this.mode, vertexformat$indextype, this.indexOnly, flag);
    }

    private void reset() {
        this.building = false;
        this.vertices = 0;
        this.currentElement = null;
        this.elementIndex = 0;
        this.sortingPoints = null;
        this.sortingEnabled = false;
        this.sortingPointCount = 0;
        this.sortX = Float.NaN;
        this.sortY = Float.NaN;
        this.sortZ = Float.NaN;
        this.indexOnly = false;
    }

    public void putByte(int pIndex, byte pByteValue) {
        this.buffer.put(this.nextElementByte + pIndex, pByteValue);
    }

    public void putShort(int pIndex, short pShortValue) {
        this.buffer.putShort(this.nextElementByte + pIndex, pShortValue);
    }

    public void putFloat(int pIndex, float pFloatValue) {
        this.buffer.putFloat(this.nextElementByte + pIndex, pFloatValue);
    }

    public void endVertex() {
        if (this.elementIndex != 0) {
            throw new IllegalStateException("Not filled all elements of the vertex");
        } else {
            ++this.vertices;
            this.ensureVertexCapacity();
            if (this.mode == VertexFormat.Mode.LINES || this.mode == VertexFormat.Mode.LINE_STRIP) {
                int i = this.format.getVertexSize();
                this.buffer.put(this.nextElementByte, this.buffer, this.nextElementByte - i, i);
                this.nextElementByte += i;
                ++this.vertices;
                this.ensureVertexCapacity();
            }
        }
    }

    public void nextElement() {
        ImmutableList<VertexFormatElement> immutablelist = this.format.getElements();
        this.elementIndex = (this.elementIndex + 1) % immutablelist.size();
        this.nextElementByte += this.currentElement.getByteSize();
        VertexFormatElement vertexformatelement = immutablelist.get(this.elementIndex);
        this.currentElement = vertexformatelement;
        if (vertexformatelement.getUsage() == VertexFormatElement.Usage.PADDING) {
            this.nextElement();
        }

        if (this.defaultColorSet && this.currentElement.getUsage() == VertexFormatElement.Usage.COLOR) {
            BufferVertexConsumer.super.color(this.defaultR, this.defaultG, this.defaultB, this.defaultA);
        }
    }

    public VertexConsumer color(int pRed, int pGreen, int pBlue, int pAlpha) {
        if (this.defaultColorSet) {
            throw new IllegalStateException();
        } else {
            return BufferVertexConsumer.super.color(pRed, pGreen, pBlue, pAlpha);
        }
    }

    public void vertex(float pX, float pY, float pZ, float pRed, float pGreen, float pBlue, float pAlpha, float pTexU, float pTexV, int pOverlayUV, int pLightmapUV, float pNormalX, float pNormalY, float pNormalZ) {
        if (this.defaultColorSet) {
            throw new IllegalStateException();
        } else if (this.fastFormat) {
            this.putFloat(0, pX);
            this.putFloat(4, pY);
            this.putFloat(8, pZ);
            this.putByte(12, (byte) ((int) (pRed * 255.0F)));
            this.putByte(13, (byte) ((int) (pGreen * 255.0F)));
            this.putByte(14, (byte) ((int) (pBlue * 255.0F)));
            this.putByte(15, (byte) ((int) (pAlpha * 255.0F)));
            this.putFloat(16, pTexU);
            this.putFloat(20, pTexV);
            int i;
            if (this.fullFormat) {
                this.putShort(24, (short) (pOverlayUV & '\uffff'));
                this.putShort(26, (short) (pOverlayUV >> 16 & '\uffff'));
                i = 28;
            } else {
                i = 24;
            }

            this.putShort(i + 0, (short) (pLightmapUV & '\uffff'));
            this.putShort(i + 2, (short) (pLightmapUV >> 16 & '\uffff'));
            this.putByte(i + 4, BufferVertexConsumer.normalIntValue(pNormalX));
            this.putByte(i + 5, BufferVertexConsumer.normalIntValue(pNormalY));
            this.putByte(i + 6, BufferVertexConsumer.normalIntValue(pNormalZ));
            this.nextElementByte += i + 8;
            this.endVertex();
        } else {
            super.vertex(pX, pY, pZ, pRed, pGreen, pBlue, pAlpha, pTexU, pTexV, pOverlayUV, pLightmapUV, pNormalX, pNormalY, pNormalZ);
        }
    }

    @Override
    public void putBulkData(PoseStack.Pose pPoseEntry, BakedQuad pQuad, float pRed, float pGreen, float pBlue, int pCombinedLight, int pCombinedOverlay) {
        if (!this.canWriteBulkQuad(pQuad)) {
            super.putBulkData(pPoseEntry, pQuad, pRed, pGreen, pBlue, pCombinedLight, pCombinedOverlay);
            return;
        }

        this.putBulkQuad(pPoseEntry, pQuad, 1.0F, 1.0F, 1.0F, 1.0F, pRed, pGreen, pBlue, pCombinedLight, pCombinedLight, pCombinedLight, pCombinedLight, pCombinedOverlay, false, 0, 0, 0, 0.0F, 0.0F, 0.0F, true);
    }

    @Override
    public void putBulkData(BakedQuad pQuad, int pOffsetX, int pOffsetY, int pOffsetZ, float pModelOffsetX, float pModelOffsetY, float pModelOffsetZ, float[] pColorMuls, float pRed, float pGreen, float pBlue, int[] pCombinedLights, int pCombinedOverlay, boolean pMulColor) {
        if (!this.canWriteBulkQuad(pQuad)) {
            super.putBulkData(pQuad, pOffsetX, pOffsetY, pOffsetZ, pModelOffsetX, pModelOffsetY, pModelOffsetZ, pColorMuls, pRed, pGreen, pBlue, pCombinedLights, pCombinedOverlay, pMulColor);
            return;
        }

        this.putBulkQuad(null, pQuad, pColorMuls[0], pColorMuls[1], pColorMuls[2], pColorMuls[3], pRed, pGreen, pBlue, pCombinedLights[0], pCombinedLights[1], pCombinedLights[2], pCombinedLights[3], pCombinedOverlay, pMulColor, pOffsetX, pOffsetY, pOffsetZ, pModelOffsetX, pModelOffsetY, pModelOffsetZ, false);
    }

    @Override
    public void putBulkData(PoseStack.Pose pPoseEntry, BakedQuad pQuad, float[] pColorMuls, float pRed, float pGreen, float pBlue, int[] pCombinedLights, int pCombinedOverlay, boolean pMulColor) {
        if (!this.canWriteBulkQuad(pQuad)) {
            super.putBulkData(pPoseEntry, pQuad, pColorMuls, pRed, pGreen, pBlue, pCombinedLights, pCombinedOverlay, pMulColor);
            return;
        }

        // Snapshot all entries before accessing the pose or emitting any vertices,
        // just as the inherited implementation does with temporary arrays.
        this.putBulkQuad(pPoseEntry, pQuad, pColorMuls[0], pColorMuls[1], pColorMuls[2], pColorMuls[3], pRed, pGreen, pBlue, pCombinedLights[0], pCombinedLights[1], pCombinedLights[2], pCombinedLights[3], pCombinedOverlay, pMulColor, 0, 0, 0, 0.0F, 0.0F, 0.0F, true);
    }

    private boolean canWriteBulkQuad(@Nullable BakedQuad pQuad) {
        // Preserve virtual callbacks, malformed-input behavior and unusual layouts
        // on the reference path. No new bulk-writer contract is exposed.
        return this.getClass() == BufferBuilder.class && this.fastFormat && !this.defaultColorSet && pQuad != null && pQuad.getClass() == BakedQuad.class && pQuad.getVertices() != null && pQuad.getVertices().length == 32;
    }

    private void putBulkQuad(
            PoseStack.Pose pPoseEntry,
            BakedQuad pQuad,
            float pBrightness0,
            float pBrightness1,
            float pBrightness2,
            float pBrightness3,
            float pRed,
            float pGreen,
            float pBlue,
            int pLight0,
            int pLight1,
            int pLight2,
            int pLight3,
            int pOverlay,
            boolean pMulColor,
            int pOffsetX,
            int pOffsetY,
            int pOffsetZ,
            float pModelOffsetX,
            float pModelOffsetY,
            float pModelOffsetZ,
            boolean pTransformPose) {
        int[] data = pQuad.getVertices();
        Direction face = pQuad.getDirection();
        float nx = (float) face.getStepX();
        float ny = (float) face.getStepY();
        float nz = (float) face.getStepZ();
        Matrix4f matrix = pTransformPose ? pPoseEntry.pose() : null;
        Matrix3f normal = pTransformPose ? pPoseEntry.normal() : null;
        float normalX = pTransformPose ? normal.transformX(nx, ny, nz) : nx;
        float normalY = pTransformPose ? normal.transformY(nx, ny, nz) : ny;
        float normalZ = pTransformPose ? normal.transformZ(nx, ny, nz) : nz;
        float offsetX = pOffsetX + pModelOffsetX;
        float offsetY = pOffsetY + pModelOffsetY;
        float offsetZ = pOffsetZ + pModelOffsetZ;

        for (int vertex = 0; vertex < 4; ++vertex) {
            int offset = vertex * 8;
            float brightness;
            int light;
            switch (vertex) {
                case 0 -> {
                    brightness = pBrightness0;
                    light = pLight0;
                }
                case 1 -> {
                    brightness = pBrightness1;
                    light = pLight1;
                }
                case 2 -> {
                    brightness = pBrightness2;
                    light = pLight2;
                }
                default -> {
                    brightness = pBrightness3;
                    light = pLight3;
                }
            }

            float red;
            float green;
            float blue;
            if (pMulColor) {
                // Match bytes 12..14 of the native-order stack buffer, including
                // on big-endian hosts. Keep division and multiplication order.
                int color = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? data[offset + 3] : Integer.reverseBytes(data[offset + 3]);
                float sourceRed = (float) (color & 255) / 255.0F;
                float sourceGreen = (float) (color >>> 8 & 255) / 255.0F;
                float sourceBlue = (float) (color >>> 16 & 255) / 255.0F;
                red = sourceRed * brightness * pRed;
                green = sourceGreen * brightness * pGreen;
                blue = sourceBlue * brightness * pBlue;
            } else {
                red = brightness * pRed;
                green = brightness * pGreen;
                blue = brightness * pBlue;
            }

            float x = Float.intBitsToFloat(data[offset]);
            float y = Float.intBitsToFloat(data[offset + 1]);
            float z = Float.intBitsToFloat(data[offset + 2]);
            float transformedX = pTransformPose ? matrix.transformPositionX(x, y, z) : x + offsetX;
            float transformedY = pTransformPose ? matrix.transformPositionY(x, y, z) : y + offsetY;
            float transformedZ = pTransformPose ? matrix.transformPositionZ(x, y, z) : z + offsetZ;
            this.vertex(transformedX, transformedY, transformedZ, red, green, blue, 1.0F, Float.intBitsToFloat(data[offset + 4]), Float.intBitsToFloat(data[offset + 5]), pOverlay, light, normalX, normalY, normalZ);
        }
    }

    void releaseRenderedBuffer() {
        if (this.renderedBufferCount > 0 && --this.renderedBufferCount == 0) {
            this.clear();
        }
    }

    public void clear() {
        if (this.renderedBufferCount > 0) {
            LOGGER.warn("Clearing BufferBuilder with unused batches");
        }

        this.discard();
    }

    public void discard() {
        this.renderedBufferCount = 0;
        this.renderedBufferPointer = 0;
        this.nextElementByte = 0;
    }

    public VertexFormatElement currentElement() {
        if (this.currentElement == null) {
            throw new IllegalStateException("BufferBuilder not started");
        } else {
            return this.currentElement;
        }
    }

    public boolean building() {
        return this.building;
    }

    ByteBuffer bufferSlice(int p_231170_, int p_231171_) {
        return MemoryUtil.memSlice(this.buffer, p_231170_, p_231171_ - p_231170_);
    }

    @OnlyIn(Dist.CLIENT)
    public static record DrawState(VertexFormat format, int vertexCount, int indexCount, VertexFormat.Mode mode, VertexFormat.IndexType indexType, boolean indexOnly, boolean sequentialIndex) {
        public int vertexBufferSize() {
            return this.vertexCount * this.format.getVertexSize();
        }

        public int vertexBufferStart() {
            return 0;
        }

        public int vertexBufferEnd() {
            return this.vertexBufferSize();
        }

        public int indexBufferStart() {
            return this.indexOnly ? 0 : this.vertexBufferEnd();
        }

        public int indexBufferEnd() {
            return this.indexBufferStart() + this.indexBufferSize();
        }

        private int indexBufferSize() {
            return this.sequentialIndex ? 0 : this.indexCount * this.indexType.bytes;
        }

        public int bufferSize() {
            return this.indexBufferEnd();
        }
    }

    @OnlyIn(Dist.CLIENT)
    public class RenderedBuffer {
        private final int pointer;
        private final VertexFormat format;
        private final int vertexCount;
        private final int indexCount;
        private final VertexFormat.Mode mode;
        private final VertexFormat.IndexType indexType;
        private final boolean indexOnly;
        private final boolean sequentialIndex;
        @Nullable private BufferBuilder.DrawState drawState;
        private boolean released;

        RenderedBuffer(int pPointer, VertexFormat pFormat, int pVertexCount, int pIndexCount, VertexFormat.Mode pMode, VertexFormat.IndexType pIndexType, boolean pIndexOnly, boolean pSequentialIndex) {
            this.pointer = pPointer;
            this.format = pFormat;
            this.vertexCount = pVertexCount;
            this.indexCount = pIndexCount;
            this.mode = pMode;
            this.indexType = pIndexType;
            this.indexOnly = pIndexOnly;
            this.sequentialIndex = pSequentialIndex;
        }

        RenderedBuffer(int pPointer, BufferBuilder.DrawState pDrawState) {
            this(pPointer, pDrawState.format, pDrawState.vertexCount, pDrawState.indexCount, pDrawState.mode, pDrawState.indexType, pDrawState.indexOnly, pDrawState.sequentialIndex);
            this.drawState = pDrawState;
        }

        public int vertexBufferSize() {
            return this.vertexCount * this.format.getVertexSize();
        }

        long vertexBufferAddress() {
            // Resolve the backing address at upload time: another retained batch
            // may have caused the builder's native buffer to be reallocated.
            Objects.checkFromIndexSize(this.pointer, this.vertexBufferSize(), BufferBuilder.this.buffer.limit());
            return MemoryUtil.memAddress0(BufferBuilder.this.buffer) + this.pointer;
        }

        long indexBufferAddress() {
            int offset = this.pointer + this.indexBufferStart();
            Objects.checkFromIndexSize(offset, this.indexBufferSize(), BufferBuilder.this.buffer.limit());
            return MemoryUtil.memAddress0(BufferBuilder.this.buffer) + offset;
        }

        private int indexBufferStart() {
            return this.indexOnly ? 0 : this.vertexBufferSize();
        }

        int indexBufferSize() {
            return this.sequentialIndex ? 0 : this.indexCount * this.indexType.bytes;
        }

        private int indexBufferEnd() {
            return this.indexBufferStart() + this.indexBufferSize();
        }

        public ByteBuffer vertexBuffer() {
            int i = this.pointer;
            int j = this.pointer + this.vertexBufferSize();
            return BufferBuilder.this.bufferSlice(i, j);
        }

        public ByteBuffer indexBuffer() {
            int i = this.pointer + this.indexBufferStart();
            int j = this.pointer + this.indexBufferEnd();
            return BufferBuilder.this.bufferSlice(i, j);
        }

        public BufferBuilder.DrawState drawState() {
            if (this.drawState == null) {
                // Preserve the public immutable snapshot without constructing it
                // for normal uploads, which read this handle's metadata directly.
                this.drawState = new BufferBuilder.DrawState(this.format, this.vertexCount, this.indexCount, this.mode, this.indexType, this.indexOnly, this.sequentialIndex);
            }
            return this.drawState;
        }

        public VertexFormat format() {
            return this.format;
        }

        public int indexCount() {
            return this.indexCount;
        }

        VertexFormat.Mode mode() {
            return this.mode;
        }

        public VertexFormat.IndexType indexType() {
            return this.indexType;
        }

        public boolean indexOnly() {
            return this.indexOnly;
        }

        public boolean sequentialIndex() {
            return this.sequentialIndex;
        }

        public boolean isEmpty() {
            return this.vertexCount == 0;
        }

        public void release() {
            if (this.released) {
                throw new IllegalStateException("Buffer has already been released!");
            } else {
                BufferBuilder.this.releaseRenderedBuffer();
                this.released = true;
            }
        }
    }

    @OnlyIn(Dist.CLIENT)
    public static class SortState {
        final VertexFormat.Mode mode;
        final int vertices;
        @Nullable final float[] sortingPoints;
        final float sortX;
        final float sortY;
        final float sortZ;

        SortState(VertexFormat.Mode pMode, int pVertices, @Nullable float[] pSortingPoints, float pSortX, float pSortY, float pSortZ) {
            this.mode = pMode;
            this.vertices = pVertices;
            this.sortingPoints = pSortingPoints;
            this.sortX = pSortX;
            this.sortY = pSortY;
            this.sortZ = pSortZ;
        }
    }
}
