package net.minecraft.world.level.lighting;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import org.apache.commons.lang3.mutable.MutableInt;

public final class BlockLightEngine extends LayerLightEngine<BlockLightSectionStorage.BlockDataLayerStorageMap, BlockLightSectionStorage> {
    private static final Direction[] DIRECTIONS = Direction.values();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos computedNeighbor = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos updateNeighbor = new BlockPos.MutableBlockPos();
    private final MutableInt opacity = new MutableInt();

    public BlockLightEngine(LightChunkGetter chunkSource) {
        super(chunkSource, LightLayer.BLOCK, new BlockLightSectionStorage(chunkSource));
    }

    private int getLightEmission(BlockPos blockPos) {
        BlockGetter level = this.getChunk(blockPos);
        return level != null ? level.getLightEmission(this.pos.set(blockPos)) : 0;
    }

    protected int minimumLevelFromNeighbor(BlockPos source, BlockPos target, int level) {
        return source == null ? 0 : Math.min(15, level + 1);
    }

    protected int computeLevelFromNeighbor(BlockPos source, BlockPos target, int level) {
        if (target == null) return 15;
        if (source == null) return level + 15 - this.getLightEmission(target);
        if (level >= 15) return level;

        Direction direction = Direction.fromNormal(Vec3i.compareX(target, source), Integer.compare(target.getY(), source.getY()), Vec3i.compareZ(target, source));
        if (direction == null) return 15;

        BlockState targetState = this.getStateAndOpacity(target, this.opacity);
        if (this.opacity.getValue() >= 15) return 15;
        BlockState sourceState = this.getStateAndOpacity(source, null);
        VoxelShape sourceShape = this.getShape(sourceState, source, direction);
        VoxelShape targetShape = this.getShape(targetState, target, direction.getOpposite());
        return Shapes.faceShapeOccludes(sourceShape, targetShape) ? 15 : level + Math.max(1, this.opacity.getValue());
    }

    protected void checkNeighborsAfterUpdate(BlockPos blockPos, int level, boolean decreasing) {
        SectionPos sectionPos = this.storage.updatingSectionData.sectionForBlock(blockPos);
        for (Direction direction : DIRECTIONS) {
            BlockPos neighbor = this.updateNeighbor.setWithOffset(blockPos, direction);
            if (!neighbor.equals(blockPos) && (sectionPos.contains(neighbor) || this.storage.storingLightForSection(this.sectionForBlock(neighbor)))) {
                this.checkNeighbor(blockPos, neighbor, level, decreasing);
            }
        }
    }

    protected int getComputedLevel(BlockPos blockPos, BlockPos excludedNeighbor, int level) {
        int computedLevel = level;
        if (excludedNeighbor != null) {
            int emissionLevel = this.computeLevelFromNeighbor(null, blockPos, 0);
            if (computedLevel > emissionLevel) computedLevel = emissionLevel;
            if (computedLevel == 0) return computedLevel;
        }

        SectionPos sectionPos = this.storage.updatingSectionData.sectionForBlock(blockPos);
        DataLayer layer = this.storage.getDataLayer(sectionPos, true);
        int localX = (int) blockPos.xLow() & 15;
        int localY = blockPos.getY() & 15;
        int localZ = (int) blockPos.zLow() & 15;
        for (Direction direction : DIRECTIONS) {
            int x = localX + (int) direction.getStepX(), y = localY + direction.getStepY(), z = localZ + (int) direction.getStepZ();
            boolean inside = (x | y | z) >= 0 && (x | y | z) < 16;
            BlockPos neighbor = this.computedNeighbor.setWithOffset(blockPos, direction);
            if (!neighbor.equals(blockPos) && !neighbor.equals(excludedNeighbor)) {
                DataLayer neighborLayer = inside ? layer : this.storage.getDataLayer(this.sectionForBlock(neighbor), true);
                if (neighborLayer != null) {
                    int neighborLevel = this.computeLevelFromNeighbor(neighbor, blockPos, 15 - neighborLayer.get(x & 15, y & 15, z & 15));
                    if (computedLevel > neighborLevel) computedLevel = neighborLevel;
                    if (computedLevel == 0) return computedLevel;
                }
            }
        }
        return computedLevel;
    }

    public void onBlockEmissionIncrease(BlockPos blockPos, int emission) {
        this.storage.runAllUpdates();
        this.checkEdge(null, blockPos.immutable(), 15 - emission, true);
    }
}
