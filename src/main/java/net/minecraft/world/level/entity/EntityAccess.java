package net.minecraft.world.level.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;

import java.util.UUID;
import java.util.stream.Stream;

public interface EntityAccess {
    int getId();

    UUID getUUID();

    BlockPos blockPosition();

    AABB exactBoundingBox();

    void setLevelCallback(EntityInLevelCallback pLevelCallback);

    Stream<? extends EntityAccess> getSelfAndPassengers();

    Stream<? extends EntityAccess> getPassengersAndSelf();

    void setRemoved(Entity.RemovalReason pRemovalReason);

    boolean shouldBeSaved();

    boolean isAlwaysTicking();
}
