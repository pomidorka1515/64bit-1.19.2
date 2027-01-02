package net.minecraft.client.renderer.blockentity;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.chunk.GpuBlockEntityBatch;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.SectorVec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public interface BlockEntityRenderer<T extends BlockEntity> {
    void render(T pBlockEntity, float pPartialTick, PoseStack pPoseStack, MultiBufferSource pBufferSource, int pPackedLight, int pPackedOverlay);

    /** Built-in world-model capture, called only when a render section changes. */
    default boolean retain(T entity, GpuBlockEntityBatch batch, int section, int light) {
        return false;
    }

    default boolean shouldRenderOffScreen(T pBlockEntity) {
        return false;
    }

    default int getViewDistance() {
        return 64;
    }

    /** Tests the block center in the camera's exact split-coordinate frame, without allocating a position. */
    default boolean shouldRender(T pBlockEntity, SectorVec3 pCameraPos) {
        BlockPos blockpos = pBlockEntity.getBlockPos();
        double x = (double) WorldBounds.signedDifferenceAsLong(blockpos.getX(), pCameraPos.blockX()) - pCameraPos.subX() + 0.5D;
        double y = (double) blockpos.getY() + 0.5D - pCameraPos.y();
        double z = (double) WorldBounds.signedDifferenceAsLong(blockpos.getZ(), pCameraPos.blockZ()) - pCameraPos.subZ() + 0.5D;
        int distance = this.getViewDistance();
        return x * x + y * y + z * z < (double) distance * distance;
    }
}
