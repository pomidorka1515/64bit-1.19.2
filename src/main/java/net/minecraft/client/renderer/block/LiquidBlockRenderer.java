package net.minecraft.client.renderer.block;

import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class LiquidBlockRenderer {
    private static final float MAX_FLUID_HEIGHT = 0.8888889F;
    private static final Direction[] HORIZONTAL = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    private final TextureAtlasSprite[] lavaIcons = new TextureAtlasSprite[2];
    private final TextureAtlasSprite[] waterIcons = new TextureAtlasSprite[2];
    private TextureAtlasSprite waterOverlay;
    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

    // Separate frames make callbacks/reentrant tessellation safe; render workers
    // never share mutable query positions with one another.
    private static final class Scratch {
        final BlockPos.MutableBlockPos neighbor = new BlockPos.MutableBlockPos();
        final BlockPos.MutableBlockPos above = new BlockPos.MutableBlockPos();
        Scratch nested;
        boolean inUse;
    }

    protected void setupSprites() {
        this.lavaIcons[0] = Minecraft.getInstance().getModelManager().getBlockModelShaper().getBlockModel(Blocks.LAVA.defaultBlockState()).getParticleIcon();
        this.lavaIcons[1] = ModelBakery.LAVA_FLOW.sprite();
        this.waterIcons[0] = Minecraft.getInstance().getModelManager().getBlockModelShaper().getBlockModel(Blocks.WATER.defaultBlockState()).getParticleIcon();
        this.waterIcons[1] = ModelBakery.WATER_FLOW.sprite();
        this.waterOverlay = ModelBakery.WATER_OVERLAY.sprite();
    }

    private static boolean isNeighborSameFluid(FluidState pFirstState, FluidState pSecondState) {
        return pSecondState.getType().isSame(pFirstState.getType());
    }

    private static boolean isFaceOccludedByState(BlockGetter pLevel, Direction pFace, float pHeight, BlockPos pPos, BlockState pState) {
        if (pState.canOcclude()) {
            VoxelShape voxelshape1 = pState.getOcclusionShape(pLevel, pPos);
            if (voxelshape1.isEmpty()) return false;
            // A full neighbor covers every touching fluid face. An upward face
            // below Y=1 does not touch it (same epsilon as Shapes.blockOccudes).
            if (voxelshape1 == Shapes.block()) return pFace != Direction.UP || Math.abs((double) pHeight - 1.0D) <= 1.0E-7D;
            VoxelShape voxelshape = Shapes.box(0.0D, 0.0D, 0.0D, 1.0D, (double) pHeight, 1.0D);
            return Shapes.blockOccudes(voxelshape, voxelshape1, pFace);
        } else {
            return false;
        }
    }

    private static boolean isFaceOccludedByNeighbor(BlockGetter pLevel, BlockPos pPos, Direction pSide, float pHeight, BlockState pBlockState, Scratch scratch) {
        return isFaceOccludedByState(pLevel, pSide, pHeight, scratch.above.setWithOffset(pPos, pSide), pBlockState);
    }

    private static boolean isFaceOccludedBySelf(BlockGetter pLevel, BlockPos pPos, BlockState pState, Direction pFace) {
        return isFaceOccludedByState(pLevel, pFace.getOpposite(), 1.0F, pPos, pState);
    }

    public static boolean shouldRenderFace(BlockAndTintGetter pLevel, BlockPos pPos, FluidState pFluidState, BlockState pBlockState, Direction pSide, FluidState pNeighborFluid) {
        return !isFaceOccludedBySelf(pLevel, pPos, pBlockState, pSide) && !isNeighborSameFluid(pFluidState, pNeighborFluid);
    }

    public void tesselate(BlockAndTintGetter pLevel, BlockPos pPos, VertexConsumer pVertexConsumer, BlockState pBlockState, FluidState pFluidState) {
        Scratch scratch = SCRATCH.get();
        while (scratch.inUse) {
            if (scratch.nested == null) scratch.nested = new Scratch();
            scratch = scratch.nested;
        }
        scratch.inUse = true;
        try {
            this.tesselate(pLevel, pPos, pVertexConsumer, pBlockState, pFluidState, scratch);
        } finally {
            scratch.inUse = false;
        }
    }

    private void tesselate(BlockAndTintGetter pLevel, BlockPos pPos, VertexConsumer pVertexConsumer, BlockState pBlockState, FluidState pFluidState, Scratch scratch) {
        BlockState blockstate = pLevel.getBlockState(scratch.neighbor.setWithOffset(pPos, Direction.DOWN));
        FluidState fluidstate = blockstate.getFluidState();
        BlockState blockstate1 = pLevel.getBlockState(scratch.neighbor.setWithOffset(pPos, Direction.UP));
        FluidState fluidstate1 = blockstate1.getFluidState();
        BlockState blockstate2 = pLevel.getBlockState(scratch.neighbor.setWithOffset(pPos, Direction.NORTH));
        FluidState fluidstate2 = blockstate2.getFluidState();
        BlockState blockstate3 = pLevel.getBlockState(scratch.neighbor.setWithOffset(pPos, Direction.SOUTH));
        FluidState fluidstate3 = blockstate3.getFluidState();
        BlockState blockstate4 = pLevel.getBlockState(scratch.neighbor.setWithOffset(pPos, Direction.WEST));
        FluidState fluidstate4 = blockstate4.getFluidState();
        BlockState blockstate5 = pLevel.getBlockState(scratch.neighbor.setWithOffset(pPos, Direction.EAST));
        FluidState fluidstate5 = blockstate5.getFluidState();
        boolean flag1 = !isNeighborSameFluid(pFluidState, fluidstate1);
        boolean flag2 = shouldRenderFace(pLevel, pPos, pFluidState, pBlockState, Direction.DOWN, fluidstate) && !isFaceOccludedByNeighbor(pLevel, pPos, Direction.DOWN, 0.8888889F, blockstate, scratch);
        boolean flag3 = shouldRenderFace(pLevel, pPos, pFluidState, pBlockState, Direction.NORTH, fluidstate2);
        boolean flag4 = shouldRenderFace(pLevel, pPos, pFluidState, pBlockState, Direction.SOUTH, fluidstate3);
        boolean flag5 = shouldRenderFace(pLevel, pPos, pFluidState, pBlockState, Direction.WEST, fluidstate4);
        boolean flag6 = shouldRenderFace(pLevel, pPos, pFluidState, pBlockState, Direction.EAST, fluidstate5);
        if (flag1 || flag2 || flag6 || flag5 || flag3 || flag4) {
            // Most blocks inside a water column have no visible face. Don't
            // sample and blend their biome colors just to throw the result away.
            boolean flag = pFluidState.is(FluidTags.LAVA);
            TextureAtlasSprite[] atextureatlassprite = flag ? this.lavaIcons : this.waterIcons;
            int i = flag ? 16777215 : BiomeColors.getAverageWaterColor(pLevel, pPos);
            float f = (float) (i >> 16 & 255) / 255.0F;
            float f1 = (float) (i >> 8 & 255) / 255.0F;
            float f2 = (float) (i & 255) / 255.0F;
            float f3 = pLevel.getShade(Direction.DOWN, true);
            float f4 = pLevel.getShade(Direction.UP, true);
            float f5 = pLevel.getShade(Direction.NORTH, true);
            float f6 = pLevel.getShade(Direction.WEST, true);
            Fluid fluid = pFluidState.getType();
            float f11 = fluid.isSame(fluidstate1.getType()) ? 1.0F : pFluidState.getOwnHeight();
            float f7;
            float f8;
            float f9;
            float f10;
            if (f11 >= 1.0F) {
                f7 = 1.0F;
                f8 = 1.0F;
                f9 = 1.0F;
                f10 = 1.0F;
            } else {
                float f12 = this.getHeight(pLevel, fluid, scratch.neighbor.setWithOffset(pPos, Direction.NORTH), blockstate2, fluidstate2, scratch);
                float f13 = this.getHeight(pLevel, fluid, scratch.neighbor.setWithOffset(pPos, Direction.SOUTH), blockstate3, fluidstate3, scratch);
                float f14 = this.getHeight(pLevel, fluid, scratch.neighbor.setWithOffset(pPos, Direction.EAST), blockstate5, fluidstate5, scratch);
                float f15 = this.getHeight(pLevel, fluid, scratch.neighbor.setWithOffset(pPos, Direction.WEST), blockstate4, fluidstate4, scratch);
                f7 = this.calculateAverageHeight(pLevel, fluid, f11, f12, f14, scratch.neighbor.setWithOffset(pPos, 1, 0, -1), scratch);
                f8 = this.calculateAverageHeight(pLevel, fluid, f11, f12, f15, scratch.neighbor.setWithOffset(pPos, -1, 0, -1), scratch);
                f9 = this.calculateAverageHeight(pLevel, fluid, f11, f13, f14, scratch.neighbor.setWithOffset(pPos, 1, 0, 1), scratch);
                f10 = this.calculateAverageHeight(pLevel, fluid, f11, f13, f15, scratch.neighbor.setWithOffset(pPos, -1, 0, 1), scratch);
            }

            double d1 = (double) (pPos.xLow() & 15);
            double d2 = (double) (pPos.getY() & 15);
            double d0 = (double) (pPos.zLow() & 15);
            float f16 = 0.001F;
            float f17 = flag2 ? 0.001F : 0.0F;
            if (flag1 && !isFaceOccludedByNeighbor(pLevel, pPos, Direction.UP, Math.min(Math.min(f8, f10), Math.min(f9, f7)), blockstate1, scratch)) {
                f8 -= 0.001F;
                f10 -= 0.001F;
                f9 -= 0.001F;
                f7 -= 0.001F;
                Vec3 vec3 = pFluidState.getFlow(pLevel, pPos);
                float f18;
                float f19;
                float f20;
                float f21;
                float f22;
                float f23;
                float f24;
                float f25;
                if (vec3.x == 0.0D && vec3.z == 0.0D) {
                    TextureAtlasSprite textureatlassprite1 = atextureatlassprite[0];
                    f18 = textureatlassprite1.getU(0.0D);
                    f22 = textureatlassprite1.getV(0.0D);
                    f19 = f18;
                    f23 = textureatlassprite1.getV(16.0D);
                    f20 = textureatlassprite1.getU(16.0D);
                    f24 = f23;
                    f21 = f20;
                    f25 = f22;
                } else {
                    TextureAtlasSprite textureatlassprite = atextureatlassprite[1];
                    float f26 = (float) Mth.atan2(vec3.z, vec3.x) - ((float) Math.PI / 2F);
                    float f27 = Mth.sin(f26) * 0.25F;
                    float f28 = Mth.cos(f26) * 0.25F;
                    float f29 = 8.0F;
                    f18 = textureatlassprite.getU((double) (8.0F + (-f28 - f27) * 16.0F));
                    f22 = textureatlassprite.getV((double) (8.0F + (-f28 + f27) * 16.0F));
                    f19 = textureatlassprite.getU((double) (8.0F + (-f28 + f27) * 16.0F));
                    f23 = textureatlassprite.getV((double) (8.0F + (f28 + f27) * 16.0F));
                    f20 = textureatlassprite.getU((double) (8.0F + (f28 + f27) * 16.0F));
                    f24 = textureatlassprite.getV((double) (8.0F + (f28 - f27) * 16.0F));
                    f21 = textureatlassprite.getU((double) (8.0F + (f28 - f27) * 16.0F));
                    f25 = textureatlassprite.getV((double) (8.0F + (-f28 - f27) * 16.0F));
                }

                float f49 = (f18 + f19 + f20 + f21) / 4.0F;
                float f50 = (f22 + f23 + f24 + f25) / 4.0F;
                float f51 = (float) atextureatlassprite[0].getWidth() / (atextureatlassprite[0].getU1() - atextureatlassprite[0].getU0());
                float f52 = (float) atextureatlassprite[0].getHeight() / (atextureatlassprite[0].getV1() - atextureatlassprite[0].getV0());
                float f53 = 4.0F / Math.max(f52, f51);
                f18 = Mth.lerp(f53, f18, f49);
                f19 = Mth.lerp(f53, f19, f49);
                f20 = Mth.lerp(f53, f20, f49);
                f21 = Mth.lerp(f53, f21, f49);
                f22 = Mth.lerp(f53, f22, f50);
                f23 = Mth.lerp(f53, f23, f50);
                f24 = Mth.lerp(f53, f24, f50);
                f25 = Mth.lerp(f53, f25, f50);
                int j = this.getLightColor(pLevel, pPos, scratch);
                float f30 = f4 * f;
                float f31 = f4 * f1;
                float f32 = f4 * f2;
                this.vertex(pVertexConsumer, d1 + 0.0D, d2 + (double) f8, d0 + 0.0D, f30, f31, f32, f18, f22, j);
                this.vertex(pVertexConsumer, d1 + 0.0D, d2 + (double) f10, d0 + 1.0D, f30, f31, f32, f19, f23, j);
                this.vertex(pVertexConsumer, d1 + 1.0D, d2 + (double) f9, d0 + 1.0D, f30, f31, f32, f20, f24, j);
                this.vertex(pVertexConsumer, d1 + 1.0D, d2 + (double) f7, d0 + 0.0D, f30, f31, f32, f21, f25, j);
                if (pFluidState.shouldRenderBackwardUpFace(pLevel, scratch.neighbor.setWithOffset(pPos, Direction.UP), scratch.above)) {
                    this.vertex(pVertexConsumer, d1 + 0.0D, d2 + (double) f8, d0 + 0.0D, f30, f31, f32, f18, f22, j);
                    this.vertex(pVertexConsumer, d1 + 1.0D, d2 + (double) f7, d0 + 0.0D, f30, f31, f32, f21, f25, j);
                    this.vertex(pVertexConsumer, d1 + 1.0D, d2 + (double) f9, d0 + 1.0D, f30, f31, f32, f20, f24, j);
                    this.vertex(pVertexConsumer, d1 + 0.0D, d2 + (double) f10, d0 + 1.0D, f30, f31, f32, f19, f23, j);
                }
            }

            if (flag2) {
                float f40 = atextureatlassprite[0].getU0();
                float f41 = atextureatlassprite[0].getU1();
                float f42 = atextureatlassprite[0].getV0();
                float f43 = atextureatlassprite[0].getV1();
                int l = this.getLightColor(pLevel, scratch.neighbor.setWithOffset(pPos, Direction.DOWN), scratch);
                float f46 = f3 * f;
                float f47 = f3 * f1;
                float f48 = f3 * f2;
                this.vertex(pVertexConsumer, d1, d2 + (double) f17, d0 + 1.0D, f46, f47, f48, f40, f43, l);
                this.vertex(pVertexConsumer, d1, d2 + (double) f17, d0, f46, f47, f48, f40, f42, l);
                this.vertex(pVertexConsumer, d1 + 1.0D, d2 + (double) f17, d0, f46, f47, f48, f41, f42, l);
                this.vertex(pVertexConsumer, d1 + 1.0D, d2 + (double) f17, d0 + 1.0D, f46, f47, f48, f41, f43, l);
            }

            int k = this.getLightColor(pLevel, pPos, scratch);

            for (Direction direction : HORIZONTAL) {
                float f44;
                float f45;
                double d3;
                double d4;
                double d5;
                double d6;
                boolean flag7;
                switch (direction) {
                    case NORTH:
                        f44 = f8;
                        f45 = f7;
                        d3 = d1;
                        d5 = d1 + 1.0D;
                        d4 = d0 + (double) 0.001F;
                        d6 = d0 + (double) 0.001F;
                        flag7 = flag3;
                        break;
                    case SOUTH:
                        f44 = f9;
                        f45 = f10;
                        d3 = d1 + 1.0D;
                        d5 = d1;
                        d4 = d0 + 1.0D - (double) 0.001F;
                        d6 = d0 + 1.0D - (double) 0.001F;
                        flag7 = flag4;
                        break;
                    case WEST:
                        f44 = f10;
                        f45 = f8;
                        d3 = d1 + (double) 0.001F;
                        d5 = d1 + (double) 0.001F;
                        d4 = d0 + 1.0D;
                        d6 = d0;
                        flag7 = flag5;
                        break;
                    default:
                        f44 = f7;
                        f45 = f9;
                        d3 = d1 + 1.0D - (double) 0.001F;
                        d5 = d1 + 1.0D - (double) 0.001F;
                        d4 = d0;
                        d6 = d0 + 1.0D;
                        flag7 = flag6;
                }

                if (flag7 && !isFaceOccludedByNeighbor(pLevel, pPos, direction, Math.max(f44, f45), pLevel.getBlockState(scratch.neighbor.setWithOffset(pPos, direction)), scratch)) {
                    BlockPos blockpos = scratch.neighbor.setWithOffset(pPos, direction);
                    TextureAtlasSprite textureatlassprite2 = atextureatlassprite[1];
                    if (!flag) {
                        Block block = pLevel.getBlockState(blockpos).getBlock();
                        if (block instanceof HalfTransparentBlock || block instanceof LeavesBlock) {
                            textureatlassprite2 = this.waterOverlay;
                        }
                    }

                    float f54 = textureatlassprite2.getU(0.0D);
                    float f55 = textureatlassprite2.getU(8.0D);
                    float f33 = textureatlassprite2.getV((double) ((1.0F - f44) * 16.0F * 0.5F));
                    float f34 = textureatlassprite2.getV((double) ((1.0F - f45) * 16.0F * 0.5F));
                    float f35 = textureatlassprite2.getV(8.0D);
                    float f36 = direction.getAxis() == Direction.Axis.Z ? f5 : f6;
                    float f37 = f4 * f36 * f;
                    float f38 = f4 * f36 * f1;
                    float f39 = f4 * f36 * f2;
                    this.vertex(pVertexConsumer, d3, d2 + (double) f44, d4, f37, f38, f39, f54, f33, k);
                    this.vertex(pVertexConsumer, d5, d2 + (double) f45, d6, f37, f38, f39, f55, f34, k);
                    this.vertex(pVertexConsumer, d5, d2 + (double) f17, d6, f37, f38, f39, f55, f35, k);
                    this.vertex(pVertexConsumer, d3, d2 + (double) f17, d4, f37, f38, f39, f54, f35, k);
                    if (textureatlassprite2 != this.waterOverlay) {
                        this.vertex(pVertexConsumer, d3, d2 + (double) f17, d4, f37, f38, f39, f54, f35, k);
                        this.vertex(pVertexConsumer, d5, d2 + (double) f17, d6, f37, f38, f39, f55, f35, k);
                        this.vertex(pVertexConsumer, d5, d2 + (double) f45, d6, f37, f38, f39, f55, f34, k);
                        this.vertex(pVertexConsumer, d3, d2 + (double) f44, d4, f37, f38, f39, f54, f33, k);
                    }
                }
            }
        }
    }

    private float calculateAverageHeight(BlockAndTintGetter p_203150_, Fluid p_203151_, float p_203152_, float p_203153_, float p_203154_, BlockPos p_203155_, Scratch scratch) {
        if (!(p_203154_ >= 1.0F) && !(p_203153_ >= 1.0F)) {
            float sum = 0.0F;
            float weight = 0.0F;
            if (p_203154_ > 0.0F || p_203153_ > 0.0F) {
                float f = this.getHeight(p_203150_, p_203151_, p_203155_, scratch);
                if (f >= 1.0F) {
                    return 1.0F;
                }

                if (f >= 0.0F) {
                    float w = f >= 0.8F ? 10.0F : 1.0F;
                    sum += f * w;
                    weight += w;
                }
            }

            if (p_203152_ >= 0.0F) {
                float w = p_203152_ >= 0.8F ? 10.0F : 1.0F;
                sum += p_203152_ * w;
                weight += w;
            }
            if (p_203154_ >= 0.0F) {
                float w = p_203154_ >= 0.8F ? 10.0F : 1.0F;
                sum += p_203154_ * w;
                weight += w;
            }
            if (p_203153_ >= 0.0F) {
                float w = p_203153_ >= 0.8F ? 10.0F : 1.0F;
                sum += p_203153_ * w;
                weight += w;
            }
            return sum / weight;
        } else {
            return 1.0F;
        }
    }

    private float getHeight(BlockAndTintGetter p_203157_, Fluid p_203158_, BlockPos p_203159_, Scratch scratch) {
        BlockState blockstate = p_203157_.getBlockState(p_203159_);
        return this.getHeight(p_203157_, p_203158_, p_203159_, blockstate, blockstate.getFluidState(), scratch);
    }

    private float getHeight(BlockAndTintGetter p_203161_, Fluid p_203162_, BlockPos p_203163_, BlockState p_203164_, FluidState p_203165_, Scratch scratch) {
        if (p_203162_.isSame(p_203165_.getType())) {
            BlockState blockstate = p_203161_.getBlockState(scratch.above.setWithOffset(p_203163_, Direction.UP));
            return p_203162_.isSame(blockstate.getFluidState().getType()) ? 1.0F : p_203165_.getOwnHeight();
        } else {
            return !p_203164_.getMaterial().isSolid() ? 0.0F : -1.0F;
        }
    }

    private void vertex(VertexConsumer pConsumer, double pX, double pY, double pZ, float pRed, float pGreen, float pBlue, float pU, float pV, int pPackedLight) {
        pConsumer.vertex(pX, pY, pZ).color(pRed, pGreen, pBlue, 1.0F).uv(pU, pV).uv2(pPackedLight).normal(0.0F, 1.0F, 0.0F).endVertex();
    }

    private int getLightColor(BlockAndTintGetter pLevel, BlockPos pPos, Scratch scratch) {
        int i = LevelRenderer.getLightColor(pLevel, pPos);
        int j = LevelRenderer.getLightColor(pLevel, scratch.above.setWithOffset(pPos, Direction.UP));
        int k = i & 255;
        int l = j & 255;
        int i1 = i >> 16 & 255;
        int j1 = j >> 16 & 255;
        return (k > l ? k : l) | (i1 > j1 ? i1 : j1) << 16;
    }
}
