package net.minecraft.client.renderer.blockentity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.datafixers.util.Pair;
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
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.Mth;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.BannerBlock;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.entity.BannerPattern;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.List;

@OnlyIn(Dist.CLIENT)
public class BannerRenderer implements BlockEntityRenderer<BannerBlockEntity> {
    private static final int BANNER_WIDTH = 20;
    private static final int BANNER_HEIGHT = 40;
    private static final int MAX_PATTERNS = 16;
    public static final String FLAG = "flag";
    private static final String POLE = "pole";
    private static final String BAR = "bar";
    private final ModelPart flag;
    private final ModelPart pole;
    private final ModelPart bar;
    private final ModelPart base;

    public BannerRenderer(BlockEntityRendererProvider.Context pContext) {
        ModelPart modelpart = pContext.bakeLayer(ModelLayers.BANNER);
        this.flag = modelpart.getChild("flag");
        this.pole = modelpart.getChild("pole");
        this.bar = modelpart.getChild("bar");
        this.base = ModelPart.group(List.of(this.pole, this.bar, this.flag));
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition meshdefinition = new MeshDefinition();
        PartDefinition partdefinition = meshdefinition.getRoot();
        partdefinition.addOrReplaceChild("flag", CubeListBuilder.create().texOffs(0, 0).addBox(-10.0F, 0.0F, -2.0F, 20.0F, 40.0F, 1.0F), PartPose.ZERO);
        partdefinition.addOrReplaceChild("pole", CubeListBuilder.create().texOffs(44, 0).addBox(-1.0F, -30.0F, -1.0F, 2.0F, 42.0F, 2.0F), PartPose.ZERO);
        partdefinition.addOrReplaceChild("bar", CubeListBuilder.create().texOffs(0, 42).addBox(-10.0F, -32.0F, -1.0F, 20.0F, 2.0F, 2.0F), PartPose.ZERO);
        return LayerDefinition.create(meshdefinition, 64, 64);
    }

    public void render(BannerBlockEntity pBlockEntity, float pPartialTick, PoseStack pPoseStack, MultiBufferSource pBufferSource, int pPackedLight, int pPackedOverlay) {
        List<Pair<Holder<BannerPattern>, DyeColor>> list = pBlockEntity.getPatterns();
        float f = 0.6666667F;
        boolean flag = pBlockEntity.getLevel() == null;
        pPoseStack.pushPose();
        long i;
        if (flag) {
            i = 0L;
            pPoseStack.translate(0.5D, 0.5D, 0.5D);
            this.pole.visible = true;
        } else {
            i = pBlockEntity.getLevel().getGameTime();
            BlockState blockstate = pBlockEntity.getBlockState();
            this.pole.visible = blockstate.getBlock() instanceof BannerBlock;
            orient(pPoseStack, blockstate, this.pole.visible);
        }

        pPoseStack.pushPose();
        pPoseStack.scale(0.6666667F, -0.6666667F, -0.6666667F);
        VertexConsumer vertexconsumer = ModelBakery.BANNER_BASE.buffer(pBufferSource, RenderType::entitySolid);
        this.pole.render(pPoseStack, vertexconsumer, pPackedLight, pPackedOverlay);
        this.bar.render(pPoseStack, vertexconsumer, pPackedLight, pPackedOverlay);
        BlockPos blockpos = pBlockEntity.getBlockPos();
        // Animation phase only: preserve the legacy low-word periodic pattern.
        float f2 = ((float) Math.floorMod(phase(blockpos) + Math.floorMod(i, 100), 100) + pPartialTick) / 100.0F;
        this.flag.xRot = (-0.0125F + 0.01F * Mth.cos(((float) Math.PI * 2F) * f2)) * (float) Math.PI;
        this.flag.y = -32.0F;
        renderPatterns(pPoseStack, pBufferSource, pPackedLight, pPackedOverlay, this.flag, ModelBakery.BANNER_BASE, true, list);
        pPoseStack.popPose();
        pPoseStack.popPose();
    }

    private static int phase(BlockPos pos) {
        return Math.floorMod(pos.getX().remainder(100) * 7L + pos.getY() * 9L + pos.getZ().remainder(100) * 13L, 100);
    }

    private static void orient(PoseStack pose, BlockState state, boolean standing) {
        if (standing) {
            pose.translate(0.5D, 0.5D, 0.5D);
            pose.mulPoseDegrees(Vector3f.YP, -state.getValue(BannerBlock.ROTATION) * 22.5F);
        } else {
            pose.translate(0.5D, (double) -0.16666667F, 0.5D);
            pose.mulPoseDegrees(Vector3f.YP, -state.getValue(WallBannerBlock.FACING).toYRot());
            pose.translate(0.0D, -0.3125D, -0.4375D);
        }
    }

    @Override
    public boolean retain(BannerBlockEntity entity, GpuBlockEntityBatch batch, int section, int light) {
        BlockState state = entity.getBlockState();
        if (!(state.getBlock() instanceof BannerBlock || state.getBlock() instanceof WallBannerBlock)) return false;
        boolean standing = state.getBlock() instanceof BannerBlock;
        int variant = standing ? state.getValue(BannerBlock.ROTATION) : 16 + state.getValue(WallBannerBlock.FACING).ordinal();
        PoseStack pose = new PoseStack();
        orient(pose, state, standing);
        pose.scale(0.6666667F, -0.6666667F, -0.6666667F);
        var template = batch.template(this.base, variant, pose, GpuBlockEntityBatch.Motion.BANNER, this.flag, null, standing ? null : this.pole);
        Material baseMaterial = ModelBakery.BANNER_BASE;
        float phase = phase(entity.getBlockPos());
        if (!batch.add(entity, section, template, baseMaterial, baseMaterial.renderType(RenderType::entitySolid), false, 0, light, 0xffffff, phase, 0, 0, 0)) return false;
        var flagTemplate = batch.template(this.flag, variant, pose, GpuBlockEntityBatch.Motion.BANNER, this.flag, null, null);
        var patterns = entity.getPatterns();
        for (int i = 0; i < 17 && i < patterns.size(); ++i) {
            var pattern = patterns.get(i);
            var key = pattern.getFirst().unwrapKey();
            if (key.isEmpty()) continue;
            float[] rgb = pattern.getSecond().getTextureDiffuseColors();
            int tint = (int) (rgb[0] * 255) | ((int) (rgb[1] * 255) << 8) | ((int) (rgb[2] * 255) << 16);
            if (!batch.add(entity, section, flagTemplate, Sheets.getBannerMaterial(key.get()), Sheets.bannerSheet(), false, i + 1, light, tint, phase, 0, 0, 0)) {
                batch.remove(entity);
                return false;
            }
        }
        return true;
    }

    public static void renderPatterns(
            PoseStack pPoseStack, MultiBufferSource pBufferSource, int pPackedLight, int pPackedOverlay, ModelPart pFlagPart, Material pFlagMaterial, boolean pBanner, List<Pair<Holder<BannerPattern>, DyeColor>> pPatterns) {
        renderPatterns(pPoseStack, pBufferSource, pPackedLight, pPackedOverlay, pFlagPart, pFlagMaterial, pBanner, pPatterns, false);
    }

    public static void renderPatterns(
            PoseStack pPoseStack, MultiBufferSource pBufferSource, int pPackedLight, int pPackedOverlay, ModelPart pFlagPart, Material pFlagMaterial, boolean pBanner, List<Pair<Holder<BannerPattern>, DyeColor>> pPatterns, boolean pGlint) {
        pFlagPart.render(pPoseStack, pFlagMaterial.buffer(pBufferSource, RenderType::entitySolid, pGlint), pPackedLight, pPackedOverlay);

        for (int i = 0; i < 17 && i < pPatterns.size(); ++i) {
            Pair<Holder<BannerPattern>, DyeColor> pair = pPatterns.get(i);
            float[] afloat = pair.getSecond().getTextureDiffuseColors();
            pair.getFirst()
                    .unwrapKey()
                    .map(p_234428_ -> {
                        return pBanner ? Sheets.getBannerMaterial(p_234428_) : Sheets.getShieldMaterial(p_234428_);
                    })
                    .ifPresent(p_234425_ -> {
                        pFlagPart.render(pPoseStack, p_234425_.buffer(pBufferSource, RenderType::entityNoOutline), pPackedLight, pPackedOverlay, afloat[0], afloat[1], afloat[2], 1.0F);
                    });
        }
    }
}
