package net.minecraft.world.level.storage.loot;

import com.google.common.collect.Lists;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonSerializationContext;
import com.google.gson.JsonSerializer;
import com.mojang.logging.LogUtils;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;

import net.minecraft.Util;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.functions.FunctionUserBuilder;
import net.minecraft.world.level.storage.loot.functions.LootItemFunction;
import net.minecraft.world.level.storage.loot.functions.LootItemFunctions;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSet;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;

import org.apache.commons.lang3.ArrayUtils;
import org.slf4j.Logger;

import java.lang.reflect.Type;
import java.util.Iterator;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;

public class LootTable {
    static final Logger LOGGER = LogUtils.getLogger();
    public static final LootTable EMPTY = new LootTable(LootContextParamSets.EMPTY, new LootPool[0], new LootItemFunction[0]);
    public static final LootContextParamSet DEFAULT_PARAM_SET = LootContextParamSets.ALL_PARAMS;
    final LootContextParamSet paramSet;
    final LootPool[] pools;
    final LootItemFunction[] functions;
    private final BiFunction<ItemStack, LootContext, ItemStack> compositeFunction;

    LootTable(LootContextParamSet pParamSet, LootPool[] pPools, LootItemFunction[] pFunctions) {
        this.paramSet = pParamSet;
        this.pools = pPools;
        this.functions = pFunctions;
        this.compositeFunction = LootItemFunctions.compose(pFunctions);
    }

    public static Consumer<ItemStack> createStackSplitter(Consumer<ItemStack> pStackConsumer) {
        return p_79146_ -> {
            if (p_79146_.getCount() < p_79146_.getMaxStackSize()) {
                pStackConsumer.accept(p_79146_);
            } else {
                int i = p_79146_.getCount();

                while (i > 0) {
                    ItemStack itemstack = p_79146_.copy();
                    itemstack.setCount(Math.min(p_79146_.getMaxStackSize(), i));
                    i -= itemstack.getCount();
                    pStackConsumer.accept(itemstack);
                }
            }
        };
    }

    public void getRandomItemsRaw(LootContext pContext, Consumer<ItemStack> pStacksOut) {
        if (pContext.addVisitedTable(this)) {
            Consumer<ItemStack> consumer = LootItemFunction.decorate(this.compositeFunction, pStacksOut, pContext);

            for (LootPool lootpool : this.pools) {
                lootpool.addRandomItems(consumer, pContext);
            }

            pContext.removeVisitedTable(this);
        } else {
            LOGGER.warn("Detected infinite loop in loot tables");
        }
    }

    public void getRandomItems(LootContext pContextData, Consumer<ItemStack> pStacksOut) {
        this.getRandomItemsRaw(pContextData, createStackSplitter(pStacksOut));
    }

    public ObjectArrayList<ItemStack> getRandomItems(LootContext pContext) {
        ObjectArrayList<ItemStack> objectarraylist = new ObjectArrayList<>();
        this.getRandomItems(pContext, objectarraylist::add);
        return objectarraylist;
    }

    public LootContextParamSet getParamSet() {
        return this.paramSet;
    }

    public void validate(ValidationContext pValidator) {
        for (int i = 0; i < this.pools.length; ++i) {
            this.pools[i].validate(pValidator.forChild(".pools[" + i + "]"));
        }

        for (int j = 0; j < this.functions.length; ++j) {
            this.functions[j].validate(pValidator.forChild(".functions[" + j + "]"));
        }
    }

    public void fill(Container pContainer, LootContext pContext) {
        ObjectArrayList<ItemStack> objectarraylist = this.getRandomItems(pContext);
        RandomSource randomsource = pContext.getRandom();
        List<Integer> list = this.getAvailableSlots(pContainer, randomsource);
        this.shuffleAndSplitItems(objectarraylist, list.size(), randomsource);

        for (ItemStack itemstack : objectarraylist) {
            if (list.isEmpty()) {
                LOGGER.warn("Tried to over-fill a container");
                return;
            }

            if (itemstack.isEmpty()) {
                pContainer.setItem(list.remove(list.size() - 1), ItemStack.EMPTY);
            } else {
                pContainer.setItem(list.remove(list.size() - 1), itemstack);
            }
        }
    }

    private void shuffleAndSplitItems(ObjectArrayList<ItemStack> pStacks, int pEmptySlotsCount, RandomSource pRandom) {
        List<ItemStack> list = Lists.newArrayList();
        Iterator<ItemStack> iterator = pStacks.iterator();

        while (iterator.hasNext()) {
            ItemStack itemstack = iterator.next();
            if (itemstack.isEmpty()) {
                iterator.remove();
            } else if (itemstack.getCount() > 1) {
                list.add(itemstack);
                iterator.remove();
            }
        }

        while (pEmptySlotsCount - pStacks.size() - list.size() > 0 && !list.isEmpty()) {
            ItemStack itemstack2 = list.remove(Mth.nextInt(pRandom, 0, list.size() - 1));
            int i = Mth.nextInt(pRandom, 1, itemstack2.getCount() / 2);
            ItemStack itemstack1 = itemstack2.split(i);
            if (itemstack2.getCount() > 1 && pRandom.nextBoolean()) {
                list.add(itemstack2);
            } else {
                pStacks.add(itemstack2);
            }

            if (itemstack1.getCount() > 1 && pRandom.nextBoolean()) {
                list.add(itemstack1);
            } else {
                pStacks.add(itemstack1);
            }
        }

        pStacks.addAll(list);
        Util.shuffle(pStacks, pRandom);
    }

    private List<Integer> getAvailableSlots(Container pInventory, RandomSource pRandom) {
        ObjectArrayList<Integer> objectarraylist = new ObjectArrayList<>();

        for (int i = 0; i < pInventory.getContainerSize(); ++i) {
            if (pInventory.getItem(i).isEmpty()) {
                objectarraylist.add(i);
            }
        }

        Util.shuffle(objectarraylist, pRandom);
        return objectarraylist;
    }

    public static LootTable.Builder lootTable() {
        return new LootTable.Builder();
    }

    public static class Builder implements FunctionUserBuilder<LootTable.Builder> {
        private final List<LootPool> pools = Lists.newArrayList();
        private final List<LootItemFunction> functions = Lists.newArrayList();
        private LootContextParamSet paramSet = LootTable.DEFAULT_PARAM_SET;

        public LootTable.Builder withPool(LootPool.Builder pLootPool) {
            this.pools.add(pLootPool.build());
            return this;
        }

        public LootTable.Builder setParamSet(LootContextParamSet pParameterSet) {
            this.paramSet = pParameterSet;
            return this;
        }

        public LootTable.Builder apply(LootItemFunction.Builder pFunctionBuilder) {
            this.functions.add(pFunctionBuilder.build());
            return this;
        }

        public LootTable.Builder unwrap() {
            return this;
        }

        public LootTable build() {
            return new LootTable(this.paramSet, this.pools.toArray(new LootPool[0]), this.functions.toArray(new LootItemFunction[0]));
        }
    }

    public static class Serializer implements JsonDeserializer<LootTable>, JsonSerializer<LootTable> {
        public LootTable deserialize(JsonElement p_79173_, Type p_79174_, JsonDeserializationContext p_79175_) throws JsonParseException {
            JsonObject jsonobject = GsonHelper.convertToJsonObject(p_79173_, "loot table");
            LootPool[] alootpool = GsonHelper.getAsObject(jsonobject, "pools", new LootPool[0], p_79175_, LootPool[].class);
            LootContextParamSet lootcontextparamset = null;
            if (jsonobject.has("type")) {
                String s = GsonHelper.getAsString(jsonobject, "type");
                lootcontextparamset = LootContextParamSets.get(new ResourceLocation(s));
            }

            LootItemFunction[] alootitemfunction = GsonHelper.getAsObject(jsonobject, "functions", new LootItemFunction[0], p_79175_, LootItemFunction[].class);
            return new LootTable(lootcontextparamset != null ? lootcontextparamset : LootContextParamSets.ALL_PARAMS, alootpool, alootitemfunction);
        }

        public JsonElement serialize(LootTable p_79177_, Type p_79178_, JsonSerializationContext p_79179_) {
            JsonObject jsonobject = new JsonObject();
            if (p_79177_.paramSet != LootTable.DEFAULT_PARAM_SET) {
                ResourceLocation resourcelocation = LootContextParamSets.getKey(p_79177_.paramSet);
                if (resourcelocation != null) {
                    jsonobject.addProperty("type", resourcelocation.toString());
                } else {
                    LootTable.LOGGER.warn("Failed to find id for param set {}", (Object) p_79177_.paramSet);
                }
            }

            if (p_79177_.pools.length > 0) {
                jsonobject.add("pools", p_79179_.serialize(p_79177_.pools));
            }

            if (!ArrayUtils.isEmpty((Object[]) p_79177_.functions)) {
                jsonobject.add("functions", p_79179_.serialize(p_79177_.functions));
            }

            return jsonobject;
        }
    }
}
