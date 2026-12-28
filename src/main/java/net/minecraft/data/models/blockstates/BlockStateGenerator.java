package net.minecraft.data.models.blockstates;

import com.google.gson.JsonElement;

import net.minecraft.world.level.block.Block;

import java.util.function.Supplier;

public interface BlockStateGenerator extends Supplier<JsonElement> {
    Block getBlock();
}
