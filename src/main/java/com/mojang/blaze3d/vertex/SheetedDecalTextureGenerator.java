package com.mojang.blaze3d.vertex;

import com.mojang.math.Matrix3f;
import com.mojang.math.Matrix4f;
import com.mojang.math.Quaternion;
import com.mojang.math.Vector3f;

import net.minecraft.core.Direction;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class SheetedDecalTextureGenerator extends DefaultedVertexConsumer {
    private static final Quaternion Y_ROTATION = Vector3f.YP.rotationDegrees(180.0F);
    private static final Quaternion X_ROTATION = Vector3f.XP.rotationDegrees(-90.0F);
    private static final Quaternion[] DIRECTION_ROTATIONS = createDirectionRotations();
    private final VertexConsumer delegate;
    private final Matrix4f cameraInversePose;
    private final Matrix3f normalInversePose;
    private float x;
    private float y;
    private float z;
    private int overlayU;
    private int overlayV;
    private int lightCoords;
    private float nx;
    private float ny;
    private float nz;

    public SheetedDecalTextureGenerator(VertexConsumer pDelegate, Matrix4f pCameraPose, Matrix3f pNormalPose) {
        this.delegate = pDelegate;
        this.cameraInversePose = pCameraPose.copy();
        this.cameraInversePose.invert();
        this.normalInversePose = pNormalPose.copy();
        this.normalInversePose.invert();
        this.resetState();
    }

    private void resetState() {
        this.x = 0.0F;
        this.y = 0.0F;
        this.z = 0.0F;
        this.overlayU = 0;
        this.overlayV = 10;
        this.lightCoords = 15728880;
        this.nx = 0.0F;
        this.ny = 1.0F;
        this.nz = 0.0F;
    }

    public void endVertex() {
        Direction direction = Direction.getNearest(this.normalInversePose.transformX(this.nx, this.ny, this.nz), this.normalInversePose.transformY(this.nx, this.ny, this.nz), this.normalInversePose.transformZ(this.nx, this.ny, this.nz));
        float x = this.cameraInversePose.transformPositionX(this.x, this.y, this.z);
        float y = this.cameraInversePose.transformPositionY(this.x, this.y, this.z);
        float z = this.cameraInversePose.transformPositionZ(this.x, this.y, this.z);
        float rx = Y_ROTATION.transformX(x, y, z);
        float ry = Y_ROTATION.transformY(x, y, z);
        float rz = Y_ROTATION.transformZ(x, y, z);
        x = X_ROTATION.transformX(rx, ry, rz);
        y = X_ROTATION.transformY(rx, ry, rz);
        z = X_ROTATION.transformZ(rx, ry, rz);
        Quaternion rotation = DIRECTION_ROTATIONS[direction.ordinal()];
        float f = -rotation.transformX(x, y, z);
        float f1 = -rotation.transformY(x, y, z);
        this.delegate.vertex((double) this.x, (double) this.y, (double) this.z).color(1.0F, 1.0F, 1.0F, 1.0F).uv(f, f1).overlayCoords(this.overlayU, this.overlayV).uv2(this.lightCoords).normal(this.nx, this.ny, this.nz).endVertex();
        this.resetState();
    }

    private static Quaternion[] createDirectionRotations() {
        Direction[] directions = Direction.values();
        Quaternion[] rotations = new Quaternion[directions.length];
        for (Direction direction : directions) {
            rotations[direction.ordinal()] = direction.getRotation();
        }
        return rotations;
    }

    public VertexConsumer vertex(double pX, double pY, double pZ) {
        this.x = (float) pX;
        this.y = (float) pY;
        this.z = (float) pZ;
        return this;
    }

    public VertexConsumer color(int pRed, int pGreen, int pBlue, int pAlpha) {
        return this;
    }

    public VertexConsumer uv(float pU, float pV) {
        return this;
    }

    public VertexConsumer overlayCoords(int pU, int pV) {
        this.overlayU = pU;
        this.overlayV = pV;
        return this;
    }

    public VertexConsumer uv2(int pU, int pV) {
        this.lightCoords = pU | pV << 16;
        return this;
    }

    public VertexConsumer normal(float pX, float pY, float pZ) {
        this.nx = pX;
        this.ny = pY;
        this.nz = pZ;
        return this;
    }
}
