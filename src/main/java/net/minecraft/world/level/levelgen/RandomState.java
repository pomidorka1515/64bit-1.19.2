package net.minecraft.world.level.levelgen;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

public final class RandomState {
    final PositionalRandomFactory random;
    private final long legacyLevelSeed;
    private final Registry<NormalNoise.NoiseParameters> noises;
    private final NoiseRouter router;
    private final Climate.Sampler sampler;
    final TerrainKernel terrain;
    private final SurfaceSystem surfaceSystem;
    final SurfaceProgram surface;
    private final PositionalRandomFactory aquiferRandom;
    private final PositionalRandomFactory oreRandom;
    private final Map<ResourceKey<NormalNoise.NoiseParameters>, NormalNoise> noiseIntances;
    private final Map<ResourceLocation, PositionalRandomFactory> positionalRandoms;
    private final DensityFunction.Visitor debugWiring;
    private final Map<ResourceKey<DensityFunction>, DensityFunction> debugFunctions = new HashMap<>();
    private final Map<ResourceKey<DensityFunction>, Map<String, DensityFunction>> debugCaveFunctions = new HashMap<>();

    public static RandomState create(RegistryAccess pRegistryAccess, ResourceKey<NoiseGeneratorSettings> pResourceKey, long pLegacyLevelSeed) {
        return create(pRegistryAccess.registryOrThrow(Registry.NOISE_GENERATOR_SETTINGS_REGISTRY).getOrThrow(pResourceKey), pRegistryAccess.registryOrThrow(Registry.NOISE_REGISTRY), pLegacyLevelSeed);
    }

    public static RandomState create(NoiseGeneratorSettings pNoiseGeneratorSettings, Registry<NormalNoise.NoiseParameters> pNoises, long pLegacyLevelSeed) {
        return new RandomState(pNoiseGeneratorSettings, pNoises, pLegacyLevelSeed);
    }

    private RandomState(NoiseGeneratorSettings pNoiseGeneratorSettings, Registry<NormalNoise.NoiseParameters> pNoises, final long pLegacyLevelSeed) {
        this.random = pNoiseGeneratorSettings.getRandomSource().newInstance(pLegacyLevelSeed).forkPositional();
        this.legacyLevelSeed = pLegacyLevelSeed;
        this.noises = pNoises;
        this.aquiferRandom = this.random.fromHashOf(new ResourceLocation("aquifer")).forkPositional();
        this.oreRandom = this.random.fromHashOf(new ResourceLocation("ore")).forkPositional();
        this.noiseIntances = new ConcurrentHashMap<>();
        this.positionalRandoms = new ConcurrentHashMap<>();
        this.surfaceSystem = new SurfaceSystem(this, pNoiseGeneratorSettings.defaultBlock(), pNoiseGeneratorSettings.seaLevel(), this.random);
        this.surface = new SurfaceProgram(pNoiseGeneratorSettings.surfaceRule());
        final boolean flag = pNoiseGeneratorSettings.useLegacyRandomSource();

        class NoiseWiringHelper implements DensityFunction.Visitor {
            private final Map<DensityFunction, DensityFunction> wrapped = new HashMap<>();

            private BlendedNoise base;
            private DensityFunctions.EndIslandDensityFunction islands;

            private RandomSource newLegacyInstance(long p_224592_) {
                return new LegacyRandomSource(pLegacyLevelSeed + p_224592_);
            }

            public DensityFunction.NoiseHolder visitNoise(DensityFunction.NoiseHolder p_224594_) {
                Holder<NormalNoise.NoiseParameters> holder = p_224594_.noiseData();
                if (flag) {
                    if (Objects.equals(holder.unwrapKey(), Optional.of(Noises.TEMPERATURE))) {
                        NormalNoise normalnoise3 = NormalNoise.createLegacyNetherBiome(this.newLegacyInstance(0L), new NormalNoise.NoiseParameters(-7, 1.0D, 1.0D));
                        return new DensityFunction.NoiseHolder(holder, normalnoise3);
                    }

                    if (Objects.equals(holder.unwrapKey(), Optional.of(Noises.VEGETATION))) {
                        NormalNoise normalnoise2 = NormalNoise.createLegacyNetherBiome(this.newLegacyInstance(1L), new NormalNoise.NoiseParameters(-7, 1.0D, 1.0D));
                        return new DensityFunction.NoiseHolder(holder, normalnoise2);
                    }

                    if (Objects.equals(holder.unwrapKey(), Optional.of(Noises.SHIFT))) {
                        NormalNoise normalnoise1 = NormalNoise.create(RandomState.this.random.fromHashOf(Noises.SHIFT.location()), new NormalNoise.NoiseParameters(0, 0.0D));
                        return new DensityFunction.NoiseHolder(holder, normalnoise1);
                    }
                }

                NormalNoise normalnoise = RandomState.this.getOrCreateNoise(holder.unwrapKey().orElseThrow());
                return new DensityFunction.NoiseHolder(holder, normalnoise);
            }

            private DensityFunction wrapNew(DensityFunction p_224596_) {
                if (p_224596_ instanceof BlendedNoise blendednoise) {
                    RandomSource randomsource = flag ? this.newLegacyInstance(0L) : RandomState.this.random.fromHashOf(new ResourceLocation("terrain"));
                    return this.base = blendednoise.withNewRandom(randomsource);
                } else {
                    if (p_224596_ instanceof DensityFunctions.EndIslandDensityFunction) return this.islands = new DensityFunctions.EndIslandDensityFunction(pLegacyLevelSeed);
                    return p_224596_;
                }
            }

            public DensityFunction apply(DensityFunction p_224598_) {
                return this.wrapped.computeIfAbsent(p_224598_, this::wrapNew);
            }
        }

        NoiseWiringHelper wiring = new NoiseWiringHelper();
        NoiseRouter wired = pNoiseGeneratorSettings.noiseRouter().mapAll(wiring);
        this.terrain = new TerrainKernel(this, pNoiseGeneratorSettings, wired, wiring.base, wiring.islands);
        this.router = wired;
        // Separate, lazy wiring: debug-only probes must never replace the generation router.
        this.debugWiring = new NoiseWiringHelper();
        this.sampler = this.terrain.points.sampler(pNoiseGeneratorSettings.spawnTarget());
    }

    DensityFunction.NoiseHolder noiseHolder(ResourceKey<NormalNoise.NoiseParameters> key) {
        return new DensityFunction.NoiseHolder(this.noises.getHolderOrThrow(key), this.getOrCreateNoise(key));
    }

    public NormalNoise getOrCreateNoise(ResourceKey<NormalNoise.NoiseParameters> pResourceKey) {
        return this.noiseIntances.computeIfAbsent(
                pResourceKey,
                p_224564_ -> {
                    return Noises.instantiate(this.noises, this.random, pResourceKey);
                });
    }

    public PositionalRandomFactory getOrCreateRandomFactory(ResourceLocation pLocation) {
        return this.positionalRandoms.computeIfAbsent(
                pLocation,
                p_224569_ -> {
                    return this.random.fromHashOf(pLocation).forkPositional();
                });
    }

    public long legacyLevelSeed() {
        return this.legacyLevelSeed;
    }

    synchronized DensityFunction debugFunction(ResourceKey<DensityFunction> key) {
        return this.debugFunctions.computeIfAbsent(key, k -> BuiltinRegistries.DENSITY_FUNCTION.getOrThrow(k).mapAll(this.debugWiring));
    }

    synchronized Map<String, DensityFunction> debugCaves(ResourceKey<DensityFunction> slopedCheese) {
        return this.debugCaveFunctions.computeIfAbsent(
                slopedCheese,
                k -> {
                    Map<String, DensityFunction> wired = new LinkedHashMap<>();
                    NoiseRouterData.debugCaves(k).forEach((name, function) -> wired.put(name, function.mapAll(this.debugWiring)));
                    return Map.copyOf(wired);
                });
    }

    public NoiseRouter router() {
        return this.router;
    }

    public Climate.Sampler sampler() {
        return this.sampler;
    }

    public SurfaceSystem surfaceSystem() {
        return this.surfaceSystem;
    }

    public PositionalRandomFactory aquiferRandom() {
        return this.aquiferRandom;
    }

    public PositionalRandomFactory oreRandom() {
        return this.oreRandom;
    }
}
