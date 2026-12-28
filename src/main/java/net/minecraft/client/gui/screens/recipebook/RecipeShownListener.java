package net.minecraft.client.gui.screens.recipebook;

import net.minecraft.world.item.crafting.Recipe;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.List;

@OnlyIn(Dist.CLIENT)
public interface RecipeShownListener {
    void recipesShown(List<Recipe<?>> pRecipes);
}
