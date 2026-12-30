package net.minecraft.world.level.levelgen;

import com.google.common.collect.ImmutableList;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Int1088;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.placement.CaveSurface;
import net.minecraft.world.level.levelgen.synth.GenerationPolicy;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

public class SurfaceRules {
    public static final SurfaceRules.ConditionSource ON_FLOOR = stoneDepthCheck(0, false, CaveSurface.FLOOR);
    public static final SurfaceRules.ConditionSource UNDER_FLOOR = stoneDepthCheck(0, true, CaveSurface.FLOOR);
    public static final SurfaceRules.ConditionSource DEEP_UNDER_FLOOR = stoneDepthCheck(0, true, 6, CaveSurface.FLOOR);
    public static final SurfaceRules.ConditionSource VERY_DEEP_UNDER_FLOOR = stoneDepthCheck(0, true, 30, CaveSurface.FLOOR);
    public static final SurfaceRules.ConditionSource ON_CEILING = stoneDepthCheck(0, false, CaveSurface.CEILING);
    public static final SurfaceRules.ConditionSource UNDER_CEILING = stoneDepthCheck(0, true, CaveSurface.CEILING);

    public static SurfaceRules.ConditionSource stoneDepthCheck(int pOffset, boolean pAddSurfaceDepth, CaveSurface pSurfaceType) {
        return new SurfaceRules.StoneDepthCheck(pOffset, pAddSurfaceDepth, 0, pSurfaceType);
    }

    public static SurfaceRules.ConditionSource stoneDepthCheck(int pOffset, boolean pAddSurfaceDepth, int pSecondaryDepthRange, CaveSurface pSurfaceType) {
        return new SurfaceRules.StoneDepthCheck(pOffset, pAddSurfaceDepth, pSecondaryDepthRange, pSurfaceType);
    }

    public static SurfaceRules.ConditionSource not(SurfaceRules.ConditionSource pTarget) {
        return new SurfaceRules.NotConditionSource(pTarget);
    }

    public static SurfaceRules.ConditionSource yBlockCheck(VerticalAnchor pAnchor, int pSurfaceDepthMultiplier) {
        return new SurfaceRules.YConditionSource(pAnchor, pSurfaceDepthMultiplier, false);
    }

    public static SurfaceRules.ConditionSource yStartCheck(VerticalAnchor pAnchor, int pSurfaceDepthMultiplier) {
        return new SurfaceRules.YConditionSource(pAnchor, pSurfaceDepthMultiplier, true);
    }

    public static SurfaceRules.ConditionSource waterBlockCheck(int pOffset, int pSurfaceDepthMultiplier) {
        return new SurfaceRules.WaterConditionSource(pOffset, pSurfaceDepthMultiplier, false);
    }

    public static SurfaceRules.ConditionSource waterStartCheck(int pOffset, int pSurfaceDepthMultiplier) {
        return new SurfaceRules.WaterConditionSource(pOffset, pSurfaceDepthMultiplier, true);
    }

    @SafeVarargs
    public static SurfaceRules.ConditionSource isBiome(ResourceKey<Biome>... pBiomes) {
        return isBiome(List.of(pBiomes));
    }

    private static SurfaceRules.BiomeConditionSource isBiome(List<ResourceKey<Biome>> pBiomes) {
        return new SurfaceRules.BiomeConditionSource(pBiomes);
    }

    public static SurfaceRules.ConditionSource noiseCondition(ResourceKey<NormalNoise.NoiseParameters> pNoise, double pMinThreshold) {
        return noiseCondition(pNoise, pMinThreshold, Double.MAX_VALUE);
    }

    public static SurfaceRules.ConditionSource noiseCondition(ResourceKey<NormalNoise.NoiseParameters> pNoise, double pMinThreshold, double pMaxThreshold) {
        return new SurfaceRules.NoiseThresholdConditionSource(pNoise, pMinThreshold, pMaxThreshold);
    }

    public static SurfaceRules.ConditionSource verticalGradient(String pRandomName, VerticalAnchor pTrueAtAndBelow, VerticalAnchor pFalseAtAndAbove) {
        return new SurfaceRules.VerticalGradientConditionSource(new ResourceLocation(pRandomName), pTrueAtAndBelow, pFalseAtAndAbove);
    }

    public static SurfaceRules.ConditionSource steep() {
        return SurfaceRules.Steep.INSTANCE;
    }

    public static SurfaceRules.ConditionSource hole() {
        return SurfaceRules.Hole.INSTANCE;
    }

    public static SurfaceRules.ConditionSource abovePreliminarySurface() {
        return SurfaceRules.AbovePreliminarySurface.INSTANCE;
    }

    public static SurfaceRules.ConditionSource temperature() {
        return SurfaceRules.Temperature.INSTANCE;
    }

    public static SurfaceRules.RuleSource ifTrue(SurfaceRules.ConditionSource pIfTrue, SurfaceRules.RuleSource pThenRun) {
        return new SurfaceRules.TestRuleSource(pIfTrue, pThenRun);
    }

    public static SurfaceRules.RuleSource sequence(SurfaceRules.RuleSource... pRules) {
        if (pRules.length == 0) {
            throw new IllegalArgumentException("Need at least 1 rule for a sequence");
        } else {
            return new SurfaceRules.SequenceRuleSource(Arrays.asList(pRules));
        }
    }

    public static SurfaceRules.RuleSource state(BlockState pResultState) {
        return new SurfaceRules.BlockRuleSource(pResultState);
    }

    public static SurfaceRules.RuleSource bandlands() {
        return SurfaceRules.Bandlands.INSTANCE;
    }

    static <A> Codec<? extends A> register(Registry<Codec<? extends A>> p_224604_, String p_224605_, KeyDispatchDataCodec<? extends A> p_224606_) {
        return Registry.register(p_224604_, p_224605_, p_224606_.codec());
    }

    static enum AbovePreliminarySurface implements SurfaceRules.ConditionSource {
        INSTANCE;

        static final KeyDispatchDataCodec<SurfaceRules.AbovePreliminarySurface> CODEC = KeyDispatchDataCodec.of(MapCodec.unit(INSTANCE));

        public KeyDispatchDataCodec<? extends SurfaceRules.ConditionSource> codec() {
            return CODEC;
        }

        public SurfaceRules.Condition apply(SurfaceRules.Context p_189437_) {
            return p_189437_.abovePreliminarySurface;
        }
    }

    static enum Bandlands implements SurfaceRules.RuleSource {
        INSTANCE;

        static final KeyDispatchDataCodec<SurfaceRules.Bandlands> CODEC = KeyDispatchDataCodec.of(MapCodec.unit(INSTANCE));

        public KeyDispatchDataCodec<? extends SurfaceRules.RuleSource> codec() {
            return CODEC;
        }

        public SurfaceRules.SurfaceRule apply(final SurfaceRules.Context p_189482_) {
            return (x, y, z) -> p_189482_.system.getBand(x, y, z);
        }
    }

    static final class BiomeConditionSource implements SurfaceRules.ConditionSource {
        static final KeyDispatchDataCodec<SurfaceRules.BiomeConditionSource> CODEC =
                KeyDispatchDataCodec.of(
                        ResourceKey.codec(Registry.BIOME_REGISTRY)
                                .listOf()
                                .fieldOf("biome_is")
                                .xmap(
                                        SurfaceRules::isBiome,
                                        p_204620_ -> {
                                            return p_204620_.biomes;
                                        }));
        private final List<ResourceKey<Biome>> biomes;
        final Predicate<ResourceKey<Biome>> biomeNameTest;

        BiomeConditionSource(List<ResourceKey<Biome>> pBiomes) {
            this.biomes = pBiomes;
            this.biomeNameTest = Set.copyOf(pBiomes)::contains;
        }

        public KeyDispatchDataCodec<? extends SurfaceRules.ConditionSource> codec() {
            return CODEC;
        }

        public SurfaceRules.Condition apply(final SurfaceRules.Context p_189496_) {
            class BiomeCondition extends SurfaceRules.LazyYCondition {
                BiomeCondition() {
                    super(p_189496_);
                }

                protected boolean compute() {
                    return this.context.getBiome().is(BiomeConditionSource.this.biomeNameTest);
                }
            }

            return new BiomeCondition();
        }

        public boolean equals(Object pOther) {
            if (this == pOther) {
                return true;
            } else if (pOther instanceof SurfaceRules.BiomeConditionSource) {
                SurfaceRules.BiomeConditionSource surfacerules$biomeconditionsource = (SurfaceRules.BiomeConditionSource) pOther;
                return this.biomes.equals(surfacerules$biomeconditionsource.biomes);
            } else {
                return false;
            }
        }

        public int hashCode() {
            return this.biomes.hashCode();
        }

        public String toString() {
            return "BiomeConditionSource[biomes=" + this.biomes + "]";
        }
    }

    static record BlockRuleSource(BlockState resultState, SurfaceRules.StateRule rule) implements SurfaceRules.RuleSource {
        static final KeyDispatchDataCodec<SurfaceRules.BlockRuleSource> CODEC = KeyDispatchDataCodec.of(BlockState.CODEC.xmap(SurfaceRules.BlockRuleSource::new, SurfaceRules.BlockRuleSource::resultState).fieldOf("result_state"));

        BlockRuleSource(BlockState p_189517_) {
            this(p_189517_, new SurfaceRules.StateRule(p_189517_));
        }

        public KeyDispatchDataCodec<? extends SurfaceRules.RuleSource> codec() {
            return CODEC;
        }

        public SurfaceRules.SurfaceRule apply(SurfaceRules.Context p_189523_) {
            return this.rule;
        }
    }

    interface Condition {
        boolean test();
    }

    public interface ConditionSource extends Function<SurfaceRules.Context, SurfaceRules.Condition> {
        Codec<SurfaceRules.ConditionSource> CODEC =
                Registry.CONDITION
                        .byNameCodec()
                        .dispatch(
                                p_224613_ -> {
                                    return p_224613_.codec().codec();
                                },
                                Function.identity());

        static Codec<? extends SurfaceRules.ConditionSource> bootstrap(Registry<Codec<? extends SurfaceRules.ConditionSource>> pRegistry) {
            SurfaceRules.register(pRegistry, "biome", SurfaceRules.BiomeConditionSource.CODEC);
            SurfaceRules.register(pRegistry, "noise_threshold", SurfaceRules.NoiseThresholdConditionSource.CODEC);
            SurfaceRules.register(pRegistry, "vertical_gradient", SurfaceRules.VerticalGradientConditionSource.CODEC);
            SurfaceRules.register(pRegistry, "y_above", SurfaceRules.YConditionSource.CODEC);
            SurfaceRules.register(pRegistry, "water", SurfaceRules.WaterConditionSource.CODEC);
            SurfaceRules.register(pRegistry, "temperature", SurfaceRules.Temperature.CODEC);
            SurfaceRules.register(pRegistry, "steep", SurfaceRules.Steep.CODEC);
            SurfaceRules.register(pRegistry, "not", SurfaceRules.NotConditionSource.CODEC);
            SurfaceRules.register(pRegistry, "hole", SurfaceRules.Hole.CODEC);
            SurfaceRules.register(pRegistry, "above_preliminary_surface", SurfaceRules.AbovePreliminarySurface.CODEC);
            return SurfaceRules.register(pRegistry, "stone_depth", SurfaceRules.StoneDepthCheck.CODEC);
        }

        KeyDispatchDataCodec<? extends SurfaceRules.ConditionSource> codec();
    }

    protected static final class Context {
        private static final int HOW_FAR_BELOW_PRELIMINARY_SURFACE_LEVEL_TO_BUILD_SURFACE = 8;
        private static final int SURFACE_CELL_BITS = 4;
        private static final int SURFACE_CELL_SIZE = 16;
        private static final int SURFACE_CELL_MASK = 15;
        final SurfaceSystem system;
        final SurfaceRules.Condition temperature = new SurfaceRules.Context.TemperatureHelperCondition(this);
        final SurfaceRules.Condition steep = new SurfaceRules.Context.SteepMaterialCondition(this);
        final SurfaceRules.Condition hole = new SurfaceRules.Context.HoleCondition(this);
        final SurfaceRules.Condition abovePreliminarySurface = new SurfaceRules.Context.AbovePreliminarySurfaceCondition();
        final RandomState randomState;
        final ChunkAccess chunk;
        private final NoiseChunk noiseChunk;
        private final Function<BlockPos, Holder<Biome>> biomeGetter;
        final WorldGenerationContext context;
        private ChunkPos lastPreliminarySurfaceCellOrigin = null;
        private final int[] preliminarySurfaceCache = new int[4];
        long lastUpdateXZ = -9223372036854775807L;
        Int1088 blockX = Int1088.ZERO;
        Int1088 blockZ = Int1088.ZERO;
        int surfaceDepth;
        private long lastSurfaceDepth2Update = this.lastUpdateXZ - 1L;
        private double surfaceSecondary;
        private long lastMinSurfaceLevelUpdate = this.lastUpdateXZ - 1L;
        private int minSurfaceLevel;
        long lastUpdateY = -9223372036854775807L;
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        @Nullable private Holder<Biome> biome;
        private boolean biomeComputed;
        private Int1088 biomeX = Int1088.ZERO;
        private Int1088 biomeZ = Int1088.ZERO;
        int blockY;
        int waterHeight;
        int stoneDepthBelow;
        int stoneDepthAbove;

        protected Context(SurfaceSystem p_224616_, RandomState p_224617_, ChunkAccess p_224618_, NoiseChunk p_224619_, Function<BlockPos, Holder<Biome>> p_224620_, Registry<Biome> p_224621_, WorldGenerationContext p_224622_) {
            this.system = p_224616_;
            this.randomState = p_224617_;
            this.chunk = p_224618_;
            this.noiseChunk = p_224619_;
            this.biomeGetter = p_224620_;
            this.context = p_224622_;
        }

        protected void updateXZ(long pBlockX, long pBlockZ) {
            this.updateXZ(Int1088.fromLong(pBlockX), Int1088.fromLong(pBlockZ));
        }

        protected void updateXZ(Int1088 x, Int1088 z) {
            ++this.lastUpdateXZ;
            ++this.lastUpdateY;
            this.blockX = x;
            this.blockZ = z;
            this.surfaceDepth = SurfaceArithmetic.boundDepth(this.system.getSurfaceDepth(x, z), this.context.getGenDepth());
        }

        protected void updateY(int p_189577_, int p_189578_, int p_189579_, Int1088 i, int p_189581_, Int1088 k) {
            ++this.lastUpdateY;
            this.biome = null;
            this.biomeComputed = false;
            this.biomeX = i;
            this.biomeZ = k;
            this.blockY = p_189581_;
            this.waterHeight = p_189579_;
            this.stoneDepthBelow = Math.max(0, p_189578_);
            this.stoneDepthAbove = Math.max(0, p_189577_);
        }

        Holder<Biome> getBiome() {
            if (!this.biomeComputed) {
                // Keep lookup lazy, using the exact updateY coordinates rather than
                // the shared mutable position (also used by temperature checks).
                this.biome = this.biomeGetter.apply(this.pos.set(this.biomeX, this.blockY, this.biomeZ));
                this.biomeComputed = true;
            }
            return this.biome;
        }

        protected double getSurfaceSecondary() {
            if (this.lastSurfaceDepth2Update != this.lastUpdateXZ) {
                this.lastSurfaceDepth2Update = this.lastUpdateXZ;
                this.surfaceSecondary = this.system.getSurfaceSecondary(this.blockX, this.blockZ);
            }

            return this.surfaceSecondary;
        }

        private static long blockCoordToSurfaceCell(long p_198281_) {
            return p_198281_ >> 4;
        }

        private static long surfaceCellToBlockCoord(long p_198283_) {
            return WorldBounds.chunkToBlock(p_198283_);
        }

        private int clampSurfaceLevel(int level) {
            int minY = this.context.getMinGenY();
            int maxY = WorldBounds.addSaturated(minY, this.context.getGenDepth());
            return WorldBounds.clampBuildHeight(level, minY, maxY);
        }

        protected int getMinSurfaceLevel() {
            if (this.lastMinSurfaceLevelUpdate != this.lastUpdateXZ) {
                this.lastMinSurfaceLevelUpdate = this.lastUpdateXZ;
                double xFraction = (double) ((float) (this.blockX.limb(0) & 15) / 16.0F);
                double zFraction = (double) ((float) (this.blockZ.limb(0) & 15) / 16.0F);
                double interpolatedLevel;
                {
                    Int1088 i = this.blockX.shiftRight(4);
                    Int1088 j = this.blockZ.shiftRight(4);
                    ChunkPos k = new ChunkPos(i, j);
                    if (!k.equals(lastPreliminarySurfaceCellOrigin)) {
                        this.lastPreliminarySurfaceCellOrigin = k;
                        Int1088 x = i.shiftLeftSaturated(4);
                        Int1088 z = j.shiftLeftSaturated(4);
                        Int1088 nextX = WorldBounds.addBlockOffset(x, 16L);
                        Int1088 nextZ = WorldBounds.addBlockOffset(z, 16L);
                        this.preliminarySurfaceCache[0] = this.noiseChunk.preliminarySurfaceLevel(x, z);
                        this.preliminarySurfaceCache[1] = this.noiseChunk.preliminarySurfaceLevel(nextX, z);
                        this.preliminarySurfaceCache[2] = this.noiseChunk.preliminarySurfaceLevel(x, nextZ);
                        this.preliminarySurfaceCache[3] = this.noiseChunk.preliminarySurfaceLevel(nextX, nextZ);
                    }

                    interpolatedLevel = Mth.lerp2(xFraction, zFraction, (double) this.preliminarySurfaceCache[0], (double) this.preliminarySurfaceCache[1], (double) this.preliminarySurfaceCache[2], (double) this.preliminarySurfaceCache[3]);
                }
                int l = Double.isFinite(interpolatedLevel) ? Mth.floor(interpolatedLevel) : this.context.getMinGenY();
                this.minSurfaceLevel = SurfaceArithmetic.add(SurfaceArithmetic.add(l, this.surfaceDepth), -8);
                if (GenerationPolicy.usesNoFarlandsSafeguards()) this.minSurfaceLevel = clampSurfaceLevel(this.minSurfaceLevel);
            }

            return this.minSurfaceLevel;
        }

        final class AbovePreliminarySurfaceCondition implements SurfaceRules.Condition {
            public boolean test() {
                return Context.this.blockY >= Context.this.getMinSurfaceLevel();
            }
        }

        static final class HoleCondition extends SurfaceRules.LazyXZCondition {
            HoleCondition(SurfaceRules.Context p_189591_) {
                super(p_189591_);
            }

            protected boolean compute() {
                return this.context.surfaceDepth <= 0;
            }
        }

        static class SteepMaterialCondition extends SurfaceRules.LazyXZCondition {
            SteepMaterialCondition(SurfaceRules.Context p_189594_) {
                super(p_189594_);
            }

            protected boolean compute() {
                int i = (int) (this.context.blockX.limb(0) & 15);
                int j = (int) (this.context.blockZ.limb(0) & 15);
                int k = Math.max(j - 1, 0);
                int l = Math.min(j + 1, 15);
                ChunkAccess chunkaccess = this.context.chunk;
                int i1 = chunkaccess.getHeight(Heightmap.Types.WORLD_SURFACE_WG, i, k);
                int j1 = chunkaccess.getHeight(Heightmap.Types.WORLD_SURFACE_WG, i, l);
                if (j1 >= i1 + 4) {
                    return true;
                } else {
                    int k1 = Math.max(i - 1, 0);
                    int l1 = Math.min(i + 1, 15);
                    int i2 = chunkaccess.getHeight(Heightmap.Types.WORLD_SURFACE_WG, k1, j);
                    int j2 = chunkaccess.getHeight(Heightmap.Types.WORLD_SURFACE_WG, l1, j);
                    return i2 >= j2 + 4;
                }
            }
        }

        static class TemperatureHelperCondition extends SurfaceRules.LazyYCondition {
            TemperatureHelperCondition(SurfaceRules.Context p_189597_) {
                super(p_189597_);
            }

            protected boolean compute() {
                return this.context.getBiome().value().coldEnoughToSnow(this.context.pos.set(this.context.blockX, this.context.blockY, this.context.blockZ));
            }
        }
    }

    static enum Hole implements SurfaceRules.ConditionSource {
        INSTANCE;

        static final KeyDispatchDataCodec<SurfaceRules.Hole> CODEC = KeyDispatchDataCodec.of(MapCodec.unit(INSTANCE));

        public KeyDispatchDataCodec<? extends SurfaceRules.ConditionSource> codec() {
            return CODEC;
        }

        public SurfaceRules.Condition apply(SurfaceRules.Context p_189608_) {
            return p_189608_.hole;
        }
    }

    abstract static class LazyCondition implements SurfaceRules.Condition {
        protected final SurfaceRules.Context context;
        private long lastUpdate;
        @Nullable Boolean result;

        protected LazyCondition(SurfaceRules.Context pContext) {
            this.context = pContext;
            this.lastUpdate = this.getContextLastUpdate() - 1L;
        }

        public boolean test() {
            long i = this.getContextLastUpdate();
            if (i == this.lastUpdate) {
                if (this.result == null) {
                    throw new IllegalStateException("Update triggered but the result is null");
                } else {
                    return this.result;
                }
            } else {
                this.lastUpdate = i;
                this.result = this.compute();
                return this.result;
            }
        }

        protected abstract long getContextLastUpdate();

        protected abstract boolean compute();
    }

    abstract static class LazyXZCondition extends SurfaceRules.LazyCondition {
        protected LazyXZCondition(SurfaceRules.Context p_189622_) {
            super(p_189622_);
        }

        protected long getContextLastUpdate() {
            return this.context.lastUpdateXZ;
        }
    }

    abstract static class LazyYCondition extends SurfaceRules.LazyCondition {
        protected LazyYCondition(SurfaceRules.Context p_189625_) {
            super(p_189625_);
        }

        protected long getContextLastUpdate() {
            return this.context.lastUpdateY;
        }
    }

    static record NoiseThresholdConditionSource(ResourceKey<NormalNoise.NoiseParameters> noise, double minThreshold, double maxThreshold) implements SurfaceRules.ConditionSource {
        static final KeyDispatchDataCodec<SurfaceRules.NoiseThresholdConditionSource> CODEC =
                KeyDispatchDataCodec.of(
                        RecordCodecBuilder.mapCodec(p_189638_ -> {
                            return p_189638_
                                    .group(
                                            ResourceKey.codec(Registry.NOISE_REGISTRY).fieldOf("noise").forGetter(SurfaceRules.NoiseThresholdConditionSource::noise),
                                            Codec.DOUBLE.fieldOf("min_threshold").forGetter(SurfaceRules.NoiseThresholdConditionSource::minThreshold),
                                            Codec.DOUBLE.fieldOf("max_threshold").forGetter(SurfaceRules.NoiseThresholdConditionSource::maxThreshold))
                                    .apply(p_189638_, SurfaceRules.NoiseThresholdConditionSource::new);
                        }));

        public KeyDispatchDataCodec<? extends SurfaceRules.ConditionSource> codec() {
            return CODEC;
        }

        public SurfaceRules.Condition apply(final SurfaceRules.Context p_189640_) {
            final NormalNoise normalnoise = p_189640_.randomState.getOrCreateNoise(this.noise);

            class NoiseThresholdCondition extends SurfaceRules.LazyXZCondition {
                NoiseThresholdCondition() {
                    super(p_189640_);
                }

                protected boolean compute() {
                    double d0 = SurfaceSystem.sampleNoise(normalnoise, this.context.blockX, 1.0D, this.context.blockZ);
                    d0 = SurfaceArithmetic.noise(d0);
                    double min = Double.isFinite(NoiseThresholdConditionSource.this.minThreshold) ? NoiseThresholdConditionSource.this.minThreshold : 0.0D;
                    double max = Double.isFinite(NoiseThresholdConditionSource.this.maxThreshold) ? NoiseThresholdConditionSource.this.maxThreshold : 0.0D;
                    return d0 >= min && d0 <= max;
                }
            }

            return new NoiseThresholdCondition();
        }
    }

    static record NotCondition(SurfaceRules.Condition target) implements SurfaceRules.Condition {
        public boolean test() {
            return !this.target.test();
        }
    }

    static record NotConditionSource(SurfaceRules.ConditionSource target) implements SurfaceRules.ConditionSource {
        static final KeyDispatchDataCodec<SurfaceRules.NotConditionSource> CODEC =
                KeyDispatchDataCodec.of(SurfaceRules.ConditionSource.CODEC.xmap(SurfaceRules.NotConditionSource::new, SurfaceRules.NotConditionSource::target).fieldOf("invert"));

        public KeyDispatchDataCodec<? extends SurfaceRules.ConditionSource> codec() {
            return CODEC;
        }

        public SurfaceRules.Condition apply(SurfaceRules.Context p_189674_) {
            return new SurfaceRules.NotCondition(this.target.apply(p_189674_));
        }
    }

    public interface RuleSource extends Function<SurfaceRules.Context, SurfaceRules.SurfaceRule> {
        Codec<SurfaceRules.RuleSource> CODEC =
                Registry.RULE
                        .byNameCodec()
                        .dispatch(
                                p_224627_ -> {
                                    return p_224627_.codec().codec();
                                },
                                Function.identity());

        static Codec<? extends SurfaceRules.RuleSource> bootstrap(Registry<Codec<? extends SurfaceRules.RuleSource>> pRegistry) {
            SurfaceRules.register(pRegistry, "bandlands", SurfaceRules.Bandlands.CODEC);
            SurfaceRules.register(pRegistry, "block", SurfaceRules.BlockRuleSource.CODEC);
            SurfaceRules.register(pRegistry, "sequence", SurfaceRules.SequenceRuleSource.CODEC);
            return SurfaceRules.register(pRegistry, "condition", SurfaceRules.TestRuleSource.CODEC);
        }

        KeyDispatchDataCodec<? extends SurfaceRules.RuleSource> codec();
    }

    static record SequenceRule(List<SurfaceRules.SurfaceRule> rules) implements SurfaceRules.SurfaceRule {
        @Nullable
        public BlockState tryApply(Int1088 p_189694_, int p_189695_, Int1088 p_189696_) {
            for (int ruleIndex = 0, size = this.rules.size(); ruleIndex < size; ++ruleIndex) {
                SurfaceRules.SurfaceRule surfacerules$surfacerule = this.rules.get(ruleIndex);
                BlockState blockstate = surfacerules$surfacerule.tryApply(p_189694_, p_189695_, p_189696_);
                if (blockstate != null) {
                    return blockstate;
                }
            }

            return null;
        }
    }

    static record SequenceRuleSource(List<SurfaceRules.RuleSource> sequence) implements SurfaceRules.RuleSource {
        static final KeyDispatchDataCodec<SurfaceRules.SequenceRuleSource> CODEC =
                KeyDispatchDataCodec.of(SurfaceRules.RuleSource.CODEC.listOf().xmap(SurfaceRules.SequenceRuleSource::new, SurfaceRules.SequenceRuleSource::sequence).fieldOf("sequence"));

        public KeyDispatchDataCodec<? extends SurfaceRules.RuleSource> codec() {
            return CODEC;
        }

        public SurfaceRules.SurfaceRule apply(SurfaceRules.Context p_189704_) {
            if (this.sequence.size() == 1) {
                return this.sequence.get(0).apply(p_189704_);
            } else {
                ImmutableList.Builder<SurfaceRules.SurfaceRule> builder = ImmutableList.builder();

                for (int ruleIndex = 0, size = this.sequence.size(); ruleIndex < size; ++ruleIndex) {
                    SurfaceRules.RuleSource surfacerules$rulesource = this.sequence.get(ruleIndex);
                    builder.add(surfacerules$rulesource.apply(p_189704_));
                }

                return new SurfaceRules.SequenceRule(builder.build());
            }
        }
    }

    static record StateRule(BlockState state) implements SurfaceRules.SurfaceRule {
        public BlockState tryApply(Int1088 p_189721_, int p_189722_, Int1088 p_189723_) {
            return this.state;
        }
    }

    static enum Steep implements SurfaceRules.ConditionSource {
        INSTANCE;

        static final KeyDispatchDataCodec<SurfaceRules.Steep> CODEC = KeyDispatchDataCodec.of(MapCodec.unit(INSTANCE));

        public KeyDispatchDataCodec<? extends SurfaceRules.ConditionSource> codec() {
            return CODEC;
        }

        public SurfaceRules.Condition apply(SurfaceRules.Context p_189733_) {
            return p_189733_.steep;
        }
    }

    static record StoneDepthCheck(int offset, boolean addSurfaceDepth, int secondaryDepthRange, CaveSurface surfaceType) implements SurfaceRules.ConditionSource {
        static final KeyDispatchDataCodec<SurfaceRules.StoneDepthCheck> CODEC =
                KeyDispatchDataCodec.of(
                        RecordCodecBuilder.mapCodec(p_189753_ -> {
                            return p_189753_
                                    .group(
                                            Codec.INT.fieldOf("offset").forGetter(SurfaceRules.StoneDepthCheck::offset),
                                            Codec.BOOL.fieldOf("add_surface_depth").forGetter(SurfaceRules.StoneDepthCheck::addSurfaceDepth),
                                            Codec.INT.fieldOf("secondary_depth_range").forGetter(SurfaceRules.StoneDepthCheck::secondaryDepthRange),
                                            CaveSurface.CODEC.fieldOf("surface_type").forGetter(SurfaceRules.StoneDepthCheck::surfaceType))
                                    .apply(p_189753_, SurfaceRules.StoneDepthCheck::new);
                        }));

        public KeyDispatchDataCodec<? extends SurfaceRules.ConditionSource> codec() {
            return CODEC;
        }

        public SurfaceRules.Condition apply(final SurfaceRules.Context p_189755_) {
            final boolean flag = this.surfaceType == CaveSurface.CEILING;

            class StoneDepthCondition extends SurfaceRules.LazyYCondition {
                StoneDepthCondition() {
                    super(p_189755_);
                }

                protected boolean compute() {
                    int i = flag ? this.context.stoneDepthBelow : this.context.stoneDepthAbove;
                    int j = StoneDepthCheck.this.addSurfaceDepth ? this.context.surfaceDepth : 0;
                    int k = StoneDepthCheck.this.secondaryDepthRange == 0 ? 0 : (int) Mth.map(this.context.getSurfaceSecondary(), -1.0D, 1.0D, 0.0D, (double) Math.max(0, StoneDepthCheck.this.secondaryDepthRange));
                    int limit = SurfaceArithmetic.add(1, StoneDepthCheck.this.offset);
                    limit = SurfaceArithmetic.add(limit, j);
                    limit = SurfaceArithmetic.add(limit, k);
                    return i <= limit;
                }
            }

            return new StoneDepthCondition();
        }
    }

    protected interface SurfaceRule {
        @Nullable
        BlockState tryApply(Int1088 p_189774_, int p_189775_, Int1088 p_189776_);
    }

    static enum Temperature implements SurfaceRules.ConditionSource {
        INSTANCE;

        static final KeyDispatchDataCodec<SurfaceRules.Temperature> CODEC = KeyDispatchDataCodec.of(MapCodec.unit(INSTANCE));

        public KeyDispatchDataCodec<? extends SurfaceRules.ConditionSource> codec() {
            return CODEC;
        }

        public SurfaceRules.Condition apply(SurfaceRules.Context p_189786_) {
            return p_189786_.temperature;
        }
    }

    static record TestRule(SurfaceRules.Condition condition, SurfaceRules.SurfaceRule followup) implements SurfaceRules.SurfaceRule {
        @Nullable
        public BlockState tryApply(Int1088 p_189805_, int p_189806_, Int1088 p_189807_) {
            return !this.condition.test() ? null : this.followup.tryApply(p_189805_, p_189806_, p_189807_);
        }
    }

    static record TestRuleSource(SurfaceRules.ConditionSource ifTrue, SurfaceRules.RuleSource thenRun) implements SurfaceRules.RuleSource {
        static final KeyDispatchDataCodec<SurfaceRules.TestRuleSource> CODEC =
                KeyDispatchDataCodec.of(
                        RecordCodecBuilder.mapCodec(p_189817_ -> {
                            return p_189817_
                                    .group(
                                            SurfaceRules.ConditionSource.CODEC.fieldOf("if_true").forGetter(SurfaceRules.TestRuleSource::ifTrue),
                                            SurfaceRules.RuleSource.CODEC.fieldOf("then_run").forGetter(SurfaceRules.TestRuleSource::thenRun))
                                    .apply(p_189817_, SurfaceRules.TestRuleSource::new);
                        }));

        public KeyDispatchDataCodec<? extends SurfaceRules.RuleSource> codec() {
            return CODEC;
        }

        public SurfaceRules.SurfaceRule apply(SurfaceRules.Context p_189819_) {
            return new SurfaceRules.TestRule(this.ifTrue.apply(p_189819_), this.thenRun.apply(p_189819_));
        }
    }

    static record VerticalGradientConditionSource(ResourceLocation randomName, VerticalAnchor trueAtAndBelow, VerticalAnchor falseAtAndAbove) implements SurfaceRules.ConditionSource {
        static final KeyDispatchDataCodec<SurfaceRules.VerticalGradientConditionSource> CODEC =
                KeyDispatchDataCodec.of(
                        RecordCodecBuilder.mapCodec(p_189839_ -> {
                            return p_189839_
                                    .group(
                                            ResourceLocation.CODEC.fieldOf("random_name").forGetter(SurfaceRules.VerticalGradientConditionSource::randomName),
                                            VerticalAnchor.CODEC.fieldOf("true_at_and_below").forGetter(SurfaceRules.VerticalGradientConditionSource::trueAtAndBelow),
                                            VerticalAnchor.CODEC.fieldOf("false_at_and_above").forGetter(SurfaceRules.VerticalGradientConditionSource::falseAtAndAbove))
                                    .apply(p_189839_, SurfaceRules.VerticalGradientConditionSource::new);
                        }));

        public KeyDispatchDataCodec<? extends SurfaceRules.ConditionSource> codec() {
            return CODEC;
        }

        public SurfaceRules.Condition apply(final SurfaceRules.Context p_189841_) {
            final int i = this.trueAtAndBelow().resolveY(p_189841_.context);
            final int j = this.falseAtAndAbove().resolveY(p_189841_.context);
            final PositionalRandomFactory positionalrandomfactory = p_189841_.randomState.getOrCreateRandomFactory(this.randomName());
            final PositionalRandomFactory.At random = positionalrandomfactory.reusableAt();

            class VerticalGradientCondition extends SurfaceRules.LazyYCondition {
                VerticalGradientCondition() {
                    super(p_189841_);
                }

                protected boolean compute() {
                    int k = this.context.blockY;
                    if (k <= i) {
                        return true;
                    } else if (k >= j) {
                        return false;
                    } else {
                        double d0 = Mth.map((double) k, (double) i, (double) j, 1.0D, 0.0D);
                         RandomSource randomsource = random.at(this.context.blockX, k, this.context.blockZ);
                        return (double) randomsource.nextFloat() < d0;
                    }
                }
            }

            return new VerticalGradientCondition();
        }
    }

    static record WaterConditionSource(int offset, int surfaceDepthMultiplier, boolean addStoneDepth) implements SurfaceRules.ConditionSource {
        static final KeyDispatchDataCodec<SurfaceRules.WaterConditionSource> CODEC =
                KeyDispatchDataCodec.of(
                        RecordCodecBuilder.mapCodec(p_189874_ -> {
                            return p_189874_
                                    .group(
                                            Codec.INT.fieldOf("offset").forGetter(SurfaceRules.WaterConditionSource::offset),
                                            Codec.intRange(-20, 20).fieldOf("surface_depth_multiplier").forGetter(SurfaceRules.WaterConditionSource::surfaceDepthMultiplier),
                                            Codec.BOOL.fieldOf("add_stone_depth").forGetter(SurfaceRules.WaterConditionSource::addStoneDepth))
                                    .apply(p_189874_, SurfaceRules.WaterConditionSource::new);
                        }));

        public KeyDispatchDataCodec<? extends SurfaceRules.ConditionSource> codec() {
            return CODEC;
        }

        public SurfaceRules.Condition apply(final SurfaceRules.Context p_189876_) {
            class WaterCondition extends SurfaceRules.LazyYCondition {
                WaterCondition() {
                    super(p_189876_);
                }

                protected boolean compute() {
                    if (this.context.waterHeight == Integer.MIN_VALUE) return true;
                    int left = SurfaceArithmetic.add(this.context.blockY, WaterConditionSource.this.addStoneDepth ? this.context.stoneDepthAbove : 0);
                    int right = SurfaceArithmetic.add(this.context.waterHeight, WaterConditionSource.this.offset);
                    right = SurfaceArithmetic.add(right, SurfaceArithmetic.multiply(this.context.surfaceDepth, WaterConditionSource.this.surfaceDepthMultiplier));
                    return left >= right;
                }
            }

            return new WaterCondition();
        }
    }

    static record YConditionSource(VerticalAnchor anchor, int surfaceDepthMultiplier, boolean addStoneDepth) implements SurfaceRules.ConditionSource {
        static final KeyDispatchDataCodec<SurfaceRules.YConditionSource> CODEC =
                KeyDispatchDataCodec.of(
                        RecordCodecBuilder.mapCodec(p_189455_ -> {
                            return p_189455_
                                    .group(
                                            VerticalAnchor.CODEC.fieldOf("anchor").forGetter(SurfaceRules.YConditionSource::anchor),
                                            Codec.intRange(-20, 20).fieldOf("surface_depth_multiplier").forGetter(SurfaceRules.YConditionSource::surfaceDepthMultiplier),
                                            Codec.BOOL.fieldOf("add_stone_depth").forGetter(SurfaceRules.YConditionSource::addStoneDepth))
                                    .apply(p_189455_, SurfaceRules.YConditionSource::new);
                        }));

        public KeyDispatchDataCodec<? extends SurfaceRules.ConditionSource> codec() {
            return CODEC;
        }

        public SurfaceRules.Condition apply(final SurfaceRules.Context p_189457_) {
            class YCondition extends SurfaceRules.LazyYCondition {
                YCondition() {
                    super(p_189457_);
                }

                protected boolean compute() {
                    int left = SurfaceArithmetic.add(this.context.blockY, YConditionSource.this.addStoneDepth ? this.context.stoneDepthAbove : 0);
                    int right = YConditionSource.this.anchor.resolveY(this.context.context);
                    right = SurfaceArithmetic.add(right, SurfaceArithmetic.multiply(this.context.surfaceDepth, YConditionSource.this.surfaceDepthMultiplier));
                    return left >= right;
                }
            }

            return new YCondition();
        }
    }
}
