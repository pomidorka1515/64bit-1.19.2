package net.minecraft.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.chunk.GpuModelBatch;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.List;
import java.util.function.Function;

@OnlyIn(Dist.CLIENT)
public abstract class AgeableListModel<E extends Entity> extends EntityModel<E> {
    private final boolean scaleHead;
    private final float babyYHeadOffset;
    private final float babyZHeadOffset;
    private final float babyHeadScale;
    private final float babyBodyScale;
    private final float bodyYOffset;
    private ModelPart meshRoot, babyHead, babyBody;

    protected AgeableListModel(boolean pScaleHead, float pBabyYHeadOffset, float pBabyZHeadOffset) {
        this(pScaleHead, pBabyYHeadOffset, pBabyZHeadOffset, 2.0F, 2.0F, 24.0F);
    }

    protected AgeableListModel(boolean pScaleHead, float pBabyYHeadOffset, float pBabyZHeadOffset, float pBabyHeadScale, float pBabyBodyScale, float pBodyYOffset) {
        this(RenderType::entityCutoutNoCull, pScaleHead, pBabyYHeadOffset, pBabyZHeadOffset, pBabyHeadScale, pBabyBodyScale, pBodyYOffset);
    }

    protected AgeableListModel(Function<ResourceLocation, RenderType> pRenderType, boolean pScaleHead, float pBabyYHeadOffset, float pBabyZHeadOffset, float pBabyHeadScale, float pBabyBodyScale, float pBodyYOffset) {
        super(pRenderType);
        this.scaleHead = pScaleHead;
        this.babyYHeadOffset = pBabyYHeadOffset;
        this.babyZHeadOffset = pBabyZHeadOffset;
        this.babyHeadScale = pBabyHeadScale;
        this.babyBodyScale = pBabyBodyScale;
        this.bodyYOffset = pBodyYOffset;
    }

    protected AgeableListModel() {
        this(false, 5.0F, 2.0F);
    }

    /** Child transforms and scales match renderToBuffer; custom overrides keep their own rendering. */
    public boolean renderInstanced(MultiBufferSource buffers, RenderType type, ResourceLocation texture, PoseStack pose, int light, int overlay) {
        if (!GpuModelBatch.supports(buffers)) return false;
        if (this.meshRoot == null) {
            // The adult and baby meshes have identical geometry. Use the same root and
            // change the two grouping parts' poses only while building the palette.
            this.babyHead = ModelPart.group(this.headParts());
            this.babyBody = ModelPart.group(this.bodyParts());
            this.meshRoot = ModelPart.group(List.of(this.babyHead, this.babyBody));
        }
        if (!this.young) return GpuModelBatch.tryRenderEntity(buffers, this.meshRoot, type, texture, pose, light, overlay);
        float headScale = this.scaleHead ? 1.5F / this.babyHeadScale : 1.0F;
        float bodyScale = 1.0F / this.babyBodyScale;
        this.babyHead.xScale = this.babyHead.yScale = this.babyHead.zScale = headScale;
        this.babyHead.setPos(0, this.babyYHeadOffset * headScale, this.babyZHeadOffset * headScale);
        this.babyBody.xScale = this.babyBody.yScale = this.babyBody.zScale = bodyScale;
        this.babyBody.setPos(0, this.bodyYOffset * bodyScale, 0);
        try {
            return GpuModelBatch.tryRenderEntity(buffers, this.meshRoot, type, texture, pose, light, overlay);
        } finally {
            this.babyHead.resetPose();
            this.babyBody.resetPose();
        }
    }

    public void renderToBuffer(PoseStack pPoseStack, VertexConsumer pBuffer, int pPackedLight, int pPackedOverlay, float pRed, float pGreen, float pBlue, float pAlpha) {
        if (this.young) {
            pPoseStack.pushPose();
            if (this.scaleHead) {
                float f = 1.5F / this.babyHeadScale;
                pPoseStack.scale(f, f, f);
            }

            pPoseStack.translate(0.0D, (double) (this.babyYHeadOffset / 16.0F), (double) (this.babyZHeadOffset / 16.0F));
            this.headParts()
                    .forEach(p_102081_ -> {
                        p_102081_.render(pPoseStack, pBuffer, pPackedLight, pPackedOverlay, pRed, pGreen, pBlue, pAlpha);
                    });
            pPoseStack.popPose();
            pPoseStack.pushPose();
            float f1 = 1.0F / this.babyBodyScale;
            pPoseStack.scale(f1, f1, f1);
            pPoseStack.translate(0.0D, (double) (this.bodyYOffset / 16.0F), 0.0D);
            this.bodyParts()
                    .forEach(p_102071_ -> {
                        p_102071_.render(pPoseStack, pBuffer, pPackedLight, pPackedOverlay, pRed, pGreen, pBlue, pAlpha);
                    });
            pPoseStack.popPose();
        } else {
            this.headParts()
                    .forEach(p_102061_ -> {
                        p_102061_.render(pPoseStack, pBuffer, pPackedLight, pPackedOverlay, pRed, pGreen, pBlue, pAlpha);
                    });
            this.bodyParts()
                    .forEach(p_102051_ -> {
                        p_102051_.render(pPoseStack, pBuffer, pPackedLight, pPackedOverlay, pRed, pGreen, pBlue, pAlpha);
                    });
        }
    }

    protected abstract Iterable<ModelPart> headParts();

    protected abstract Iterable<ModelPart> bodyParts();
}
