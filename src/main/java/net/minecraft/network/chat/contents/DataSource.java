package net.minecraft.network.chat.contents;

import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.CompoundTag;

import java.util.stream.Stream;

@FunctionalInterface
public interface DataSource {
    Stream<CompoundTag> getData(CommandSourceStack pSource) throws CommandSyntaxException;
}
