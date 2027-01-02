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

        this.renderQuad(pBuffer, pPartialTicks, f, f1, f2, qi, qj, qk, qr);
    }

    protected final void renderQuad(VertexConsumer buffer, float partialTick, float x, float y, float z, Quaternion rotation) {
        this.renderQuad(buffer, partialTick, x, y, z, rotation.i(), rotation.j(), rotation.k(), rotation.r());
    }

    private void renderQuad(VertexConsumer buffer, float partialTick, float x, float y, float z, float qi, float qj, float qk, float qr) {
        float size = this.getQuadSize(partialTick);
        float u0 = this.getU0(), u1 = this.getU1(), v0 = this.getV0(), v1 = this.getV1();
        int light = this.getLightColor(partialTick);
        this.renderCorner(buffer, -1.0F, -1.0F, x, y, z, size, qi, qj, qk, qr, u1, v1, light);
        this.renderCorner(buffer, -1.0F, 1.0F, x, y, z, size, qi, qj, qk, qr, u1, v0, light);
        this.renderCorner(buffer, 1.0F, 1.0F, x, y, z, size, qi, qj, qk, qr, u0, v0, light);
        this.renderCorner(buffer, 1.0F, -1.0F, x, y, z, size, qi, qj, qk, qr, u0, v1, light);
    }

    private void renderCorner(VertexConsumer buffer, float cx, float cy, float x, float y, float z, float size, float qi, float qj, float qk, float qr, float u, float v, int light) {
        float vx = Quaternion.transformX(qi, qj, qk, qr, cx, cy, 0.0F) * size + x;
        float vy = Quaternion.transformY(qi, qj, qk, qr, cx, cy, 0.0F) * size + y;
        float vz = Quaternion.transformZ(qi, qj, qk, qr, cx, cy, 0.0F) * size + z;
        buffer.vertex(vx, vy, vz).uv(u, v).color(this.rCol, this.gCol, this.bCol, this.alpha).uv2(light).endVertex();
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
