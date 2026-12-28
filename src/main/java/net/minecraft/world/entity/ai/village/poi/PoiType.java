package net.minecraft.world.entity.ai.village.poi;

import net.minecraft.core.Holder;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Set;
import java.util.function.Predicate;

public record PoiType(Set<BlockState> matchingStates, int maxTickets, int validRange) {
    public static final Predicate<Holder<PoiType>> NONE =
            p_218041_ -> {
                return false;
            };

    public PoiType {
        matchingStates = Set.copyOf(matchingStates);
    }

    public boolean is(BlockState pState) {
        return this.matchingStates.contains(pState);
    }
}
