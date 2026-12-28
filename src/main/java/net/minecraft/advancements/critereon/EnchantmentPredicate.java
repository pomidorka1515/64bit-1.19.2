package net.minecraft.advancements.critereon;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;

import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.item.enchantment.Enchantment;

import java.util.Map;

import javax.annotation.Nullable;

public class EnchantmentPredicate {
    public static final EnchantmentPredicate ANY = new EnchantmentPredicate();
    public static final EnchantmentPredicate[] NONE = new EnchantmentPredicate[0];
    @Nullable private final Enchantment enchantment;
    private final MinMaxBounds.Longs level;

    public EnchantmentPredicate() {
        this.enchantment = null;
        this.level = MinMaxBounds.Longs.ANY;
    }

    public EnchantmentPredicate(@Nullable Enchantment pEnchantment, MinMaxBounds.Longs pLevel) {
        this.enchantment = pEnchantment;
        this.level = pLevel;
    }

    public boolean containedIn(Map<Enchantment, Long> pEnchantments) {
        if (this.enchantment != null) {
            if (!pEnchantments.containsKey(this.enchantment)) {
                return false;
            }

            long i = pEnchantments.get(this.enchantment);
            if (this.level != MinMaxBounds.Longs.ANY && !this.level.matches(i)) {
                return false;
            }
        } else if (this.level != MinMaxBounds.Longs.ANY) {
            for (Long integer : pEnchantments.values()) {
                if (this.level.matches(integer)) {
                    return true;
                }
            }

            return false;
        }

        return true;
    }

    public JsonElement serializeToJson() {
        if (this == ANY) {
            return JsonNull.INSTANCE;
        } else {
            JsonObject jsonobject = new JsonObject();
            if (this.enchantment != null) {
                jsonobject.addProperty("enchantment", Registry.ENCHANTMENT.getKey(this.enchantment).toString());
            }

            jsonobject.add("levels", this.level.serializeToJson());
            return jsonobject;
        }
    }

    public static EnchantmentPredicate fromJson(@Nullable JsonElement pJson) {
        if (pJson != null && !pJson.isJsonNull()) {
            JsonObject jsonobject = GsonHelper.convertToJsonObject(pJson, "enchantment");
            Enchantment enchantment = null;
            if (jsonobject.has("enchantment")) {
                ResourceLocation resourcelocation = new ResourceLocation(GsonHelper.getAsString(jsonobject, "enchantment"));
                enchantment =
                        Registry.ENCHANTMENT
                                .getOptional(resourcelocation)
                                .orElseThrow(() -> {
                                    return new JsonSyntaxException("Unknown enchantment '" + resourcelocation + "'");
                                });
            }

            MinMaxBounds.Longs minmaxbounds$longs = MinMaxBounds.Longs.fromJson(jsonobject.get("levels"));
            return new EnchantmentPredicate(enchantment, minmaxbounds$longs);
        } else {
            return ANY;
        }
    }

    public static EnchantmentPredicate[] fromJsonArray(@Nullable JsonElement pJson) {
        if (pJson != null && !pJson.isJsonNull()) {
            JsonArray jsonarray = GsonHelper.convertToJsonArray(pJson, "enchantments");
            EnchantmentPredicate[] aenchantmentpredicate = new EnchantmentPredicate[jsonarray.size()];

            for (int i = 0; i < aenchantmentpredicate.length; ++i) {
                aenchantmentpredicate[i] = fromJson(jsonarray.get(i));
            }

            return aenchantmentpredicate;
        } else {
            return NONE;
        }
    }
}
