package net.minecraft.client.searchtree;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.List;

@OnlyIn(Dist.CLIENT)
public interface RefreshableSearchTree<T> extends SearchTree<T> {
    static <T> RefreshableSearchTree<T> empty() {
        return p_235203_ -> {
            return List.of();
        };
    }

    default void refresh() {}
}
