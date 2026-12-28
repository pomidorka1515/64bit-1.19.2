package com.mojang.blaze3d.vertex;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.math.Matrix3f;
import com.mojang.math.Matrix4f;

import org.junit.jupiter.api.Test;

class PoseStackReuseTest {
    @Test
    void reusedFramesRestoreBothMatricesAndDoNotAliasActiveFrames() {
        PoseStack stack = new PoseStack();
        stack.translate(2, 3, 4);
        stack.scale(2, 3, 4);
        Matrix4f pose = stack.last().pose().copy();
        Matrix3f normal = stack.last().normal().copy();
        stack.pushPose();
        PoseStack.Pose reused = stack.last();
        stack.translate(5, 6, 7);
        stack.scale(4, 3, 2);
        stack.popPose();
        assertEquals(pose, stack.last().pose());
        assertEquals(normal, stack.last().normal());
        stack.pushPose();
        assertSame(reused, stack.last());
        assertEquals(pose, stack.last().pose());
        assertEquals(normal, stack.last().normal());
        stack.pushPose();
        assertNotSame(reused, stack.last());
        stack.setIdentity();
        stack.popPose();
        assertEquals(pose, stack.last().pose());
        assertEquals(normal, stack.last().normal());
        stack.popPose();
        assertTrue(stack.clear());
        PoseStack other = new PoseStack();
        other.pushPose();
        assertNotSame(reused, other.last());
    }
}
