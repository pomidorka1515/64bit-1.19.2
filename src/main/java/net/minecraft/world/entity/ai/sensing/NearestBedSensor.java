package net.minecraft.world.entity.ai.sensing;

import com.google.common.collect.ImmutableSet;
import com.mojang.datafixers.util.Pair;

import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.behavior.AcquirePoi;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.pathfinder.Path;

import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

public class NearestBedSensor extends Sensor<Mob> {
    private static final int CACHE_TIMEOUT = 40;
    private static final int BATCH_SIZE = 5;
    private static final int RATE = 20;
    private final Object2LongMap<BlockPos> batchCache = new Object2LongOpenHashMap();
    private int triedCount;
    private long lastUpdate;

    public NearestBedSensor() {
        super(20);
    }

    public Set<MemoryModuleType<?>> requires() {
        return ImmutableSet.of(MemoryModuleType.NEAREST_BED);
    }

    protected void doTick(ServerLevel pLevel, Mob pEntity) {
        if (pEntity.isBaby()) {
            this.triedCount = 0;
            this.lastUpdate = pLevel.getGameTime() + (long) pLevel.getRandom().nextInt(20);
            PoiManager poimanager = pLevel.getPoiManager();
            Predicate<BlockPos> predicate =
                    p_26688_ -> {
                        if (this.batchCache.containsKey(p_26688_)) {
                            return false;
                        } else if (++this.triedCount >= 5) {
                            return false;
                        } else {
                            this.batchCache.put(p_26688_, this.lastUpdate + 40L);
                            return true;
                        }
                    };
            Set<Pair<Holder<PoiType>, BlockPos>> set =
                    poimanager
                            .findAllWithType(
                                    p_217819_ -> {
                                        return p_217819_.is(PoiTypes.HOME);
                                    },
                                    predicate,
                                    pEntity.blockPosition(),
                                    48,
                                    PoiManager.Occupancy.ANY)
                            .collect(Collectors.toSet());
            Path path = AcquirePoi.findPathToPois(pEntity, set);
            if (path != null && path.canReach()) {
                BlockPos blockpos = path.getTarget();
                Optional<Holder<PoiType>> optional = poimanager.getType(blockpos);
                if (optional.isPresent()) {
                    pEntity.getBrain().setMemory(MemoryModuleType.NEAREST_BED, blockpos);
                }
            } else if (this.triedCount < 5) {
                this.batchCache
                        .object2LongEntrySet()
                        .removeIf(p_217821_ -> {
                            return p_217821_.getLongValue() < this.lastUpdate;
                        });
            }
        }
    }
}
