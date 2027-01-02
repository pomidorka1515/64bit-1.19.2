package net.minecraft.client.renderer.blockentity;

import com.google.common.collect.ImmutableMap;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Vector3f;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.chunk.GpuBlockEntityBatch;
import net.minecraft.client.renderer.chunk.GpuModelBatch;
import net.minecraft.client.resources.model.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.WoodType;
import net.minecraft.world.phys.SectorVec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.List;
import java.util.Map;

@OnlyIn(Dist.CLIENT)
public class SignRenderer implements BlockEntityRenderer<SignBlockEntity> {
    public static final int MAX_LINE_WIDTH = 90;
    private static final int LINE_HEIGHT = 10;
    private static final String STICK = "stick";
    private static final int BLACK_TEXT_OUTLINE_COLOR = -988212;
    private static final int OUTLINE_RENDER_DISTANCE = Mth.square(16);
    private final Map<WoodType, SignRenderer.SignModel> signModels;
    private final Font font;

    public SignRenderer(BlockEntityRendererProvider.Context pContext) {
        this.signModels =
                WoodType.values()
                        .collect(
                                ImmutableMap.toImmutableMap(
                                        p_173645_ -> {
                                            return p_173645_;
                                        },
                                        p_173651_ -> {
                                            return new SignRenderer.SignModel(pContext.bakeLayer(ModelLayers.createSignModelName(p_173651_)));
                                        }));
        this.font = pContext.getFont();
    }

    public void render(SignBlockEntity pBlockEntity, float pPartialTick, PoseStack pPoseStack, MultiBufferSource pBufferSource, int pPackedLight, int pPackedOverlay) {
        BlockState blockstate = pBlockEntity.getBlockState();
        pPoseStack.pushPose();
        WoodType woodtype = getWoodType(blockstate.getBlock());
        SignRenderer.SignModel signrenderer$signmodel = this.signModels.get(woodtype);
        boolean standing = blockstate.getBlock() instanceof StandingSignBlock;
        orient(pPoseStack, blockstate, standing);
        signrenderer$signmodel.stick.visible = standing;

        pPoseStack.pushPose();
        pPoseStack.scale(0.6666667F, -0.6666667F, -0.6666667F);
        Material material = Sheets.getSignMaterial(woodtype);
        GpuModelBatch.renderAtlasModel(pBufferSource, signrenderer$signmodel.root, material, RenderType::entityCutoutNoCull, true, pPoseStack, pPackedLight, pPackedOverlay);
        pPoseStack.popPose();
        this.renderText(pBlockEntity, pPoseStack, pBufferSource, pPackedLight);
        pPoseStack.popPose();
    }

    private static void orient(PoseStack pose, BlockState state, boolean standing) {
        pose.translate(0.5D, 0.5D, 0.5D);
        if (standing) {
            pose.mulPoseDegrees(Vector3f.YP, -state.getValue(StandingSignBlock.ROTATION) * 22.5F);
        } else {
            pose.mulPoseDegrees(Vector3f.YP, -state.getValue(WallSignBlock.FACING).toYRot());
            pose.translate(0.0D, -0.3125D, -0.4375D);
        }
    }

    @Override
    public boolean retain(SignBlockEntity entity, GpuBlockEntityBatch batch, int section, int light) {
        BlockState state = entity.getBlockState();
        if (!(state.getBlock() instanceof StandingSignBlock || state.getBlock() instanceof WallSignBlock)) return false;
        WoodType wood = getWoodType(state.getBlock());
        SignModel model = this.signModels.get(wood);
        boolean standing = state.getBlock() instanceof StandingSignBlock;
        int variant = standing ? state.getValue(StandingSignBlock.ROTATION) : 16 + state.getValue(WallSignBlock.FACING).ordinal();
        PoseStack pose = new PoseStack();
        orient(pose, state, standing);
        pose.scale(0.6666667F, -0.6666667F, -0.6666667F);
        var template = batch.template(model.root, variant, pose, GpuBlockEntityBatch.Motion.STATIC, null, null, standing ? null : model.stick);
        return batch.add(entity, section, template, Sheets.getSignMaterial(wood), Sheets.signSheet(), true, 0, light, 0xffffff, 0, 0, 0, 0);
    }

    void renderTextOnly(SignBlockEntity entity, PoseStack pose, MultiBufferSource buffers, int light) {
        pose.pushPose();
        BlockState state = entity.getBlockState();
        orient(pose, state, state.getBlock() instanceof StandingSignBlock);
        this.renderText(entity, pose, buffers, light);
        pose.popPose();
    }

    private void renderText(SignBlockEntity pBlockEntity, PoseStack pPoseStack, MultiBufferSource pBufferSource, int pPackedLight) {
        pPoseStack.translate(0.0D, (double) 0.33333334F, (double) 0.046666667F);
        pPoseStack.scale(0.010416667F, -0.010416667F, 0.010416667F);
        int i = getDarkColor(pBlockEntity);
        FormattedCharSequence[] aformattedcharsequence =
                pBlockEntity.getRenderMessages(
                        Minecraft.getInstance().isTextFilteringEnabled(),
                        p_173653_ -> {
                            List<FormattedCharSequence> list = this.font.split(p_173653_, 90);
                            return list.isEmpty() ? FormattedCharSequence.EMPTY : list.get(0);
                        });
        int k;
        boolean flag;
        int l;
        if (pBlockEntity.hasGlowingText()) {
            k = pBlockEntity.getColor().getTextColor();
            flag = isOutlineVisible(pBlockEntity, k);
            l = 15728880;
        } else {
            k = i;
            flag = false;
            l = pPackedLight;
        }

        for (int i1 = 0; i1 < 4; ++i1) {
            FormattedCharSequence formattedcharsequence = aformattedcharsequence[i1];
            float f3 = (float) (-this.font.width(formattedcharsequence) / 2);
            if (flag) {
                this.font.drawInBatch8xOutline(formattedcharsequence, f3, (float) (i1 * 10 - 20), k, i, pPoseStack.last().pose(), pBufferSource, l);
            } else {
                this.font.drawInBatch(formattedcharsequence, f3, (float) (i1 * 10 - 20), k, false, pPoseStack.last().pose(), pBufferSource, false, 0, l);
            }
        }

    }

    private static boolean isOutlineVisible(SignBlockEntity pBlockEntity, int pTextColor) {
        if (pTextColor == DyeColor.BLACK.getTextColor()) {
            return true;
        } else {
            Minecraft minecraft = Minecraft.getInstance();
            LocalPlayer localplayer = minecraft.player;
            if (localplayer != null && minecraft.options.getCameraType().isFirstPerson() && localplayer.isScoping()) {
                return true;
            } else {
                Entity entity = minecraft.getCameraEntity();
                if (entity == null) {
                    return false;
                }

                BlockPos blockpos = pBlockEntity.getBlockPos();
                SectorVec3 center = SectorVec3.fromBlockAndFraction(blockpos.getX(), 0.5D, (double) blockpos.getY() + 0.5D, blockpos.getZ(), 0.5D);
                return entity.exactPositionDistanceToSqr(center) < (double) OUTLINE_RENDER_DISTANCE;
            }
        }
    }

    private static int getDarkColor(SignBlockEntity pBlockEntity) {
        int i = pBlockEntity.getColor().getTextColor();
        double d0 = 0.4D;
        int j = (int) ((double) NativeImage.getR(i) * 0.4D);
        int k = (int) ((double) NativeImage.getG(i) * 0.4D);
        int l = (int) ((double) NativeImage.getB(i) * 0.4D);
        return i == DyeColor.BLACK.getTextColor() && pBlockEntity.hasGlowingText() ? -988212 : NativeImage.combine(0, l, k, j);
    }

    public static WoodType getWoodType(Block pBlock) {
        WoodType woodtype;
        if (pBlock instanceof SignBlock) {
            woodtype = ((SignBlock) pBlock).type();
        } else {
            woodtype = WoodType.OAK;
        }

        return woodtype;
    }

    public static SignRenderer.SignModel createSignModel(EntityModelSet pEntityModelSet, WoodType pWoodType) {
        return new SignRenderer.SignModel(pEntityModelSet.bakeLayer(ModelLayers.createSignModelName(pWoodType)));
    }

    public static LayerDefinition createSignLayer() {
        MeshDefinition meshdefinition = new MeshDefinition();
        PartDefinition partdefinition = meshdefinition.getRoot();
        partdefinition.addOrReplaceChild("sign", CubeListBuilder.create().texOffs(0, 0).addBox(-12.0F, -14.0F, -1.0F, 24.0F, 12.0F, 2.0F), PartPose.ZERO);
        partdefinition.addOrReplaceChild("stick", CubeListBuilder.create().texOffs(0, 14).addBox(-1.0F, -2.0F, -1.0F, 2.0F, 14.0F, 2.0F), PartPose.ZERO);
        return LayerDefinition.create(meshdefinition, 64, 32);
    }

    @OnlyIn(Dist.CLIENT)
    public static final class SignModel extends Model {
        public final ModelPart root;
        public final ModelPart stick;

        public SignModel(ModelPart pRoot) {
            super(RenderType::entityCutoutNoCull);
            this.root = pRoot;
            this.stick = pRoot.getChild("stick");
        }

        public void renderToBuffer(PoseStack pPoseStack, VertexConsumer pBuffer, int pPackedLight, int pPackedOverlay, float pRed, float pGreen, float pBlue, float pAlpha) {
            this.root.render(pPoseStack, pBuffer, pPackedLight, pPackedOverlay, pRed, pGreen, pBlue, pAlpha);
        }
    }
}
