package net.minecraft.world.level.gameevent;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.SectorVec3;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

public class EntityPositionSource implements PositionSource.Sampled {
    public static final Codec<EntityPositionSource> CODEC =
            RecordCodecBuilder.create(p_223664_ -> {
                return p_223664_
                        .group(
                                ExtraCodecs.UUID.fieldOf("source_entity").forGetter(EntityPositionSource::getUuid),
                                Codec.FLOAT
                                        .fieldOf("y_offset")
                                        .orElse(0.0F)
                                        .forGetter(p_223666_ -> {
                                            return p_223666_.yOffset;
                                        }))
                        .apply(
                                p_223664_,
                                (p_223672_, p_223673_) -> {
                                    return new EntityPositionSource(Either.right(Either.left(p_223672_)), p_223673_);
                                });
            });
    private Either<Entity, Either<UUID, Integer>> entityOrUuidOrId;
    private Entity resolvedEntity;
    final float yOffset;

    public EntityPositionSource(Entity pEntity, float pYOffset) {
        this(Either.left(pEntity), pYOffset);
        this.resolvedEntity = pEntity;
    }

    EntityPositionSource(Either<Entity, Either<UUID, Integer>> pEntityOrUuidOrId, float pYOffset) {
        this.entityOrUuidOrId = pEntityOrUuidOrId;
        this.yOffset = pYOffset;
    }

    @Override
    public Optional<SectorVec3> exactPosition(Level level) {
        Entity entity = this.getEntity(level);
        return entity == null ? Optional.empty() : Optional.of(entity.exactPosition().add(0.0D, (double) this.yOffset, 0.0D));
    }

    @Override
    public boolean samplePosition(Level level, SectorVec3.Offset target) {
        Entity entity = this.getEntity(level);
        if (entity == null) return false;
        target.set(entity.exactPosition(), 0.0D, (double) this.yOffset, 0.0D);
        return true;
    }

    private Entity getEntity(Level level) {
        if (this.resolvedEntity == null) this.resolveEntity(level);
        return this.resolvedEntity;
    }

    private void resolveEntity(Level pLevel) {
        this.entityOrUuidOrId
                .map(
                        Optional::of,
                        p_223657_ -> {
                            return Optional.ofNullable(
                                    p_223657_.map(
                                            p_223660_ -> {
                                                Entity entity;
                                                if (pLevel instanceof ServerLevel serverlevel) {
                                                    entity = serverlevel.getEntity(p_223660_);
                                                } else {
                                                    entity = null;
                                                }

                                                return entity;
                                            },
                                            pLevel::getEntity));
                        })
                .ifPresent(p_223654_ -> {
                    this.resolvedEntity = p_223654_;
                    this.entityOrUuidOrId = Either.left(p_223654_);
                });
    }

    private UUID getUuid() {
        return this.entityOrUuidOrId.map(
                Entity::getUUID,
                p_223680_ -> {
                    return p_223680_.map(
                            Function.identity(),
                            p_223668_ -> {
                                throw new RuntimeException("Unable to get entityId from uuid");
                            });
                });
    }

    int getId() {
        return this.entityOrUuidOrId.map(
                Entity::getId,
                p_223662_ -> {
                    return p_223662_.map(
                            p_223670_ -> {
                                throw new IllegalStateException("Unable to get entityId from uuid");
                            },
                            Function.identity());
                });
    }

    public PositionSourceType<?> getType() {
        return PositionSourceType.ENTITY;
    }

    public static class Type implements PositionSourceType<EntityPositionSource> {
        public EntityPositionSource read(FriendlyByteBuf p_157741_) {
            return new EntityPositionSource(Either.right(Either.right(p_157741_.readVarInt())), p_157741_.readFloat());
        }

        public void write(FriendlyByteBuf p_157743_, EntityPositionSource p_157744_) {
            p_157743_.writeVarInt(p_157744_.getId());
            p_157743_.writeFloat(p_157744_.yOffset);
        }

        public Codec<EntityPositionSource> codec() {
            return EntityPositionSource.CODEC;
        }
    }
}
