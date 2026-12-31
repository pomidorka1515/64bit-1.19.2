package net.minecraft.world.level.levelgen;

import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.Int1088;
import net.minecraft.core.Int1088Math;
import net.minecraft.core.QuartPos;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.synth.FarlandsMode;

public class NoiseChunk implements DensityFunction.ContextProvider, DensityFunction.FunctionContext {
    private final NoiseSettings noiseSettings;
    final int cellCountXZ;
    final int cellCountY;
    final int cellNoiseMinY;
    final Int1088 firstNoiseX;
    final Int1088 firstNoiseZ;
    private final TerrainKernel kernel;
    private TerrainSlices slices;
    private final TerrainKernel.Columns columns;
    private final PreliminarySurfaceLevelCache preliminarySurfaceLevel = new PreliminarySurfaceLevelCache();
    private final PreliminarySurfaceLevelCache exactPreliminarySurfaceLevel = new PreliminarySurfaceLevelCache();
    private final PreliminarySurfaceLevelCache.Column preliminarySurfaceContext = new PreliminarySurfaceLevelCache.Column();
    private final RandomState state;
    private final Aquifer.FluidPicker fluidPicker;
    private final boolean enableAquifer;
    private Aquifer aquifer;
    private final DensityFunction initialDensityNoJaggedness;
    private final NoiseChunk.BlockStateFiller ore;
    private final Blender blender;
    private final NoiseChunk.FlatCache blendAlpha;
    private final NoiseChunk.FlatCache blendOffset;
    private final DensityFunctions.BeardifierOrMarker beardifier;
    private Int1088 lastBlendingDataX, lastBlendingDataZ;
    private Blender.BlendingOutput lastBlendingOutput = new Blender.BlendingOutput(1.0D, 0.0D);
    final int noiseSizeXZ;
    final int cellWidth;
    final int cellHeight;
    boolean interpolating;
    private Int1088 cellStartBlockX = Int1088.ZERO;
    int cellStartBlockY;
    private Int1088 cellStartBlockZ = Int1088.ZERO;
    private final Int1088 originX, originZ;
    // Chunk-confined identities survive arithmetic-cache eviction between slices/Y layers.
    private final Int1088[] cellStartsX, cellStartsZ;
    private final Int1088[] noiseBlocksX, noiseBlocksZ;
    private final long[] absoluteX = new long[Int1088.LIMBS];
    private final long[] absoluteZ = new long[Int1088.LIMBS];
    private final long[] cellX = new long[Int1088.LIMBS];
    private final long[] cellZ = new long[Int1088.LIMBS];
    private final long[] localOffset = new long[1];
    private Int1088 cachedCellX, cachedCellZ;
    private long cachedOffsetX, cachedOffsetZ;
    private int absoluteXLength = 1, absoluteZLength = 1;
    private Int1088 interpolatedX, interpolatedZ, interpolatedCellX, interpolatedCellZ;
    private long interpolatedOffsetX, interpolatedOffsetZ;
    long inCellX;
    int inCellY;
    long inCellZ;

    public static NoiseChunk forChunk(ChunkAccess pChunk, RandomState pState, DensityFunctions.BeardifierOrMarker pBeardifierOrMarker, NoiseGeneratorSettings pNoiseGeneratorSettings, Aquifer.FluidPicker pFluidPicke, Blender pBlender) {
        NoiseSettings noisesettings = pNoiseGeneratorSettings.noiseSettings().clampToHeightAccessor(pChunk);
        ChunkPos chunkpos = pChunk.getPos();
        int i = 16 / noisesettings.getCellWidth();
        // Retain every limb through the density context and noise lattice.
        return new NoiseChunk(i, pState, chunkpos.getMinBlockX(), chunkpos.getMinBlockZ(), noisesettings, pBeardifierOrMarker, pNoiseGeneratorSettings, pFluidPicke, pBlender);
    }

    public NoiseChunk(
            int p_224343_, RandomState p_224344_, long p_224345_, long p_224346_, NoiseSettings p_224347_, DensityFunctions.BeardifierOrMarker p_224348_, NoiseGeneratorSettings p_224349_, Aquifer.FluidPicker p_224350_, Blender p_224351_) {
        this(p_224343_, p_224344_, Int1088.fromLong(p_224345_), Int1088.fromLong(p_224346_), p_224347_, p_224348_, p_224349_, p_224350_, p_224351_);
    }

    public NoiseChunk(int p_224343_, RandomState p_224344_, Int1088 x, Int1088 z, NoiseSettings p_224347_, DensityFunctions.BeardifierOrMarker p_224348_, NoiseGeneratorSettings p_224349_, Aquifer.FluidPicker p_224350_, Blender p_224351_) {
        this.state = p_224344_;
        this.fluidPicker = p_224350_;
        this.enableAquifer = p_224349_.isAquifersEnabled();
        this.originX = x;
        this.originZ = z;
        this.noiseSettings = p_224347_;
        this.cellWidth = p_224347_.getCellWidth();
        this.cellHeight = p_224347_.getCellHeight();
        this.cellCountXZ = p_224343_;
        this.cellStartsX = new Int1088[p_224343_ + 1];
        this.cellStartsZ = new Int1088[p_224343_ + 1];
        this.cellCountY = Mth.intFloorDiv(p_224347_.height(), this.cellHeight);
        this.cellNoiseMinY = Mth.intFloorDiv(p_224347_.minY(), this.cellHeight);
        this.firstNoiseX = x.shiftRight(2);
        this.firstNoiseZ = z.shiftRight(2);
        this.noiseSizeXZ = QuartPos.fromBlock(p_224343_ * this.cellWidth);
        this.noiseBlocksX = new Int1088[this.noiseSizeXZ + 1];
        this.noiseBlocksZ = new Int1088[this.noiseSizeXZ + 1];
        for (int offset = 0; offset <= this.noiseSizeXZ; ++offset) {
            this.noiseBlocksX[offset] = WorldBounds.addBlockOffset(this.firstNoiseX, offset).shiftLeftSaturated(2);
            this.noiseBlocksZ[offset] = WorldBounds.addBlockOffset(this.firstNoiseZ, offset).shiftLeftSaturated(2);
        }
        this.blender = p_224351_;
        this.beardifier = p_224348_;
        if (this.blender == Blender.empty() || p_224344_.terrain.caves == null) {
            this.blendAlpha = this.blendOffset = null;
        } else {
            this.blendAlpha = new FlatCache(new BlendAlpha(), false);
            this.blendOffset = new FlatCache(new BlendOffset(), false);
            for (int i = 0; i <= this.noiseSizeXZ; ++i) {
                for (int j = 0; j <= this.noiseSizeXZ; ++j) {
                    Blender.BlendingOutput output = this.blender.blendOffsetAndFactor(this.noiseBlocksX[i], this.noiseBlocksZ[j]);
                    this.blendAlpha.values[i][j] = output.alpha();
                    this.blendOffset.values[i][j] = output.blendingOffset();
                }
            }
        }
        this.kernel = p_224344_.terrain;
        this.columns = kernel.new Columns(this);
        this.initialDensityNoJaggedness = this.columns.initial;
        NoiseRouter router = p_224344_.router();
        this.ore = p_224349_.oreVeinsEnabled() ? OreVeinifier.create(this, router.veinToggle(), router.veinRidged(), router.veinGap(), p_224344_.oreRandom()) : null;
    }

    TerrainSlices terrainSlices() { return this.slices; }

    boolean hasNoBeardifier() {
        return this.beardifier == DensityFunctions.BeardifierMarker.INSTANCE
                || this.beardifier instanceof Beardifier beardifier && beardifier.isEmpty();
    }

    boolean hasNoBlending() { return this.blender == Blender.empty(); }

    boolean hasOreVeins() { return this.ore != null; }

    int fluidCeiling() {
        return this.enableAquifer ? ((Aquifer.NoiseBasedAquifer) this.aquifer()).fluidCeiling(this.kernel.seaLevel) : this.kernel.seaLevel;
    }

    int terrainCellKind() { return this.slices == null ? TerrainSlices.CELL_NONE : this.slices.cellKind(); }

    DensityFunction alpha() { return blendAlpha == null ? DensityFunctions.blendAlpha() : blendAlpha; }
    DensityFunction offset() { return blendOffset == null ? DensityFunctions.blendOffset() : blendOffset; }

    protected Climate.Sampler cachedClimateSampler(NoiseRouter router, List<Climate.ParameterPoint> points) {
        return columns.sampler(points);
    }

    @Nullable
    protected BlockState getInterpolatedState() {
        if (!this.interpolating) throw new IllegalStateException("Sampling outside interpolation loop");
        return this.sampleBlock(this.aquifer());
    }

    @Nullable
    BlockState sampleBlock(Aquifer aquifer) {
        double density = slices == null ? 0 : slices.density((int) inCellX, inCellY, (int) inCellZ);
        BlockState state = aquifer.computeSubstance(this, density + beardifier.compute(this));
        return state == null && ore != null ? ore.calculate(this) : state;
    }

    private void updateAbsoluteX() {
        if (this.cachedCellX != this.cellStartBlockX || this.cachedOffsetX != this.inCellX) {
            if (this.cachedCellX != this.cellStartBlockX) {
                for (int i = 0; i < this.cellStartBlockX.limbCount(); ++i) this.cellX[i] = this.cellStartBlockX.limb(i);
            }
            this.localOffset[0] = this.inCellX;
            this.absoluteXLength = Int1088Math.addSaturated(this.cellX, 0, this.cellStartBlockX.limbCount(), this.localOffset, 0, 1, this.absoluteX, 0);
            this.cachedCellX = this.cellStartBlockX;
            this.cachedOffsetX = this.inCellX;
        }
    }

    public int blockY() {
        return this.cellStartBlockY + this.inCellY;
    }

    Int1088 latticeX() { return cellStartBlockX; }
    Int1088 latticeZ() { return cellStartBlockZ; }

    private void updateAbsoluteZ() {
        if (this.cachedCellZ != this.cellStartBlockZ || this.cachedOffsetZ != this.inCellZ) {
            if (this.cachedCellZ != this.cellStartBlockZ) {
                for (int i = 0; i < this.cellStartBlockZ.limbCount(); ++i) this.cellZ[i] = this.cellStartBlockZ.limb(i);
            }
            this.localOffset[0] = this.inCellZ;
            this.absoluteZLength = Int1088Math.addSaturated(this.cellZ, 0, this.cellStartBlockZ.limbCount(), this.localOffset, 0, 1, this.absoluteZ, 0);
            this.cachedCellZ = this.cellStartBlockZ;
            this.cachedOffsetZ = this.inCellZ;
        }
    }

    public int blockXLimbCount() {
        Int1088 x = this.interpolatedBlockX();
        if (x != null) return x.limbCount();
        updateAbsoluteX();
        return this.absoluteXLength;
    }

    public long blockXLimb(int index) {
        Int1088 x = this.interpolatedBlockX();
        if (x != null) return index < x.limbCount() ? x.limb(index) : x.limb(x.limbCount() - 1) >> 63;
        updateAbsoluteX();
        return index < this.absoluteXLength ? this.absoluteX[index] : this.absoluteX[this.absoluteXLength - 1] >> 63;
    }

    public int blockZLimbCount() {
        Int1088 z = this.interpolatedBlockZ();
        if (z != null) return z.limbCount();
        updateAbsoluteZ();
        return this.absoluteZLength;
    }

    public long blockZLimb(int index) {
        Int1088 z = this.interpolatedBlockZ();
        if (z != null) return index < z.limbCount() ? z.limb(index) : z.limb(z.limbCount() - 1) >> 63;
        updateAbsoluteZ();
        return index < this.absoluteZLength ? this.absoluteZ[index] : this.absoluteZ[this.absoluteZLength - 1] >> 63;
    }

    private void setCellX(long offset) {
        if (offset >= 0 && offset < this.cellStartsX.length) {
            Int1088 cached = this.cellStartsX[(int) offset];
            if (cached != null) {
                this.cellStartBlockX = cached;
                return;
            }
        }
        long local = offset * this.cellWidth - (this.originX.limb(0) & (this.cellWidth - 1));
        this.cellStartBlockX = WorldBounds.addBlockOffset(this.originX, local);
        if (offset >= 0 && offset < this.cellStartsX.length) this.cellStartsX[(int) offset] = this.cellStartBlockX;
    }

    private void setCellZ(long offset) {
        if (offset >= 0 && offset < this.cellStartsZ.length) {
            Int1088 cached = this.cellStartsZ[(int) offset];
            if (cached != null) {
                this.cellStartBlockZ = cached;
                return;
            }
        }
        long local = offset * this.cellWidth - (this.originZ.limb(0) & (this.cellWidth - 1));
        this.cellStartBlockZ = WorldBounds.addBlockOffset(this.originZ, local);
        if (offset >= 0 && offset < this.cellStartsZ.length) this.cellStartsZ[(int) offset] = this.cellStartBlockZ;
    }

    public int preliminarySurfaceLevel(long pX, long pZ) {
        long i = QuartPos.toBlock(QuartPos.fromBlock(pX));
        long j = QuartPos.toBlock(QuartPos.fromBlock(pZ));
        if (FarlandsMode.usesPreciseCoordinates()) {
            this.preliminarySurfaceContext.set(i, j);
            return this.preliminarySurfaceLevel(this.exactPreliminarySurfaceLevel);
        }
        // Preserve the legacy cache AND sampling domain, not world chunk identity.
        long min = Long.MIN_VALUE >> 4;
        long max = Long.MAX_VALUE >> 4;
        this.preliminarySurfaceContext.set(Math.max(min, Math.min(max, i)), Math.max(min, Math.min(max, j)));
        return this.preliminarySurfaceLevel(this.preliminarySurfaceLevel);
    }

    public int preliminarySurfaceLevel(Int1088 x, Int1088 z) {
        if (x.fitsLong() && z.fitsLong()) return preliminarySurfaceLevel(x.limb(0), z.limb(0));
        this.preliminarySurfaceContext.setQuart(x, z);
        return this.preliminarySurfaceLevel(this.exactPreliminarySurfaceLevel);
    }

    private int preliminarySurfaceLevel(PreliminarySurfaceLevelCache cache) {
        long cached = cache.get(this.preliminarySurfaceContext);
        if (cached != PreliminarySurfaceLevelCache.MISS) return (int) cached;
        int result = Integer.MAX_VALUE;
        int min = this.noiseSettings.minY();
        for (int y = min + this.noiseSettings.height(); y >= min; y -= this.cellHeight) {
            this.preliminarySurfaceContext.y = y;
            if (this.initialDensityNoJaggedness.compute(this.preliminarySurfaceContext) > 0.390625D) {
                result = y;
                break;
            }
        }
        cache.put(this.preliminarySurfaceContext, result);
        return result;
    }

    public Blender getBlender() {
        return this.blender;
    }

    private void fillSlice(boolean pIsSlice0, int offset) {
        this.setCellX(offset);
        this.inCellX = 0;

        for (int i = 0; i < this.cellCountXZ + 1; ++i) {
            this.setCellZ(i);
            this.inCellZ = 0;
            if (slices != null) slices.fill(this, pIsSlice0, i);
        }
    }

    public void initializeForFirstCellX() {
        if (this.interpolating) {
            throw new IllegalStateException("Starting interpolation twice");
        } else {
            this.interpolating = true;
            try {
                this.slices = this.kernel.base == null ? null : new TerrainSlices(this, this.kernel, this.columns);
                this.fillSlice(true, 0);
            } catch (RuntimeException | Error failure) {
                this.stopInterpolation();
                throw failure;
            }
        }
    }

    public void advanceCellX(int pIncrement) {
        this.fillSlice(false, pIncrement + 1);
        this.setCellX(pIncrement);
    }

    public NoiseChunk forIndex(int pArrayIndex) {
        int i = Math.floorMod(pArrayIndex, this.cellWidth);
        int j = Math.floorDiv(pArrayIndex, this.cellWidth);
        int k = Math.floorMod(j, this.cellWidth);
        int l = this.cellHeight - 1 - Math.floorDiv(j, this.cellWidth);
        this.inCellX = k;
        this.inCellY = l;
        this.inCellZ = i;
        return this;
    }

    public void fillAllDirectly(double[] pValues, DensityFunction pFunction) {
        int index = 0;

        for (int i = this.cellHeight - 1; i >= 0; --i) {
            this.inCellY = i;

            for (int j = 0; j < this.cellWidth; ++j) {
                this.inCellX = j;

                for (int k = 0; k < this.cellWidth; ++k) {
                    this.inCellZ = k;
                    pValues[index++] = pFunction.compute(this);
                }
            }
        }
    }

    public void selectCellYZ(int pY, int pZ) {
        this.cellStartBlockY = (pY + this.cellNoiseMinY) * this.cellHeight;
        this.setCellZ(pZ);
        if (slices != null) slices.select(pY, pZ);
    }

    public void updateForY(int p_209192_, double p_209193_) {
        this.inCellY = p_209192_ - this.cellStartBlockY;
        if (slices != null) slices.oreY(p_209193_);
    }

    public void updateForX(long p_209231_, double p_209232_) {
        this.updateForX(Int1088.fromLong(p_209231_), p_209232_);
    }

    public void updateForX(Int1088 x, double p_209232_) {
        this.updateForLocalX(x, WorldBounds.signedDifferenceAsLong(x, this.cellStartBlockX), p_209232_);
    }

    /** Caller supplies the exact cell-local offset already known by the fill loop. */
    void updateForLocalX(Int1088 x, long offset, double fraction) {
        this.inCellX = offset;
        this.interpolatedX = x;
        this.interpolatedCellX = this.cellStartBlockX;
        this.interpolatedOffsetX = this.inCellX;
        if (slices != null) slices.oreX(fraction);
    }

    public void updateForZ(long p_209242_, double p_209243_) {
        this.updateForZ(Int1088.fromLong(p_209242_), p_209243_);
    }

    public void updateForZ(Int1088 z, double p_209243_) {
        this.updateForLocalZ(z, WorldBounds.signedDifferenceAsLong(z, this.cellStartBlockZ), p_209243_);
    }

    /** Caller supplies the exact cell-local offset already known by the fill loop. */
    void updateForLocalZ(Int1088 z, long offset, double fraction) {
        this.inCellZ = offset;
        this.interpolatedZ = z;
        this.interpolatedCellZ = this.cellStartBlockZ;
        this.interpolatedOffsetZ = this.inCellZ;
        if (slices != null) slices.oreZ(fraction);
    }

    // These are the exact positions supplied by the block-fill loop, not a
    // low-word guess. Array/slice sampling may change either the cell or its
    // local offset, so both must still match before reusing a position.
    @Nullable
    Int1088 interpolatedBlockX() {
        return this.interpolatedCellX == this.cellStartBlockX && this.interpolatedOffsetX == this.inCellX && this.inCellX >= -WorldBounds.MAX_SAFE_LOCAL_SPAN && this.inCellX <= WorldBounds.MAX_SAFE_LOCAL_SPAN ? this.interpolatedX : null;
    }

    @Nullable
    Int1088 interpolatedBlockZ() {
        return this.interpolatedCellZ == this.cellStartBlockZ && this.interpolatedOffsetZ == this.inCellZ && this.inCellZ >= -WorldBounds.MAX_SAFE_LOCAL_SPAN && this.inCellZ <= WorldBounds.MAX_SAFE_LOCAL_SPAN ? this.interpolatedZ : null;
    }

    public void stopInterpolation() {
        if (!this.interpolating) {
            throw new IllegalStateException("Stopping inactive interpolation");
        } else {
            this.interpolating = false;
            if (this.slices != null) this.slices.recycle();
            this.slices = null;
        }
    }

    public void swapSlices() {
        if (slices != null) slices.swap();
    }

    public Aquifer aquifer() {
        if (this.aquifer == null) {
            this.aquifer = this.enableAquifer
                    ? Aquifer.create(this, new ChunkPos(originX.shiftRight(4), originZ.shiftRight(4)), state.router(), columns, state.aquiferRandom(), noiseSettings.minY(), noiseSettings.height(), fluidPicker)
                    : Aquifer.createDisabled(fluidPicker);
        }
        return this.aquifer;
    }

    protected int cellWidth() {
        return this.cellWidth;
    }

    protected int cellHeight() {
        return this.cellHeight;
    }

    Blender.BlendingOutput getOrComputeBlendingOutput(Int1088 pChunkX, Int1088 pChunkZ) {
        Int1088 x = WorldBounds.clampChunk(pChunkX);
        Int1088 z = WorldBounds.clampChunk(pChunkZ);
        if (x.equals(this.lastBlendingDataX) && z.equals(this.lastBlendingDataZ)) {
            return this.lastBlendingOutput;
        } else {
            this.lastBlendingDataX = x;
            this.lastBlendingDataZ = z;
            Blender.BlendingOutput blender$blendingoutput = this.blender.blendOffsetAndFactor(pChunkX, pChunkZ);
            this.lastBlendingOutput = blender$blendingoutput;
            return blender$blendingoutput;
        }
    }

    protected DensityFunction wrap(DensityFunction function) {
        if (function instanceof DensityFunctions.Marker m) {
            return switch (m.type()) {
                case FlatCache -> new FlatCache(m.wrapped(), true);
                case Cache2D -> new Cache2D(m.wrapped());
                default -> throw new IllegalArgumentException("Unsupported external density cache: " + m.type());
            };
        }
        return function;
    }

    class BlendAlpha implements NoiseChunk.NoiseChunkDensityFunction {
        public DensityFunction wrapped() {
            return DensityFunctions.BlendAlpha.INSTANCE;
        }

        public DensityFunction mapAll(DensityFunction.Visitor p_224365_) {
            return this.wrapped().mapAll(p_224365_);
        }

        public double compute(DensityFunction.FunctionContext p_209264_) {
            return NoiseChunk.this.getOrComputeBlendingOutput(contextCoordinate(p_209264_, true), contextCoordinate(p_209264_, false)).alpha();
        }

        public void fillArray(double[] p_209266_, DensityFunction.ContextProvider p_209267_) {
            p_209267_.fillAllDirectly(p_209266_, this);
        }

        public double minValue() {
            return 0.0D;
        }

        public double maxValue() {
            return 1.0D;
        }

        public KeyDispatchDataCodec<? extends DensityFunction> codec() {
            return DensityFunctions.BlendAlpha.CODEC;
        }
    }

    class BlendOffset implements NoiseChunk.NoiseChunkDensityFunction {
        public DensityFunction wrapped() {
            return DensityFunctions.BlendOffset.INSTANCE;
        }

        public DensityFunction mapAll(DensityFunction.Visitor p_224368_) {
            return this.wrapped().mapAll(p_224368_);
        }

        public double compute(DensityFunction.FunctionContext p_209276_) {
            return NoiseChunk.this.getOrComputeBlendingOutput(contextCoordinate(p_209276_, true), contextCoordinate(p_209276_, false)).blendingOffset();
        }

        public void fillArray(double[] p_209278_, DensityFunction.ContextProvider p_209279_) {
            p_209279_.fillAllDirectly(p_209278_, this);
        }

        public double minValue() {
            return Double.NEGATIVE_INFINITY;
        }

        public double maxValue() {
            return Double.POSITIVE_INFINITY;
        }

        public KeyDispatchDataCodec<? extends DensityFunction> codec() {
            return DensityFunctions.BlendOffset.CODEC;
        }
    }

    @FunctionalInterface
    public interface BlockStateFiller {
        @Nullable
        BlockState calculate(DensityFunction.FunctionContext pContext);
    }

    private static Int1088 contextCoordinate(DensityFunction.FunctionContext context, boolean x) {
        return ContextCoordinates.copy(context, x);
    }

    private static boolean matchesUpperLimbs(long[] upper, int offset, int length, DensityFunction.FunctionContext context, boolean x) {
        for (int i = 1; i < length; ++i) {
            if (upper[offset + i - 1] != (x ? context.blockXLimb(i) : context.blockZLimb(i))) return false;
        }
        return true;
    }

    static class Cache2D implements DensityFunctions.MarkerOrMarked, NoiseChunk.NoiseChunkDensityFunction {
        private static final int UPPER_LIMBS = Int1088.LIMBS - 1;
        private final DensityFunction function;
        private long lastX, lastZ;
        private long lastExactX, lastExactZ;
        private long[] lastExactUpper;
        private int lastExactXLength, lastExactZLength;
        private boolean hasLastPos2D;
        private double lastExactValue;
        private double lastValue;

        Cache2D(DensityFunction pFunction) {
            this.function = pFunction;
        }

        public double compute(DensityFunction.FunctionContext pContext) {
            long i = pContext.blockXLow();
            long j = pContext.blockZLow();
            if (FarlandsMode.usesPreciseCoordinates() || !pContext.blockXFitsLong() || !pContext.blockZFitsLong()) {
                int xl = pContext.blockXLimbCount(), zl = pContext.blockZLimbCount();
                long[] upper = this.lastExactUpper;
                if (i != this.lastExactX || j != this.lastExactZ || xl != this.lastExactXLength || zl != this.lastExactZLength
                        || !matchesUpperLimbs(upper, 0, xl, pContext, true) || !matchesUpperLimbs(upper, UPPER_LIMBS, zl, pContext, false)) {
                    this.lastExactX = i;
                    this.lastExactZ = j;
                    this.lastExactXLength = xl;
                    this.lastExactZLength = zl;
                    if (xl > 1 || zl > 1) {
                        if (upper == null) this.lastExactUpper = upper = new long[2 * UPPER_LIMBS];
                        for (int limb = 1; limb < xl; ++limb) upper[limb - 1] = pContext.blockXLimb(limb);
                        for (int limb = 1; limb < zl; ++limb) upper[UPPER_LIMBS + limb - 1] = pContext.blockZLimb(limb);
                    }
                    this.lastExactValue = this.function.compute(pContext);
                }
                return this.lastExactValue;
            }
            long x = Math.max(Long.MIN_VALUE >> 4, Math.min(Long.MAX_VALUE >> 4, i));
            long z = Math.max(Long.MIN_VALUE >> 4, Math.min(Long.MAX_VALUE >> 4, j));
            if (this.hasLastPos2D && x == this.lastX && z == this.lastZ) {
                return this.lastValue;
            } else {
                this.hasLastPos2D = true;
                this.lastX = x;
                this.lastZ = z;
                double d0 = this.function.compute(pContext);
                this.lastValue = d0;
                return d0;
            }
        }

        public void fillArray(double[] pArray, DensityFunction.ContextProvider pContextProvider) {
            this.function.fillArray(pArray, pContextProvider);
        }

        public DensityFunction wrapped() {
            return this.function;
        }

        public DensityFunctions.Marker.Type type() {
            return DensityFunctions.Marker.Type.Cache2D;
        }
    }

    class FlatCache implements DensityFunctions.MarkerOrMarked, NoiseChunk.NoiseChunkDensityFunction {
        private final DensityFunction noiseFiller;
        final double[][] values;

        FlatCache(DensityFunction p_209330_, boolean p_209331_) {
            this.noiseFiller = p_209330_;
            this.values = new double[NoiseChunk.this.noiseSizeXZ + 1][NoiseChunk.this.noiseSizeXZ + 1];
            if (p_209331_) {
                for (int i = 0; i <= NoiseChunk.this.noiseSizeXZ; ++i) {
                    Int1088 k = NoiseChunk.this.noiseBlocksX[i];

                    for (int l = 0; l <= NoiseChunk.this.noiseSizeXZ; ++l) {
                        Int1088 j1 = NoiseChunk.this.noiseBlocksZ[l];
                        this.values[i][l] = p_209330_.compute(new DensityFunction.SinglePointContext(k, 0, j1));
                    }
                }
            }
        }

        public double compute(DensityFunction.FunctionContext p_209333_) {
            long k = this.quartOffset(p_209333_, true);
            long l = this.quartOffset(p_209333_, false);
            int i1 = this.values.length;
            return k >= 0 && l >= 0 && k < i1 && l < i1 ? this.values[(int) k][(int) l] : this.noiseFiller.compute(p_209333_);
        }

        private long quartOffset(DensityFunction.FunctionContext context, boolean x) {
            Int1088 first = x ? NoiseChunk.this.firstNoiseX : NoiseChunk.this.firstNoiseZ;
            if ((x ? context.blockXFitsLong() : context.blockZFitsLong()) && (x ? NoiseChunk.this.originX : NoiseChunk.this.originZ).fitsLong()) {
                long quart = (x ? context.blockXLow() : context.blockZLow()) >> 2;
                // Both block coordinates fit long: their quart difference fits in 63 bits.
                return quart - first.limb(0);
            }
            return wideQuartOffset(context, x);
        }

        private long wideQuartOffset(DensityFunction.FunctionContext context, boolean x) {
            Int1088[] blocks = x ? NoiseChunk.this.noiseBlocksX : NoiseChunk.this.noiseBlocksZ;
            long start = blocks[0].lowLimb();
            long low = (x ? context.blockXLow() : context.blockZLow()) & ~3L;
            long offset = (low - start) >>> 2;
            if (offset >= blocks.length) return -1;

            // The low word selects a candidate, not a hit. Verify the exact
            // address, including grids that carry or saturate at MAX.
            Int1088 expected = blocks[(int) offset];
            if ((expected.lowLimb() & ~3L) != low) return -1;
            int length = x ? context.blockXLimbCount() : context.blockZLimbCount();
            int end = Math.max(length, expected.limbCount());
            long sign = 0L;
            for (int i = 1; i < end; ++i) {
                long word = i < length ? (x ? context.blockXLimb(i) : context.blockZLimb(i))
                        : (length == 1 ? low >> 63 : sign);
                if (word != expected.limb(i)) return -1;
                sign = word >> 63;
            }
            return offset;
        }

        public void fillArray(double[] p_209335_, DensityFunction.ContextProvider p_209336_) {
            p_209336_.fillAllDirectly(p_209335_, this);
        }

        public DensityFunction wrapped() {
            return this.noiseFiller;
        }

        public DensityFunctions.Marker.Type type() {
            return DensityFunctions.Marker.Type.FlatCache;
        }
    }

    interface NoiseChunkDensityFunction extends DensityFunction {
        DensityFunction wrapped();

        default double minValue() {
            return this.wrapped().minValue();
        }

        default double maxValue() {
            return this.wrapped().maxValue();
        }
    }
}
