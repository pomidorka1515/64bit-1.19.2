package net.minecraft.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class HotPathPositionBytecodeTest {
    @Test
    void optimizedQueryPathsDoNotRegressToImmutableOffsets() throws IOException {
        check("world/level/block/CropBlock", Set.of("getGrowthSpeed"));
        check("world/level/block/SpreadingSnowyDirtBlock", Set.of("canBeGrass", "canPropagate", "randomTick"));
        check("world/level/levelgen/feature/SpringFeature", Set.of("place"));
        check("world/level/levelgen/feature/IceSpikeFeature", Set.of("place"));
        check("world/level/levelgen/feature/IcebergFeature", Set.of("carve", "generateIcebergBlock", "smooth", "belowIsAir", "removeFloatingSnowLayer"));
        for (String predicate : Set.of("StateTestingPredicate", "WouldSurvivePredicate", "HasSturdyFacePredicate", "InsideWorldBoundsPredicate")) {
            check("world/level/levelgen/blockpredicates/" + predicate, Set.of("test"));
        }
        check("world/level/material/FlowingFluid", Set.of("spread", "spreadToSides", "getSpread", "getSlopeDistance", "sourceNeighborCount"));
    }

    private static void check(String type, Set<String> methods) throws IOException {
        String resource = "/net/minecraft/" + type + ".class";
        try (var stream = HotPathPositionBytecodeTest.class.getResourceAsStream(resource)) {
            assertNotNull(stream, resource);
            new ClassReader(stream).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                    if (!methods.contains(name))
                        return null;
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override
                        public void visitTypeInsn(int opcode, String owner) {
                            assertFalse(opcode == Opcodes.NEW && owner.equals("net/minecraft/core/BlockPos"), type + "." + name + " constructs an immutable position");
                        }

                        @Override
                        public void visitMethodInsn(int opcode, String owner, String method, String descriptor, boolean isInterface) {
                            if (owner.startsWith("net/minecraft/core/BlockPos") && Set.of("above", "below", "north", "south", "east", "west", "relative", "offset").contains(method)) {
                                fail(type + "." + name + " allocates through " + method);
                            }
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
    }
}
