package net.minecraft.world.entity;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.management.ThreadMXBean;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Int1088;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.entity.ai.behavior.LongJumpToRandomPos;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonChargePlayerPhase;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.ExactVec3;
import net.minecraft.world.phys.SectorAABB;
import net.minecraft.world.phys.SectorVec3;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class SectorEntityCoordinatesTest {
    private static volatile int lightProbeSink;

    @Test
    void scratchLightProbeMatchesImmutableProbeAcrossSeamsAndTeleports() {
        TestEntity entity = new TestEntity(null);
        BlockPos.MutableBlockPos sample = new BlockPos.MutableBlockPos();
        for (Int1088 base : new Int1088[] {Int1088.ZERO, Int1088.fromLong(Long.MAX_VALUE), Int1088.ONE.shiftLeftSaturated(1024), Int1088.MIN, Int1088.MAX}) {
            SectorVec3 old = position(base);
            entity.setSectorPosition(old);
            entity.setOldExactPosition(old);
            for (double distance : new double[] {-1.5D, 0.0D, 1.5D, 4_000_000.0D}) {
                entity.setSectorPosition(old.add(distance, -2.5D, -distance));
                for (float tick : new float[] {-0.25F, 0.0F, 0.125F, 0.5F, 0.875F, 1.0F, 1.25F}) {
                    assertEquals(entity.getLightProbeBlockPosition(tick), entity.getLightProbeBlockPosition(tick, sample));
                }
            }
        }
    }

    @Test
    void movingLightProbeReusesTheSampleWithoutCreatingWorldPositions() {
        var memory = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(memory.isThreadAllocatedMemorySupported());
        memory.setThreadAllocatedMemoryEnabled(true);
        TestEntity entity = new TestEntity(null);
        SectorVec3 old = position(Int1088.ONE.shiftLeftSaturated(1024));
        entity.setSectorPosition(old.add(1.5D, -2.5D, -1.25D));
        entity.setOldExactPosition(old);
        BlockPos.MutableBlockPos sample = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 40; ++i) sampleLightProbe(entity, sample);
        long before = memory.getCurrentThreadAllocatedBytes();
        sampleLightProbe(entity, sample);
        long bytes = memory.getCurrentThreadAllocatedBytes() - before;
        assertTrue(bytes < 2048, "20,000 light probes allocated " + bytes + " bytes");
    }

    private static void sampleLightProbe(TestEntity entity, BlockPos.MutableBlockPos sample) {
        int checksum = 0;
        for (int i = 0; i < 20_000; ++i) {
            entity.getLightProbeBlockPosition((i & 1023) / 1024.0F, sample);
            checksum += (int) sample.xLow() + sample.getY() + (int) sample.zLow();
        }
        lightProbeSink = checksum;
    }
    @Test
    void velocitySnapshotsAreLazyImmutableAndInvalidatedOnlyByChanges() {
        TestEntity entity = new TestEntity(null);
        Vec3 zero = entity.getDeltaMovement();
        assertSame(zero, entity.getDeltaMovement());
        entity.setDeltaMovement(0, 0, 0);
        assertSame(zero, entity.getDeltaMovement());
        entity.setDeltaMovement(1, 2, 3);
        Vec3 moving = entity.getDeltaMovement();
        assertSame(moving, entity.getDeltaMovement());
        assertEquals(new Vec3(0, 0, 0), zero);
        entity.setDeltaMovement(moving);
        assertSame(moving, entity.getDeltaMovement());
        entity.setDeltaMovement(-0.0, Double.NaN, Double.POSITIVE_INFINITY);
        Vec3 sanitized = entity.getDeltaMovement();
        assertEquals(Double.doubleToRawLongBits(-0.0), Double.doubleToRawLongBits(sanitized.x));
        assertEquals(0, sanitized.y);
        assertEquals(0, sanitized.z);
        assertEquals(new Vec3(1, 2, 3), moving);
    }

    @Test
    void poseAndUnitCubeBoundsPreserveWideCoordinatesAndWorldEdgeSaturation() {
        TestEntity entity = new TestEntity(null);
        for (Int1088 coordinate : coordinates()) {
            for (double fraction : new double[] {0.0D, 0.125D, 0.5D, 0.75D, Math.nextDown(1.0D)}) {
                SectorVec3 position = SectorVec3.fromBlockAndFraction(coordinate, fraction, 64.5D, coordinate.not(), fraction);
                entity.applyExactPosition(position);
                for (Pose pose : Pose.values()) {
                    EntityDimensions dimensions = entity.getDimensions(pose);
                    SectorAABB expected =
                            new SectorAABB(position.blockX(), position.subX(), position.y(), position.blockZ(), position.subZ(), position.blockX(), position.subX(), position.y() + dimensions.height, position.blockZ(), position.subZ())
                                    .inflate(dimensions.width * 0.5D, 0.0D, dimensions.width * 0.5D);
                    assertEquals(expected, entity.getSectorBoundingBoxForPose(pose));
                }
                SectorAABB expectedCube = SectorAABB.around(position.add(0.5D, 0.0D, 0.5D), 1.0D, 1.0D);
                SectorAABB actualCube = entity.exactUnitCubeAtPosition().getSectorBounds();
                AABB expectedLocal = expectedCube.toLocalAABB(position);
                AABB actualLocal = actualCube.toLocalAABB(position);
                assertEquals(expectedLocal.minX, actualLocal.minX, 1.0E-15D);
                assertEquals(expectedLocal.minZ, actualLocal.minZ, 1.0E-15D);
                assertEquals(expectedLocal.maxX, actualLocal.maxX, 1.0E-15D);
                assertEquals(expectedLocal.maxZ, actualLocal.maxZ, 1.0E-15D);
                assertEquals(expectedCube.minY(), actualCube.minY());
                assertEquals(expectedCube.maxY(), actualCube.maxY());
            }
        }
    }

    @Test
    void fallbackBoundsAreCachedAndInvalidatedWithPositionAndBoundingBox() {
        TestEntity entity = new TestEntity(null);
        entity.applyExactPosition(position(Int1088.ONE.shiftLeftSaturated(160)));
        entity.setBoundingBox(new AABB(0, 0, 0, 1, 1, 1));
        SectorAABB first = entity.getSectorBoundingBox();
        assertSame(first, entity.getSectorBoundingBox());
        AABB mirror = entity.exactBoundingBox();
        assertSame(first, mirror.getSectorBounds());
        assertSame(mirror, entity.exactBoundingBox());
        entity.applyExactPosition(entity.exactPosition().add(1, 0, 0));
        SectorAABB moved = entity.getSectorBoundingBox();
        assertNotEquals(first, moved);
        assertSame(moved, entity.getSectorBoundingBox());
        entity.setBoundingBox(AABB.fromSectorBounds(first));
        assertSame(first, entity.getSectorBoundingBox());
        entity.setBoundingBox(new AABB(0, 0, 0, 1, 1, 1));
        assertNotSame(first, entity.getSectorBoundingBox());
        assertEquals(moved, entity.getSectorBoundingBox());
    }

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void movementMutationHotPathsDoNotAllocateOrMaterializeVelocityVectors() throws Exception {
        for (String field : new String[] {"deltaX", "deltaY", "deltaZ"}) {
            assertEquals(double.class, Entity.class.getDeclaredField(field).getType());
        }
        try (InputStream input = Entity.class.getResourceAsStream("Entity.class")) {
            assertNotNull(input);
            new ClassReader(input)
                    .accept(
                            new ClassVisitor(Opcodes.ASM9) {
                                @Override
                                public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                                    if (!(name.equals("setDeltaMovement") || name.equals("moveRelative") || name.equals("applyFluidFlow") || name.equals("push") && descriptor.equals("(DDD)V")))
                                        return null;
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        @Override
                                        public void visitTypeInsn(int opcode, String type) {
                                            assertFalse(opcode == Opcodes.NEW && type.equals("net/minecraft/world/phys/Vec3"), name);
                                        }

                                        @Override
                                        public void visitMethodInsn(int opcode, String owner, String method, String desc, boolean isInterface) {
                                            assertNotEquals("getDeltaMovement", method, name);
                                        }
                                    };
                                }
                            },
                            ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
    }

    @Test
    void movementSettersSanitizeComponentsAndReturnIndependentSnapshots() {
        TestEntity entity = new TestEntity(null);
        assertEquals(Vec3.ZERO, entity.getDeltaMovement());
        double[] values = {0.0D, -0.0D, 1.25D, -3.5D, Double.MAX_VALUE, Double.MIN_VALUE, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (double x : values) {
            for (double y : values) {
                for (double z : values) {
                    Vec3 expected = new Vec3(Double.isFinite(x) ? x : 0.0D, Double.isFinite(y) ? y : 0.0D, Double.isFinite(z) ? z : 0.0D);
                    entity.setDeltaMovement(x, y, z);
                    Vec3 snapshot = entity.getDeltaMovement();
                    assertEquals(expected, snapshot);
                    entity.setDeltaMovement(Vec3.ZERO);
                    assertEquals(expected, snapshot);
                    entity.setDeltaMovement(new Vec3(x, y, z));
                    assertEquals(expected, entity.getDeltaMovement());
                }
            }
        }
    }

    @Test
    void scalarRelativeMovementAndPushMatchVectorArithmetic() {
        TestEntity entity = new TestEntity(null);
        for (Vec3 input :
                new Vec3[] {
                        Vec3.ZERO, new Vec3(-0.0D, -0.0D, -0.0D), new Vec3(1.0E-5D, 0, 0), new Vec3(0.1D, -0.2D, 0.3D), new Vec3(3, -4, 5), new Vec3(Double.MAX_VALUE, 0, 0), new Vec3(Double.NaN, 1, 0), new Vec3(Double.POSITIVE_INFINITY, 0, 1)}) {
            for (float yaw : new float[] {0, 45, -90, 179}) {
                for (float amount : new float[] {0, 0.1F, -2, Float.NaN, Float.POSITIVE_INFINITY}) {
                    Vec3 initial = new Vec3(-0.0D, 0.25D, -0.5D);
                    Vec3 acceleration = Vec3.ZERO;
                    if (!(input.lengthSqr() < 1.0E-7D)) {
                        Vec3 scaled = (input.lengthSqr() > 1.0D ? input.normalize() : input).scale(amount);
                        float sin = Mth.sin(yaw * ((float) Math.PI / 180F));
                        float cos = Mth.cos(yaw * ((float) Math.PI / 180F));
                        acceleration = new Vec3(scaled.x * cos - scaled.z * sin, scaled.y, scaled.z * cos + scaled.x * sin);
                    }
                    entity.setDeltaMovement(initial.add(acceleration));
                    Vec3 expected = entity.getDeltaMovement();
                    entity.setDeltaMovement(initial);
                    entity.setYRot(yaw);
                    entity.moveRelative(amount, input);
                    assertEquals(expected, entity.getDeltaMovement());
                    entity.setDeltaMovement(initial.add(input.x, input.y, input.z));
                    expected = entity.getDeltaMovement();
                    entity.setDeltaMovement(initial);
                    entity.push(input.x, input.y, input.z);
                    assertEquals(expected, entity.getDeltaMovement());
                }
            }
        }
    }

    @Test
    void scalarFluidFlowMatchesVectorOperations() throws Exception {
        Method apply = Entity.class.getDeclaredMethod("applyFluidFlow", double.class, double.class, double.class, int.class, double.class, boolean.class);
        apply.setAccessible(true);
        TestEntity entity = new TestEntity(null);
        for (Vec3 sum : new Vec3[] {Vec3.ZERO, new Vec3(1.0E-8D, 0, 0), new Vec3(0.1D, -0.2D, 0.3D), new Vec3(-1.0D, 0.5D, 2.0D)}) {
            for (Vec3 velocity : new Vec3[] {Vec3.ZERO, new Vec3(0.02D, -0.1D, 0.03D)}) {
                for (boolean normalize : new boolean[] {false, true}) {
                    for (int count : new int[] {1, 3, 64}) {
                        for (double scale : new double[] {0.0D, 0.0001D, 0.014D, -0.007D}) {
                            Vec3 expected = velocity;
                            if (sum.length() > 0.0D) {
                                Vec3 flow = sum.scale(1.0D / count);
                                if (normalize)
                                    flow = flow.normalize();
                                flow = flow.scale(scale);
                                if (Math.abs(velocity.x) < 0.003D && Math.abs(velocity.z) < 0.003D && flow.length() < 0.0045000000000000005D) {
                                    flow = flow.normalize().scale(0.0045000000000000005D);
                                }
                                expected = velocity.add(flow);
                            }
                            entity.setDeltaMovement(velocity);
                            apply.invoke(entity, sum.x, sum.y, sum.z, count, scale, normalize);
                            assertEquals(expected, entity.getDeltaMovement());
                        }
                    }
                }
            }
        }
    }

    @Test
    void targetAdaptersRetainExactCarriersRatherThanTheirDoubleMirrors() {
        DragonChargePlayerPhase charge = new DragonChargePlayerPhase(null);
        CapturingJump jump = new CapturingJump();
        for (Int1088 coordinate : coordinates()) {
            SectorVec3 target = position(coordinate);
            WalkTarget walk = new WalkTarget(target.toExactVec3(), 0.5F, 2);
            charge.setTarget(target.toExactVec3());
            jump.accept(target.toExactVec3());
            assertAll(
                    () -> assertEquals(target, walk.getTarget().currentExactPosition()), () -> assertEquals(target, charge.getExactFlyTargetLocation()), () -> assertEquals(target, ExactVec3.position(charge.getFlyTargetLocation())), () -> assertEquals(target, jump.target));
        }
        Vec3 ordinary = new Vec3(-2.75D, 64.5D, 3.125D);
        assertEquals(SectorVec3.fromApproximate(ordinary), new WalkTarget(ordinary, 1.0F, 0).getTarget().currentExactPosition());
        charge.setTarget(ordinary);
        assertEquals(SectorVec3.fromApproximate(ordinary), charge.getExactFlyTargetLocation());
    }

    @Test
    void concreteVehicleProjectileItemAndHangingConstructorsRetainWideAnchors() throws Exception {
        Level level = EntityLoadingTestLevel.create();
        Field random = Level.class.getDeclaredField("random");
        random.setAccessible(true);
        random.set(level, RandomSource.create(1088L));
        for (Int1088 coordinate : coordinates()) {
            SectorVec3 position = position(coordinate);
            Entity[] entities = {
                    new Boat(level, position),
                    new ItemEntity(level, position, new ItemStack(Items.STONE)),
                    new PrimedTnt(level, position, null),
                    new FireworkRocketEntity(level, position, new ItemStack(Items.FIREWORK_ROCKET))};
            for (Entity entity : entities) {
                assertEquals(position, entity.exactPosition(), entity.getClass().getSimpleName());
            }
            for (AbstractMinecart.Type type : AbstractMinecart.Type.values()) {
                Entity cart = AbstractMinecart.createMinecart(level, position, type);
                assertEquals(position, cart.exactPosition(), type.name());
                assertEquals(position, cart.oldExactPosition(), type.name());
            }
            ItemFrame frame = new ItemFrame(level, position.blockPosition(), Direction.NORTH);
            assertEquals(position.blockPosition(), frame.getPos());
            assertEquals(position.blockX(), frame.exactPosition().blockX());
        }
    }

    @Test
    void shulkerCustomBoundsRemainExactAfterLazyPositionUpdates() {
        var shulker = new Shulker(EntityType.SHULKER, EntityLoadingTestLevel.create());
        SectorVec3 start = position(Int1088.ONE.shiftLeftSaturated(160));
        shulker.applyExactPosition(start);
        var bounds = shulker.getSectorBoundingBox();
        assertSame(bounds, shulker.exactBoundingBox().getSectorBounds());
        shulker.applyExactPosition(start.add(2.0D, 3.0D, -2.0D));
        var moved = shulker.getSectorBoundingBox();
        assertEquals(bounds.minY() + 3.0D, moved.minY());
        assertEquals(bounds.minBlockX().addSaturated(2), moved.minBlockX());
        assertEquals(bounds.minBlockZ().addSaturated(-2), moved.minBlockZ());
        assertSame(moved, shulker.exactBoundingBox().getSectorBounds());
    }

    @Test
    void explicitBoundsSurviveReadsButMovementRestoresDimensionBounds() {
        TestEntity entity = new TestEntity(null);
        entity.noPhysics = true;
        SectorVec3 start = position(Int1088.ONE.shiftLeftSaturated(160));
        entity.applyExactPosition(start);
        var custom = AABB.fromSectorBounds(SectorAABB.around(start, 4.0D, 7.0D));
        entity.setBoundingBox(custom);
        assertSame(custom, entity.exactBoundingBox());
        assertSame(custom.getSectorBounds(), entity.getSectorBoundingBox());
        entity.move(MoverType.SELF, new Vec3(0.125D, 0.125D, 0.125D));
        assertEquals(7.0D, custom.getYsize());
        assertEquals(entity.getBbHeight(), entity.getSectorBoundingBox().getYsize(), 1.0E-7D);
        assertEquals(entity.getY(), entity.exactBoundingBox().minY);
    }

    @Test
    void movementCallbacksSeeFreshLazyStateAndIgnoreNoOpMoves() {
        TestEntity entity = new TestEntity(null);
        entity.noPhysics = true;
        SectorVec3 start = position(Int1088.ONE.shiftLeftSaturated(127));
        entity.applyExactPosition(start);
        SectorVec3 target = start.add(0.125D, 0.125D, 0.125D);
        int[] calls = {0};
        entity.setLevelCallback(
                new EntityInLevelCallback() {
                    public void onMove() {
                        calls[0]++;
                        assertEquals(target, entity.exactPosition());
                        assertEquals(target, ExactVec3.position(entity.exactPositionVector()));
                        assertEquals(target.blockPosition(), entity.blockPosition());
                        assertEquals(target.y(), entity.exactBoundingBox().minY);
                    }

                    public void onRemove(Entity.RemovalReason reason) {}
                });
        entity.move(MoverType.SELF, new Vec3(0.125D, 0.125D, 0.125D));
        entity.move(MoverType.SELF, Vec3.ZERO);
        entity.applyExactPosition(target);
        assertEquals(1, calls[0]);
    }

    @Test
    void subBlockMovementInvalidatesCarriersWithoutAllocatingReplacements() throws Exception {
        TestEntity entity = new TestEntity(null);
        entity.noPhysics = true;
        SectorVec3 start = position(Int1088.ONE.shiftLeftSaturated(1024));
        entity.moveTo(start, 0.0F, 0.0F);
        var oldBlock = entity.blockPosition();
        var oldChunk = entity.chunkPosition();
        var oldBounds = entity.exactBoundingBox();
        var oldVector = entity.exactPositionVector();
        entity.move(MoverType.SELF, new Vec3(0.125D, 0.125D, 0.125D));
        for (String name : new String[] {"sectorPosition", "position", "bb", "sectorBoundingBox"}) {
            var field = Entity.class.getDeclaredField(name);
            field.setAccessible(true);
            assertNull(field.get(entity), name + " should remain unmaterialized after movement");
        }
        assertTrue(entity.hasSectorPosition());
        assertEquals(64.625D, entity.getY());
        assertSame(oldBlock, entity.blockPosition());
        assertSame(oldChunk, entity.chunkPosition());
        SectorVec3 expected = start.add(0.125D, 0.125D, 0.125D);
        assertEquals(expected, entity.exactPosition());
        assertEquals(start, ExactVec3.position(oldVector));
        assertEquals(start, entity.oldExactPosition());
        assertEquals(start.y(), oldBounds.minY);
        assertEquals(expected.y(), entity.exactBoundingBox().minY);
        assertSame(entity.exactBoundingBox(), entity.exactBoundingBox());
        assertSame(entity.exactPositionVector(), entity.exactPositionVector());
        entity.move(MoverType.SELF, new Vec3(1.0D, 1.0D, -1.0D));
        assertEquals(expected.add(1.0D, 1.0D, -1.0D), entity.exactPosition());
        assertEquals(entity.exactPosition().blockPosition(), entity.blockPosition());
        assertEquals(new ChunkPos(entity.blockPosition()), entity.chunkPosition());
    }

    @Test
    void movementInterpolationBoundsAndDistanceCrossEveryLimbSeam() {
        TestEntity entity = new TestEntity(null);
        TestEntity other = new TestEntity(null);
        entity.noPhysics = true;
        for (int bit = 64; bit <= 1024; bit += 64) {
            for (int sign : new int[] {-1, 1}) {
                BigInteger base = BigInteger.ONE.shiftLeft(bit).multiply(BigInteger.valueOf(sign));
                SectorVec3 start = position(value(base.subtract(BigInteger.ONE)));
                entity.moveTo(start, 30.0F, -10.0F);
                entity.move(MoverType.SELF, new Vec3(1.5D, 0.5D, -1.5D));
                assertEquals(value(base.add(BigInteger.ONE)), entity.getBlockX());
                assertEquals(0.25D, entity.exactPosition().subX());
                assertEquals(new Vec3(1.5D, 0.5D, -1.5D), entity.sectorPositionDelta());
                assertEquals(start.add(0.75D, 0.25D, -0.75D), entity.interpolatedExactPosition(0.5F));
                assertEquals(entity.exactPosition().blockPosition(), entity.blockPosition());
                assertEquals(new ChunkPos(entity.blockPosition()), entity.chunkPosition());
                assertTrue(entity.getSectorBoundingBox().contains(entity.exactPosition().add(0.0D, 0.1D, 0.0D)));
                other.applyExactPosition(entity.exactPosition().add(0.25D, 0.5D, -0.125D));
                assertEquals(0.328125D, entity.distanceToSqr(other));
                entity.absMoveTo(start, 450.0F, 100.0F);
                assertEquals(start, entity.exactPosition());
                assertEquals(start, entity.oldExactPosition());
                assertEquals(90.0F, entity.getYRot());
                assertEquals(90.0F, entity.getXRot());
            }
        }
    }

    @Test
    void ridingTeleportAndDismountKeepWidePositions() {
        Level level = EntityLoadingTestLevel.create();
        TestEntity vehicle = new TestEntity(level);
        TestEntity passenger = new TestEntity(level);
        assertTrue(passenger.startRiding(vehicle, true));
        for (Int1088 coordinate : coordinates()) {
            SectorVec3 target = position(coordinate);
            vehicle.teleportTo(target);
            assertEquals(target, vehicle.exactPosition());
            assertEquals(target.withY(target.y() + vehicle.getPassengersRidingOffset() + passenger.getMyRidingOffset()), passenger.exactPosition());
        }
        passenger.stopRiding();
        SectorVec3 destination = position(Int1088.ONE.shiftLeftSaturated(1024)).add(0.5D, 1.0D, -0.5D);
        passenger.dismountToExact(destination);
        assertEquals(destination, passenger.exactPosition());
        assertEquals(destination, passenger.oldExactPosition());
        assertFalse(passenger.isPassenger());
    }

    @Test
    void movementSaturatesOutwardAndStillAllowsInwardMovement() {
        TestEntity entity = new TestEntity(null);
        entity.noPhysics = true;
        entity.moveTo(position(Int1088.MAX), 0.0F, 0.0F);
        entity.move(MoverType.SELF, new Vec3(2.0D, 0.0D, -2.0D));
        assertEquals(Int1088.MAX, entity.getBlockX());
        assertEquals(Math.nextDown(1.0D), entity.exactPosition().subX());
        assertEquals(Int1088.MIN, entity.getBlockZ());
        assertEquals(0.0D, entity.exactPosition().subZ());
        entity.move(MoverType.SELF, new Vec3(-1.0D, 0.0D, 1.0D));
        assertEquals(Int1088.MAX.subtractSaturated(Int1088.ONE), entity.getBlockX());
        assertEquals(Int1088.MIN.addSaturated(Int1088.ONE), entity.getBlockZ());
    }

    @Test
    void portalScalingMatchesIndependentDecimalOracle() throws Exception {
        Method scale = Entity.class.getDeclaredMethod("scalePortalPosition", SectorVec3.class, double.class);
        scale.setAccessible(true);
        for (Int1088 coordinate : coordinates()) {
            for (double fraction : new double[] {0.0D, 0.125D, 0.75D}) {
                SectorVec3 origin = SectorVec3.fromBlockAndFraction(coordinate, fraction, 72.5D, coordinate.not(), 1.0D - fraction - 0.125D);
                for (double factor : new double[] {0.125D, 1.0D, 8.0D}) {
                    SectorVec3 actual = (SectorVec3) scale.invoke(null, origin, factor);
                    assertAxis(origin.blockX(), origin.subX(), factor, actual.blockX(), actual.subX());
                    assertAxis(origin.blockZ(), origin.subZ(), factor, actual.blockZ(), actual.subZ());
                    assertEquals(origin.y(), actual.y());
                }
            }
        }
    }

    private static void assertAxis(Int1088 block, double fraction, double factor, Int1088 actualBlock, double actualFraction) {
        BigDecimal scaled = new BigDecimal(new BigInteger(block.toDecimalString())).add(new BigDecimal(fraction)).multiply(new BigDecimal(factor));
        BigInteger floor = scaled.setScale(0, RoundingMode.FLOOR).toBigIntegerExact();
        BigInteger min = BigInteger.ONE.shiftLeft(1087).negate();
        BigInteger max = BigInteger.ONE.shiftLeft(1087).subtract(BigInteger.ONE);
        if (floor.compareTo(min) < 0) {
            assertEquals(Int1088.MIN, actualBlock);
            assertEquals(0.0D, actualFraction);
        } else if (floor.compareTo(max) > 0) {
            assertEquals(Int1088.MAX, actualBlock);
            assertEquals(Math.nextDown(1.0D), actualFraction);
        } else {
            assertEquals(value(floor), actualBlock);
            assertEquals(scaled.subtract(new BigDecimal(floor)).doubleValue(), actualFraction);
        }
    }

    static Int1088[] coordinates() {
        List<Int1088> values = new ArrayList<>();
        values.add(Int1088.ZERO);
        values.add(Int1088.ONE);
        values.add(Int1088.fromLong(-1L));
        for (int bit : new int[] {53, 63, 127, 1024, 1084}) {
            BigInteger power = BigInteger.ONE.shiftLeft(bit);
            for (int sign : new int[] {-1, 1}) {
                for (int offset = -1; offset <= 1; offset++) {
                    values.add(value(power.multiply(BigInteger.valueOf(sign)).add(BigInteger.valueOf(offset))));
                }
            }
        }
        for (int bit = 64; bit <= 1024; bit += 64) {
            values.add(value(BigInteger.ONE.shiftLeft(bit).add(BigInteger.valueOf(7L))));
        }
        values.add(Int1088.fromDoubleFloorSaturated(Double.MAX_VALUE));
        values.add(Int1088.MIN);
        values.add(Int1088.MAX);
        return values.toArray(Int1088[] ::new);
    }

    static SectorVec3 position(Int1088 coordinate) {
        return SectorVec3.fromBlockAndFraction(coordinate, 0.75D, 64.5D, coordinate.not(), 0.25D);
    }

    private static Int1088 value(BigInteger value) {
        return Int1088.parseDecimal(value.toString());
    }

    private static final class TestEntity extends Entity {
        TestEntity(Level level) {
            super(EntityType.PIG, level);
        }

        protected void defineSynchedData() {}

        protected void readAdditionalSaveData(CompoundTag tag) {}

        protected void addAdditionalSaveData(CompoundTag tag) {}

        public Packet<?> getAddEntityPacket() {
            return null;
        }
    }

    private static final class CapturingJump extends LongJumpToRandomPos<Mob> {
        private SectorVec3 target;

        CapturingJump() {
            super(UniformInt.of(1, 2), 1, 1, 1.0F, mob -> null);
        }

        void accept(Vec3 target) {
            this.calculateOptimalJumpVector(null, target);
        }

        @Override
        protected Vec3 calculateOptimalJumpVector(Mob mob, SectorVec3 target) {
            this.target = target;
            return Vec3.ZERO;
        }
    }
}
