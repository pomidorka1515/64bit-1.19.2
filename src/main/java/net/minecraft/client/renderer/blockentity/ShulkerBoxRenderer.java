package net.minecraft.client.renderer.blockentity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;

import net.minecraft.client.model.ShulkerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.chunk.GpuBlockEntityBatch;
import net.minecraft.client.renderer.chunk.GpuModelBatch;
import net.minecraft.client.resources.model.Material;
import net.minecraft.core.Direction;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class ShulkerBoxRenderer implements BlockEntityRenderer<ShulkerBoxBlockEntity> {
    private final ShulkerModel<?> model;
    private final ModelPart meshRoot;

    public ShulkerBoxRenderer(BlockEntityRendererProvider.Context pContext) {
        ModelPart root = pContext.bakeLayer(ModelLayers.SHULKER);
        this.model = new ShulkerModel<>(root);
        this.meshRoot = ModelPart.group(List.of(root.getChild("base"), this.model.getLid()));
    }

    public void render(ShulkerBoxBlockEntity pBlockEntity, float pPartialTick, PoseStack pPoseStack, MultiBufferSource pBufferSource, int pPackedLight, int pPackedOverlay) {
        Direction direction = Direction.UP;
        if (pBlockEntity.hasLevel()) {
            BlockState blockstate = pBlockEntity.getLevel().getBlockState(pBlockEntity.getBlockPos());
            if (blockstate.getBlock() instanceof ShulkerBoxBlock) {
                direction = blockstate.getValue(ShulkerBoxBlock.FACING);
            }
        }

        Material material = material(pBlockEntity);

        pPoseStack.pushPose();
        orient(pPoseStack, direction);
        ModelPart modelpart = this.model.getLid();
        modelpart.setPos(0.0F, 24.0F - pBlockEntity.getProgress(pPartialTick) * 0.5F * 16.0F, 0.0F);
        modelpart.yRot = 270.0F * pBlockEntity.getProgress(pPartialTick) * ((float) Math.PI / 180F);
        if (!GpuModelBatch.tryRenderAtlas(pBufferSource, this.meshRoot, material, RenderType::entityCutoutNoCull, true, pPoseStack, pPackedLight, pPackedOverlay)) {
            VertexConsumer vertexconsumer = material.buffer(pBufferSource, RenderType::entityCutoutNoCull);
            this.model.renderToBuffer(pPoseStack, vertexconsumer, pPackedLight, pPackedOverlay, 1.0F, 1.0F, 1.0F, 1.0F);
        }
        pPoseStack.popPose();
    }

    private static Material material(ShulkerBoxBlockEntity entity) {
        DyeColor color = entity.getColor();
        return color == null ? Sheets.DEFAULT_SHULKER_TEXTURE_LOCATION : Sheets.SHULKER_TEXTURE_LOCATION.get(color.getId());
    }

    private static void orient(PoseStack pose, Direction facing) {
        pose.translate(0.5D, 0.5D, 0.5D);
        pose.scale(0.9995F, 0.9995F, 0.9995F);
        pose.mulPose(facing.getRotation());
        pose.scale(1.0F, -1.0F, -1.0F);
        pose.translate(0.0D, -1.0D, 0.0D);
    }

    @Override
    public boolean retain(ShulkerBoxBlockEntity entity, GpuBlockEntityBatch batch, int section, int light) {
        Direction facing = entity.getBlockState().getValue(ShulkerBoxBlock.FACING);
        PoseStack pose = new PoseStack();
        orient(pose, facing);
        var template = batch.template(this.meshRoot, facing.ordinal(), pose, GpuBlockEntityBatch.Motion.SHULKER, this.model.getLid(), null, null);
        return batch.add(entity, section, template, material(entity), Sheets.shulkerBoxSheet(), true, 0, light, 0xffffff,
                entity.getProgress(0), entity.getProgress(1), 0, 0);
    }
}
