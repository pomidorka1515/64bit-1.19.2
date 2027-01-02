package net.minecraft.client.particle;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Vector3f;
import java.util.Optional;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPosScratch;
import net.minecraft.core.particles.ParticleGroup;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.SectorBlockCollisions;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.SectorVec3;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public abstract class Particle {
    private static final double MAXIMUM_COLLISION_VELOCITY_SQUARED = Mth.square(100.0D);
    private static final ThreadLocal<PositionScratch> POSITION_SCRATCH = ThreadLocal.withInitial(PositionScratch::new);

    // Used only for leaf calculations or copied by the collision iterator before it calls into the world.
    private static final class PositionScratch {
        final SectorVec3.Offset old = new SectorVec3.Offset();
        final SectorVec3.Offset current = new SectorVec3.Offset();
        final Vector3f render = new Vector3f();
    }

    /**
     * Particle providers still have Mojang's double-coordinate signature. The engine installs the exact spawn coordinate here while invoking one, so a provider can keep its vanilla constructor shape without ever receiving a lossy
     * horizontal world coordinate.
     */
    private static final ThreadLocal<SectorVec3> SPAWN_POSITION = new ThreadLocal<>();

    protected final ClientLevel level;

    /** Fixed split-coordinate origin for the particle's small simulation frame. */
    private final SectorVec3 coordinateOrigin;

    private SectorVec3 cachedPosition;
    private SectorVec3 cachedOldPosition;
    private double cachedX, cachedY, cachedZ;
    private double cachedOldX, cachedOldY, cachedOldZ;
    private BlockPos cachedBlockPosition;
    protected double xo;
    protected double yo;
    protected double zo;
    protected double x;
    protected double y;
    protected double z;
    protected double xd;
    protected double yd;
    protected double zd;
    private double minX, minY, minZ, maxX, maxY, maxZ;
    private AABB boundingBoxSnapshot;
    protected boolean onGround;
    protected boolean hasPhysics = true;
    private boolean stoppedByCollision;
    protected boolean removed;
    protected float bbWidth = 0.6F;
    protected float bbHeight = 1.8F;
    protected final RandomSource random = RandomSource.create();
    protected int age;
    protected int lifetime;
    protected float gravity;
    protected float rCol = 1.0F;
    protected float gCol = 1.0F;
    protected float bCol = 1.0F;
    protected float alpha = 1.0F;
    protected float roll;
    protected float oRoll;
    protected float friction = 0.98F;
    protected boolean speedUpWhenYMotionIsBlocked = false;

    /** Exact provider spawn position, or a compatibility reconstruction outside engine creation. */
    static SectorVec3 spawnPosition(double x, double y, double z) {
        SectorVec3 position = SPAWN_POSITION.get();
        return position != null ? position : SectorVec3.fromApproximate(x, y, z);
    }

    protected Particle(ClientLevel pLevel, double pX, double pY, double pZ) {
        this.level = pLevel;
        SectorVec3 spawn = spawnPosition(pX, pY, pZ);
        this.coordinateOrigin = spawn;
        this.setSize(0.2F, 0.2F);
        // X/Z fields deliberately live in the particle's small frame.  Vanilla
        // subclasses freely manipulate them, so keeping that frame stable also
        // keeps their trajectories precise.
        this.setPos(0.0D, spawn.y(), 0.0D);
        this.xo = this.x;
        this.yo = this.y;
        this.zo = this.z;
        this.lifetime = (int) (4.0F / (this.random.nextFloat() * 0.9F + 0.1F));
    }

    /** Invokes a vanilla-shaped particle constructor at an exact world position. */
    public static <T extends Particle> T createAt(SectorVec3 position, Supplier<T> factory) {
        if (factory == null) throw new NullPointerException("factory");
        SectorVec3 previous = pushSpawnPosition(position);
        try {
            return factory.get();
        } finally {
            restoreSpawnPosition(previous);
        }
    }

    static SectorVec3 pushSpawnPosition(SectorVec3 position) {
        if (position == null) throw new NullPointerException("position");
        SectorVec3 previous = SPAWN_POSITION.get();
        SPAWN_POSITION.set(position);
        return previous;
    }

    static void restoreSpawnPosition(@Nullable SectorVec3 previous) {
        // Keep the thread-local entry (not the position) for the next spawn.
        SPAWN_POSITION.set(previous);
    }

    public Particle(ClientLevel pLevel, double pX, double pY, double pZ, double pXSpeed, double pYSpeed, double pZSpeed) {
        this(pLevel, pX, pY, pZ);
        this.xd = pXSpeed + (Math.random() * 2.0D - 1.0D) * (double) 0.4F;
        this.yd = pYSpeed + (Math.random() * 2.0D - 1.0D) * (double) 0.4F;
        this.zd = pZSpeed + (Math.random() * 2.0D - 1.0D) * (double) 0.4F;
        double d0 = (Math.random() + Math.random() + 1.0D) * (double) 0.15F;
        double d1 = Math.sqrt(this.xd * this.xd + this.yd * this.yd + this.zd * this.zd);
        this.xd = this.xd / d1 * d0 * (double) 0.4F;
        this.yd = this.yd / d1 * d0 * (double) 0.4F + (double) 0.1F;
        this.zd = this.zd / d1 * d0 * (double) 0.4F;
    }

    public Particle setPower(float pMultiplier) {
        this.xd *= (double) pMultiplier;
        this.yd = (this.yd - (double) 0.1F) * (double) pMultiplier + (double) 0.1F;
        this.zd *= (double) pMultiplier;
        return this;
    }

    public void setParticleSpeed(double pXd, double pYd, double pZd) {
        this.xd = pXd;
        this.yd = pYd;
        this.zd = pZd;
    }

    public Particle scale(float pScale) {
        this.setSize(0.2F * pScale, 0.2F * pScale);
        return this;
    }

    public void setColor(float pParticleRed, float pParticleGreen, float pParticleBlue) {
        this.rCol = pParticleRed;
        this.gCol = pParticleGreen;
        this.bCol = pParticleBlue;
    }

    protected void setAlpha(float pAlpha) {
        this.alpha = pAlpha;
    }

    public void setLifetime(int pParticleLifeTime) {
        this.lifetime = pParticleLifeTime;
    }

    public int getLifetime() {
        return this.lifetime;
    }

    public void tick() {
        this.xo = this.x;
        this.yo = this.y;
        this.zo = this.z;
        if (this.age++ >= this.lifetime) {
            this.remove();
        } else {
            this.yd -= 0.04D * (double) this.gravity;
            this.move(this.xd, this.yd, this.zd);
            if (this.speedUpWhenYMotionIsBlocked && this.y == this.yo) {
                this.xd *= 1.1D;
                this.zd *= 1.1D;
            }

            this.xd *= (double) this.friction;
            this.yd *= (double) this.friction;
            this.zd *= (double) this.friction;
            if (this.onGround) {
                this.xd *= (double) 0.7F;
                this.zd *= (double) 0.7F;
            }
        }
    }

    public abstract void render(VertexConsumer pBuffer, Camera pRenderInfo, float pPartialTicks);

    public abstract ParticleRenderType getRenderType();

    public String toString() {
        SectorVec3 position = this.exactPosition();
        return this.getClass().getSimpleName() + ", Pos (" + position.formatX(6) + "," + position.y() + "," + position.formatZ(6) + "), RGBA (" + this.rCol + "," + this.gCol + "," + this.bCol + "," + this.alpha + "), Age " + this.age;
    }

    /** Current exact world position reconstructed from the small particle frame. */
    public final SectorVec3 exactPosition() {
        if (this.cachedPosition == null || this.cachedX != this.x || this.cachedY != this.y || this.cachedZ != this.z) {
            this.cachedPosition = this.coordinateOrigin.add(this.x, this.y - this.coordinateOrigin.y(), this.z);
            this.cachedX = this.x;
            this.cachedY = this.y;
            this.cachedZ = this.z;
        }
        return this.cachedPosition;
    }

    /** Previous-tick exact position reconstructed without large-double arithmetic. */
    public final SectorVec3 oldExactPosition() {
        if (this.cachedOldPosition == null || this.cachedOldX != this.xo || this.cachedOldY != this.yo || this.cachedOldZ != this.zo) {
            this.cachedOldPosition = this.coordinateOrigin.add(this.xo, this.yo - this.coordinateOrigin.y(), this.zo);
            this.cachedOldX = this.xo;
            this.cachedOldY = this.yo;
            this.cachedOldZ = this.zo;
        }
        return this.cachedOldPosition;
    }

    /** Immutable, exact render position for callers that need a world-space value. */
    public final SectorVec3 interpolatedExactPosition(float partialTick) {
        return this.oldExactPosition().lerpTo(this.exactPosition(), (double) partialTick);
    }

    /** Returns a small render-space offset. Vec3 is only used after rebasing to the camera. */
    protected final Vec3 cameraRelativePosition(Camera camera, float partialTick) {
        if (partialTick < 0 || partialTick > 1 || !Float.isFinite(partialTick)) return this.interpolatedExactPosition(partialTick).relativeTo(camera.exactPosition());
        PositionScratch scratch = this.renderEndpoints();
        SectorVec3 origin = camera.exactPosition();
        return new Vec3(scratch.old.lerpRelativeX(scratch.current, partialTick, origin), lerpRelativeY(scratch, partialTick, origin), scratch.old.lerpRelativeZ(scratch.current, partialTick, origin));
    }

    /** Borrowed render-only float coordinates, consumed before rendering another particle. */
    protected final Vector3f cameraRelativeRenderPosition(Camera camera, float partialTick) {
        SectorVec3 origin = camera.exactPosition();
        if (!Float.isFinite(partialTick)) throw new IllegalArgumentException("amount must be finite");
        PositionScratch scratch = this.renderEndpoints();
        if (partialTick < 0 || partialTick > 1) {
            // Extrapolation can run past a world edge even if both endpoints are valid.
            SectorVec3.Offset old = scratch.old, current = scratch.current;
            old.move(old.deltaXTo(current) * partialTick, (current.y() - old.y()) * partialTick, old.deltaZTo(current) * partialTick);
            scratch.render.set((float) old.relativeX(origin), (float) (old.y() - origin.y()), (float) old.relativeZ(origin));
        } else {
            scratch.render.set((float) scratch.old.lerpRelativeX(scratch.current, partialTick, origin), (float) lerpRelativeY(scratch, partialTick, origin), (float) scratch.old.lerpRelativeZ(scratch.current, partialTick, origin));
        }
        return scratch.render;
    }

    private PositionScratch renderEndpoints() {
        PositionScratch scratch = POSITION_SCRATCH.get();
        scratch.old.set(this.coordinateOrigin, this.xo, this.yo - this.coordinateOrigin.y(), this.zo);
        this.setCurrentPosition(scratch.current);
        return scratch;
    }

    private static double lerpRelativeY(PositionScratch scratch, float partialTick, SectorVec3 origin) {
        double y = scratch.old.y();
        return y - origin.y() + (scratch.current.y() - y) * (double) partialTick;
    }

    private void setCurrentPosition(SectorVec3.Offset position) {
        position.set(this.coordinateOrigin, this.x, this.y - this.coordinateOrigin.y(), this.z);
    }

    /** Exact block address for particle world queries such as fluid and light. */
    protected final BlockPos blockPosition() {
        try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
            BlockPos position = this.blockPositionForQuery(scratch.pos());
            // Sounds and other consumers may retain the address.
            if (this.cachedBlockPosition == null || !position.equals(this.cachedBlockPosition)) this.cachedBlockPosition = position.immutable();
        }
        return this.cachedBlockPosition;
    }

    /** Writes an exact address into caller-owned scratch for synchronous lookups. */
    protected final BlockPos blockPositionForQuery(BlockPos.MutableBlockPos target) {
        return this.coordinateOrigin.blockPositionAfterOffset(this.x, this.y - this.coordinateOrigin.y(), this.z, target);
    }

    protected final FluidState getFluidState() {
        try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
            return this.level.getFluidState(this.blockPositionForQuery(scratch.pos()));
        }
    }

    /** Finds a nearby player using exact split-coordinate distance. */
    @Nullable
    protected final Player nearestPlayerWithin(double radius) {
        double radiusSqr = radius * radius;
        Player nearest = null;
        double nearestDistance = radiusSqr;
        var players = this.level.players();
        for (int i = 0, size = players.size(); i < size; ++i) {
            Player player = players.get(i);
            if (!player.isSpectator()) {
                SectorVec3 position = player.sectorPosition();
                double distance = this.distanceToSqr(position, position.y());
                if (distance < nearestDistance) {
                    nearestDistance = distance;
                    nearest = player;
                }
            }
        }
        return nearest;
    }

    protected final double distanceToSqr(SectorVec3 other, double y) {
        SectorVec3.Offset position = POSITION_SCRATCH.get().current;
        this.setCurrentPosition(position);
        return Mth.square(position.relativeX(other)) + Mth.square(position.y() - y) + Mth.square(position.relativeZ(other));
    }

    /** Moves toward an exact target and returns the motion's yaw in radians. */
    protected final float moveTowards(SectorVec3.Offset target, double fraction) {
        SectorVec3.Offset position = POSITION_SCRATCH.get().current;
        this.setCurrentPosition(position);
        double dx = position.deltaXTo(target) * fraction;
        double dz = position.deltaZTo(target) * fraction;
        this.x += dx;
        this.y += (target.y() - position.y()) * fraction;
        this.z += dz;
        return (float) Mth.atan2(-dx, -dz);
    }

    /** Spawns a child at this particle's exact world location. */
    protected final void addParticle(ParticleOptions options, double xd, double yd, double zd) {
        this.level.addParticle(options, this.exactPosition(), xd, yd, zd);
    }

    /** Spawns a child at a local offset from this exact particle position. */
    protected final void addParticle(ParticleOptions options, double dx, double dy, double dz, double xd, double yd, double zd) {
        this.level.addParticle(options, this.exactPosition().add(dx, dy, dz), xd, yd, zd);
    }

    /** Local horizontal fraction within the exact current block, for voxel-shape queries. */
    protected final double localBlockX() {
        SectorVec3.Offset position = POSITION_SCRATCH.get().current;
        this.setCurrentPosition(position);
        return position.subX();
    }

    /** Local horizontal fraction within the exact current block, for voxel-shape queries. */
    protected final double localBlockZ() {
        SectorVec3.Offset position = POSITION_SCRATCH.get().current;
        this.setCurrentPosition(position);
        return position.subZ();
    }

    public void remove() {
        this.removed = true;
    }

    protected void setSize(float pWidth, float pHeight) {
        if (pWidth != this.bbWidth || pHeight != this.bbHeight) {
            this.bbWidth = pWidth;
            this.bbHeight = pHeight;
            double d0 = (this.minX + this.maxX - (double) pWidth) / 2.0D;
            double d1 = (this.minZ + this.maxZ - (double) pWidth) / 2.0D;
            this.setBounds(d0, this.minY, d1, d0 + (double) pWidth, this.minY + (double) pHeight, d1 + (double) pWidth);
        }
    }

    public void setPos(double pX, double pY, double pZ) {
        this.x = pX;
        this.y = pY;
        this.z = pZ;
        float f = this.bbWidth / 2.0F;
        float f1 = this.bbHeight;
        this.setBounds(pX - (double) f, pY, pZ - (double) f, pX + (double) f, pY + (double) f1, pZ + (double) f);
    }

    public void move(double pX, double pY, double pZ) {
        if (!this.stoppedByCollision) {
            double d0 = pX;
            double d1 = pY;
            double d2 = pZ;
            if (this.hasPhysics && (pX != 0.0D || pY != 0.0D || pZ != 0.0D) && pX * pX + pY * pY + pZ * pZ < MAXIMUM_COLLISION_VELOCITY_SQUARED) {
                SectorVec3.Offset position = POSITION_SCRATCH.get().current;
                this.setCurrentPosition(position);
                try (SectorBlockCollisions collisions = SectorBlockCollisions.acquireSweep(this.level, position, this.bbWidth, this.bbHeight, pX, pY, pZ)) {
                    collisions.resolveSweep();
                    pX = collisions.motionX();
                    pY = collisions.motionY();
                    pZ = collisions.motionZ();
                }
            }

            if (pX != 0.0D || pY != 0.0D || pZ != 0.0D) {
                this.moveBoundingBox(pX, pY, pZ);
            }

            if (Math.abs(d1) >= (double) 1.0E-5F && Math.abs(pY) < (double) 1.0E-5F) {
                this.stoppedByCollision = true;
            }

            this.onGround = d1 != pY && d1 < 0.0D;
            if (d0 != pX) {
                this.xd = 0.0D;
            }

            if (d2 != pZ) {
                this.zd = 0.0D;
            }
        }
    }

    protected final void moveBoundingBox(double x, double y, double z) {
        if (this.boundingBoxSnapshot != null && this.boundingBoxSnapshot.getSectorBounds() != null) {
            // Preserve exact metadata on externally supplied compatibility boxes.
            this.setBoundingBox(this.boundingBoxSnapshot.move(x, y, z));
        } else {
            this.setBounds(this.minX + x, this.minY + y, this.minZ + z, this.maxX + x, this.maxY + y, this.maxZ + z);
        }
        this.setLocationFromBoundingbox();
    }

    protected void setLocationFromBoundingbox() {
        this.x = (this.minX + this.maxX) / 2.0D;
        this.y = this.minY;
        this.z = (this.minZ + this.maxZ) / 2.0D;
    }

    protected int getLightColor(float pPartialTick) {
        try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
            BlockPos blockpos = this.blockPositionForQuery(scratch.pos());
            return this.level.hasChunkAt(blockpos) ? LevelRenderer.getLightColor(this.level, blockpos) : 0;
        }
    }

    public boolean isAlive() {
        return !this.removed;
    }

    public AABB getBoundingBox() {
        if (this.boundingBoxSnapshot == null) this.boundingBoxSnapshot = new AABB(this.minX, this.minY, this.minZ, this.maxX, this.maxY, this.maxZ);
        return this.boundingBoxSnapshot;
    }

    public void setBoundingBox(AABB pBb) {
        this.setBounds(pBb.minX, pBb.minY, pBb.minZ, pBb.maxX, pBb.maxY, pBb.maxZ);
        this.boundingBoxSnapshot = pBb;
    }

    private void setBounds(double x0, double y0, double z0, double x1, double y1, double z1) {
        this.boundingBoxSnapshot = null;
        this.minX = Math.min(x0, x1);
        this.minY = Math.min(y0, y1);
        this.minZ = Math.min(z0, z1);
        this.maxX = Math.max(x0, x1);
        this.maxY = Math.max(y0, y1);
        this.maxZ = Math.max(z0, z1);
    }

    public Optional<ParticleGroup> getParticleGroup() {
        return Optional.empty();
    }
}
