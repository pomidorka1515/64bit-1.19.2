package net.minecraft.world.level.gameevent;

import com.mojang.serialization.Codec;

import net.minecraft.core.Registry;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.SectorVec3;

import java.util.Optional;

public interface PositionSource {
    Codec<PositionSource> CODEC = Registry.POSITION_SOURCE_TYPE.byNameCodec().dispatch(PositionSource::getType, PositionSourceType::codec);

    Optional<SectorVec3> exactPosition(Level level);

    PositionSourceType<?> getType();

    /** Optional fast path for consumers that do not need to retain a position. */
    interface Sampled extends PositionSource {
        boolean samplePosition(Level level, SectorVec3.Offset target);
    }
}
