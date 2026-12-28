package net.minecraft.world.entity.ai.goal;

import com.google.common.collect.Sets;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.entity.raid.Raids;
import net.minecraft.world.phys.SectorVec3;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

public class PathfindToRaidGoal<T extends Raider> extends Goal {
    private static final int RECRUITMENT_SEARCH_TICK_DELAY = 20;
    private static final float SPEED_MODIFIER = 1.0F;
    private final T mob;
    private int recruitmentTick;

    public PathfindToRaidGoal(T pMob) {
        this.mob = pMob;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE));
    }

    public boolean canUse() {
        return this.mob.getTarget() == null && !this.mob.isVehicle() && this.mob.hasActiveRaid() && !this.mob.getCurrentRaid().isOver() && !((ServerLevel) this.mob.level).isVillage(this.mob.blockPosition());
    }

    public boolean canContinueToUse() {
        return this.mob.hasActiveRaid() && !this.mob.getCurrentRaid().isOver() && this.mob.level instanceof ServerLevel && !((ServerLevel) this.mob.level).isVillage(this.mob.blockPosition());
    }

    public void tick() {
        if (this.mob.hasActiveRaid()) {
            Raid raid = this.mob.getCurrentRaid();
            if (this.mob.tickCount > this.recruitmentTick) {
                this.recruitmentTick = this.mob.tickCount + 20;
                this.recruitNearby(raid);
            }

            if (!this.mob.isPathFinding()) {
                BlockPos center = raid.getCenter();
                SectorVec3 target = DefaultRandomPos.getSectorPosTowards(this.mob, 15, 4, SectorVec3.fromBlockAndFraction(center.getX(), 0.5D, center.getY(), center.getZ(), 0.5D), (double) ((float) Math.PI / 2F));
                if (target != null) {
                    this.mob.getNavigation().moveTo(target, 1.0D);
                }
            }
        }
    }

    private void recruitNearby(Raid pRaid) {
        if (pRaid.isActive()) {
            Set<Raider> set = Sets.newHashSet();
            List<Raider> list =
                    this.mob.level.getEntitiesOfClass(
                            Raider.class,
                            this.mob.exactBoundingBox().inflate(16.0D),
                            p_25712_ -> {
                                return !p_25712_.hasActiveRaid() && Raids.canJoinRaid(p_25712_, pRaid);
                            });
            set.addAll(list);

            for (Raider raider : set) {
                pRaid.joinRaid(pRaid.getGroupsSpawned(), raider, (BlockPos) null, true);
            }
        }
    }
}
