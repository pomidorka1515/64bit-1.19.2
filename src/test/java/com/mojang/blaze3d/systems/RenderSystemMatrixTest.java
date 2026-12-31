package com.mojang.blaze3d.systems;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.mojang.math.Matrix3f;
import com.mojang.math.Matrix4f;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RenderSystemMatrixTest {
    private Thread previousRenderThread;
    private Field renderThread;
    private static volatile float result;

    @BeforeEach
    void setRenderThread() throws Exception {
        this.renderThread = RenderSystem.class.getDeclaredField("renderThread");
        this.renderThread.setAccessible(true);
        this.previousRenderThread = (Thread) this.renderThread.get(null);
        this.renderThread.set(null, Thread.currentThread());
    }

    @AfterEach
    void restoreRenderThread() throws Exception {
        this.renderThread.set(null, this.previousRenderThread);
    }

    @Test
    void stateCopiesInputsAndProjectionBackupSurvivesInPlaceUpdates() {
        Matrix4f first = Matrix4f.createTranslateMatrix(1, 2, 3);
        Matrix4f expected = first.copy();
        RenderSystem.setProjectionMatrix(first);
        RenderSystem.setTextureMatrix(first);
        RenderSystem.backupProjectionMatrix();
        first.setIdentity();
        assertEquals(expected, RenderSystem.getProjectionMatrix());
        assertEquals(expected, RenderSystem.getTextureMatrix());
        RenderSystem.setProjectionMatrix(Matrix4f.createScaleMatrix(4, 5, 6));
        RenderSystem.restoreProjectionMatrix();
        assertEquals(expected, RenderSystem.getProjectionMatrix());
        RenderSystem.getModelViewStack().last().pose().load(expected);
        RenderSystem.applyModelViewMatrix();
        RenderSystem.getModelViewStack().setIdentity();
        assertEquals(expected, RenderSystem.getModelViewMatrix());
        RenderSystem.setTextureMatrixTranslation(-0.0F, 5, -3);
        assertEquals(Matrix4f.createTranslateMatrix(-0.0F, 5, -3), RenderSystem.getTextureMatrix());
    }

    @Test
    void queuedCallsKeepSnapshotsOfMatricesAtSubmission() throws Exception {
        Matrix4f pose = Matrix4f.createTranslateMatrix(7, 8, 9);
        Matrix4f expected = pose.copy();
        Matrix3f normal = Matrix3f.createScaleMatrix(2, 3, 4);
        Matrix3f expectedNormal = normal.copy();
        Thread worker = new Thread(() -> {
            RenderSystem.setProjectionMatrix(pose);
            RenderSystem.setTextureMatrix(pose);
            RenderSystem.setInverseViewRotationMatrix(normal);
            RenderSystem.getModelViewStack().last().pose().load(pose);
            RenderSystem.applyModelViewMatrix();
            pose.setIdentity();
            normal.setIdentity();
            RenderSystem.getModelViewStack().setIdentity();
        });
        worker.start();
        worker.join();
        RenderSystem.replayQueue();
        assertEquals(expected, RenderSystem.getProjectionMatrix());
        assertEquals(expected, RenderSystem.getTextureMatrix());
        assertEquals(expected, RenderSystem.getModelViewMatrix());
        assertEquals(expectedNormal, RenderSystem.getInverseViewRotationMatrix());
    }

    private static void exercise(Matrix4f pose, Matrix3f normal) {
        RenderSystem.setProjectionMatrix(pose);
        RenderSystem.backupProjectionMatrix();
        RenderSystem.restoreProjectionMatrix();
        RenderSystem.setTextureMatrix(pose);
        RenderSystem.setTextureMatrixTranslation(1, 2, 3);
        RenderSystem.setInverseViewRotationMatrix(normal);
        RenderSystem.applyModelViewMatrix();
        result = RenderSystem.getModelViewMatrix().transformPositionX(1, 2, 3);
    }

    @Test
    void warmedRenderThreadUpdatesDoNotAllocate() {
        assumeTrue(ManagementFactory.getThreadMXBean() instanceof ThreadMXBean);
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        assumeTrue(bean.isThreadAllocatedMemorySupported());
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        Matrix4f pose = Matrix4f.createTranslateMatrix(7, 8, 9);
        Matrix3f normal = Matrix3f.createScaleMatrix(1, 2, 3);
        for (int i = 0; i < 100000; ++i) exercise(pose, normal);
        long thread = Thread.currentThread().getId();
        long before = bean.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 100000; ++i) exercise(pose, normal);
        long bytes = bean.getThreadAllocatedBytes(thread) - before;
        System.out.println("RenderSystem matrix updates: " + bytes + " bytes / 100000 iterations");
        assertTrue(bytes <= 1024, "Unexpected allocation: " + bytes);
    }
}
