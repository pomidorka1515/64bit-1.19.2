package net.minecraft.client.gui.font.providers;

import com.mojang.blaze3d.font.GlyphProvider;

import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import javax.annotation.Nullable;

@OnlyIn(Dist.CLIENT)
public interface GlyphProviderBuilder {
    @Nullable
    GlyphProvider create(ResourceManager pResourceManager);
}
