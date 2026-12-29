package net.minecraft.world.level.pathfinder;

import it.unimi.dsi.fastutil.objects.Object2BooleanMap;
import it.unimi.dsi.fastutil.objects.Object2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPosScratch;
import net.minecraft.core.Direction;
import net.minecraft.core.Int1088;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.SectorBlockCollisions;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.Material;
import net.minecraft.world.phys.SectorAABB;
import net.minecraft.world.phys.SectorPhysicsOrigin;
import net.minecraft.world.phys.SectorVec3;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.EnumSet;

import javax.annotation.Nullable;

public class WalkNodeEvaluator extends NodeEvaluator {
    public static final double SPACE_BETWEEN_WALL_POSTS = 0.5D;
    protected float oldWaterCost;
    private final Object2ObjectMap<BlockPos, BlockPathTypes> pathTypesByPosCache = new Object2ObjectOpenHashMap<>();

    /**
     * Path expansion revisits the same clearance volumes through several neighboring nodes. Keep the exact split-coordinate box as the key so a search scans each volume once without collapsing distinct far-coordinate boxes into doubles.
     */
    private final Object2BooleanMap<SectorAABB> collisionCache = new Object2BooleanOpenHashMap<>();

    public void prepare(PathNavigationRegion pLevel, Mob pMob) {
        super.prepare(pLevel, pMob);
        // Keep this cache strictly scoped to one search even when a previous
        // search exits before PathFinder reaches its normal done() callback.
        this.collisionCache.clear();
        this.oldWaterCost = pMob.getPathfindingMalus(BlockPathTypes.WATER);
    }

    public void done() {
        this.mob.setPathfindingMalus(BlockPathTypes.WATER, this.oldWaterCost);
        this.pathTypesByPosCache.clear();
        this.collisionCache.clear();
        super.done();
    }

    @Nullable
    public Node getStart() {
        BlockPos.MutableBlockPos blockpos$mutableblockpos = new BlockPos.MutableBlockPos();
        int i = this.mob.getBlockY();
        Int1088 mobX = this.mob.blockPosition().getX();
        Int1088 mobZ = this.mob.blockPosition().getZ();
        BlockState blockstate = this.level.getBlockState(blockpos$mutableblockpos.set(mobX, i, mobZ));
        if (!this.mob.canStandOnFluid(blockstate.getFluidState())) {
            if (this.canFloat() && this.mob.isInWater()) {
                while (true) {
                    if (!blockstate.is(Blocks.WATER) && blockstate.getFluidState() != Fluids.WATER.getSource(false)) {
                        --i;
                        break;
                    }

                    ++i;
                    blockstate = this.level.getBlockState(blockpos$mutableblockpos.set(mobX, i, mobZ));
                }
            } else if (this.mob.isOnGround()) {
                i = Mth.floor(this.mob.getY() + 0.5D);
            } else {
                BlockPos blockpos;
                for (blockpos = this.mob.blockPosition();
                        (this.level.getBlockState(blockpos).isAir() || this.level.getBlockState(blockpos).isPathfindable(this.level, blockpos, PathComputationType.LAND)) && blockpos.getY() > this.mob.level.getMinBuildHeight();
                        blockpos = blockpos.below()) {}

                i = blockpos.above().getY();
            }
        } else {
            while (this.mob.canStandOnFluid(blockstate.getFluidState())) {
                ++i;
                blockstate = this.level.getBlockState(blockpos$mutableblockpos.set(mobX, i, mobZ));
            }

            --i;
        }

        BlockPos blockpos1 = this.mob.blockPosition();
        BlockPathTypes blockpathtypes = this.getCachedBlockType(this.mob, blockpos1.getX(), i, blockpos1.getZ());
        if (this.mob.getPathfindingMalus(blockpathtypes) < 0.0F) {
            SectorAABB box = this.mob.getSectorBoundingBox();
            Int1088 minX = box.minBlockXForRange();
            Int1088 maxX = box.maxBlockXForRangeInclusive();
            Int1088 minZ = box.minBlockZForRange();
            Int1088 maxZ = box.maxBlockZForRangeInclusive();
            if (this.hasPositiveMalus(blockpos$mutableblockpos.set(minX, i, minZ))
                    || this.hasPositiveMalus(blockpos$mutableblockpos.set(minX, i, maxZ))
                    || this.hasPositiveMalus(blockpos$mutableblockpos.set(maxX, i, minZ))
                    || this.hasPositiveMalus(blockpos$mutableblockpos.set(maxX, i, maxZ))) {
                return this.getStartNode(blockpos$mutableblockpos);
            }
        }

        return this.getStartNode(new BlockPos(blockpos1.getX(), i, blockpos1.getZ()));
    }

    @Nullable
    protected Node getStartNode(BlockPos p_230632_) {
        Node node = this.getNode(p_230632_);
        if (node != null) {
            node.type = this.getBlockPathType(this.mob, node.asBlockPos());
            node.costMalus = this.mob.getPathfindingMalus(node.type);
        }

        return node;
    }

    private boolean hasPositiveMalus(BlockPos pPos) {
        BlockPathTypes blockpathtypes = this.getBlockPathType(this.mob, pPos);
        return this.mob.getPathfindingMalus(blockpathtypes) >= 0.0F;
    }

    @Nullable
    public Target getGoal(double pX, double pY, double pZ) {
        return this.getTargetFromNode(this.getNode(Int1088.fromDoubleFloorSaturated(pX), Mth.floor(pY), Int1088.fromDoubleFloorSaturated(pZ)));
    }

    public int getNeighbors(Node[] p_77640_, Node p_77641_) {
        int i = 0;
        int j = 0;
        BlockPathTypes blockpathtypes = this.getCachedBlockType(this.mob, p_77641_.x, p_77641_.y + 1, p_77641_.z);
        BlockPathTypes blockpathtypes1 = this.getCachedBlockType(this.mob, p_77641_.x, p_77641_.y, p_77641_.z);
        if (this.mob.getPathfindingMalus(blockpathtypes) >= 0.0F && blockpathtypes1 != BlockPathTypes.STICKY_HONEY) {
            j = Mth.floor(Math.max(1.0F, this.mob.maxUpStep));
        }

        double d0 = this.getFloorLevel(new BlockPos(p_77641_.x, p_77641_.y, p_77641_.z));
        Node node = this.findAcceptedNode(p_77641_.x, p_77641_.y, WorldBounds.addBlockOffset(p_77641_.z, 1), j, d0, Direction.SOUTH, blockpathtypes1);
        if (this.isNeighborValid(node, p_77641_)) {
            p_77640_[i++] = node;
        }

        Node node1 = this.findAcceptedNode(WorldBounds.addBlockOffset(p_77641_.x, -1), p_77641_.y, p_77641_.z, j, d0, Direction.WEST, blockpathtypes1);
        if (this.isNeighborValid(node1, p_77641_)) {
            p_77640_[i++] = node1;
        }

        Node node2 = this.findAcceptedNode(WorldBounds.addBlockOffset(p_77641_.x, 1), p_77641_.y, p_77641_.z, j, d0, Direction.EAST, blockpathtypes1);
        if (this.isNeighborValid(node2, p_77641_)) {
            p_77640_[i++] = node2;
        }

        Node node3 = this.findAcceptedNode(p_77641_.x, p_77641_.y, WorldBounds.addBlockOffset(p_77641_.z, -1), j, d0, Direction.NORTH, blockpathtypes1);
        if (this.isNeighborValid(node3, p_77641_)) {
            p_77640_[i++] = node3;
        }

        Node node4 = this.findAcceptedNode(WorldBounds.addBlockOffset(p_77641_.x, -1), p_77641_.y, WorldBounds.addBlockOffset(p_77641_.z, -1), j, d0, Direction.NORTH, blockpathtypes1);
        if (this.isDiagonalValid(p_77641_, node1, node3, node4)) {
            p_77640_[i++] = node4;
        }

        Node node5 = this.findAcceptedNode(WorldBounds.addBlockOffset(p_77641_.x, 1), p_77641_.y, WorldBounds.addBlockOffset(p_77641_.z, -1), j, d0, Direction.NORTH, blockpathtypes1);
        if (this.isDiagonalValid(p_77641_, node2, node3, node5)) {
            p_77640_[i++] = node5;
        }

        Node node6 = this.findAcceptedNode(WorldBounds.addBlockOffset(p_77641_.x, -1), p_77641_.y, WorldBounds.addBlockOffset(p_77641_.z, 1), j, d0, Direction.SOUTH, blockpathtypes1);
        if (this.isDiagonalValid(p_77641_, node1, node, node6)) {
            p_77640_[i++] = node6;
        }

        Node node7 = this.findAcceptedNode(WorldBounds.addBlockOffset(p_77641_.x, 1), p_77641_.y, WorldBounds.addBlockOffset(p_77641_.z, 1), j, d0, Direction.SOUTH, blockpathtypes1);
        if (this.isDiagonalValid(p_77641_, node2, node, node7)) {
            p_77640_[i++] = node7;
        }

        return i;
    }

    protected boolean isNeighborValid(@Nullable Node p_77627_, Node p_77628_) {
        return p_77627_ != null && !p_77627_.closed && (p_77627_.costMalus >= 0.0F || p_77628_.costMalus < 0.0F);
    }

    protected boolean isDiagonalValid(Node p_77630_, @Nullable Node p_77631_, @Nullable Node p_77632_, @Nullable Node p_77633_) {
        if (p_77633_ != null && p_77632_ != null && p_77631_ != null) {
            if (p_77633_.closed) {
                return false;
            } else if (p_77632_.y <= p_77630_.y && p_77631_.y <= p_77630_.y) {
                if (p_77631_.type != BlockPathTypes.WALKABLE_DOOR && p_77632_.type != BlockPathTypes.WALKABLE_DOOR && p_77633_.type != BlockPathTypes.WALKABLE_DOOR) {
                    boolean flag = p_77632_.type == BlockPathTypes.FENCE && p_77631_.type == BlockPathTypes.FENCE && (double) this.mob.getBbWidth() < 0.5D;
                    return p_77633_.costMalus >= 0.0F && (p_77632_.y < p_77630_.y || p_77632_.costMalus >= 0.0F || flag) && (p_77631_.y < p_77630_.y || p_77631_.costMalus >= 0.0F || flag);
                } else {
                    return false;
                }
            } else {
                return false;
            }
        } else {
            return false;
        }
    }

    private static boolean doesBlockHavePartialCollision(BlockPathTypes p_230626_) {
        return p_230626_ == BlockPathTypes.FENCE || p_230626_ == BlockPathTypes.DOOR_WOOD_CLOSED || p_230626_ == BlockPathTypes.DOOR_IRON_CLOSED;
    }

    private boolean canReachWithoutCollision(Node p_77625_) {
        SectorAABB box = this.mob.getSectorBoundingBox();
        SectorVec3 destination = SectorVec3.fromBlockAndFraction(p_77625_.x, 0.5D, (double) p_77625_.y, p_77625_.z, 0.5D);
        if (destination.localSpanExceeds(this.mob.sectorPosition())) return false;
        Vec3 delta = destination.relativeTo(this.mob.sectorPosition());
        double boxSize = Math.max((double) this.mob.getBbWidth(), (double) this.mob.getBbHeight());
        int steps = Math.max(1, Mth.ceil(delta.length() / boxSize));
        Vec3 step = delta.scale(1.0D / (double) steps);

        for (int index = 1; index <= steps; ++index) {
            box = box.move(step.x, step.y, step.z);
            if (this.hasCollisions(box)) return false;
        }

        return true;
    }

    protected double getFloorLevel(BlockPos pPos) {
        return getFloorLevel(this.level, pPos);
    }

    public static double getFloorLevel(BlockGetter pLevel, BlockPos pPos) {
        try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
            BlockPos blockpos = scratch.pos().setWithOffset(pPos, Direction.DOWN);
            VoxelShape voxelshape = pLevel.getBlockState(blockpos).getCollisionShape(pLevel, blockpos);
            return (double) blockpos.getY() + (voxelshape.isEmpty() ? 0.0D : voxelshape.max(Direction.Axis.Y));
        }
    }

    protected boolean isAmphibious() {
        return false;
    }

    @Nullable
    protected Node findAcceptedNode(Int1088 p_164726_, int p_164727_, Int1088 p_164728_, int p_164729_, double p_164730_, Direction p_164731_, BlockPathTypes p_164732_) {
        try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
            return this.findAcceptedNode(p_164726_, p_164727_, p_164728_, p_164729_, p_164730_, p_164731_, p_164732_, scratch.pos());
        }
    }

    @Nullable
    private Node findAcceptedNode(Int1088 p_164726_, int p_164727_, Int1088 p_164728_, int p_164729_, double p_164730_, Direction p_164731_, BlockPathTypes p_164732_, BlockPos.MutableBlockPos blockpos$mutableblockpos) {
        Node node = null;
        double d0 = this.getFloorLevel(blockpos$mutableblockpos.set(p_164726_, p_164727_, p_164728_));
        if (d0 - p_164730_ > 1.125D) {
            return null;
        } else {
            BlockPathTypes blockpathtypes = this.getCachedBlockType(this.mob, p_164726_, p_164727_, p_164728_);
            float f = this.mob.getPathfindingMalus(blockpathtypes);
            double d1 = (double) this.mob.getBbWidth() / 2.0D;
            if (f >= 0.0F) {
                node = this.getNodeAndUpdateCostToMax(p_164726_, p_164727_, p_164728_, blockpathtypes, f);
            }

            if (doesBlockHavePartialCollision(p_164732_) && node != null && node.costMalus >= 0.0F && !this.canReachWithoutCollision(node)) {
                node = null;
            }

            if (blockpathtypes != BlockPathTypes.WALKABLE && (!this.isAmphibious() || blockpathtypes != BlockPathTypes.WATER)) {
                if ((node == null || node.costMalus < 0.0F)
                        && p_164729_ > 0
                        && blockpathtypes != BlockPathTypes.FENCE
                        && blockpathtypes != BlockPathTypes.UNPASSABLE_RAIL
                        && blockpathtypes != BlockPathTypes.TRAPDOOR
                        && blockpathtypes != BlockPathTypes.POWDER_SNOW) {
                    node = this.findAcceptedNode(p_164726_, p_164727_ + 1, p_164728_, p_164729_ - 1, p_164730_, p_164731_, p_164732_);
                    if (node != null && (node.type == BlockPathTypes.OPEN || node.type == BlockPathTypes.WALKABLE) && this.mob.getBbWidth() < 1.0F) {
                        Int1088 previousX = WorldBounds.subtractBlockOffset(p_164726_, p_164731_.getStepX());
                        Int1088 previousZ = WorldBounds.subtractBlockOffset(p_164728_, p_164731_.getStepZ());
                        double minY = getFloorLevel(this.level, blockpos$mutableblockpos.set(previousX, p_164727_ + 1, previousZ)) + 0.001D;
                        double maxY = (double) this.mob.getBbHeight() + getFloorLevel(this.level, blockpos$mutableblockpos.set(node.x, node.y, node.z)) - 0.002D;
                        SectorAABB box = SectorAABB.around(SectorVec3.fromBlockAndFraction(previousX, 0.5D, minY, previousZ, 0.5D), d1 * 2.0D, Math.max(0.0D, maxY - minY));
                        if (this.hasCollisions(box)) node = null;
                    }
                }

                if (!this.isAmphibious() && blockpathtypes == BlockPathTypes.WATER && !this.canFloat()) {
                    if (this.getCachedBlockType(this.mob, p_164726_, p_164727_ - 1, p_164728_) != BlockPathTypes.WATER) {
                        return node;
                    }

                    while (p_164727_ > this.mob.level.getMinBuildHeight()) {
                        --p_164727_;
                        blockpathtypes = this.getCachedBlockType(this.mob, p_164726_, p_164727_, p_164728_);
                        if (blockpathtypes != BlockPathTypes.WATER) {
                            return node;
                        }

                        node = this.getNodeAndUpdateCostToMax(p_164726_, p_164727_, p_164728_, blockpathtypes, this.mob.getPathfindingMalus(blockpathtypes));
                    }
                }

                if (blockpathtypes == BlockPathTypes.OPEN) {
                    int j = 0;
                    int i = p_164727_;

                    while (blockpathtypes == BlockPathTypes.OPEN) {
                        --p_164727_;
                        if (p_164727_ < this.mob.level.getMinBuildHeight()) {
                            return this.getBlockedNode(p_164726_, i, p_164728_);
                        }

                        if (j++ >= this.mob.getMaxFallDistance()) {
                            return this.getBlockedNode(p_164726_, p_164727_, p_164728_);
                        }

                        blockpathtypes = this.getCachedBlockType(this.mob, p_164726_, p_164727_, p_164728_);
                        f = this.mob.getPathfindingMalus(blockpathtypes);
                        if (blockpathtypes != BlockPathTypes.OPEN && f >= 0.0F) {
                            node = this.getNodeAndUpdateCostToMax(p_164726_, p_164727_, p_164728_, blockpathtypes, f);
                            break;
                        }

                        if (f < 0.0F) {
                            return this.getBlockedNode(p_164726_, p_164727_, p_164728_);
                        }
                    }
                }

                if (doesBlockHavePartialCollision(blockpathtypes)) {
                    node = this.getNode(p_164726_, p_164727_, p_164728_);
                    if (node != null) {
                        node.closed = true;
                        node.type = blockpathtypes;
                        node.costMalus = blockpathtypes.getMalus();
                    }
                }

                return node;
            } else {
                return node;
            }
        }
    }

    @Nullable
    private Node getNodeAndUpdateCostToMax(Int1088 p_230620_, int p_230621_, Int1088 p_230622_, BlockPathTypes p_230623_, float p_230624_) {
        Node node = this.getNode(p_230620_, p_230621_, p_230622_);
        if (node != null) {
            node.type = p_230623_;
            node.costMalus = Math.max(node.costMalus, p_230624_);
        }

        return node;
    }

    @Nullable
    private Node getBlockedNode(Int1088 p_230628_, int p_230629_, Int1088 p_230630_) {
        Node node = this.getNode(p_230628_, p_230629_, p_230630_);
        if (node != null) {
            node.type = BlockPathTypes.BLOCKED;
            node.costMalus = -1.0F;
        }

        return node;
    }

    private boolean hasCollisions(SectorAABB box) {
        return this.collisionCache.computeIfAbsent(box, this::scanCollisions);
    }

    /** Evaluates an exact box in a small local frame without reconstructing global doubles. */
    private boolean scanCollisions(SectorAABB box) {
        SectorPhysicsOrigin origin = SectorPhysicsOrigin.from(this.mob.sectorPosition());
        if (WorldBounds.localSpanExceeds(box.minBlockXForRange(), origin.originBlockX())
                || WorldBounds.localSpanExceeds(box.maxBlockXForRangeInclusive(), origin.originBlockX())
                || WorldBounds.localSpanExceeds(box.minBlockZForRange(), origin.originBlockZ())
                || WorldBounds.localSpanExceeds(box.maxBlockZForRangeInclusive(), origin.originBlockZ())) return true;
        // Clearance checks only consume shapes inside this scope. Reuse the
        // iterator's coordinate arrays and translation scratch, including when
        // the first obstacle ends the scan early.
        try (SectorBlockCollisions collisions = SectorBlockCollisions.acquire(this.level, this.mob, box, box.toLocalAABB(origin), origin, false)) {
            while (collisions.hasNext()) {
                if (!collisions.next().isEmpty()) return true;
            }
        }
        // PathNavigationRegion deliberately excludes entities, matching vanilla's
        // path-search world snapshot. Dynamic entity avoidance remains a runtime
        // movement concern rather than an A* cache entry.
        return false;
    }

    public BlockPathTypes getBlockPathType(BlockGetter pBlockaccess, Int1088 pX, int pY, Int1088 pZ, Mob pEntityliving, int pXSize, int pYSize, int pZSize, boolean pCanBreakDoors, boolean pCanEnterDoors) {
        EnumSet<BlockPathTypes> enumset = EnumSet.noneOf(BlockPathTypes.class);
        BlockPathTypes blockpathtypes = BlockPathTypes.BLOCKED;
        BlockPos blockpos = pEntityliving.blockPosition();
        blockpathtypes = this.getBlockPathTypes(pBlockaccess, pX, pY, pZ, pXSize, pYSize, pZSize, pCanBreakDoors, pCanEnterDoors, enumset, blockpathtypes, blockpos);
        if (enumset.contains(BlockPathTypes.FENCE)) {
            return BlockPathTypes.FENCE;
        } else if (enumset.contains(BlockPathTypes.UNPASSABLE_RAIL)) {
            return BlockPathTypes.UNPASSABLE_RAIL;
        } else {
            BlockPathTypes blockpathtypes1 = BlockPathTypes.BLOCKED;

            for (BlockPathTypes blockpathtypes2 : enumset) {
                if (pEntityliving.getPathfindingMalus(blockpathtypes2) < 0.0F) {
                    return blockpathtypes2;
                }

                if (pEntityliving.getPathfindingMalus(blockpathtypes2) >= pEntityliving.getPathfindingMalus(blockpathtypes1)) {
                    blockpathtypes1 = blockpathtypes2;
                }
            }

            return blockpathtypes == BlockPathTypes.OPEN && pEntityliving.getPathfindingMalus(blockpathtypes1) == 0.0F && pXSize <= 1 ? BlockPathTypes.OPEN : blockpathtypes1;
        }
    }

    public BlockPathTypes getBlockPathTypes(
            BlockGetter pLevel, Int1088 pX, int pY, Int1088 pZ, int pXSize, int pYSize, int pZSize, boolean pCanOpenDoors, boolean pCanEnterDoors, EnumSet<BlockPathTypes> pNodeTypeEnum, BlockPathTypes pNodeType, BlockPos pPos) {
        for (int i = 0; i < pXSize; ++i) {
            for (int j = 0; j < pYSize; ++j) {
                for (int k = 0; k < pZSize; ++k) {
                    Int1088 l = WorldBounds.addBlockOffset(pX, i);
                    int i1 = j + pY;
                    Int1088 j1 = WorldBounds.addBlockOffset(pZ, k);
                    BlockPathTypes blockpathtypes = this.getBlockPathType(pLevel, l, i1, j1);
                    blockpathtypes = this.evaluateBlockPathType(pLevel, pCanOpenDoors, pCanEnterDoors, pPos, blockpathtypes);
                    if (i == 0 && j == 0 && k == 0) {
                        pNodeType = blockpathtypes;
                    }

                    pNodeTypeEnum.add(blockpathtypes);
                }
            }
        }

        return pNodeType;
    }

    protected BlockPathTypes evaluateBlockPathType(BlockGetter pLevel, boolean pCanOpenDoors, boolean pCanEnterDoors, BlockPos pPos, BlockPathTypes pNodeType) {
        if (pNodeType == BlockPathTypes.DOOR_WOOD_CLOSED && pCanOpenDoors && pCanEnterDoors) {
            pNodeType = BlockPathTypes.WALKABLE_DOOR;
        }

        if (pNodeType == BlockPathTypes.DOOR_OPEN && !pCanEnterDoors) {
            pNodeType = BlockPathTypes.BLOCKED;
        }

        if (pNodeType == BlockPathTypes.RAIL && !(pLevel.getBlockState(pPos).getBlock() instanceof BaseRailBlock) && !(pLevel.getBlockState(pPos.below()).getBlock() instanceof BaseRailBlock)) {
            pNodeType = BlockPathTypes.UNPASSABLE_RAIL;
        }

        if (pNodeType == BlockPathTypes.LEAVES) {
            pNodeType = BlockPathTypes.BLOCKED;
        }

        return pNodeType;
    }

    private BlockPathTypes getBlockPathType(Mob pEntityliving, BlockPos pPos) {
        return this.getCachedBlockType(pEntityliving, pPos.getX(), pPos.getY(), pPos.getZ());
    }

    protected BlockPathTypes getCachedBlockType(Mob pEntity, Int1088 pX, int pY, Int1088 pZ) {
        try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
            BlockPos.MutableBlockPos probe = scratch.pos().set(pX, pY, pZ);
            BlockPathTypes cached = this.pathTypesByPosCache.get(probe);
            if (cached != null) return cached;
            BlockPathTypes type = this.getBlockPathType(this.level, pX, pY, pZ, pEntity, this.entityWidth, this.entityHeight, this.entityDepth, this.canOpenDoors(), this.canPassDoors());
            this.pathTypesByPosCache.put(new BlockPos(probe), type);
            return type;
        }
    }

    public BlockPathTypes getBlockPathType(BlockGetter pLevel, Int1088 pX, int pY, Int1088 pZ) {
        try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
            return getBlockPathTypeStatic(pLevel, scratch.pos().set(pX, pY, pZ));
        }
    }

    public static BlockPathTypes getBlockPathTypeStatic(BlockGetter pLevel, BlockPos.MutableBlockPos pPos) {
        int j = pPos.getY();
        BlockPathTypes blockpathtypes = getBlockPathTypeRaw(pLevel, pPos);
        if (blockpathtypes == BlockPathTypes.OPEN && j >= pLevel.getMinBuildHeight() + 1) {
            BlockPathTypes blockpathtypes1 = getBlockPathTypeRaw(pLevel, pPos.setY(j - 1));
            blockpathtypes =
                    blockpathtypes1 != BlockPathTypes.WALKABLE && blockpathtypes1 != BlockPathTypes.OPEN && blockpathtypes1 != BlockPathTypes.WATER && blockpathtypes1 != BlockPathTypes.LAVA ? BlockPathTypes.WALKABLE : BlockPathTypes.OPEN;
            if (blockpathtypes1 == BlockPathTypes.DAMAGE_FIRE) {
                blockpathtypes = BlockPathTypes.DAMAGE_FIRE;
            }

            if (blockpathtypes1 == BlockPathTypes.DAMAGE_CACTUS) {
                blockpathtypes = BlockPathTypes.DAMAGE_CACTUS;
            }

            if (blockpathtypes1 == BlockPathTypes.DAMAGE_OTHER) {
                blockpathtypes = BlockPathTypes.DAMAGE_OTHER;
            }

            if (blockpathtypes1 == BlockPathTypes.STICKY_HONEY) {
                blockpathtypes = BlockPathTypes.STICKY_HONEY;
            }

            if (blockpathtypes1 == BlockPathTypes.POWDER_SNOW) {
                blockpathtypes = BlockPathTypes.DANGER_POWDER_SNOW;
            }
        }

        if (blockpathtypes == BlockPathTypes.WALKABLE) {
            blockpathtypes = checkNeighbourBlocks(pLevel, pPos.setY(j), blockpathtypes);
        }

        return blockpathtypes;
    }

    public static BlockPathTypes checkNeighbourBlocks(BlockGetter pLevel, BlockPos.MutableBlockPos pCenterPos, BlockPathTypes pNodeType) {
        try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
            return checkNeighbourBlocks(pLevel, pCenterPos, pNodeType, scratch.pos().set(pCenterPos));
        }
    }

    private static BlockPathTypes checkNeighbourBlocks(BlockGetter pLevel, BlockPos.MutableBlockPos pCenterPos, BlockPathTypes pNodeType, BlockPos origin) {
        int j = origin.getY();

        for (int l = -1; l <= 1; ++l) {
            for (int i1 = -1; i1 <= 1; ++i1) {
                for (int j1 = -1; j1 <= 1; ++j1) {
                    if (l != 0 || j1 != 0) {
                        pCenterPos.setWithOffset(origin, l, 0, j1).setY(j + i1);
                        BlockState blockstate = pLevel.getBlockState(pCenterPos);
                        if (blockstate.is(Blocks.CACTUS)) {
                            return BlockPathTypes.DANGER_CACTUS;
                        }

                        if (blockstate.is(Blocks.SWEET_BERRY_BUSH)) {
                            return BlockPathTypes.DANGER_OTHER;
                        }

                        if (isBurningBlock(blockstate)) {
                            return BlockPathTypes.DANGER_FIRE;
                        }

                        if (pLevel.getFluidState(pCenterPos).is(FluidTags.WATER)) {
                            return BlockPathTypes.WATER_BORDER;
                        }
                    }
                }
            }
        }

        return pNodeType;
    }

    protected static BlockPathTypes getBlockPathTypeRaw(BlockGetter pLevel, BlockPos pPos) {
        BlockState blockstate = pLevel.getBlockState(pPos);
        Block block = blockstate.getBlock();
        Material material = blockstate.getMaterial();
        if (blockstate.isAir()) {
            return BlockPathTypes.OPEN;
        } else if (!blockstate.is(BlockTags.TRAPDOORS) && !blockstate.is(Blocks.LILY_PAD) && !blockstate.is(Blocks.BIG_DRIPLEAF)) {
            if (blockstate.is(Blocks.POWDER_SNOW)) {
                return BlockPathTypes.POWDER_SNOW;
            } else if (blockstate.is(Blocks.CACTUS)) {
                return BlockPathTypes.DAMAGE_CACTUS;
            } else if (blockstate.is(Blocks.SWEET_BERRY_BUSH)) {
                return BlockPathTypes.DAMAGE_OTHER;
            } else if (blockstate.is(Blocks.HONEY_BLOCK)) {
                return BlockPathTypes.STICKY_HONEY;
            } else if (blockstate.is(Blocks.COCOA)) {
                return BlockPathTypes.COCOA;
            } else {
                FluidState fluidstate = pLevel.getFluidState(pPos);
                if (fluidstate.is(FluidTags.LAVA)) {
                    return BlockPathTypes.LAVA;
                } else if (isBurningBlock(blockstate)) {
                    return BlockPathTypes.DAMAGE_FIRE;
                } else if (DoorBlock.isWoodenDoor(blockstate) && !blockstate.getValue(DoorBlock.OPEN)) {
                    return BlockPathTypes.DOOR_WOOD_CLOSED;
                } else if (block instanceof DoorBlock && material == Material.METAL && !blockstate.getValue(DoorBlock.OPEN)) {
                    return BlockPathTypes.DOOR_IRON_CLOSED;
                } else if (block instanceof DoorBlock && blockstate.getValue(DoorBlock.OPEN)) {
                    return BlockPathTypes.DOOR_OPEN;
                } else if (block instanceof BaseRailBlock) {
                    return BlockPathTypes.RAIL;
                } else if (block instanceof LeavesBlock) {
                    return BlockPathTypes.LEAVES;
                } else if (!blockstate.is(BlockTags.FENCES) && !blockstate.is(BlockTags.WALLS) && (!(block instanceof FenceGateBlock) || blockstate.getValue(FenceGateBlock.OPEN))) {
                    if (!blockstate.isPathfindable(pLevel, pPos, PathComputationType.LAND)) {
                        return BlockPathTypes.BLOCKED;
                    } else {
                        return fluidstate.is(FluidTags.WATER) ? BlockPathTypes.WATER : BlockPathTypes.OPEN;
                    }
                } else {
                    return BlockPathTypes.FENCE;
                }
            }
        } else {
            return BlockPathTypes.TRAPDOOR;
        }
    }

    public static boolean isBurningBlock(BlockState pState) {
        return pState.is(BlockTags.FIRE) || pState.is(Blocks.LAVA) || pState.is(Blocks.MAGMA_BLOCK) || CampfireBlock.isLitCampfire(pState) || pState.is(Blocks.LAVA_CAULDRON);
    }
}
