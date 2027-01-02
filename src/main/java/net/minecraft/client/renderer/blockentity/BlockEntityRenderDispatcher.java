package net.minecraft.client.renderer.blockentity;

import com.google.common.collect.ImmutableMap;
import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.CrashReport;
import net.minecraft.CrashReportCategory;
import net.minecraft.ReportedException;
import net.minecraft.client.Camera;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.chunk.GpuBlockEntityBatch;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.SectorVec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.Map;
import java.util.function.Supplier;

import javax.annotation.Nullable;

@OnlyIn(Dist.CLIENT)
public class BlockEntityRenderDispatcher implements ResourceManagerReloadListener {
    private Map<BlockEntityType<?>, BlockEntityRenderer<?>> renderers = ImmutableMap.of();
    private final Font font;
    private final EntityModelSet entityModelSet;
    public Level level;
    public Camera camera;
    public HitResult cameraHitResult;
    private final Supplier<BlockRenderDispatcher> blockRenderDispatcher;
    private final Supplier<ItemRenderer> itemRenderer;
    private final Supplier<EntityRenderDispatcher> entityRenderer;

    public BlockEntityRenderDispatcher(Font pFont, EntityModelSet pEntityModelSet, Supplier<BlockRenderDispatcher> pBlockRenderDispatcher, Supplier<ItemRenderer> pItemRenderer, Supplier<EntityRenderDispatcher> pEntityRenderer) {
        this.itemRenderer = pItemRenderer;
        this.entityRenderer = pEntityRenderer;
        this.font = pFont;
        this.entityModelSet = pEntityModelSet;
        this.blockRenderDispatcher = pBlockRenderDispatcher;
    }

    @Nullable
    public <E extends BlockEntity> BlockEntityRenderer<E> getRenderer(E pBlockEntity) {
        return (BlockEntityRenderer<E>) this.renderers.get(pBlockEntity.getType());
    }

    public void prepare(Level pLevel, Camera pCamera, HitResult pCameraHitResult) {
        if (this.level != pLevel) {
            this.setLevel(pLevel);
        }

        this.camera = pCamera;
        this.cameraHitResult = pCameraHitResult;
    }

    public <E extends BlockEntity> void render(E pBlockEntity, float pPartialTick, PoseStack pPoseStack, MultiBufferSource pBufferSource) {
        BlockEntityRenderer<E> blockentityrenderer = this.getRenderer(pBlockEntity);
        if (blockentityrenderer != null) {
            if (pBlockEntity.hasLevel() && pBlockEntity.getType().isValid(pBlockEntity.getBlockState())) {
                SectorVec3 cameraPosition = this.camera.getExactPosition();
                if (blockentityrenderer.shouldRender(pBlockEntity, cameraPosition)) {
                    try {
                        setupAndRender(blockentityrenderer, pBlockEntity, pPartialTick, pPoseStack, pBufferSource);
                    } catch (Throwable failure) {
                        throw report(pBlockEntity, failure);
                    }
                }
            }
        }
    }

    /** The GPU section proxy only encloses these built-in models. */
    public <T extends BlockEntity> boolean retain(T entity, GpuBlockEntityBatch batch, int section) {
        BlockEntityRenderer<T> renderer = this.getRenderer(entity);
        if (renderer == null || entity.isRemoved() || !entity.hasLevel() || !entity.getType().isValid(entity.getBlockState())) return false;
        Class<?> type = renderer.getClass();
        return (type == ChestRenderer.class || type == BedRenderer.class || type == SignRenderer.class || type == ShulkerBoxRenderer.class
                || type == BannerRenderer.class || type == BellRenderer.class)
                && renderer.retain(entity, batch, section, LevelRenderer.getLightColor(entity.getLevel(), entity.getBlockPos()));
    }

    public void renderSignText(SignBlockEntity entity, PoseStack pose, MultiBufferSource buffers) {
        if (this.getRenderer(entity) instanceof SignRenderer renderer && !entity.isRemoved() && entity.hasLevel()
                && entity.getType().isValid(entity.getBlockState()) && renderer.shouldRender(entity, this.camera.getExactPosition())) {
            try {
                renderer.renderTextOnly(entity, pose, buffers, LevelRenderer.getLightColor(entity.getLevel(), entity.getBlockPos()));
            } catch (Throwable failure) {
                throw report(entity, failure);
            }
        }
    }

    private static <T extends BlockEntity> void setupAndRender(BlockEntityRenderer<T> pRenderer, T pBlockEntity, float pPartialTick, PoseStack pPoseStack, MultiBufferSource pBufferSource) {
        Level level = pBlockEntity.getLevel();
        int i;
        if (level != null) {
            i = LevelRenderer.getLightColor(level, pBlockEntity.getBlockPos());
        } else {
            i = 15728880;
        }

        pRenderer.render(pBlockEntity, pPartialTick, pPoseStack, pBufferSource, i, OverlayTexture.NO_OVERLAY);
    }

    public <E extends BlockEntity> boolean renderItem(E pBlockEntity, PoseStack pPoseStack, MultiBufferSource pBufferSource, int pPackedLight, int pPackedOverlay) {
        BlockEntityRenderer<E> blockentityrenderer = this.getRenderer(pBlockEntity);
        if (blockentityrenderer == null) {
            return true;
        } else {
            tryRender(
                    pBlockEntity,
                    () -> {
                        blockentityrenderer.render(pBlockEntity, 0.0F, pPoseStack, pBufferSource, pPackedLight, pPackedOverlay);
                    });
            return false;
        }
    }

    private static void tryRender(BlockEntity pBlockEntity, Runnable pRenderer) {
        try {
            pRenderer.run();
        } catch (Throwable throwable) {
            throw report(pBlockEntity, throwable);
        }
    }

    private static ReportedException report(BlockEntity entity, Throwable failure) {
        CrashReport report = CrashReport.forThrowable(failure, "Rendering Block Entity");
        CrashReportCategory category = report.addCategory("Block Entity Details");
        entity.fillCrashReportCategory(category);
        return new ReportedException(report);
    }

    public void setLevel(@Nullable Level pLevel) {
        this.level = pLevel;
        if (pLevel == null) {
            this.camera = null;
        }
    }

    public void onResourceManagerReload(ResourceManager pResourceManager) {
        BlockEntityRendererProvider.Context blockentityrendererprovider$context =
                new BlockEntityRendererProvider.Context(this, this.blockRenderDispatcher.get(), this.itemRenderer.get(), this.entityRenderer.get(), this.entityModelSet, this.font);
        this.renderers = BlockEntityRenderers.createEntityRenderers(blockentityrendererprovider$context);
    }
}
