package net.minecraft.world.entity.ai.goal;

import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.SectorVec3;

import java.util.EnumSet;
import java.util.function.Predicate;

import javax.annotation.Nullable;

public class AvoidEntityGoal<T extends LivingEntity> extends Goal {
    protected final PathfinderMob mob;
    private final double walkSpeedModifier;
    private final double sprintSpeedModifier;
    @Nullable protected T toAvoid;
    protected final float maxDist;
    @Nullable protected Path path;
    protected final PathNavigation pathNav;
    protected final Class<T> avoidClass;
    protected final Predicate<LivingEntity> avoidPredicate;
    protected final Predicate<LivingEntity> predicateOnAvoidEntity;
    private final TargetingConditions avoidEntityTargeting;

    public AvoidEntityGoal(PathfinderMob pMob, Class<T> pEntityClassToAvoid, float pMaxDistance, double pWalkSpeedModifier, double pSprintSpeedModifier) {
        this(
                pMob,
                pEntityClassToAvoid,
                p_25052_ -> {
                    return true;
                },
                pMaxDistance,
                pWalkSpeedModifier,
                pSprintSpeedModifier,
                EntitySelector.NO_CREATIVE_OR_SPECTATOR::test);
    }

    public AvoidEntityGoal(
            PathfinderMob pMob, Class<T> pEntityClassToAvoid, Predicate<LivingEntity> pAvoidPredicate, float pMaxDistance, double pWalkSpeedModifier, double pSprintSpeedModifier, Predicate<LivingEntity> pPredicateOnAvoidEntity) {
        this.mob = pMob;
        this.avoidClass = pEntityClassToAvoid;
        this.avoidPredicate = pAvoidPredicate;
        this.maxDist = pMaxDistance;
        this.walkSpeedModifier = pWalkSpeedModifier;
        this.sprintSpeedModifier = pSprintSpeedModifier;
        this.predicateOnAvoidEntity = pPredicateOnAvoidEntity;
        this.pathNav = pMob.getNavigation();
        this.setFlags(EnumSet.of(Goal.Flag.MOVE));
        this.avoidEntityTargeting = TargetingConditions.forCombat().range((double) pMaxDistance).selector(pPredicateOnAvoidEntity.and(pAvoidPredicate));
    }

    public AvoidEntityGoal(PathfinderMob pMob, Class<T> pEntityClassToAvoid, float pMaxDistance, double pWalkSpeedModifier, double pSprintSpeedModifier, Predicate<LivingEntity> pPredicateOnAvoidEntity) {
        this(
                pMob,
                pEntityClassToAvoid,
                p_25049_ -> {
                    return true;
                },
                pMaxDistance,
                pWalkSpeedModifier,
                pSprintSpeedModifier,
                pPredicateOnAvoidEntity);
    }

    public boolean canUse() {
        this.toAvoid =
                this.mob.level.getNearestEntity(
                        this.mob.level.getEntitiesOfClass(
                                this.avoidClass,
                                this.mob.exactBoundingBox().inflate((double) this.maxDist, 3.0D, (double) this.maxDist),
                                p_148078_ -> {
                                    return true;
                                }),
                        this.avoidEntityTargeting,
                        this.mob,
                        this.mob.sectorPosition());
        if (this.toAvoid == null) {
            return false;
        } else {
            SectorVec3 target = DefaultRandomPos.getSectorPosAway(this.mob, 16, 7, this.toAvoid);
            if (target == null) {
                return false;
            } else if (target.relativeTo(this.toAvoid.sectorPosition()).lengthSqr() < this.toAvoid.distanceToSqr(this.mob)) {
                return false;
            } else {
                this.path = this.pathNav.createPath(target.blockPosition(), 0);
                return this.path != null;
            }
        }
    }

    public boolean canContinueToUse() {
        return !this.pathNav.isDone();
    }

    public void start() {
        this.pathNav.moveTo(this.path, this.walkSpeedModifier);
    }

    public void stop() {
        this.toAvoid = null;
    }

    public void tick() {
        if (this.mob.distanceToSqr(this.toAvoid) < 49.0D) {
            this.mob.getNavigation().setSpeedModifier(this.sprintSpeedModifier);
        } else {
            this.mob.getNavigation().setSpeedModifier(this.walkSpeedModifier);
        }
    }
}
