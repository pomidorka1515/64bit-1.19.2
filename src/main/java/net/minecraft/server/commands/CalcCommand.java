package net.minecraft.server.commands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.CoordinateExpression;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;

public final class CalcCommand {
    private static final SimpleCommandExceptionType INVALID_EXPRESSION = new SimpleCommandExceptionType(Component.literal("Invalid expression. Check the highlighted expression for details."));

    private CalcCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("calc")
                        .then(Commands.argument("expression", StringArgumentType.greedyString()).executes(context -> {
                            String result;
                            try {
                                result = CoordinateExpression.parseUnbounded(StringArgumentType.getString(context, "expression")).toDisplayString();
                            } catch (RuntimeException exception) {
                                throw INVALID_EXPRESSION.createWithContext(new StringReader(context.getInput()));
                            }
                            context.getSource()
                                    .sendSuccess(
                                            Component.literal(result)
                                                    .withStyle(style -> style.withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, result))
                                                            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.translatable("chat.copy.click")))),
                                            false);
                            return 1;
                        })));
    }
}
