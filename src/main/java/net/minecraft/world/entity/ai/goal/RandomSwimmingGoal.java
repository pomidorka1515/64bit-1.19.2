package net.minecraft.world.entity.ai.goal;

import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.phys.SectorVec3;

import javax.annotation.Nullable;

public class RandomSwimmingGoal extends RandomStrollGoal {
    public RandomSwimmingGoal(PathfinderMob p_25753_, double p_25754_, int p_25755_) {
        super(p_25753_, p_25754_, p_25755_);
    }

    @Nullable
    protected SectorVec3 getPosition() {
        return BehaviorUtils.getRandomSwimmableSectorPos(this.mob, 10, 7);
    }
}
