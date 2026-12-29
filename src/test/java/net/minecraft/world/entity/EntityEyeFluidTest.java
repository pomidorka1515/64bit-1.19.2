package net.minecraft.world.entity;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Method;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPosScratch;
import net.minecraft.core.Int1088;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.SectorVec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;
import sun.misc.Unsafe;

class EntityEyeFluidTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void eyeQueriesReuseCachedFeetOrBorrowIndependentExactPositions() throws Exception {
        var field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        TestLevel level = (TestLevel) ((Unsafe) field.get(null)).allocateInstance(TestLevel.class);
        TestEntity entity = new TestEntity(level);
        Method update = Entity.class.getDeclaredMethod("updateFluidOnEyes");
        update.setAccessible(true);
        var eyeHeight = Entity.class.getDeclaredField("eyeHeight");
        eyeHeight.setAccessible(true);
        for (Int1088 coordinate : new Int1088[] {Int1088.fromLong(-1), Int1088.ONE.shiftLeftSaturated(128), Int1088.MIN, Int1088.MAX}) {
            for (double y : new double[] {-0.1D, 64.0D, 64.9D}) {
                entity.moveTo(SectorVec3.fromBlockAndFraction(coordinate, 0.25D, y, coordinate, 0.75D), 0, 0);
                for (float height : new float[] {0.15F, 1.62F}) {
                    eyeHeight.setFloat(entity, height);
                    BlockPos feet = entity.blockPosition();
                    int eyeY = Mth.floor(entity.getEyeY() - (double) 0.11111111F);
                    level.expected = new BlockPos(coordinate, eyeY, coordinate);
                    level.cached = feet;
                    level.sameBlock = eyeY == feet.getY();
                    try (var scratch = BlockPosScratch.acquire()) {
                        BlockPos.MutableBlockPos outer = scratch.pos().set(123, 456, 789);
                        update.invoke(entity);
                        assertEquals(new BlockPos(123, 456, 789), outer);
                        assertSame(feet, entity.blockPosition());
                    }
                }
            }
        }
    }

    @Test
    void eyeUpdateDoesNotAllocatePositionsOrCaptureCallbacks() throws Exception {
        try (var input = Entity.class.getResourceAsStream("Entity.class")) {
            assertNotNull(input);
            new ClassReader(input)
                    .accept(
                            new ClassVisitor(Opcodes.ASM9) {
                                @Override
                                public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                                    if (!name.equals("updateFluidOnEyes"))
                                        return null;
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        @Override
                                        public void visitTypeInsn(int opcode, String type) {
                                            assertFalse(opcode == Opcodes.NEW && type.startsWith("net/minecraft/core/BlockPos"));
                                        }

                                        @Override
                                        public void visitInvokeDynamicInsn(String name, String descriptor, Handle bootstrap, Object... args) {
                                            fail("Eye fluid update must not create capturing callbacks");
                                        }
                                    };
                                }
                            },
                            ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
    }

    private static class TestEntity extends Entity {
        TestEntity(TestLevel level) {
            super(EntityType.PIG, level);
        }

        protected void defineSynchedData() {}

        protected void readAdditionalSaveData(CompoundTag tag) {}

        protected void addAdditionalSaveData(CompoundTag tag) {}

        public Packet<?> getAddEntityPacket() {
            return null;
        }
    }

    private static class TestLevel extends ServerLevel {
        private BlockPos expected;
        private BlockPos cached;
        private boolean sameBlock;

        private TestLevel() {
            super(null, null, null, null, null, null, null, false, 0, List.of(), false);
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            assertEquals(expected, pos);
            if (sameBlock)
                assertSame(cached, pos);
            else
                assertInstanceOf(BlockPos.MutableBlockPos.class, pos);
            return Fluids.EMPTY.defaultFluidState();
        }
    }
}
