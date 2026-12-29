package net.minecraft.world.entity;

import static org.junit.jupiter.api.Assertions.*;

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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.SectorVec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;
import sun.misc.Unsafe;

class EntityOnPosTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void stateQueriesMatchOwnedPositionsAcrossWideCoordinatesAndOffsets() throws Exception {
        TestLevel level = level();
        TestEntity entity = new TestEntity(level);
        for (Int1088 coordinate : new Int1088[] {Int1088.fromLong(-1), Int1088.ONE.shiftLeftSaturated(128), Int1088.MIN, Int1088.MAX}) {
            for (double y : new double[] {-0.01D, 0.0D, 64.0D, 64.1D, 64.75D}) {
                entity.moveTo(SectorVec3.fromBlockAndFraction(coordinate, 0.75D, y, coordinate, 0.25D), 0, 0);
                for (float offset : new float[] {0.2F, 1.0E-5F}) {
                    int baseY = Mth.floor(y - (double) offset);
                    level.base = new BlockPos(coordinate, baseY, coordinate);
                    for (BlockState base : new BlockState[] {Blocks.AIR.defaultBlockState(), Blocks.STONE.defaultBlockState()}) {
                        level.baseState = base;
                        for (BlockState below : new BlockState[] {Blocks.AIR.defaultBlockState(), Blocks.STONE.defaultBlockState(), Blocks.OAK_FENCE_GATE.defaultBlockState()}) {
                            level.belowState = below;
                            BlockPos expected = base.isAir() && below.is(Blocks.OAK_FENCE_GATE) ? level.base.below() : level.base;
                            BlockPos actual = offset == 0.2F ? entity.getOnPosLegacy() : entity.getOnPos();
                            assertEquals(expected, actual);
                            assertFalse(actual instanceof BlockPos.MutableBlockPos);
                            assertSame(level.getBlockState(expected), offset == 0.2F ? entity.getBlockStateOnLegacy() : entity.getBlockStateOn());
                            try (var scratch = BlockPosScratch.acquire()) {
                                scratch.pos().set(123, 456, 789);
                                assertEquals(expected, actual);
                            }
                        }
                    }
                }
                BlockPos movement = entity.getBlockPosBelowThatAffectsMyMovement();
                assertEquals(new BlockPos(coordinate, Mth.floor(y - 0.5000001D), coordinate), movement);
                assertSame(level.getBlockState(movement), entity.getBlockStateBelowThatAffectsMyMovement());
                assertEquals(level.getBlockState(movement).getBlock().getSpeedFactor(), entity.getBlockSpeedFactor());
                assertEquals(level.getBlockState(movement).getBlock().getJumpFactor(), entity.getBlockJumpFactor());
            }
        }
    }

    @Test
    void stateOnlyPathsDoNotMaterializePositions() throws Exception {
        try (var input = Entity.class.getResourceAsStream("Entity.class")) {
            assertNotNull(input);
            new ClassReader(input)
                    .accept(
                            new ClassVisitor(Opcodes.ASM9) {
                                @Override
                                public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                                    if (!List.of("getOnPosState", "getBlockStateOn", "getBlockStateOnLegacy", "getBlockStateBelowThatAffectsMyMovement", "setBlockPosBelowThatAffectsMyMovement", "getBlockSpeedFactor", "getBlockJumpFactor")
                                                    .contains(name))
                                        return null;
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        @Override
                                        public void visitTypeInsn(int opcode, String type) {
                                            assertFalse(opcode == Opcodes.NEW && type.startsWith("net/minecraft/core/BlockPos"), name);
                                        }

                                        @Override
                                        public void visitMethodInsn(int opcode, String owner, String method, String desc, boolean isInterface) {
                                            assertFalse(List.of("getOnPos", "getOnPosLegacy", "getBlockPosBelowThatAffectsMyMovement", "below", "immutable").contains(method), name + " calls " + method);
                                        }
                                    };
                                }
                            },
                            ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
    }

    private static TestLevel level() throws Exception {
        var field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (TestLevel) ((Unsafe) field.get(null)).allocateInstance(TestLevel.class);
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
        private BlockPos base;
        private BlockState baseState;
        private BlockState belowState;

        private TestLevel() {
            super(null, null, null, null, null, null, null, false, 0, List.of(), false);
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            if (pos.equals(base))
                return baseState;
            if (base != null && pos.getX().equals(base.getX()) && pos.getZ().equals(base.getZ()) && pos.getY() == base.getY() - 1)
                return belowState;
            return Blocks.AIR.defaultBlockState();
        }
    }
}
