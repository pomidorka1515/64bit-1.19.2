package net.minecraft.server.commands;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.commands.CommandSourceStack;
import org.junit.jupiter.api.Test;

class GeneratorCommandTest {
    @Test
    void exposesOnlyIndependentApprovedArguments() {
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        GeneratorCommand.register(dispatcher);
        assertNull(dispatcher.getRoot().getChild("farlands"));
        var root = dispatcher.getRoot().getChild("generator");
        assertEquals(Set.of("mode", "precision", "confirm"), names(root));
        assertEquals(Set.of("32bit", "32bit-stable-shifts", "64bit", "64bit-stable-shifts", "64bit-patched", "help"), names(root.getChild("mode")));
        assertEquals(Set.of("precise", "lossy", "help"), names(root.getChild("precision")));
        assertNotNull(root.getCommand(), "Bare /generator must handle usage and the superflat restriction");
        assertNull(root.getChild("mode").getCommand());
        assertNull(root.getChild("precision").getCommand());
    }

    private static Set<String> names(CommandNode<CommandSourceStack> node) {
        return node.getChildren().stream().map(CommandNode::getName).collect(Collectors.toSet());
    }
}
