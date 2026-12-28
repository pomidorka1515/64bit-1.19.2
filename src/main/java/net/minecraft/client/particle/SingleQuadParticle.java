package net.minecraft.client.particle;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Quaternion;
import com.mojang.math.Vector3f;

import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public abstract class SingleQuadParticle extends Particle {
    protected float quadSize = 0.1F * (this.random.nextFloat() * 0.5F + 0.5F) * 2.0F;

    protected SingleQuadParticle(ClientLevel pLevel, double pX, double pY, double pZ) {
        super(pLevel, pX, pY, pZ);
    }

    protected SingleQuadParticle(ClientLevel pLevel, double pX, double pY, double pZ, double pXSpeed, double pYSpeed, double pZSpeed) {
        super(pLevel, pX, pY, pZ, pXSpeed, pYSpeed, pZSpeed);
    }

    public void render(VertexConsumer pBuffer, Camera pRenderInfo, float pPartialTicks) {
        Vector3f relative = this.cameraRelativeRenderPosition(pRenderInfo, pPartialTicks);
        float f = relative.x();
        float f1 = relative.y();
        float f2 = relative.z();
        Quaternion quaternion;
        if (this.roll == 0.0F) {
            quaternion = pRenderInfo.rotation();
        } else {
            quaternion = new Quaternion(pRenderInfo.rotation());
            float f3 = Mth.lerp(pPartialTicks, this.oRoll, this.roll);
            quaternion.mul(Vector3f.ZP.rotation(f3));
        }

        float f4 = this.getQuadSize(pPartialTicks);
        float x0 = quaternion.transformX(-1.0F, -1.0F, 0.0F) * f4 + f;
        float y0 = quaternion.transformY(-1.0F, -1.0F, 0.0F) * f4 + f1;
        float z0 = quaternion.transformZ(-1.0F, -1.0F, 0.0F) * f4 + f2;
        float x1 = quaternion.transformX(-1.0F, 1.0F, 0.0F) * f4 + f;
        float y1 = quaternion.transformY(-1.0F, 1.0F, 0.0F) * f4 + f1;
        float z1 = quaternion.transformZ(-1.0F, 1.0F, 0.0F) * f4 + f2;
        float x2 = quaternion.transformX(1.0F, 1.0F, 0.0F) * f4 + f;
        float y2 = quaternion.transformY(1.0F, 1.0F, 0.0F) * f4 + f1;
        float z2 = quaternion.transformZ(1.0F, 1.0F, 0.0F) * f4 + f2;
        float x3 = quaternion.transformX(1.0F, -1.0F, 0.0F) * f4 + f;
        float y3 = quaternion.transformY(1.0F, -1.0F, 0.0F) * f4 + f1;
        float z3 = quaternion.transformZ(1.0F, -1.0F, 0.0F) * f4 + f2;

        float f7 = this.getU0();
        float f8 = this.getU1();
        float f5 = this.getV0();
        float f6 = this.getV1();
        int j = this.getLightColor(pPartialTicks);
        pBuffer.vertex((double) x0, (double) y0, (double) z0).uv(f8, f6).color(this.rCol, this.gCol, this.bCol, this.alpha).uv2(j).endVertex();
        pBuffer.vertex((double) x1, (double) y1, (double) z1).uv(f8, f5).color(this.rCol, this.gCol, this.bCol, this.alpha).uv2(j).endVertex();
        pBuffer.vertex((double) x2, (double) y2, (double) z2).uv(f7, f5).color(this.rCol, this.gCol, this.bCol, this.alpha).uv2(j).endVertex();
        pBuffer.vertex((double) x3, (double) y3, (double) z3).uv(f7, f6).color(this.rCol, this.gCol, this.bCol, this.alpha).uv2(j).endVertex();
    }

    public float getQuadSize(float pScaleFactor) {
        return this.quadSize;
    }

    public Particle scale(float pScale) {
        this.quadSize *= pScale;
        return super.scale(pScale);
    }

    protected abstract float getU0();

    protected abstract float getU1();

    protected abstract float getV0();

    protected abstract float getV1();
}
