package net.minecraft.server.commands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.Vec2Argument;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.phys.SectorVec3;

import java.util.Locale;

public class WorldBorderCommand {
    private static final SimpleCommandExceptionType ERROR_SAME_CENTER = new SimpleCommandExceptionType(Component.translatable("commands.worldborder.center.failed"));
    private static final SimpleCommandExceptionType ERROR_SAME_SIZE = new SimpleCommandExceptionType(Component.translatable("commands.worldborder.set.failed.nochange"));
    private static final SimpleCommandExceptionType ERROR_TOO_SMALL = new SimpleCommandExceptionType(Component.translatable("commands.worldborder.set.failed.small"));
    private static final SimpleCommandExceptionType ERROR_TOO_BIG = new SimpleCommandExceptionType(Component.translatable("commands.worldborder.set.failed.big", 5.9999968E7D));
    private static final SimpleCommandExceptionType ERROR_TOO_FAR_OUT = new SimpleCommandExceptionType(Component.translatable("commands.worldborder.set.failed.far", 2.9999984E7D));
    private static final SimpleCommandExceptionType ERROR_SAME_WARNING_TIME = new SimpleCommandExceptionType(Component.translatable("commands.worldborder.warning.time.failed"));
    private static final SimpleCommandExceptionType ERROR_SAME_WARNING_DISTANCE = new SimpleCommandExceptionType(Component.translatable("commands.worldborder.warning.distance.failed"));
    private static final SimpleCommandExceptionType ERROR_SAME_DAMAGE_BUFFER = new SimpleCommandExceptionType(Component.translatable("commands.worldborder.damage.buffer.failed"));
    private static final SimpleCommandExceptionType ERROR_SAME_DAMAGE_AMOUNT = new SimpleCommandExceptionType(Component.translatable("commands.worldborder.damage.amount.failed"));

    public static void register(CommandDispatcher<CommandSourceStack> pDispatcher) {
        pDispatcher.register(
                Commands.literal("worldborder")
                        .requires(p_139268_ -> {
                            return p_139268_.hasPermission(2);
                        })
                        .then(
                                Commands.literal("add")
                                        .then(
                                                Commands.argument("distance", DoubleArgumentType.doubleArg(-5.9999968E7D, 5.9999968E7D))
                                                        .executes(p_139290_ -> {
                                                            return setSize(p_139290_.getSource(), p_139290_.getSource().getLevel().getWorldBorder().getSize() + DoubleArgumentType.getDouble(p_139290_, "distance"), 0L);
                                                        })
                                                        .then(
                                                                Commands.argument("time", IntegerArgumentType.integer(0))
                                                                        .executes(p_139288_ -> {
                                                                            return setSize(
                                                                                    p_139288_.getSource(),
                                                                                    p_139288_.getSource().getLevel().getWorldBorder().getSize() + DoubleArgumentType.getDouble(p_139288_, "distance"),
                                                                                    p_139288_.getSource().getLevel().getWorldBorder().getLerpRemainingTime() + (long) IntegerArgumentType.getInteger(p_139288_, "time") * 1000L);
                                                                        }))))
                        .then(
                                Commands.literal("set")
                                        .then(
                                                Commands.argument("distance", DoubleArgumentType.doubleArg(-5.9999968E7D, 5.9999968E7D))
                                                        .executes(p_139286_ -> {
                                                            return setSize(p_139286_.getSource(), DoubleArgumentType.getDouble(p_139286_, "distance"), 0L);
                                                        })
                                                        .then(
                                                                Commands.argument("time", IntegerArgumentType.integer(0))
                                                                        .executes(p_139284_ -> {
                                                                            return setSize(p_139284_.getSource(), DoubleArgumentType.getDouble(p_139284_, "distance"), (long) IntegerArgumentType.getInteger(p_139284_, "time") * 1000L);
                                                                        }))))
                        .then(
                                Commands.literal("center")
                                        .then(
                                                Commands.argument("pos", Vec2Argument.vec2())
                                                        .executes(p_139282_ -> {
                                                            return setCenter(p_139282_.getSource(), Vec2Argument.getExactVec2(p_139282_, "pos"));
                                                        })))
                        .then(
                                Commands.literal("damage")
                                        .then(
                                                Commands.literal("amount")
                                                        .then(
                                                                Commands.argument("damagePerBlock", FloatArgumentType.floatArg(0.0F))
                                                                        .executes(p_139280_ -> {
                                                                            return setDamageAmount(p_139280_.getSource(), FloatArgumentType.getFloat(p_139280_, "damagePerBlock"));
                                                                        })))
                                        .then(
                                                Commands.literal("buffer")
                                                        .then(
                                                                Commands.argument("distance", FloatArgumentType.floatArg(0.0F))
                                                                        .executes(p_139278_ -> {
                                                                            return setDamageBuffer(p_139278_.getSource(), FloatArgumentType.getFloat(p_139278_, "distance"));
                                                                        }))))
                        .then(
                                Commands.literal("get")
                                        .executes(p_139276_ -> {
                                            return getSize(p_139276_.getSource());
                                        }))
                        .then(
                                Commands.literal("warning")
                                        .then(
                                                Commands.literal("distance")
                                                        .then(
                                                                Commands.argument("distance", IntegerArgumentType.integer(0))
                                                                        .executes(p_139266_ -> {
                                                                            return setWarningDistance(p_139266_.getSource(), IntegerArgumentType.getInteger(p_139266_, "distance"));
                                                                        })))
                                        .then(
                                                Commands.literal("time")
                                                        .then(
                                                                Commands.argument("time", IntegerArgumentType.integer(0))
                                                                        .executes(p_139249_ -> {
                                                                            return setWarningTime(p_139249_.getSource(), IntegerArgumentType.getInteger(p_139249_, "time"));
                                                                        })))));
    }

    private static int setDamageBuffer(CommandSourceStack pSource, float pDistance) throws CommandSyntaxException {
        WorldBorder worldborder = pSource.getServer().overworld().getWorldBorder();
        if (worldborder.getDamageSafeZone() == (double) pDistance) {
            throw ERROR_SAME_DAMAGE_BUFFER.create();
        } else {
            worldborder.setDamageSafeZone((double) pDistance);
            pSource.sendSuccess(Component.translatable("commands.worldborder.damage.buffer.success", String.format(Locale.ROOT, "%.2f", pDistance)), true);
            return (int) pDistance;
        }
    }

    private static int setDamageAmount(CommandSourceStack pSource, float pDamagePerBlock) throws CommandSyntaxException {
        WorldBorder worldborder = pSource.getServer().overworld().getWorldBorder();
        if (worldborder.getDamagePerBlock() == (double) pDamagePerBlock) {
            throw ERROR_SAME_DAMAGE_AMOUNT.create();
        } else {
            worldborder.setDamagePerBlock((double) pDamagePerBlock);
            pSource.sendSuccess(Component.translatable("commands.worldborder.damage.amount.success", String.format(Locale.ROOT, "%.2f", pDamagePerBlock)), true);
            return (int) pDamagePerBlock;
        }
    }

    private static int setWarningTime(CommandSourceStack pSource, int pTime) throws CommandSyntaxException {
        WorldBorder worldborder = pSource.getServer().overworld().getWorldBorder();
        if (worldborder.getWarningTime() == pTime) {
            throw ERROR_SAME_WARNING_TIME.create();
        } else {
            worldborder.setWarningTime(pTime);
            pSource.sendSuccess(Component.translatable("commands.worldborder.warning.time.success", pTime), true);
            return pTime;
        }
    }

    private static int setWarningDistance(CommandSourceStack pSource, int pDistance) throws CommandSyntaxException {
        WorldBorder worldborder = pSource.getServer().overworld().getWorldBorder();
        if (worldborder.getWarningBlocks() == pDistance) {
            throw ERROR_SAME_WARNING_DISTANCE.create();
        } else {
            worldborder.setWarningBlocks(pDistance);
            pSource.sendSuccess(Component.translatable("commands.worldborder.warning.distance.success", pDistance), true);
            return pDistance;
        }
    }

    private static int getSize(CommandSourceStack pSource) {
        double d0 = pSource.getServer().overworld().getWorldBorder().getSize();
        pSource.sendSuccess(Component.translatable("commands.worldborder.get", String.format(Locale.ROOT, "%.0f", d0)), false);
        return Mth.floor(d0 + 0.5D);
    }

    private static int setCenter(CommandSourceStack source, SectorVec3 position) throws CommandSyntaxException {
        WorldBorder worldborder = source.getServer().overworld().getWorldBorder();
        SectorVec3 center = worldborder.getExactCenter();
        if (center.blockX().equals(position.blockX()) && center.subX() == position.subX() && center.blockZ().equals(position.blockZ()) && center.subZ() == position.subZ()) throw ERROR_SAME_CENTER.create();
        worldborder.setCenter(position);
        source.sendSuccess(Component.translatable("commands.worldborder.center.success", formatCenter(position.blockX(), position.subX()), formatCenter(position.blockZ(), position.subZ())), true);
        return 0;
    }

    private static String formatCenter(net.minecraft.core.Int1088 block, double fraction) {
        boolean negative = block.signum() < 0;
        int cents = negative ? (int) Math.ceil(fraction * 100.0D - 0.5D) : (int) Math.floor(fraction * 100.0D + 0.5D);
        if (cents == 100) {
            block = block.addSaturated(net.minecraft.core.Int1088.ONE);
            cents = 0;
        }
        if (negative && cents != 0) {
            block = block.addSaturated(net.minecraft.core.Int1088.ONE);
            cents = 100 - cents;
        }
        String integer = block.toString();
        if (negative && block.signum() == 0) integer = "-0";
        return integer + "." + (cents < 10 ? "0" : "") + cents;
    }

    private static int setSize(CommandSourceStack pSource, double pNewSize, long pTime) throws CommandSyntaxException {
        WorldBorder worldborder = pSource.getServer().overworld().getWorldBorder();
        double d0 = worldborder.getSize();
        if (d0 == pNewSize) {
            throw ERROR_SAME_SIZE.create();
        } else if (pNewSize < 1.0D) {
            throw ERROR_TOO_SMALL.create();
        } else if (pNewSize > 5.9999968E7D) {
            throw ERROR_TOO_BIG.create();
        } else {
            if (pTime > 0L) {
                worldborder.lerpSizeBetween(d0, pNewSize, pTime);
                if (pNewSize > d0) {
                    pSource.sendSuccess(Component.translatable("commands.worldborder.set.grow", String.format(Locale.ROOT, "%.1f", pNewSize), Long.toString(pTime / 1000L)), true);
                } else {
                    pSource.sendSuccess(Component.translatable("commands.worldborder.set.shrink", String.format(Locale.ROOT, "%.1f", pNewSize), Long.toString(pTime / 1000L)), true);
                }
            } else {
                worldborder.setSize(pNewSize);
                pSource.sendSuccess(Component.translatable("commands.worldborder.set.immediate", String.format(Locale.ROOT, "%.1f", pNewSize)), true);
            }

            return (int) (pNewSize - d0);
        }
    }
}
