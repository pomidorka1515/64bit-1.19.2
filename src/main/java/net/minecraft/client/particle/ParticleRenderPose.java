package net.minecraft.client.particle;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayDeque;

/** Reuses pose stacks between custom particles. Nested renders borrow an independent stack. */
final class ParticleRenderPose extends PoseStack implements AutoCloseable {
    private static final ThreadLocal<ArrayDeque<ParticleRenderPose>> IDLE = ThreadLocal.withInitial(ArrayDeque::new);

    static ParticleRenderPose acquire() {
        ParticleRenderPose pose = IDLE.get().pollFirst();
        return pose == null ? new ParticleRenderPose() : pose;
    }

    @Override
    public void close() {
        // Don't recycle a stack left unbalanced by a renderer that threw.
        if (this.clear()) {
            this.setIdentity();
            IDLE.get().addFirst(this);
        }
    }
}
