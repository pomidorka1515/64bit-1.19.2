package net.minecraft.client.renderer.entity;

import com.google.common.collect.ImmutableMap;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Matrix3f;
import com.mojang.math.Matrix4f;
import com.mojang.math.Quaternion;
import com.mojang.math.Vector3f;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.CrashReport;
import net.minecraft.CrashReportCategory;
import net.minecraft.ReportedException;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPosScratch;
import net.minecraft.core.Direction;
import net.minecraft.core.Int1088;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.EnderDragonPart;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.SectorAABB;
import net.minecraft.world.phys.SectorVec3;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class EntityRenderDispatcher implements ResourceManagerReloadListener {
    private static final RenderType SHADOW_RENDER_TYPE = RenderType.entityShadow(new ResourceLocation("textures/misc/shadow.png"));
    private Map<EntityType<?>, EntityRenderer<?>> renderers = ImmutableMap.of();
    private Map<String, EntityRenderer<? extends Player>> playerRenderers = ImmutableMap.of();
    public final TextureManager textureManager;
    private Level level;
    public Camera camera;
    private Quaternion cameraOrientation;
    public Entity crosshairPickEntity;
    private final ItemRenderer itemRenderer;
    private final BlockRenderDispatcher blockRenderDispatcher;
    private final ItemInHandRenderer itemInHandRenderer;
    private final Font font;
    public final Options options;
    private final EntityModelSet entityModels;
    private boolean shouldRenderShadow = true;
    private boolean renderHitBoxes;

    public <E extends Entity> int getPackedLightCoords(E pEntity, float pPartialTicks) {
        return this.getRenderer(pEntity).getPackedLightCoords(pEntity, pPartialTicks);
    }

    public EntityRenderDispatcher(Minecraft pMinecraft, TextureManager pTextureManager, ItemRenderer pItemRenderer, BlockRenderDispatcher pBlockRenderDispatcher, Font pFont, Options pOptions, EntityModelSet pEntityModels) {
        this.textureManager = pTextureManager;
        this.itemRenderer = pItemRenderer;
        this.itemInHandRenderer = new ItemInHandRenderer(pMinecraft, this, pItemRenderer);
        this.blockRenderDispatcher = pBlockRenderDispatcher;
        this.font = pFont;
        this.options = pOptions;
        this.entityModels = pEntityModels;
    }

    public <T extends Entity> EntityRenderer<? super T> getRenderer(T pEntity) {
        if (pEntity instanceof AbstractClientPlayer) {
            String s = ((AbstractClientPlayer) pEntity).getModelName();
            EntityRenderer<? extends Player> entityrenderer = this.playerRenderers.get(s);
            return (EntityRenderer) (entityrenderer != null ? entityrenderer : this.playerRenderers.get("default"));
        } else {
            return (EntityRenderer) this.renderers.get(pEntity.getType());
        }
    }

    public void prepare(Level pLevel, Camera pActiveRenderInfo, Entity pEntity) {
        this.level = pLevel;
        this.camera = pActiveRenderInfo;
        this.cameraOrientation = pActiveRenderInfo.rotation();
        this.crosshairPickEntity = pEntity;
    }

    public void overrideCameraOrientation(Quaternion pQuaternion) {
        this.cameraOrientation = pQuaternion;
    }

    public void setRenderShadow(boolean pRenderShadow) {
        this.shouldRenderShadow = pRenderShadow;
    }

    public void setRenderHitBoxes(boolean pDebugBoundingBox) {
        this.renderHitBoxes = pDebugBoundingBox;
    }

    public boolean shouldRenderHitBoxes() {
        return this.renderHitBoxes;
    }

    public <E extends Entity> boolean shouldRender(E pEntity, Frustum pFrustum, double pCamX, double pCamY, double pCamZ) {
        EntityRenderer<? super E> entityrenderer = this.getRenderer(pEntity);
        return entityrenderer.shouldRender(pEntity, pFrustum, pCamX, pCamY, pCamZ);
    }

    public <E extends Entity> void render(E pEntity, double pX, double pY, double pZ, float pRotationYaw, float pPartialTicks, PoseStack pMatrixStack, MultiBufferSource pBuffer, int pPackedLight) {
        EntityRenderer<? super E> entityrenderer = this.getRenderer(pEntity);

        try {
            Vec3 vec3 = entityrenderer.getRenderOffset(pEntity, pPartialTicks);
            double d2 = pX + vec3.x();
            double d3 = pY + vec3.y();
            double d0 = pZ + vec3.z();
            pMatrixStack.pushPose();
            pMatrixStack.translate(d2, d3, d0);
            entityrenderer.render(pEntity, pRotationYaw, pPartialTicks, pMatrixStack, pBuffer, pPackedLight);
            if (pEntity.displayFireAnimation()) {
                this.renderFlame(pMatrixStack, pBuffer, pEntity);
            }

            pMatrixStack.translate(-vec3.x(), -vec3.y(), -vec3.z());
            if (this.options.entityShadows().get() && this.shouldRenderShadow && entityrenderer.shadowRadius > 0.0F && !pEntity.isInvisible()) {
                double d1 = this.distanceToSqr(pEntity);
                float f = (float) ((1.0D - d1 / 256.0D) * (double) entityrenderer.shadowStrength);
                if (f > 0.0F) {
                    renderShadow(pMatrixStack, pBuffer, pEntity, f, pPartialTicks, this.level, entityrenderer.shadowRadius);
                }
            }

            if (this.renderHitBoxes && !pEntity.isInvisible() && !Minecraft.getInstance().showOnlyReducedInfo()) {
                renderHitbox(pMatrixStack, pBuffer.getBuffer(RenderType.lines()), pEntity, pPartialTicks);
            }

            pMatrixStack.popPose();
        } catch (Throwable throwable) {
            CrashReport crashreport = CrashReport.forThrowable(throwable, "Rendering entity in world");
            CrashReportCategory crashreportcategory = crashreport.addCategory("Entity being rendered");
            pEntity.fillCrashReportCategory(crashreportcategory);
            CrashReportCategory crashreportcategory1 = crashreport.addCategory("Renderer details");
            crashreportcategory1.setDetail("Assigned renderer", entityrenderer);
            crashreportcategory1.setDetail("Location", CrashReportCategory.formatLocation(this.level, pX, pY, pZ));
            crashreportcategory1.setDetail("Rotation", pRotationYaw);
            crashreportcategory1.setDetail("Delta", pPartialTicks);
            throw new ReportedException(crashreport);
        }
    }

    private static void renderHitbox(PoseStack pMatrixStack, VertexConsumer pBuffer, Entity pEntity, float pPartialTicks) {
        // The renderer's pose is already translated to the interpolated entity
        // position. Rebase the exact bounds before they enter the float-backed
        // pose stack; subtracting two absolute doubles collapses their X/Z size
        // to the current double grid at far coordinates.
        SectorVec3 exactPosition = pEntity.interpolatedExactPosition(pPartialTicks);
        // F3+B displays physical bounds, not the (occasionally enlarged) culling
        // bounds used by renderers such as the minecart renderer.
        SectorAABB exactBounds = pEntity.getSectorBoundingBox();
        AABB aabb;
        if (exactBounds != null) {
            Vec3 interpolationDelta = exactPosition.relativeTo(pEntity.sectorPosition());
            aabb = exactBounds.move(interpolationDelta.x, interpolationDelta.y, interpolationDelta.z).toLocalAABB(exactPosition);
        } else {
            aabb = SectorAABB.around(pEntity.sectorPosition(), pEntity.getBbWidth(), pEntity.getBbHeight()).toLocalAABB(pEntity.sectorPosition());
        }
        LevelRenderer.renderLineBox(pMatrixStack, pBuffer, aabb, 1.0F, 1.0F, 1.0F, 1.0F);
        if (pEntity instanceof EnderDragon) {
            for (EnderDragonPart enderdragonpart : ((EnderDragon) pEntity).getSubEntities()) {
                pMatrixStack.pushPose();
                Vec3 delta = enderdragonpart.interpolatedExactPosition(pPartialTicks).relativeTo(exactPosition);
                pMatrixStack.translate(delta.x, delta.y, delta.z);
                LevelRenderer.renderLineBox(pMatrixStack, pBuffer, enderdragonpart.getSectorBoundingBoxForCulling().toLocalAABB(enderdragonpart.sectorPosition()), 0.25F, 1.0F, 0.0F, 1.0F);
                pMatrixStack.popPose();
            }
        }

        if (pEntity instanceof LivingEntity) {
            float f = 0.01F;
            LevelRenderer.renderLineBox(pMatrixStack, pBuffer, aabb.minX, (double) (pEntity.getEyeHeight() - 0.01F), aabb.minZ, aabb.maxX, (double) (pEntity.getEyeHeight() + 0.01F), aabb.maxZ, 1.0F, 0.0F, 0.0F, 1.0F);
        }

        Vec3 vec3 = pEntity.getViewVector(pPartialTicks);
        Matrix4f matrix4f = pMatrixStack.last().pose();
        Matrix3f matrix3f = pMatrixStack.last().normal();
        pBuffer.vertex(matrix4f, 0.0F, pEntity.getEyeHeight(), 0.0F).color(0, 0, 255, 255).normal(matrix3f, (float) vec3.x, (float) vec3.y, (float) vec3.z).endVertex();
        pBuffer.vertex(matrix4f, (float) (vec3.x * 2.0D), (float) ((double) pEntity.getEyeHeight() + vec3.y * 2.0D), (float) (vec3.z * 2.0D))
                .color(0, 0, 255, 255)
                .normal(matrix3f, (float) vec3.x, (float) vec3.y, (float) vec3.z)
                .endVertex();
    }

    private void renderFlame(PoseStack pMatrixStack, MultiBufferSource pBuffer, Entity pEntity) {
        TextureAtlasSprite textureatlassprite = ModelBakery.FIRE_0.sprite();
        TextureAtlasSprite textureatlassprite1 = ModelBakery.FIRE_1.sprite();
        pMatrixStack.pushPose();
        float f = pEntity.getBbWidth() * 1.4F;
        pMatrixStack.scale(f, f, f);
        float f1 = 0.5F;
        float f2 = 0.0F;
        float f3 = pEntity.getBbHeight() / f;
        float f4 = 0.0F;
        pMatrixStack.mulPoseDegrees(Vector3f.YP, -this.camera.getYRot());
        pMatrixStack.translate(0.0D, 0.0D, (double) (-0.3F + (float) ((int) f3) * 0.02F));
        float f5 = 0.0F;
        int i = 0;
        VertexConsumer vertexconsumer = pBuffer.getBuffer(Sheets.cutoutBlockSheet());

        for (PoseStack.Pose posestack$pose = pMatrixStack.last(); f3 > 0.0F; ++i) {
            TextureAtlasSprite textureatlassprite2 = i % 2 == 0 ? textureatlassprite : textureatlassprite1;
            float f6 = textureatlassprite2.getU0();
            float f7 = textureatlassprite2.getV0();
            float f8 = textureatlassprite2.getU1();
            float f9 = textureatlassprite2.getV1();
            if (i / 2 % 2 == 0) {
                float f10 = f8;
                f8 = f6;
                f6 = f10;
            }

            fireVertex(posestack$pose, vertexconsumer, f1 - 0.0F, 0.0F - f4, f5, f8, f9);
            fireVertex(posestack$pose, vertexconsumer, -f1 - 0.0F, 0.0F - f4, f5, f6, f9);
            fireVertex(posestack$pose, vertexconsumer, -f1 - 0.0F, 1.4F - f4, f5, f6, f7);
            fireVertex(posestack$pose, vertexconsumer, f1 - 0.0F, 1.4F - f4, f5, f8, f7);
            f3 -= 0.45F;
            f4 -= 0.45F;
            f1 *= 0.9F;
            f5 += 0.03F;
        }

        pMatrixStack.popPose();
    }

    private static void fireVertex(PoseStack.Pose pMatrixEntry, VertexConsumer pBuffer, float pX, float pY, float pZ, float pTexU, float pTexV) {
        pBuffer.vertex(pMatrixEntry.pose(), pX, pY, pZ).color(255, 255, 255, 255).uv(pTexU, pTexV).overlayCoords(0, 10).uv2(240).normal(pMatrixEntry.normal(), 0.0F, 1.0F, 0.0F).endVertex();
    }

    private static void renderShadow(PoseStack pMatrixStack, MultiBufferSource pBuffer, Entity pEntity, float pWeight, float pPartialTicks, LevelReader pLevel, float pSize) {
        float f = pSize;
        if (pEntity instanceof Mob mob) {
            if (mob.isBaby()) {
                f = pSize * 0.5F;
            }
        }

        SectorVec3 position = pEntity.interpolatedExactPosition(pPartialTicks);
        double d0 = position.y();
        // Radius is renderer-local; enumerate local offsets to avoid endpoint wrap.
        int i = Mth.floor(position.subX() - (double) f);
        int j = Mth.floor(position.subX() + (double) f);
        int k = Mth.floor(d0 - (double) f);
        int l = Mth.floor(d0);
        int i1 = Mth.floor(position.subZ() - (double) f);
        int j1 = Mth.floor(position.subZ() + (double) f);
        PoseStack.Pose posestack$pose = pMatrixStack.last();
        VertexConsumer vertexconsumer = pBuffer.getBuffer(SHADOW_RENDER_TYPE);

        try (BlockPosScratch sample = BlockPosScratch.acquire();
                BlockPosScratch below = BlockPosScratch.acquire()) {
            for (int z = i1; z <= j1; ++z) {
                Int1088 blockZ = position.blockZ().addSaturated(Int1088.fromLong(z));
                double localZ = shadowOffset(blockZ, position.blockZ(), z, position.subZ());
                if (Double.isNaN(localZ)) continue;
                for (int x = i; x <= j; ++x) {
                    Int1088 blockX = position.blockX().addSaturated(Int1088.fromLong(x));
                    double localX = shadowOffset(blockX, position.blockX(), x, position.subX());
                    if (Double.isNaN(localX)) continue;
                    BlockPos.MutableBlockPos samplePos = sample.pos().set(blockX, k, blockZ);
                    BlockPos.MutableBlockPos belowPos = below.pos().set(blockX, k, blockZ);
                    for (int y = k; y <= l; ++y) {
                        int floorY = WorldBounds.addSaturated(y, -1);
                        renderBlockShadow(posestack$pose, vertexconsumer, pLevel, samplePos.setY(y), belowPos.setY(floorY), localX, localZ, d0, f, pWeight);
                    }
                }
            }
        }
    }

    private static void renderBlockShadow(PoseStack.Pose pMatrixEntry, VertexConsumer pBuffer, LevelReader pLevel, BlockPos pBlockPos, BlockPos blockpos, double localX, double localZ, double entityY, float pSize, float pWeight) {
        BlockState blockstate = pLevel.getBlockState(blockpos);
        if (blockstate.getRenderShape() != RenderShape.INVISIBLE) {
            int brightness = pLevel.getMaxLocalRawBrightness(pBlockPos);
            if (brightness <= 3) return;
            if (blockstate.isCollisionShapeFullBlock(pLevel, blockpos)) {
                VoxelShape voxelshape = blockstate.getShape(pLevel, blockpos);
                if (!voxelshape.isEmpty()) {
                    float f = LightTexture.getBrightness(pLevel.dimensionType(), brightness);
                    float f1 = (float) (((double) pWeight - (entityY - (double) pBlockPos.getY()) / 2.0D) * 0.5D * (double) f);
                    if (f1 >= 0.0F) {
                        if (f1 > 1.0F) {
                            f1 = 1.0F;
                        }

                        double d0 = localX + voxelshape.min(Direction.Axis.X);
                        double d1 = localX + voxelshape.max(Direction.Axis.X);
                        double d2 = (double) pBlockPos.getY() + voxelshape.min(Direction.Axis.Y);
                        double d3 = localZ + voxelshape.min(Direction.Axis.Z);
                        double d4 = localZ + voxelshape.max(Direction.Axis.Z);
                        float f2 = (float) d0;
                        float f3 = (float) d1;
                        float f4 = (float) (d2 - entityY);
                        float f5 = (float) d3;
                        float f6 = (float) d4;
                        float f7 = -f2 / 2.0F / pSize + 0.5F;
                        float f8 = -f3 / 2.0F / pSize + 0.5F;
                        float f9 = -f5 / 2.0F / pSize + 0.5F;
                        float f10 = -f6 / 2.0F / pSize + 0.5F;
                        shadowVertex(pMatrixEntry, pBuffer, f1, f2, f4, f5, f7, f9);
                        shadowVertex(pMatrixEntry, pBuffer, f1, f2, f4, f6, f7, f10);
                        shadowVertex(pMatrixEntry, pBuffer, f1, f3, f4, f6, f8, f10);
                        shadowVertex(pMatrixEntry, pBuffer, f1, f3, f4, f5, f8, f9);
                    }
                }
            }
        }
    }

    static double shadowOffset(Int1088 block, Int1088 origin, int offset, double fraction) {
        return WorldBounds.signedDifferenceAsLong(block, origin) == offset ? (double) offset - fraction : Double.NaN;
    }

    private static void shadowVertex(PoseStack.Pose pMatrixEntry, VertexConsumer pBuffer, float pAlpha, float pX, float pY, float pZ, float pTexU, float pTexV) {
        pBuffer.vertex(pMatrixEntry.pose(), pX, pY, pZ).color(1.0F, 1.0F, 1.0F, pAlpha).uv(pTexU, pTexV).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(15728880).normal(pMatrixEntry.normal(), 0.0F, 1.0F, 0.0F).endVertex();
    }

    public void setLevel(@Nullable Level pLevel) {
        this.level = pLevel;
        if (pLevel == null) {
            this.camera = null;
        }
    }

    public double distanceToSqr(Entity pEntity) {
        return this.distanceToSqr(pEntity.sectorPosition());
    }

    public double distanceToSqr(SectorVec3 position) {
        return position.distanceToSqr(this.camera.getExactPosition());
    }

    public Quaternion cameraOrientation() {
        return this.cameraOrientation;
    }

    public ItemInHandRenderer getItemInHandRenderer() {
        return this.itemInHandRenderer;
    }

    public void onResourceManagerReload(ResourceManager pResourceManager) {
        EntityRendererProvider.Context entityrendererprovider$context = new EntityRendererProvider.Context(this, this.itemRenderer, this.blockRenderDispatcher, this.itemInHandRenderer, pResourceManager, this.entityModels, this.font);
        this.renderers = EntityRenderers.createEntityRenderers(entityrendererprovider$context);
        this.playerRenderers = EntityRenderers.createPlayerRenderers(entityrendererprovider$context);
    }
}
