package net.minecraft.client.renderer.blockentity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Vector3f;

import it.unimi.dsi.fastutil.floats.Float2FloatFunction;
import it.unimi.dsi.fastutil.ints.Int2IntFunction;

import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.chunk.GpuBlockEntityBatch;
import net.minecraft.client.renderer.chunk.GpuModelBatch;
import net.minecraft.client.resources.model.Material;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractChestBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoubleBlockCombiner;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.LidBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.Calendar;
import java.util.List;

@OnlyIn(Dist.CLIENT)
public class ChestRenderer<T extends BlockEntity & LidBlockEntity> implements BlockEntityRenderer<T> {
    private static final String BOTTOM = "bottom";
    private static final String LID = "lid";
    private static final String LOCK = "lock";
    private final ModelPart lid;
    private final ModelPart bottom;
    private final ModelPart lock;
    private final ModelPart doubleLeftLid;
    private final ModelPart doubleLeftBottom;
    private final ModelPart doubleLeftLock;
    private final ModelPart doubleRightLid;
    private final ModelPart doubleRightBottom;
    private final ModelPart doubleRightLock;
    private final ModelPart singleRoot;
    private final ModelPart leftRoot;
    private final ModelPart rightRoot;
    private boolean xmasTextures;

    public ChestRenderer(BlockEntityRendererProvider.Context pContext) {
        Calendar calendar = Calendar.getInstance();
        if (calendar.get(2) + 1 == 12 && calendar.get(5) >= 24 && calendar.get(5) <= 26) {
            this.xmasTextures = true;
        }

        ModelPart modelpart = pContext.bakeLayer(ModelLayers.CHEST);
        this.bottom = modelpart.getChild("bottom");
        this.lid = modelpart.getChild("lid");
        this.lock = modelpart.getChild("lock");
        ModelPart modelpart1 = pContext.bakeLayer(ModelLayers.DOUBLE_CHEST_LEFT);
        this.doubleLeftBottom = modelpart1.getChild("bottom");
        this.doubleLeftLid = modelpart1.getChild("lid");
        this.doubleLeftLock = modelpart1.getChild("lock");
        ModelPart modelpart2 = pContext.bakeLayer(ModelLayers.DOUBLE_CHEST_RIGHT);
        this.doubleRightBottom = modelpart2.getChild("bottom");
        this.doubleRightLid = modelpart2.getChild("lid");
        this.doubleRightLock = modelpart2.getChild("lock");
        this.singleRoot = ModelPart.group(List.of(this.lid, this.lock, this.bottom));
        this.leftRoot = ModelPart.group(List.of(this.doubleLeftLid, this.doubleLeftLock, this.doubleLeftBottom));
        this.rightRoot = ModelPart.group(List.of(this.doubleRightLid, this.doubleRightLock, this.doubleRightBottom));
    }

    public static LayerDefinition createSingleBodyLayer() {
        MeshDefinition meshdefinition = new MeshDefinition();
        PartDefinition partdefinition = meshdefinition.getRoot();
        partdefinition.addOrReplaceChild("bottom", CubeListBuilder.create().texOffs(0, 19).addBox(1.0F, 0.0F, 1.0F, 14.0F, 10.0F, 14.0F), PartPose.ZERO);
        partdefinition.addOrReplaceChild("lid", CubeListBuilder.create().texOffs(0, 0).addBox(1.0F, 0.0F, 0.0F, 14.0F, 5.0F, 14.0F), PartPose.offset(0.0F, 9.0F, 1.0F));
        partdefinition.addOrReplaceChild("lock", CubeListBuilder.create().texOffs(0, 0).addBox(7.0F, -1.0F, 15.0F, 2.0F, 4.0F, 1.0F), PartPose.offset(0.0F, 8.0F, 0.0F));
        return LayerDefinition.create(meshdefinition, 64, 64);
    }

    public static LayerDefinition createDoubleBodyRightLayer() {
        MeshDefinition meshdefinition = new MeshDefinition();
        PartDefinition partdefinition = meshdefinition.getRoot();
        partdefinition.addOrReplaceChild("bottom", CubeListBuilder.create().texOffs(0, 19).addBox(1.0F, 0.0F, 1.0F, 15.0F, 10.0F, 14.0F), PartPose.ZERO);
        partdefinition.addOrReplaceChild("lid", CubeListBuilder.create().texOffs(0, 0).addBox(1.0F, 0.0F, 0.0F, 15.0F, 5.0F, 14.0F), PartPose.offset(0.0F, 9.0F, 1.0F));
        partdefinition.addOrReplaceChild("lock", CubeListBuilder.create().texOffs(0, 0).addBox(15.0F, -1.0F, 15.0F, 1.0F, 4.0F, 1.0F), PartPose.offset(0.0F, 8.0F, 0.0F));
        return LayerDefinition.create(meshdefinition, 64, 64);
    }

    public static LayerDefinition createDoubleBodyLeftLayer() {
        MeshDefinition meshdefinition = new MeshDefinition();
        PartDefinition partdefinition = meshdefinition.getRoot();
        partdefinition.addOrReplaceChild("bottom", CubeListBuilder.create().texOffs(0, 19).addBox(0.0F, 0.0F, 1.0F, 15.0F, 10.0F, 14.0F), PartPose.ZERO);
        partdefinition.addOrReplaceChild("lid", CubeListBuilder.create().texOffs(0, 0).addBox(0.0F, 0.0F, 0.0F, 15.0F, 5.0F, 14.0F), PartPose.offset(0.0F, 9.0F, 1.0F));
        partdefinition.addOrReplaceChild("lock", CubeListBuilder.create().texOffs(0, 0).addBox(0.0F, -1.0F, 15.0F, 1.0F, 4.0F, 1.0F), PartPose.offset(0.0F, 8.0F, 0.0F));
        return LayerDefinition.create(meshdefinition, 64, 64);
    }

    public void render(T pBlockEntity, float pPartialTick, PoseStack pPoseStack, MultiBufferSource pBufferSource, int pPackedLight, int pPackedOverlay) {
        Level level = pBlockEntity.getLevel();
        boolean flag = level != null;
        BlockState blockstate = flag ? pBlockEntity.getBlockState() : Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH);
        ChestType chesttype = blockstate.hasProperty(ChestBlock.TYPE) ? blockstate.getValue(ChestBlock.TYPE) : ChestType.SINGLE;
        Block block = blockstate.getBlock();
        if (block instanceof AbstractChestBlock<?> abstractchestblock) {
            boolean flag1 = chesttype != ChestType.SINGLE;
            pPoseStack.pushPose();
            float f = blockstate.getValue(ChestBlock.FACING).toYRot();
            orient(pPoseStack, f);
            float f1;
            int i = pPackedLight;
            if (!flag) {
                f1 = pBlockEntity.getOpenNess(pPartialTick);
            } else if (block.getClass() == ChestBlock.class || block == Blocks.TRAPPED_CHEST || block == Blocks.ENDER_CHEST) {
                var single = pBlockEntity.getType().getBlockEntity(level, pBlockEntity.getBlockPos());
                f1 = single instanceof LidBlockEntity lidBlock ? lidBlock.getOpenNess(pPartialTick) : pBlockEntity.getOpenNess(pPartialTick);
                if (flag1 && single != null) {
                    BlockEntity partner = DoubleBlockRenderState.partner(pBlockEntity, level, blockstate, ChestBlock.getConnectedDirection(blockstate), ChestBlock.FACING, ChestBlock.TYPE, ChestType.SINGLE);
                    if (partner instanceof LidBlockEntity lidBlock) {
                        f1 = Math.max(f1, lidBlock.getOpenNess(pPartialTick));
                        i = DoubleBlockRenderState.sharedLight(level, single, partner);
                    }
                }
            } else {
                DoubleBlockCombiner.NeighborCombineResult<? extends ChestBlockEntity> neighbors = abstractchestblock.combine(blockstate, level, pBlockEntity.getBlockPos(), true);
                f1 = neighbors.<Float2FloatFunction>apply(ChestBlock.opennessCombiner(pBlockEntity)).get(pPartialTick);
                i = neighbors.<Int2IntFunction>apply(new BrightnessCombiner<>()).applyAsInt(pPackedLight);
            }

            f1 = 1.0F - f1;
            f1 = 1.0F - f1 * f1 * f1;
            Material material = Sheets.chooseMaterial(pBlockEntity, chesttype, this.xmasTextures);
            float angle = -(f1 * ((float) Math.PI / 2F));
            ModelPart root;
            ModelPart lid, lock, bottom;
            if (flag1) {
                if (chesttype == ChestType.LEFT) {
                    root = this.leftRoot;
                    lid = this.doubleLeftLid;
                    lock = this.doubleLeftLock;
                    bottom = this.doubleLeftBottom;
                } else {
                    root = this.rightRoot;
                    lid = this.doubleRightLid;
                    lock = this.doubleRightLock;
                    bottom = this.doubleRightBottom;
                }
            } else {
                root = this.singleRoot;
                lid = this.lid;
                lock = this.lock;
                bottom = this.bottom;
            }
            lid.xRot = lock.xRot = angle;
            if (!GpuModelBatch.tryRenderAtlas(pBufferSource, root, material, RenderType::entityCutout, true, pPoseStack, i, pPackedOverlay)) {
                var consumer = material.buffer(pBufferSource, RenderType::entityCutout);
                lid.render(pPoseStack, consumer, i, pPackedOverlay);
                lock.render(pPoseStack, consumer, i, pPackedOverlay);
                bottom.render(pPoseStack, consumer, i, pPackedOverlay);
            }

            pPoseStack.popPose();
        }
    }

    private static void orient(PoseStack pose, float yaw) {
        pose.translate(0.5D, 0.5D, 0.5D);
        pose.mulPoseDegrees(Vector3f.YP, -yaw);
        pose.translate(-0.5D, -0.5D, -0.5D);
    }

    @Override
    public boolean retain(T entity, GpuBlockEntityBatch batch, int section, int light) {
        BlockState state = entity.getBlockState();
        Block block = state.getBlock();
        if (block.getClass() != ChestBlock.class && block != Blocks.TRAPPED_CHEST && block != Blocks.ENDER_CHEST) return false;
        Level level = entity.getLevel();
        if (entity.getType().getBlockEntity(level, entity.getBlockPos()) != entity) return false;
        ChestType type = state.hasProperty(ChestBlock.TYPE) ? state.getValue(ChestBlock.TYPE) : ChestType.SINGLE;
        Direction facing = state.getValue(ChestBlock.FACING);
        ModelPart root = type == ChestType.LEFT ? this.leftRoot : type == ChestType.RIGHT ? this.rightRoot : this.singleRoot;
        ModelPart movingLid = root.childAt(0), movingLock = root.childAt(1);
        PoseStack pose = new PoseStack();
        orient(pose, facing.toYRot());
        var template = batch.template(root, facing.ordinal(), pose, GpuBlockEntityBatch.Motion.CHEST, movingLid, movingLock, null);
        float previous = entity.getOpenNess(0), current = entity.getOpenNess(1);
        float otherPrevious = 0, otherCurrent = 0;
        BlockEntity partner = type == ChestType.SINGLE ? null : DoubleBlockRenderState.partner(entity, level, state,
                ChestBlock.getConnectedDirection(state), ChestBlock.FACING, ChestBlock.TYPE, ChestType.SINGLE);
        if (partner instanceof LidBlockEntity lidBlock) {
            otherPrevious = lidBlock.getOpenNess(0);
            otherCurrent = lidBlock.getOpenNess(1);
            light = DoubleBlockRenderState.sharedLight(level, entity, partner);
        }
        Material material = Sheets.chooseMaterial(entity, type, this.xmasTextures);
        if (!batch.add(entity, section, template, material, Sheets.chestSheet(), true, 0, light, 0xffffff,
                previous, current, otherPrevious, otherCurrent)) return false;
        batch.trackChest(entity, partner, previous, current, otherPrevious, otherCurrent);
        return true;
    }
}
