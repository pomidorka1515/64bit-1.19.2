package net.minecraft.client.particle;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Quaternion;
import com.mojang.math.Vector3f;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.VibrationParticleOption;
import net.minecraft.util.Mth;
import net.minecraft.world.level.gameevent.PositionSource;
import net.minecraft.world.phys.SectorVec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class VibrationSignalParticle extends TextureSheetParticle {
    private final PositionSource target;
    private final SectorVec3.Offset targetPosition = new SectorVec3.Offset();
    private float yRot;
    private float yRotO;
    private final Quaternion renderRotation = new Quaternion(0.0F, 0.0F, 0.0F, 1.0F);

    VibrationSignalParticle(ClientLevel pLevel, double pX, double pY, double pZ, PositionSource pTarget, int pLifetime) {
        super(pLevel, pX, pY, pZ, 0.0D, 0.0D, 0.0D);
        this.quadSize = 0.3F;
        this.target = pTarget;
        this.lifetime = pLifetime;
    }

    public void render(VertexConsumer pBuffer, Camera pRenderInfo, float pPartialTicks) {
        float f = Mth.sin(((float) this.age + pPartialTicks - ((float) Math.PI * 2F)) * 0.05F) * 2.0F;
        float f1 = Mth.lerp(pPartialTicks, this.yRotO, this.yRot);
        Vector3f relative = this.cameraRelativeRenderPosition(pRenderInfo, pPartialTicks);
        float x = relative.x(), y = relative.y(), z = relative.z();
        this.renderSignal(pBuffer, pPartialTicks, x, y, z, f1, -1.0472F, f);
        this.renderSignal(pBuffer, pPartialTicks, x, y, z, -(float) Math.PI + f1, 1.0472F, f);
    }

    private void renderSignal(VertexConsumer pBuffer, float pPartialTicks, float x, float y, float z, float yaw, float pitch, float rotation) {
        Quaternion quaternion = this.renderRotation;
        quaternion.set(0.0F, 0.0F, 0.0F, 1.0F);
        quaternion.mul(Vector3f.YP, yaw);
        quaternion.mul(Vector3f.XP, pitch);
        quaternion.mul(Vector3f.YP, rotation);
        this.renderQuad(pBuffer, pPartialTicks, x, y, z, quaternion);
    }

    public int getLightColor(float pPartialTick) {
        return 240;
    }

    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    public void tick() {
        this.xo = this.x;
        this.yo = this.y;
        this.zo = this.z;
        if (this.age++ >= this.lifetime || !this.sampleTarget()) {
            this.remove();
        } else {
            // Age was already incremented. The final live tick divides by one.
            this.yRotO = this.yRot;
            this.yRot = this.moveTowards(this.targetPosition, 1.0D / (this.lifetime - this.age + 1));
        }
    }

    private boolean sampleTarget() {
        if (this.target instanceof PositionSource.Sampled sampled) {
            return sampled.samplePosition(this.level, this.targetPosition);
        }
        SectorVec3 position = this.target.exactPosition(this.level).orElse(null);
        if (position == null) return false;
        this.targetPosition.set(position, 0.0D, 0.0D, 0.0D);
        return true;
    }

    @OnlyIn(Dist.CLIENT)
    public static class Provider implements ParticleProvider<VibrationParticleOption> {
        private final SpriteSet sprite;

        public Provider(SpriteSet pSprites) {
            this.sprite = pSprites;
        }

        public Particle createParticle(VibrationParticleOption pType, ClientLevel pLevel, double pX, double pY, double pZ, double pXSpeed, double pYSpeed, double pZSpeed) {
            VibrationSignalParticle vibrationsignalparticle = new VibrationSignalParticle(pLevel, pX, pY, pZ, pType.getDestination(), pType.getArrivalInTicks());
            vibrationsignalparticle.pickSprite(this.sprite);
            vibrationsignalparticle.setAlpha(1.0F);
            return vibrationsignalparticle;
        }
    }
}
