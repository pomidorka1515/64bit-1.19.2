package com.mojang.blaze3d.vertex;

import com.mojang.math.Matrix3f;
import com.mojang.math.Matrix4f;
import com.mojang.math.Vector4f;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.Vec3i;
import net.minecraft.util.FastColor;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.nio.ByteOrder;

@OnlyIn(Dist.CLIENT)
public interface VertexConsumer {
    VertexConsumer vertex(double pX, double pY, double pZ);

    VertexConsumer color(int pRed, int pGreen, int pBlue, int pAlpha);

    VertexConsumer uv(float pU, float pV);

    VertexConsumer overlayCoords(int pU, int pV);

    VertexConsumer uv2(int pU, int pV);

    VertexConsumer normal(float pX, float pY, float pZ);

    void endVertex();

    default void vertex(float pX, float pY, float pZ, float pRed, float pGreen, float pBlue, float pAlpha, float pTexU, float pTexV, int pOverlayUV, int pLightmapUV, float pNormalX, float pNormalY, float pNormalZ) {
        this.vertex((double) pX, (double) pY, (double) pZ);
        this.color(pRed, pGreen, pBlue, pAlpha);
        this.uv(pTexU, pTexV);
        this.overlayCoords(pOverlayUV);
        this.uv2(pLightmapUV);
        this.normal(pNormalX, pNormalY, pNormalZ);
        this.endVertex();
    }

    void defaultColor(int pDefaultR, int pDefaultG, int pDefaultB, int pDefaultA);

    void unsetDefaultColor();

    default VertexConsumer color(float pRed, float pGreen, float pBlue, float pAlpha) {
        return this.color((int) (pRed * 255.0F), (int) (pGreen * 255.0F), (int) (pBlue * 255.0F), (int) (pAlpha * 255.0F));
    }

    default VertexConsumer color(int pColorARGB) {
        return this.color(FastColor.ARGB32.red(pColorARGB), FastColor.ARGB32.green(pColorARGB), FastColor.ARGB32.blue(pColorARGB), FastColor.ARGB32.alpha(pColorARGB));
    }

    default VertexConsumer uv2(int pLightmapUV) {
        return this.uv2(pLightmapUV & '\uffff', pLightmapUV >> 16 & '\uffff');
    }

    default VertexConsumer overlayCoords(int pOverlayUV) {
        return this.overlayCoords(pOverlayUV & '\uffff', pOverlayUV >> 16 & '\uffff');
    }

    default void putBulkData(PoseStack.Pose pPoseEntry, BakedQuad pQuad, float pRed, float pGreen, float pBlue, int pCombinedLight, int pCombinedOverlay) {
        this.putBulkQuad(pPoseEntry, pQuad, 1.0F, 1.0F, 1.0F, 1.0F, pRed, pGreen, pBlue, pCombinedLight, pCombinedLight, pCombinedLight, pCombinedLight, pCombinedOverlay, false);
    }

    default void putBulkData(PoseStack.Pose pPoseEntry, BakedQuad pQuad, float[] pColorMuls, float pRed, float pGreen, float pBlue, int[] pCombinedLights, int pCombinedOverlay, boolean pMulColor) {
        // Snapshot before calling user code: consumers may mutate the caller's
        // arrays or recursively emit another quad from a vertex callback.
        this.putBulkQuad(pPoseEntry, pQuad, pColorMuls[0], pColorMuls[1], pColorMuls[2], pColorMuls[3], pRed, pGreen, pBlue, pCombinedLights[0], pCombinedLights[1], pCombinedLights[2], pCombinedLights[3], pCombinedOverlay, pMulColor);
    }

    private void putBulkQuad(PoseStack.Pose pPoseEntry, BakedQuad pQuad, float brightness0, float brightness1, float brightness2, float brightness3, float pRed, float pGreen, float pBlue, int light0, int light1, int light2, int light3, int pCombinedOverlay, boolean pMulColor) {
        int[] aint1 = pQuad.getVertices();
        Vec3i vec3i = pQuad.getDirection().getNormal();
        float nx = (float) vec3i.getX().toDoubleRounded();
        float ny = (float) vec3i.getY();
        float nz = (float) vec3i.getZ().toDoubleRounded();
        Matrix4f matrix4f = pPoseEntry.pose();
        Matrix3f normal = pPoseEntry.normal();
        float normalX = normal.transformX(nx, ny, nz);
        float normalY = normal.transformY(nx, ny, nz);
        float normalZ = normal.transformZ(nx, ny, nz);
        int j = aint1.length / 8;
        for (int k = 0; k < j; ++k) {
            // As before, reject a fifth vertex rather than silently reusing
            // the fourth brightness/light entry on malformed input.
            if (k >= 4) throw new ArrayIndexOutOfBoundsException(k);
            float brightness = switch (k) {
                case 0 -> brightness0;
                case 1 -> brightness1;
                case 2 -> brightness2;
                default -> brightness3;
            };
            int light = switch (k) {
                case 0 -> light0;
                case 1 -> light1;
                case 2 -> light2;
                default -> light3;
            };
            int offset = k * 8;
            float f = Float.intBitsToFloat(aint1[offset]);
            float f1 = Float.intBitsToFloat(aint1[offset + 1]);
            float f2 = Float.intBitsToFloat(aint1[offset + 2]);
            float f3;
            float f4;
            float f5;
            if (pMulColor) {
                int color = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? aint1[offset + 3] : Integer.reverseBytes(aint1[offset + 3]);
                float f6 = (float) (color & 255) / 255.0F;
                float f7 = (float) (color >>> 8 & 255) / 255.0F;
                float f8 = (float) (color >>> 16 & 255) / 255.0F;
                f3 = f6 * brightness * pRed;
                f4 = f7 * brightness * pGreen;
                f5 = f8 * brightness * pBlue;
            } else {
                f3 = brightness * pRed;
                f4 = brightness * pGreen;
                f5 = brightness * pBlue;
            }

            float f9 = Float.intBitsToFloat(aint1[offset + 4]);
            float f10 = Float.intBitsToFloat(aint1[offset + 5]);
            Vector4f vector4f = new Vector4f(f, f1, f2, 1.0F);
            vector4f.transform(matrix4f);
            this.vertex(vector4f.x(), vector4f.y(), vector4f.z(), f3, f4, f5, 1.0F, f9, f10, pCombinedOverlay, light, normalX, normalY, normalZ);
        }
    }

    default VertexConsumer vertex(Matrix4f pMatrix, float pX, float pY, float pZ) {
        Vector4f vector4f = new Vector4f(pX, pY, pZ, 1.0F);
        vector4f.transform(pMatrix);
        return this.vertex((double) vector4f.x(), (double) vector4f.y(), (double) vector4f.z());
    }

    default VertexConsumer normal(Matrix3f pMatrix, float pX, float pY, float pZ) {
        return this.normal(pMatrix.transformX(pX, pY, pZ), pMatrix.transformY(pX, pY, pZ), pMatrix.transformZ(pX, pY, pZ));
    }
}
