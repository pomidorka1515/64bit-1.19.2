package com.mojang.blaze3d.font;

import it.unimi.dsi.fastutil.ints.IntSet;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import javax.annotation.Nullable;

@OnlyIn(Dist.CLIENT)
public interface GlyphProvider extends AutoCloseable {
    default void close() {}

    @Nullable
    default GlyphInfo getGlyph(int pCharacter) {
        return null;
    }

    IntSet getSupportedGlyphs();
}
