package net.minecraft.network.chat;

import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.world.entity.Entity;

import java.util.Optional;

import javax.annotation.Nullable;

public interface ComponentContents {
    ComponentContents EMPTY =
            new ComponentContents() {
                public String toString() {
                    return "empty";
                }
            };

    default <T> Optional<T> visit(FormattedText.StyledContentConsumer<T> pStyledContentConsumer, Style pStyle) {
        return Optional.empty();
    }

    default <T> Optional<T> visit(FormattedText.ContentConsumer<T> pContentConsumer) {
        return Optional.empty();
    }

    default MutableComponent resolve(@Nullable CommandSourceStack pNbtPathPattern, @Nullable Entity pEntity, int pRecursionDepth) throws CommandSyntaxException {
        return MutableComponent.create(this);
    }
}
