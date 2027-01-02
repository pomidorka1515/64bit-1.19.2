package net.minecraft.client;

import com.mojang.math.Quaternion;
import com.mojang.math.Vector3f;
import javax.annotation.Nullable;
import net.minecraft.client.renderer.culling.RenderOrigin;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPosScratch;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.SectorClipper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.ExactVec3;
import net.minecraft.world.phys.SectorVec3;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class Camera {
    private boolean initialized;
    private BlockGetter level;
    private Entity entity;
    @Nullable private SectorVec3 exactPosition;
    @Nullable private Vec3 localPosition;
    private SectorVec3 lastEyeBase;
    private SectorVec3 lastEyePosition;
    private RenderOrigin frustumOrigin;

    /** Keep the section coordinate frame stable across frustum updates and snapshots. */
    public RenderOrigin getFrustumOrigin(SectorVec3 position) {
        if (this.frustumOrigin == null || !this.frustumOrigin.contains(position)) {
            this.frustumOrigin = new RenderOrigin(position);
        }
        return this.frustumOrigin;
    }

    private final BlockPos.MutableBlockPos blockPosition = new BlockPos.MutableBlockPos();
    private final SectorVec3.Offset fogSample = new SectorVec3.Offset();
    private final Vector3f forwards = new Vector3f(0.0F, 0.0F, 1.0F);
    private final Vector3f up = new Vector3f(0.0F, 1.0F, 0.0F);
    private final Vector3f left = new Vector3f(1.0F, 0.0F, 0.0F);
    private float xRot;
    private float yRot;
    private final Quaternion rotation = new Quaternion(0.0F, 0.0F, 0.0F, 1.0F);
    private boolean detached;
    private boolean playerThirdPerson;
    private float eyeHeight;
    private float eyeHeightOld;
    public static final float FOG_DISTANCE_SCALE = 0.083333336F;

    public void setup(BlockGetter pLevel, Entity pEntity, boolean pDetached, boolean pThirdPersonReverse, float pPartialTick) {
        this.initialized = true;
        this.level = pLevel;
        this.entity = pEntity;
        this.detached = pDetached;
        this.playerThirdPerson = pDetached && pEntity == Minecraft.getInstance().player;
        this.setRotation(pEntity.getViewYRot(pPartialTick), pEntity.getViewXRot(pPartialTick));
        SectorVec3 interpolated = pEntity.interpolatedExactPosition(pPartialTick);
        // Preserve the tick-smoothed pose transition without projecting exact X/Z to doubles.
        double eyeY = interpolated.y() + (double) Mth.lerp(pPartialTick, this.eyeHeightOld, this.eyeHeight);
        if (interpolated != this.lastEyeBase || Double.doubleToLongBits(eyeY) != Double.doubleToLongBits(this.lastEyePosition.y())) {
            this.lastEyePosition = interpolated.withY(eyeY);
            this.lastEyeBase = interpolated;
        }
        this.setPosition(this.lastEyePosition);
        if (pDetached) {
            if (pThirdPersonReverse) {
                this.setRotation(this.yRot + 180.0F, -this.xRot);
            }

            this.move(-this.getMaxZoom(4.0D), 0.0D, 0.0D);
        } else if (pEntity instanceof LivingEntity && ((LivingEntity) pEntity).isSleeping()) {
            Direction direction = ((LivingEntity) pEntity).getBedOrientation();
            this.setRotation(direction != null ? direction.toYRot() - 180.0F : 0.0F, 0.0F);
            this.move(0.0D, 0.3D, 0.0D);
        }
    }

    public void tick() {
        if (this.entity != null) {
            this.eyeHeightOld = this.eyeHeight;
            this.eyeHeight += (this.entity.getEyeHeight() - this.eyeHeight) * 0.5F;
        }
    }

    private double getMaxZoom(double pStartingDistance) {
        for (int i = 0; i < 8; ++i) {
            float f = (float) ((i & 1) * 2 - 1);
            float f1 = (float) ((i >> 1 & 1) * 2 - 1);
            float f2 = (float) ((i >> 2 & 1) * 2 - 1);
            f *= 0.1F;
            f1 *= 0.1F;
            f2 *= 0.1F;
            double distance =
                    SectorClipper.clipCameraDistance(
                            this.level,
                            this.exactPosition,
                            new Vec3(f, f1, f2),
                            new Vec3(-this.forwards.x() * pStartingDistance + f + f2, -this.forwards.y() * pStartingDistance + f1, -this.forwards.z() * pStartingDistance + f2),
                            this.entity);
            pStartingDistance = Math.min(pStartingDistance, distance);
        }

        return pStartingDistance;
    }

    protected void move(double pDistanceOffset, double pVerticalOffset, double pHorizontalOffset) {
        double d0 = (double) this.forwards.x() * pDistanceOffset + (double) this.up.x() * pVerticalOffset + (double) this.left.x() * pHorizontalOffset;
        double d1 = (double) this.forwards.y() * pDistanceOffset + (double) this.up.y() * pVerticalOffset + (double) this.left.y() * pHorizontalOffset;
        double d2 = (double) this.forwards.z() * pDistanceOffset + (double) this.up.z() * pVerticalOffset + (double) this.left.z() * pHorizontalOffset;
        if (this.exactPosition != null) {
            // Third-person camera motion is not entity motion. Keep the camera's
            // split-coordinate position in sync, otherwise renderers still use the
            // first-person eye position while the actual camera has moved behind
            // the player (making the player appear enormous/in the camera).
            this.setPosition(this.playerThirdPerson ? this.exactPosition.offsetCamera(d0, d1, d2) : this.exactPosition.add(d0, d1, d2));
        }
    }

    protected void setRotation(float pYRot, float pXRot) {
        this.xRot = pXRot;
        this.yRot = pYRot;
        this.rotation.set(0.0F, 0.0F, 0.0F, 1.0F);
        this.rotation.mulDegrees(Vector3f.YP, -pYRot);
        this.rotation.mulDegrees(Vector3f.XP, pXRot);
        this.forwards.set(0.0F, 0.0F, 1.0F);
        this.forwards.transform(this.rotation);
        this.up.set(0.0F, 1.0F, 0.0F);
        this.up.transform(this.rotation);
        this.left.set(1.0F, 0.0F, 0.0F);
        this.left.transform(this.rotation);
    }

    protected void setPosition(double pX, double pY, double pZ) {
        this.setPosition(SectorVec3.fromApproximate(pX, pY, pZ));
    }

    protected void setPosition(Vec3 pPos) {
        this.setPosition(ExactVec3.position(pPos));
    }

    protected void setPosition(SectorVec3 pPos) {
        int blockY = pPos.blockY();
        if (this.exactPosition != pPos) this.localPosition = null;
        this.exactPosition = pPos;
        this.blockPosition.set(pPos.blockX(), blockY, pPos.blockZ());
    }

    /** Local X/Z offsets from the exact horizontal block base; Y remains vertical world height. */
    public Vec3 getPosition() {
        if (this.exactPosition == null) return Vec3.ZERO;
        if (this.localPosition == null) this.localPosition = new Vec3(this.exactPosition.subX(), this.exactPosition.y(), this.exactPosition.subZ());
        return this.localPosition;
    }

    public BlockPos getBlockPosition() {
        return this.blockPosition;
    }

    @Nullable
    public SectorVec3 getExactPosition() {
        return this.exactPosition;
    }

    /** Returns the split-coordinate camera position used by precision-sensitive render paths. */
    @Nullable
    public SectorVec3 exactPosition() {
        return this.exactPosition;
    }

    public float getXRot() {
        return this.xRot;
    }

    public float getYRot() {
        return this.yRot;
    }

    public Quaternion rotation() {
        return this.rotation;
    }

    public Entity getEntity() {
        return this.entity;
    }

    public boolean isInitialized() {
        return this.initialized;
    }

    public boolean isDetached() {
        return this.detached;
    }

    public Camera.NearPlane getNearPlane() {
        Minecraft minecraft = Minecraft.getInstance();
        double d0 = (double) minecraft.getWindow().getWidth() / (double) minecraft.getWindow().getHeight();
        double d1 = Math.tan((double) ((float) minecraft.options.fov().get().intValue() * ((float) Math.PI / 180F)) / 2.0D) * (double) 0.05F;
        double d2 = d1 * d0;
        Vec3 vec3 = new Vec3(this.forwards.x() * (double) 0.05F, this.forwards.y() * (double) 0.05F, this.forwards.z() * (double) 0.05F);
        Vec3 vec31 = new Vec3(this.left.x() * d2, this.left.y() * d2, this.left.z() * d2);
        Vec3 vec32 = new Vec3(this.up.x() * d1, this.up.y() * d1, this.up.z() * d1);
        return new Camera.NearPlane(vec3, vec31, vec32);
    }

    public FogType getFluidInCamera() {
        if (!this.initialized) {
            return FogType.NONE;
        } else {
            BlockPos cameraBlock = this.blockPosition;
            boolean inside = this.exactPosition.isInsideWorld();
            FluidState fluidstate = inside ? this.level.getFluidState(cameraBlock) : Fluids.EMPTY.defaultFluidState();
            if (fluidstate.is(FluidTags.WATER) && this.exactPosition.y() < (double) cameraBlock.getY() + fluidstate.getHeight(this.level, cameraBlock)) {
                return FogType.WATER;
            } else {
                Camera.NearPlane camera$nearplane = this.getNearPlane();

                try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
                    BlockPos.MutableBlockPos samplePos = scratch.pos();
                    for (int i = 0; i < 5; ++i) {
                        Vec3 sample = switch (i) {
                            case 0 -> camera$nearplane.forward;
                            case 1 -> camera$nearplane.getTopLeft();
                            case 2 -> camera$nearplane.getTopRight();
                            case 3 -> camera$nearplane.getBottomLeft();
                            default -> camera$nearplane.getBottomRight();
                        };
                        FogType fog = this.sampleFog(sample, samplePos);
                        if (fog != FogType.NONE) return fog;
                    }
                }

                return FogType.NONE;
            }
        }
    }

    private FogType sampleFog(Vec3 sample, BlockPos.MutableBlockPos samplePos) {
        this.fogSample.setCamera(this.exactPosition, sample.x, sample.y, sample.z);
        if (!this.fogSample.isInsideWorld()) return FogType.NONE;
        double sampleY = this.fogSample.y();
        BlockPos pos = this.fogSample.writeBlockPosition(samplePos);
        FluidState fluid = this.level.getFluidState(pos);
        if (fluid.is(FluidTags.LAVA)) {
            return sampleY <= (double) pos.getY() + fluid.getHeight(this.level, pos) ? FogType.LAVA : FogType.NONE;
        }
        return this.level.getBlockState(pos).is(Blocks.POWDER_SNOW) ? FogType.POWDER_SNOW : FogType.NONE;
    }

    public final Vector3f getLookVector() {
        return this.forwards;
    }

    public final Vector3f getUpVector() {
        return this.up;
    }

    public final Vector3f getLeftVector() {
        return this.left;
    }

    public void reset() {
        this.level = null;
        this.entity = null;
        this.exactPosition = null;
        this.localPosition = null;
        this.lastEyeBase = null;
        this.lastEyePosition = null;
        this.initialized = false;
    }

    @OnlyIn(Dist.CLIENT)
    public static class NearPlane {
        final Vec3 forward;
        private final Vec3 left;
        private final Vec3 up;

        NearPlane(Vec3 pForward, Vec3 pLeft, Vec3 pUp) {
            this.forward = pForward;
            this.left = pLeft;
            this.up = pUp;
        }

        public Vec3 getTopLeft() {
            if (!this.hasPlainVectors()) return this.forward.add(this.up).add(this.left);
            return new Vec3((this.forward.x + this.up.x) + this.left.x, (this.forward.y + this.up.y) + this.left.y, (this.forward.z + this.up.z) + this.left.z);
        }

        public Vec3 getTopRight() {
            if (!this.hasPlainVectors()) return this.forward.add(this.up).subtract(this.left);
            return new Vec3((this.forward.x + this.up.x) - this.left.x, (this.forward.y + this.up.y) - this.left.y, (this.forward.z + this.up.z) - this.left.z);
        }

        public Vec3 getBottomLeft() {
            if (!this.hasPlainVectors()) return this.forward.subtract(this.up).add(this.left);
            return new Vec3((this.forward.x - this.up.x) + this.left.x, (this.forward.y - this.up.y) + this.left.y, (this.forward.z - this.up.z) + this.left.z);
        }

        public Vec3 getBottomRight() {
            if (!this.hasPlainVectors()) return this.forward.subtract(this.up).subtract(this.left);
            return new Vec3((this.forward.x - this.up.x) - this.left.x, (this.forward.y - this.up.y) - this.left.y, (this.forward.z - this.up.z) - this.left.z);
        }

        public Vec3 getPointOnPlane(float pLeftScale, float pUpScale) {
            if (!this.hasPlainVectors()) return this.forward.add(this.up.scale((double) pUpScale)).subtract(this.left.scale((double) pLeftScale));
            return new Vec3((this.forward.x + this.up.x * pUpScale) - this.left.x * pLeftScale, (this.forward.y + this.up.y * pUpScale) - this.left.y * pLeftScale, (this.forward.z + this.up.z * pUpScale) - this.left.z * pLeftScale);
        }

        private boolean hasPlainVectors() {
            return this.forward.getClass() == Vec3.class && this.left.getClass() == Vec3.class && this.up.getClass() == Vec3.class;
        }
    }
}
