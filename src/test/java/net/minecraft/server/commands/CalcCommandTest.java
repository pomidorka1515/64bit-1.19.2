package net.minecraft.server.commands;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class CalcCommandTest {
    @Test
    void printsClickableExactResultWithoutCoordinateEvaluatorCaps() throws Exception {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        CalcCommand.register(dispatcher);
        CapturingSource source = new CapturingSource();

        assertEquals(1, dispatcher.execute("calc 2^16385", source));
        String largeResult = java.math.BigInteger.ONE.shiftLeft(16385).toString();
        assertEquals(largeResult, source.message.getString());
        assertEquals(ClickEvent.Action.COPY_TO_CLIPBOARD, source.message.getStyle().getClickEvent().getAction());
        assertEquals(largeResult, source.message.getStyle().getClickEvent().getValue());

        String longExpression = "1+".repeat(2100) + "1";
        assertEquals(1, dispatcher.execute("calc " + longExpression, source));
        assertEquals("2101", source.message.getString());

        assertEquals(1, dispatcher.execute("calc 2 ** 3", source));
        assertEquals("8", source.message.getString());
    }

    @Test
    void calcIsOmittedFromHelp() throws Exception {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        CalcCommand.register(dispatcher);
        HelpCommand.register(dispatcher);
        CapturingSource source = new CapturingSource();

        dispatcher.execute("help", source);
        assertTrue(source.messages.stream().noneMatch(message -> message.contains("/calc")));
        assertThrows(CommandSyntaxException.class, () -> dispatcher.execute("help calc", source));
    }

    private static final class CapturingSource extends CommandSourceStack {
        final List<String> messages = new ArrayList<>();
        Component message;

        CapturingSource() {
            super(null, Vec3.ZERO, Vec2.ZERO, null, 0, "test", Component.literal("test"), null, null);
        }

        @Override
        public void sendSuccess(Component message, boolean broadcast) {
            this.message = message;
            messages.add(message.getString());
        }
    }
}
