package com.mojang.blaze3d.vertex;

import com.google.common.collect.Queues;
import com.mojang.math.Matrix3f;
import com.mojang.math.Matrix4f;
import com.mojang.math.Quaternion;
import com.mojang.math.Vector3f;

import net.minecraft.Util;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.Deque;

@OnlyIn(Dist.CLIENT)
public class PoseStack {
    // Stack-local, not global: nested renderers and separate stacks cannot alias.
    private final Deque<PoseStack.Pose> freePoses = Queues.newArrayDeque();
    private final Deque<PoseStack.Pose> poseStack =
            Util.make(
                    Queues.newArrayDeque(),
                    p_85848_ -> {
                        Matrix4f matrix4f = new Matrix4f();
                        matrix4f.setIdentity();
                        Matrix3f matrix3f = new Matrix3f();
                        matrix3f.setIdentity();
                        p_85848_.add(new PoseStack.Pose(matrix4f, matrix3f));
                    });

    public void translate(double pX, double pY, double pZ) {
        PoseStack.Pose posestack$pose = this.poseStack.getLast();
        posestack$pose.pose.multiplyWithTranslation((float) pX, (float) pY, (float) pZ);
    }

    public void scale(float pX, float pY, float pZ) {
        PoseStack.Pose posestack$pose = this.poseStack.getLast();
        posestack$pose.pose.multiplyWithScale(pX, pY, pZ);
        if (pX == pY && pY == pZ) {
            if (pX > 0.0F) {
                return;
            }

            posestack$pose.normal.mul(-1.0F);
        }

        float f = 1.0F / pX;
        float f1 = 1.0F / pY;
        float f2 = 1.0F / pZ;
        float f3 = Mth.fastInvCubeRoot(f * f1 * f2);
        posestack$pose.normal.mulScale(f3 * f, f3 * f1, f3 * f2);
    }

    public void mulPose(Quaternion pQuaternion) {
        this.mulPose(pQuaternion.i(), pQuaternion.j(), pQuaternion.k(), pQuaternion.r());
    }

    public void mulPose(float x, float y, float z, float w) {
        PoseStack.Pose posestack$pose = this.poseStack.getLast();
        posestack$pose.pose.multiply(x, y, z, w);
        posestack$pose.normal.mul(x, y, z, w);
    }

    /** Same axis-angle coefficients as Vector3f.rotation, including non-unit axes. */
    public void mulPose(Vector3f axis, float angle) {
        this.mulPose(axis.x(), axis.y(), axis.z(), angle, false);
    }

    public void mulPoseDegrees(Vector3f axis, float angle) {
        this.mulPose(axis.x(), axis.y(), axis.z(), angle, true);
    }

    public void mulPose(float axisX, float axisY, float axisZ, float angle, boolean degrees) {
        if (degrees) {
            angle *= ((float) Math.PI / 180F);
        }
        float sin = (float) Math.sin((double) (angle / 2.0F));
        float cos = (float) Math.cos((double) (angle / 2.0F));
        this.mulPose(axisX * sin, axisY * sin, axisZ * sin, cos);
    }

    /** Matches the XYZ Euler quaternion constructor, not three separate matrix products. */
    public void mulPoseDegrees(float x, float y, float z) {
        x *= ((float) Math.PI / 180F);
        y *= ((float) Math.PI / 180F);
        z *= ((float) Math.PI / 180F);
        float sx = (float) Math.sin((double) (0.5F * x));
        float cx = (float) Math.cos((double) (0.5F * x));
        float sy = (float) Math.sin((double) (0.5F * y));
        float cy = (float) Math.cos((double) (0.5F * y));
        float sz = (float) Math.sin((double) (0.5F * z));
        float cz = (float) Math.cos((double) (0.5F * z));
        this.mulPose(sx * cy * cz + cx * sy * sz, cx * sy * cz - sx * cy * sz,
                sx * sy * cz + cx * cy * sz, cx * cy * cz - sx * sy * sz);
    }

    public void pushPose() {
        PoseStack.Pose posestack$pose = this.poseStack.getLast();
        PoseStack.Pose next = this.freePoses.pollLast();
        if (next == null) {
            next = new PoseStack.Pose(posestack$pose.pose.copy(), posestack$pose.normal.copy());
        } else {
            next.pose.load(posestack$pose.pose);
            next.normal.load(posestack$pose.normal);
        }
        this.poseStack.addLast(next);
    }

    public void popPose() {
        this.freePoses.addLast(this.poseStack.removeLast());
    }

    public PoseStack.Pose last() {
        return this.poseStack.getLast();
    }

    public boolean clear() {
        return this.poseStack.size() == 1;
    }

    public void setIdentity() {
        PoseStack.Pose posestack$pose = this.poseStack.getLast();
        posestack$pose.pose.setIdentity();
        posestack$pose.normal.setIdentity();
    }

    public void mulPoseMatrix(Matrix4f pMatrix) {
        (this.poseStack.getLast()).pose.multiply(pMatrix);
    }

    @OnlyIn(Dist.CLIENT)
    public static final class Pose {
        final Matrix4f pose;
        final Matrix3f normal;

        Pose(Matrix4f pPose, Matrix3f pNormal) {
            this.pose = pPose;
            this.normal = pNormal;
        }

        public Matrix4f pose() {
            return this.pose;
        }

        public Matrix3f normal() {
            return this.normal;
        }
    }
}
