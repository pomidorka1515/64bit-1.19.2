package net.minecraft.world.level.lighting;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.apache.commons.lang3.mutable.MutableInt;

public final class SkyLightEngine extends LayerLightEngine<SkyLightSectionStorage.SkyDataLayerStorageMap, SkyLightSectionStorage> {
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final Direction[] HORIZONTALS = new Direction[] {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
    private final BlockPos.MutableBlockPos computedNeighbor = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos updateNeighbor = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos updateSource = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos checkNodeSearch = new BlockPos.MutableBlockPos();
    private final MutableInt opacity = new MutableInt();

    public SkyLightEngine(LightChunkGetter chunkSource) {
        super(chunkSource, LightLayer.SKY, new SkyLightSectionStorage(chunkSource));
    }

    protected int computeLevelFromNeighbor(BlockPos source, BlockPos target, int level) {
        if (source == null || target == null)
            return 15;
        if (level >= 15)
            return level;

        BlockState targetState = this.getStateAndOpacity(target, this.opacity);
        if (this.opacity.getValue() >= 15)
            return 15;

        Direction direction = Direction.fromNormal(Vec3i.compareX(target, source), Integer.compare(target.getY(), source.getY()), Vec3i.compareZ(target, source));
        if (direction == null)
            return level;

        return this.computeLevelFromNeighbor(source, target, level, targetState, this.opacity.intValue(), direction);
    }

    private int computeLevelFromNeighbor(BlockPos source, BlockPos target, int level, BlockState targetState, int opacity, Direction direction) {
        BlockState sourceState = this.getStateAndOpacity(source, null);
        VoxelShape sourceShape = this.getShape(sourceState, source, direction);
        VoxelShape targetShape = this.getShape(targetState, target, direction.getOpposite());
        if (Shapes.faceShapeOccludes(sourceShape, targetShape))
            return 15;

        return direction == Direction.DOWN && level == 0 && opacity == 0 ? 0 : level + Math.max(1, opacity);
    }

    protected void checkNeighborsAfterUpdate(BlockPos blockPos, int level, boolean decreasing) {
        SectionPos sectionPos = this.sectionForBlock(blockPos);
        int relativeY = SectionPos.sectionRelative(blockPos.getY());
        int sectionY = SectionPos.blockToSectionCoord(blockPos.getY());
        int emptySectionsBelow = 0;
        if (relativeY == 0) {
            while (!this.storage.storingLightForSection(sectionPos.offset(0, -emptySectionsBelow - 1, 0)) && this.storage.hasSectionsBelow(sectionY - emptySectionsBelow - 1)) {
                ++emptySectionsBelow;
            }
        }

        BlockPos below = this.updateNeighbor.setWithOffset(blockPos, 0, -(1 + emptySectionsBelow * 16), 0);
        if (!below.equals(blockPos) && (sectionPos.contains(below) || this.storage.storingLightForSection(SectionPos.of(below))))
            this.checkNeighbor(blockPos, below, level, decreasing);

        BlockPos above = this.updateNeighbor.setWithOffset(blockPos, 0, 1, 0);
        if (!above.equals(blockPos) && (sectionPos.contains(above) || this.storage.storingLightForSection(SectionPos.of(above))))
            this.checkNeighbor(blockPos, above, level, decreasing);

        for (Direction direction : HORIZONTALS) {
            for (int distance = 0; distance <= emptySectionsBelow * 16 + 1;) {
                BlockPos neighbor = this.updateNeighbor.setWithOffset(blockPos, direction.getStepX(), -distance, direction.getStepZ());
                if (sectionPos.contains(neighbor)) {
                    if (!neighbor.equals(blockPos))
                        this.checkNeighbor(blockPos, neighbor, level, decreasing);
                    break;
                }
                // A whole 16-block span has the same section identity. In sparse
                // sky columns, do not allocate/query every absent block in it.
                int end = Math.min(emptySectionsBelow * 16 + 1, distance + (neighbor.getY() & 15));
                if (this.storage.storingLightForSection(this.storage.updatingSectionData.sectionForBlock(neighbor))) {
                    for (; distance <= end; ++distance) {
                        BlockPos source = this.updateSource.setWithOffset(blockPos, 0, -distance, 0);
                        BlockPos target = this.updateNeighbor.setWithOffset(source, direction);
                        if (!target.equals(source))
                            this.checkNeighbor(source, target, level, decreasing);
                    }
                } else {
                    distance = end + 1;
                }
            }
        }
    }

    protected int getComputedLevel(BlockPos blockPos, BlockPos excludedNeighbor, int level) {
        int computedLevel = level;
        SectionPos sectionPos = this.sectionForBlock(blockPos);
        DataLayer layer = this.storage.getDataLayer(sectionPos, true);
        BlockState targetState = null;
        MutableInt opacity = this.opacity;
        int localX = (int) blockPos.xLow() & 15;
        int localY = blockPos.getY() & 15;
        int localZ = (int) blockPos.zLow() & 15;
        for (Direction direction : DIRECTIONS) {
            int x = localX + (int) direction.getStepX(), y = localY + direction.getStepY(), z = localZ + (int) direction.getStepZ();
            boolean inside = (x | y | z) >= 0 && (x | y | z) < 16;
            BlockPos neighbor = this.computedNeighbor.setWithOffset(blockPos, direction);
            if (!neighbor.equals(blockPos) && !neighbor.equals(excludedNeighbor)) {
                DataLayer neighborLayer = inside ? layer : this.storage.getDataLayer(this.sectionForBlock(neighbor), true);
                int neighborLevel;
                if (neighborLayer != null) {
                    neighborLevel = 15 - neighborLayer.get(x & 15, y & 15, z & 15);
                } else {
                    if (direction == Direction.DOWN)
                        continue;
                    neighborLevel = 15 - this.storage.getLightValue(neighbor, true);
                }
                if (neighborLevel >= 15)
                    continue;
                if (targetState == null) {
                    targetState = this.getStateAndOpacity(blockPos, opacity);
                    if (opacity.intValue() >= 15)
                        return Math.min(computedLevel, 15);
                }
                Direction incoming = direction.getOpposite();
                // Y is an int: retain the actual direction even at wraparound.
                if (direction.getAxis() == Direction.Axis.Y)
                    incoming = blockPos.getY() > neighbor.getY() ? Direction.UP : Direction.DOWN;
                int minimum = incoming == Direction.DOWN && neighborLevel == 0 && opacity.intValue() == 0
                        ? 0 : neighborLevel + Math.max(1, opacity.intValue());
                // Occlusion can only increase this bound. Avoid source state and
                // shape queries for edges that cannot improve the current result.
                if (Math.min(15, minimum) >= computedLevel)
                    continue;
                int candidate = this.computeLevelFromNeighbor(neighbor, blockPos, neighborLevel, targetState, opacity.intValue(), incoming);
                if (computedLevel > candidate)
                    computedLevel = candidate;
                if (computedLevel == 0)
                    return computedLevel;
            }
        }
        return computedLevel;
    }

    protected void checkNode(BlockPos blockPos) {
        this.storage.runAllUpdates();
        SectionPos sectionPos = SectionPos.of(blockPos);
        if (this.storage.storingLightForSection(sectionPos)) {
            super.checkNode(blockPos);
            return;
        }

        BlockPos.MutableBlockPos searchPos = this.checkNodeSearch.set(blockPos).setY(blockPos.getY() & ~15);
        while (!this.storage.storingLightForSection(sectionPos) && !this.storage.isAboveData(sectionPos)) {
            searchPos.move(Direction.UP, 16);
            sectionPos = sectionPos.offset(Direction.UP);
        }
        if (this.storage.storingLightForSection(sectionPos))
            super.checkNode(searchPos);
    }

    public String getDebugData(BlockPos blockPos) {
        return super.getDebugData(blockPos) + (this.storage.isAboveData(SectionPos.of(blockPos)) ? "*" : "");
    }

    public String getDebugData(SectionPos sectionPos) {
        return super.getDebugData(sectionPos) + (this.storage.isAboveData(sectionPos) ? "*" : "");
    }
}
