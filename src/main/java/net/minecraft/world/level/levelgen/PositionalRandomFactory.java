package net.minecraft.world.level.levelgen;

import com.google.common.annotations.VisibleForTesting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.synth.WorldgenCoordinate;

public interface PositionalRandomFactory {
    default RandomSource at(BlockPos pPos) {
        return this.at(pPos.getX(), pPos.getY(), pPos.getZ());
    }

    default RandomSource fromHashOf(ResourceLocation pName) {
        return this.fromHashOf(pName.toString());
    }

    RandomSource fromHashOf(String pName);

    /** Narrow coordinate entry point; wide callers fold every limb before seeding. */
    RandomSource at(long pX, int pY, long pZ);

    default RandomSource at(Int1088 x, int y, Int1088 z) {
        return at(WorldgenCoordinate.seedCoordinate(x), y, WorldgenCoordinate.seedCoordinate(z));
    }

    /**
     * Creates a caller-confined sampler. Its result is borrowed until the next call;
     * callers must not retain it or use the sampler concurrently. Unknown factories
     * keep their ordinary allocation/dispatch semantics.
     */
    default PositionalRandomFactory.At reusableAt() {
        return new At() {
            public RandomSource at(long x, int y, long z) {
                return PositionalRandomFactory.this.at(x, y, z);
            }

            public RandomSource at(Int1088 x, int y, Int1088 z) {
                return PositionalRandomFactory.this.at(x, y, z);
            }
        };
    }

    @FunctionalInterface
    interface At {
        RandomSource at(long x, int y, long z);

        default RandomSource at(Int1088 x, int y, Int1088 z) {
            return at(WorldgenCoordinate.seedCoordinate(x), y, WorldgenCoordinate.seedCoordinate(z));
        }
    }

    @VisibleForTesting
    void parityConfigString(StringBuilder pBuilder);
}
