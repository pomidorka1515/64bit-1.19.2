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
        Quaternion quaternion = pRenderInfo.rotation();
        float qi = quaternion.i();
        float qj = quaternion.j();
        float qk = quaternion.k();
        float qr = quaternion.r();
        if (this.roll != 0.0F) {
            float f3 = Mth.lerp(pPartialTicks, this.oRoll, this.roll);
            float sin = (float) Math.sin((double) (f3 / 2.0F));
            float x = Vector3f.ZP.x() * sin;
            float y = Vector3f.ZP.y() * sin;
            float z = Vector3f.ZP.z() * sin;
            float w = (float) Math.cos((double) (f3 / 2.0F));
            qi = quaternion.r() * x + quaternion.i() * w + quaternion.j() * z - quaternion.k() * y;
            qj = quaternion.r() * y - quaternion.i() * z + quaternion.j() * w + quaternion.k() * x;
            qk = quaternion.r() * z + quaternion.i() * y - quaternion.j() * x + quaternion.k() * w;
            qr = quaternion.r() * w - quaternion.i() * x - quaternion.j() * y - quaternion.k() * z;
        }

        float f4 = this.getQuadSize(pPartialTicks);
        float x0 = Quaternion.transformX(qi, qj, qk, qr, -1.0F, -1.0F, 0.0F) * f4 + f;
        float y0 = Quaternion.transformY(qi, qj, qk, qr, -1.0F, -1.0F, 0.0F) * f4 + f1;
        float z0 = Quaternion.transformZ(qi, qj, qk, qr, -1.0F, -1.0F, 0.0F) * f4 + f2;
        float x1 = Quaternion.transformX(qi, qj, qk, qr, -1.0F, 1.0F, 0.0F) * f4 + f;
        float y1 = Quaternion.transformY(qi, qj, qk, qr, -1.0F, 1.0F, 0.0F) * f4 + f1;
        float z1 = Quaternion.transformZ(qi, qj, qk, qr, -1.0F, 1.0F, 0.0F) * f4 + f2;
        float x2 = Quaternion.transformX(qi, qj, qk, qr, 1.0F, 1.0F, 0.0F) * f4 + f;
        float y2 = Quaternion.transformY(qi, qj, qk, qr, 1.0F, 1.0F, 0.0F) * f4 + f1;
        float z2 = Quaternion.transformZ(qi, qj, qk, qr, 1.0F, 1.0F, 0.0F) * f4 + f2;
        float x3 = Quaternion.transformX(qi, qj, qk, qr, 1.0F, -1.0F, 0.0F) * f4 + f;
        float y3 = Quaternion.transformY(qi, qj, qk, qr, 1.0F, -1.0F, 0.0F) * f4 + f1;
        float z3 = Quaternion.transformZ(qi, qj, qk, qr, 1.0F, -1.0F, 0.0F) * f4 + f2;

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
