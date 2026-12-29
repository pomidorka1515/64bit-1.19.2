package com.mojang.blaze3d.vertex;

import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.io.InputStream;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class VectorAllocationTest {
    @Test
    void hotMethodsCannotConstructOrCopyTemporaryVectors() throws Exception {
        check("com/mojang/blaze3d/vertex/VertexConsumer", "normal", "putBulkData");
        check("com/mojang/blaze3d/vertex/BufferBuilder", "putBulkQuad", "makeQuadSortingPoints");
        check("com/mojang/blaze3d/vertex/SheetedDecalTextureGenerator", "endVertex");
        check("net/minecraft/client/model/geom/ModelPart$Cube", "compile");
        check("net/minecraft/client/particle/SingleQuadParticle", "render");
        check("net/minecraft/client/particle/DustColorTransitionParticle", "lerpColors");
        check("com/mojang/math/Vector3f", "transform");
        check("net/minecraft/client/renderer/LightTexture", "updateLightTexture");
    }

    private static void check(String owner, String... methods) throws Exception {
        try (InputStream stream = VectorAllocationTest.class.getResourceAsStream("/" + owner + ".class")) {
            new ClassReader(stream).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                    if (!Arrays.asList(methods).contains(name))
                        return null;
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override
                        public void visitTypeInsn(int opcode, String type) {
                            if (opcode == Opcodes.NEW || opcode == Opcodes.ANEWARRAY) {
                                assertNotEquals("com/mojang/math/Vector3f", type, owner + "." + name);
                            }
                        }

                        @Override
                        public void visitMethodInsn(int opcode, String type, String called, String desc, boolean isInterface) {
                            if (type.equals("com/mojang/math/Vector3f")) {
                                assertNotEquals("copy", called, owner + "." + name);
                            }
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
    }
}
