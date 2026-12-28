package net.minecraft.client.gui.components;

import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.List;

@OnlyIn(Dist.CLIENT)
public interface TooltipAccessor {
    List<FormattedCharSequence> getTooltip();
}
