package net.minecraft.commands.arguments;

import com.google.common.collect.Maps;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import net.minecraft.Util;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.SectorVec3;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;
import java.util.Collection;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;

import javax.annotation.Nullable;

public class EntityAnchorArgument implements ArgumentType<EntityAnchorArgument.Anchor> {
    private static final Collection<String> EXAMPLES = Arrays.asList("eyes", "feet");
    private static final DynamicCommandExceptionType ERROR_INVALID =
            new DynamicCommandExceptionType(p_90357_ -> {
                return Component.translatable("argument.anchor.invalid", p_90357_);
            });

    public static EntityAnchorArgument.Anchor getAnchor(CommandContext<CommandSourceStack> pContext, String pName) {
        return pContext.getArgument(pName, EntityAnchorArgument.Anchor.class);
    }

    public static EntityAnchorArgument anchor() {
        return new EntityAnchorArgument();
    }

    public EntityAnchorArgument.Anchor parse(StringReader p_90352_) throws CommandSyntaxException {
        int i = p_90352_.getCursor();
        String s = p_90352_.readUnquotedString();
        EntityAnchorArgument.Anchor entityanchorargument$anchor = EntityAnchorArgument.Anchor.getByName(s);
        if (entityanchorargument$anchor == null) {
            p_90352_.setCursor(i);
            throw ERROR_INVALID.createWithContext(p_90352_, s);
        } else {
            return entityanchorargument$anchor;
        }
    }

    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> pContext, SuggestionsBuilder pBuilder) {
        return SharedSuggestionProvider.suggest(EntityAnchorArgument.Anchor.BY_NAME.keySet(), pBuilder);
    }

    public Collection<String> getExamples() {
        return EXAMPLES;
    }

    public static enum Anchor {
        FEET(
                "feet",
                (p_90389_, p_90390_) -> {
                    return p_90389_;
                }),
        EYES(
                "eyes",
                (p_90382_, p_90383_) -> {
                    return p_90382_.add(0.0D, p_90383_.getEyeHeight(), 0.0D);
                });

        static final Map<String, EntityAnchorArgument.Anchor> BY_NAME =
                Util.make(
                        Maps.newHashMap(),
                        p_90387_ -> {
                            for (EntityAnchorArgument.Anchor entityanchorargument$anchor : values()) {
                                p_90387_.put(entityanchorargument$anchor.name, entityanchorargument$anchor);
                            }
                        });
        private final String name;
        private final BiFunction<Vec3, Entity, Vec3> transform;

        private Anchor(String p_90374_, BiFunction<Vec3, Entity, Vec3> p_90375_) {
            this.name = p_90374_;
            this.transform = p_90375_;
        }

        @Nullable
        public static EntityAnchorArgument.Anchor getByName(String pName) {
            return BY_NAME.get(pName);
        }

        public Vec3 apply(Entity pEntity) {
            return this.applyExact(pEntity).toExactVec3();
        }

        public SectorVec3 applyExact(Entity entity) {
            SectorVec3 position = entity.exactPosition();
            return this == EYES ? position.add(0.0D, entity.getEyeHeight(), 0.0D) : position;
        }

        public Vec3 apply(CommandSourceStack pSource) {
            Entity entity = pSource.getEntity();
            SectorVec3 position = pSource.getExactPosition();
            return (entity != null && this == EYES ? position.add(0.0D, entity.getEyeHeight(), 0.0D) : position).toExactVec3();
        }
    }
}
