package net.minecraft.client.renderer.blockentity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Vector3f;

import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.chunk.GpuBlockEntityBatch;
import net.minecraft.client.renderer.chunk.GpuModelBatch;
import net.minecraft.client.resources.model.Material;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BedBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class BedRenderer implements BlockEntityRenderer<BedBlockEntity> {
    private final ModelPart headRoot;
    private final ModelPart footRoot;

    public BedRenderer(BlockEntityRendererProvider.Context pContext) {
        this.headRoot = pContext.bakeLayer(ModelLayers.BED_HEAD);
        this.footRoot = pContext.bakeLayer(ModelLayers.BED_FOOT);
    }

    public static LayerDefinition createHeadLayer() {
        MeshDefinition meshdefinition = new MeshDefinition();
        PartDefinition partdefinition = meshdefinition.getRoot();
        partdefinition.addOrReplaceChild("main", CubeListBuilder.create().texOffs(0, 0).addBox(0.0F, 0.0F, 0.0F, 16.0F, 16.0F, 6.0F), PartPose.ZERO);
        partdefinition.addOrReplaceChild("left_leg", CubeListBuilder.create().texOffs(50, 6).addBox(0.0F, 6.0F, 0.0F, 3.0F, 3.0F, 3.0F), PartPose.rotation(((float) Math.PI / 2F), 0.0F, ((float) Math.PI / 2F)));
        partdefinition.addOrReplaceChild("right_leg", CubeListBuilder.create().texOffs(50, 18).addBox(-16.0F, 6.0F, 0.0F, 3.0F, 3.0F, 3.0F), PartPose.rotation(((float) Math.PI / 2F), 0.0F, (float) Math.PI));
        return LayerDefinition.create(meshdefinition, 64, 64);
    }

    public static LayerDefinition createFootLayer() {
        MeshDefinition meshdefinition = new MeshDefinition();
        PartDefinition partdefinition = meshdefinition.getRoot();
        partdefinition.addOrReplaceChild("main", CubeListBuilder.create().texOffs(0, 22).addBox(0.0F, 0.0F, 0.0F, 16.0F, 16.0F, 6.0F), PartPose.ZERO);
        partdefinition.addOrReplaceChild("left_leg", CubeListBuilder.create().texOffs(50, 0).addBox(0.0F, 6.0F, -16.0F, 3.0F, 3.0F, 3.0F), PartPose.rotation(((float) Math.PI / 2F), 0.0F, 0.0F));
        partdefinition.addOrReplaceChild("right_leg", CubeListBuilder.create().texOffs(50, 12).addBox(-16.0F, 6.0F, -16.0F, 3.0F, 3.0F, 3.0F), PartPose.rotation(((float) Math.PI / 2F), 0.0F, ((float) Math.PI * 1.5F)));
        return LayerDefinition.create(meshdefinition, 64, 64);
    }

    public void render(BedBlockEntity pBlockEntity, float pPartialTick, PoseStack pPoseStack, MultiBufferSource pBufferSource, int pPackedLight, int pPackedOverlay) {
        Material material = Sheets.BED_TEXTURES[pBlockEntity.getColor().getId()];
        Level level = pBlockEntity.getLevel();
        if (level != null) {
            BlockState blockstate = pBlockEntity.getBlockState();
            int i = pPackedLight;
            BedBlockEntity single = BlockEntityType.BED.getBlockEntity(level, pBlockEntity.getBlockPos());
            if (single != null) {
                BlockEntity partner = DoubleBlockRenderState.partner(pBlockEntity, level, blockstate, BedBlock.getConnectedDirection(blockstate), BedBlock.FACING, BedBlock.PART, null);
                if (partner != null) i = DoubleBlockRenderState.sharedLight(level, single, partner);
            }
            this.renderPiece(pPoseStack, pBufferSource, blockstate.getValue(BedBlock.PART) == BedPart.HEAD ? this.headRoot : this.footRoot, blockstate.getValue(BedBlock.FACING), material, i, pPackedOverlay, false);
        } else {
            this.renderPiece(pPoseStack, pBufferSource, this.headRoot, Direction.SOUTH, material, pPackedLight, pPackedOverlay, false);
            this.renderPiece(pPoseStack, pBufferSource, this.footRoot, Direction.SOUTH, material, pPackedLight, pPackedOverlay, true);
        }
    }

    private void renderPiece(PoseStack pPoseStack, MultiBufferSource pBufferSource, ModelPart pModelPart, Direction pDirection, Material pMaterial, int pPackedLight, int pPackedOverlay, boolean pFoot) {
        pPoseStack.pushPose();
        orient(pPoseStack, pDirection, pFoot);
        GpuModelBatch.renderAtlasModel(pBufferSource, pModelPart, pMaterial, RenderType::entitySolid, false, pPoseStack, pPackedLight, pPackedOverlay);
        pPoseStack.popPose();
    }

    private static void orient(PoseStack pose, Direction facing, boolean footItemPiece) {
        pose.translate(0.0D, 0.5625D, footItemPiece ? -1.0D : 0.0D);
        pose.mulPoseDegrees(Vector3f.XP, 90.0F);
        pose.translate(0.5D, 0.5D, 0.5D);
        pose.mulPoseDegrees(Vector3f.ZP, 180.0F + facing.toYRot());
        pose.translate(-0.5D, -0.5D, -0.5D);
    }

    @Override
    public boolean retain(BedBlockEntity entity, GpuBlockEntityBatch batch, int section, int light) {
        Level level = entity.getLevel();
        if (BlockEntityType.BED.getBlockEntity(level, entity.getBlockPos()) != entity) return false;
        BlockState state = entity.getBlockState();
        BlockEntity partner = DoubleBlockRenderState.partner(entity, level, state, BedBlock.getConnectedDirection(state), BedBlock.FACING, BedBlock.PART, null);
        if (partner != null) light = DoubleBlockRenderState.sharedLight(level, entity, partner);
        ModelPart root = state.getValue(BedBlock.PART) == BedPart.HEAD ? this.headRoot : this.footRoot;
        Direction facing = state.getValue(BedBlock.FACING);
        PoseStack pose = new PoseStack();
        orient(pose, facing, false);
        var template = batch.template(root, facing.ordinal(), pose, GpuBlockEntityBatch.Motion.STATIC, null, null, null);
        return batch.add(entity, section, template, Sheets.BED_TEXTURES[entity.getColor().getId()], Sheets.bedSheet(), false, 0, light, 0xffffff, 0, 0, 0, 0);
    }
}
