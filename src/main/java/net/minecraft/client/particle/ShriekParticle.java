package net.minecraft.client.particle;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Quaternion;
import com.mojang.math.Vector3f;

import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ShriekParticleOption;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class ShriekParticle extends TextureSheetParticle {
    private static final float MAGICAL_X_ROT = 1.0472F;
    private static final Quaternion FRONT = rotation(0.0F, -MAGICAL_X_ROT);
    private static final Quaternion BACK = rotation(-(float) Math.PI, MAGICAL_X_ROT);
    private int delay;

    ShriekParticle(ClientLevel pLevel, double pX, double pY, double pZ, int pDelay) {
        super(pLevel, pX, pY, pZ, 0.0D, 0.0D, 0.0D);
        this.quadSize = 0.85F;
        this.delay = pDelay;
        this.lifetime = 30;
        this.gravity = 0.0F;
        this.xd = 0.0D;
        this.yd = 0.1D;
        this.zd = 0.0D;
    }

    public float getQuadSize(float pScaleFactor) {
        return this.quadSize * Mth.clamp(((float) this.age + pScaleFactor) / (float) this.lifetime * 0.75F, 0.0F, 1.0F);
    }

    public void render(VertexConsumer pBuffer, Camera pRenderInfo, float pPartialTicks) {
        if (this.delay <= 0) {
            this.alpha = 1.0F - Mth.clamp(((float) this.age + pPartialTicks) / (float) this.lifetime, 0.0F, 1.0F);
            Vector3f relative = this.cameraRelativeRenderPosition(pRenderInfo, pPartialTicks);
            float x = relative.x(), y = relative.y(), z = relative.z();
            this.renderQuad(pBuffer, pPartialTicks, x, y, z, FRONT);
            this.renderQuad(pBuffer, pPartialTicks, x, y, z, BACK);
        }
    }

    private static Quaternion rotation(float yaw, float pitch) {
        Quaternion quaternion = new Quaternion(0.0F, 0.0F, 0.0F, 1.0F);
        quaternion.mul(Vector3f.YP, yaw);
        quaternion.mul(Vector3f.XP, pitch);
        return quaternion;
    }

    public int getLightColor(float pPartialTick) {
        return 240;
    }

    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    public void tick() {
        if (this.delay > 0) {
            --this.delay;
        } else {
            super.tick();
        }
    }

    @OnlyIn(Dist.CLIENT)
    public static class Provider implements ParticleProvider<ShriekParticleOption> {
        private final SpriteSet sprite;

        public Provider(SpriteSet pSprite) {
            this.sprite = pSprite;
        }

        public Particle createParticle(ShriekParticleOption pType, ClientLevel pLevel, double pX, double pY, double pZ, double pXSpeed, double pYSpeed, double pZSpeed) {
            ShriekParticle shriekparticle = new ShriekParticle(pLevel, pX, pY, pZ, pType.getDelay());
            shriekparticle.pickSprite(this.sprite);
            shriekparticle.setAlpha(1.0F);
            return shriekparticle;
        }
    }
}
