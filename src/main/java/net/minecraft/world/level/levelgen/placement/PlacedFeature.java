package net.minecraft.world.level.levelgen.placement;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.resources.RegistryFileCodec;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

public record PlacedFeature(Holder<ConfiguredFeature<?, ?>> feature, List<PlacementModifier> placement) {
    public PlacedFeature {
        placement = List.copyOf(placement);
        for (PlacementModifier modifier : placement) {
            if (!(modifier instanceof PlacementFilter || modifier instanceof SinglePlacement || modifier instanceof RepeatingPlacement
                    || modifier instanceof CarvingMaskPlacement || modifier instanceof CountOnEveryLayerPlacement)) {
                throw new IllegalArgumentException("Unsupported placement modifier: " + modifier.getClass().getName());
            }
        }
    }
    public static final Codec<PlacedFeature> DIRECT_CODEC =
            RecordCodecBuilder.create(p_191788_ -> {
                return p_191788_
                        .group(
                                ConfiguredFeature.CODEC
                                        .fieldOf("feature")
                                        .forGetter(p_204928_ -> {
                                            return p_204928_.feature;
                                        }),
                                PlacementModifier.CODEC
                                        .listOf()
                                        .fieldOf("placement")
                                        .forGetter(p_191796_ -> {
                                            return p_191796_.placement;
                                        }))
                        .apply(p_191788_, PlacedFeature::new);
            });
    public static final Codec<Holder<PlacedFeature>> CODEC = RegistryFileCodec.create(Registry.PLACED_FEATURE_REGISTRY, DIRECT_CODEC);
    public static final Codec<HolderSet<PlacedFeature>> LIST_CODEC = RegistryCodecs.homogeneousList(Registry.PLACED_FEATURE_REGISTRY, DIRECT_CODEC);
    public static final Codec<List<HolderSet<PlacedFeature>>> LIST_OF_LISTS_CODEC = RegistryCodecs.homogeneousList(Registry.PLACED_FEATURE_REGISTRY, DIRECT_CODEC, true).listOf();

    public boolean place(WorldGenLevel pLevel, ChunkGenerator pGenerator, RandomSource pRandom, BlockPos pPos) {
        return this.placeWithContext(new PlacementContext(pLevel, pGenerator, Optional.empty()), pRandom, pPos);
    }

    public boolean placeWithBiomeCheck(WorldGenLevel pLevel, ChunkGenerator pGenerator, RandomSource pRandom, BlockPos pPos) {
        return this.placeWithContext(new PlacementContext(pLevel, pGenerator, Optional.of(this)), pRandom, pPos);
    }

    private boolean placeWithContext(PlacementContext pContext, RandomSource pSource, BlockPos pPos) {
        return this.placeFrom(0, pContext, pSource, pPos, this.feature.value());
    }

    private boolean placeFrom(int index, PlacementContext context, RandomSource random, BlockPos pos, ConfiguredFeature<?, ?> configured) {
        // Single-position steps stay in this frame. A fan-out drains all of each
        // child's descendants before visiting the next, just like nested flatMap.
        while (index < placement.size()) {
            PlacementModifier modifier = placement.get(index++);
            if (modifier instanceof PlacementFilter filter) {
                if (!filter.shouldPlace(context, random, pos)) return false;
            } else if (modifier instanceof SinglePlacement single) {
                pos = single.position(context, random, pos);
                if (pos == null) return false;
            } else if (modifier instanceof RepeatingPlacement repeating) {
                int count = repeating.count(random, pos);
                if (count <= 0) return false;
                if (count == 1) continue;
                boolean placed = false;
                for (int i = 0; i < count; ++i) placed |= placeFrom(index, context, random, pos, configured);
                return placed;
            } else {
                // The mask iterator is lazy, whereas count-on-every-layer builds
                // its positions eagerly. Keep each leaf's existing visibility.
                try (Stream<BlockPos> positions = modifier.getPositions(context, random, pos)) {
                    var iterator = positions.iterator();
                    boolean placed = false;
                    while (iterator.hasNext()) placed |= placeFrom(index, context, random, iterator.next(), configured);
                    return placed;
                }
            }
        }
        return configured.place(context.getLevel(), context.generator(), random, pos);
    }

    public Stream<ConfiguredFeature<?, ?>> getFeatures() {
        return this.feature.value().getFeatures();
    }

    public String toString() {
        return "Placed " + this.feature;
    }

    static record test(int a) {}
}
