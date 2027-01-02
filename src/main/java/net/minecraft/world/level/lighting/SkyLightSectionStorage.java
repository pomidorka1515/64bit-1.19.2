package net.minecraft.world.level.lighting;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LightChunkGetter;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class SkyLightSectionStorage extends LayerLightSectionStorage<SkyLightSectionStorage.SkyDataLayerStorageMap> {
    private static final Direction[] HORIZONTALS = new Direction[] {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
    private final Set<SectionPos> sectionsWithSources = new HashSet<>();
    private final Set<SectionPos> sectionsToAddSourcesTo = new HashSet<>();
    private final Set<SectionPos> sectionsToRemoveSourcesFrom = new HashSet<>();
    private final Set<SectionPos> columnsWithSkySources = new HashSet<>();
    private volatile boolean hasSourceInconsistencies;

    protected SkyLightSectionStorage(LightChunkGetter chunkSource) {
        super(LightLayer.SKY, chunkSource, new SkyDataLayerStorageMap(new HashMap<>(), new HashMap<>(), Integer.MAX_VALUE));
    }

    protected int getLightValue(BlockPos blockPos) {
        SkyDataLayerStorageMap data = this.visibleSectionData;
        int xHash = LightStorageMap.sectionAxisHash(blockPos, true);
        int zHash = LightStorageMap.sectionAxisHash(blockPos, false);
        int sectionY = blockPos.getY() >> SectionPos.SECTION_BITS;
        DataLayer layer = data.map.getSection(blockPos, sectionY, xHash, zHash, null);
        int x = SectionPos.sectionRelative(blockPos.xLow()), z = SectionPos.sectionRelative(blockPos.zLow());
        if (layer != null) return layer.get(x, SectionPos.sectionRelative(blockPos.getY()), z);

        Integer top = data.topSections.getSection(blockPos, 0, xHash, zHash, null);
        int topSection = top == null ? data.currentLowestY : top;
        if (topSection != data.currentLowestY) {
            while (++sectionY < topSection) {
                layer = data.map.getSection(blockPos, sectionY, xHash, zHash, null);
                if (layer != null) return layer.get(x, SectionPos.sectionRelative(blockPos.getY()), z);
            }
        }
        return 15;
    }

    protected int getLightValue(BlockPos blockPos, boolean updating) {
        if (!updating) return this.getLightValue(blockPos);
        SkyDataLayerStorageMap data = this.updatingSectionData;
        SectionPos sectionPos = data.sectionForBlock(blockPos);
        DataLayer localLayer = this.getDataLayer(data, sectionPos);
        if (localLayer != null) {
            return localLayer.get(SectionPos.sectionRelative(blockPos.xLow()), SectionPos.sectionRelative(blockPos.getY()), SectionPos.sectionRelative(blockPos.zLow()));
        }
        int sectionY = sectionPos.y();
        int topSection = data.topSections.getOrDefault(SectionPos.getZeroNode(sectionPos), data.currentLowestY);
        if (topSection != data.currentLowestY && sectionY < topSection) {
            DataLayer layer = null;
            while (layer == null) {
                ++sectionY;
                if (sectionY >= topSection) return 15;
                // Repeated reads below a sparse column traverse the same few
                // section identities; do not allocate an offset key per read.
                sectionPos = SectionPos.of(sectionPos.x(), sectionY, sectionPos.z());
                layer = this.getDataLayer(data, sectionPos);
            }
            return layer.get(SectionPos.sectionRelative(blockPos.xLimb(0)), SectionPos.sectionRelative(blockPos.getY()), SectionPos.sectionRelative(blockPos.zLimb(0)));
        }
        return !this.lightOnInSection(sectionPos) ? 0 : 15;
    }

    protected void onNodeAdded(SectionPos sectionPos) {
        int sectionY = sectionPos.y();
        if (this.updatingSectionData.currentLowestY > sectionY) {
            this.updatingSectionData.currentLowestY = sectionY;
        }

        SectionPos column = SectionPos.getZeroNode(sectionPos);
        int topSection = this.updatingSectionData.topSections.getOrDefault(column, this.updatingSectionData.currentLowestY);
        if (topSection < sectionY + 1) {
            this.updatingSectionData.topSections.put(column, sectionY + 1);
            if (this.columnsWithSkySources.contains(column)) {
                this.queueAddSource(sectionPos);
                if (topSection > this.updatingSectionData.currentLowestY) {
                    this.queueRemoveSource(SectionPos.of(sectionPos.x(), topSection - 1, sectionPos.z()));
                }
                this.recheckInconsistencyFlag();
            }
        }
    }

    private void queueRemoveSource(SectionPos sectionPos) {
        this.sectionsToRemoveSourcesFrom.add(sectionPos);
        this.sectionsToAddSourcesTo.remove(sectionPos);
    }

    private void queueAddSource(SectionPos sectionPos) {
        this.sectionsToAddSourcesTo.add(sectionPos);
        this.sectionsToRemoveSourcesFrom.remove(sectionPos);
    }

    private void recheckInconsistencyFlag() {
        this.hasSourceInconsistencies = !this.sectionsToAddSourcesTo.isEmpty() || !this.sectionsToRemoveSourcesFrom.isEmpty();
    }

    protected void onNodeRemoved(SectionPos sectionPos) {
        SectionPos column = SectionPos.getZeroNode(sectionPos);
        boolean sourcesEnabled = this.columnsWithSkySources.contains(column);
        if (sourcesEnabled) this.queueRemoveSource(sectionPos);

        int sectionY = sectionPos.y();
        if (this.updatingSectionData.topSections.getOrDefault(column, this.updatingSectionData.currentLowestY) == sectionY + 1) {
            SectionPos below = sectionPos;
            while (!this.storingLightForSection(below) && this.hasSectionsBelow(sectionY)) {
                --sectionY;
                below = below.offset(Direction.DOWN);
            }

            if (this.storingLightForSection(below)) {
                this.updatingSectionData.topSections.put(column, sectionY + 1);
                if (sourcesEnabled) this.queueAddSource(below);
            } else {
                this.updatingSectionData.topSections.remove(column);
            }
        }
        if (sourcesEnabled) this.recheckInconsistencyFlag();
    }

    protected void enableLightSources(SectionPos column, boolean enabled) {
        this.runAllUpdates();
        if (enabled && this.columnsWithSkySources.add(column)) {
            int topSection = this.updatingSectionData.topSections.getOrDefault(column, this.updatingSectionData.currentLowestY);
            if (topSection != this.updatingSectionData.currentLowestY) {
                this.queueAddSource(SectionPos.of(column.x(), topSection - 1, column.z()));
                this.recheckInconsistencyFlag();
            }
        } else if (!enabled) {
            this.columnsWithSkySources.remove(column);
        }
    }

    protected boolean hasInconsistencies() {
        return super.hasInconsistencies() || this.hasSourceInconsistencies;
    }

    protected DataLayer createDataLayer(SectionPos sectionPos) {
        DataLayer queuedData = this.queuedSections.get(sectionPos);
        if (queuedData != null) return queuedData;

        SectionPos above = sectionPos.offset(Direction.UP);
        int topSection = this.updatingSectionData.topSections.getOrDefault(SectionPos.getZeroNode(sectionPos), this.updatingSectionData.currentLowestY);
        if (topSection != this.updatingSectionData.currentLowestY && above.y() < topSection) {
            DataLayer layer;
            while ((layer = this.getDataLayer(above, true)) == null) {
                above = above.offset(Direction.UP);
            }
            return repeatFirstLayer(layer);
        }
        return new DataLayer();
    }

    private static DataLayer repeatFirstLayer(DataLayer layer) {
        if (layer.isEmpty()) return new DataLayer();
        byte[] source = layer.getData();
        byte[] repeated = new byte[2048];
        for (int y = 0; y < 16; ++y) System.arraycopy(source, 0, repeated, y * 128, 128);
        return new DataLayer(repeated);
    }

    protected void markNewInconsistencies(LayerLightEngine<SkyDataLayerStorageMap, ?> engine, boolean updateSkyLight, boolean skipEdgeChecks) {
        super.markNewInconsistencies(engine, updateSkyLight, skipEdgeChecks);
        if (!updateSkyLight) return;
        if (this.sectionsToAddSourcesTo.isEmpty() && this.sectionsToRemoveSourcesFrom.isEmpty()) {
            this.hasSourceInconsistencies = false;
            return;
        }

        BlockPos.MutableBlockPos from = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos to = new BlockPos.MutableBlockPos();
        for (SectionPos sectionPos : this.sectionsToAddSourcesTo) {
            int level = this.getLevel(sectionPos);
            if (level != 2 && !this.sectionsToRemoveSourcesFrom.contains(sectionPos) && this.sectionsWithSources.add(sectionPos)) {
                if (level == 1) {
                    this.clearQueuedSectionBlocks(engine, sectionPos);
                    if (this.changedSections.add(sectionPos)) this.updatingSectionData.copyDataLayer(sectionPos);
                    Arrays.fill(this.getDataLayer(sectionPos, true).getData(), (byte) -1);

                    BlockPos origin = sectionPos.origin();
                    for (Direction direction : HORIZONTALS) {
                        SectionPos neighbor = sectionPos.offset(direction);
                        if (!neighbor.equals(sectionPos)
                                && (this.sectionsToRemoveSourcesFrom.contains(neighbor) || (!this.sectionsWithSources.contains(neighbor) && !this.sectionsToAddSourcesTo.contains(neighbor)))
                                && this.storingLightForSection(neighbor)) {
                            for (int first = 0; first < 16; ++first) {
                                for (int second = 0; second < 16; ++second) {
                                    switch (direction) {
                                        case NORTH:
                                            from.setWithOffset(origin, first, second, 0);
                                            break;
                                        case SOUTH:
                                            from.setWithOffset(origin, first, second, 15);
                                            break;
                                        case WEST:
                                            from.setWithOffset(origin, 0, first, second);
                                            break;
                                        default:
                                            from.setWithOffset(origin, 15, first, second);
                                    }
                                    to.setWithOffset(from, direction);
                                    engine.checkEdge(from, to, engine.computeLevelFromNeighbor(from, to, 0), true);
                                }
                            }
                        }
                    }

                    for (int xOffset = 0; xOffset < 16; ++xOffset) {
                        for (int zOffset = 0; zOffset < 16; ++zOffset) {
                            from.setWithOffset(origin, xOffset, 0, zOffset);
                            to.setWithOffset(from, Direction.DOWN);
                            engine.checkEdge(from, to, engine.computeLevelFromNeighbor(from, to, 0), true);
                        }
                    }
                } else {
                    BlockPos origin = sectionPos.origin();
                    for (int xOffset = 0; xOffset < 16; ++xOffset) {
                        for (int zOffset = 0; zOffset < 16; ++zOffset) {
                            BlockPos blockPos = from.setWithOffset(origin, xOffset, 15, zOffset);
                            engine.checkEdge(null, blockPos, 0, true);
                        }
                    }
                }
            }
        }
        this.sectionsToAddSourcesTo.clear();

        for (SectionPos sectionPos : this.sectionsToRemoveSourcesFrom) {
            if (this.sectionsWithSources.remove(sectionPos) && this.storingLightForSection(sectionPos)) {
                BlockPos origin = sectionPos.origin();
                for (int xOffset = 0; xOffset < 16; ++xOffset) {
                    for (int zOffset = 0; zOffset < 16; ++zOffset) {
                        BlockPos blockPos = from.setWithOffset(origin, xOffset, 15, zOffset);
                        engine.checkEdge(null, blockPos, 15, false);
                    }
                }
            }
        }
        this.sectionsToRemoveSourcesFrom.clear();
        this.hasSourceInconsistencies = false;
    }

    protected boolean hasSectionsBelow(int sectionY) {
        return sectionY >= this.updatingSectionData.currentLowestY;
    }

    protected boolean isAboveData(SectionPos sectionPos) {
        SectionPos column = SectionPos.getZeroNode(sectionPos);
        int topSection = this.updatingSectionData.topSections.getOrDefault(column, this.updatingSectionData.currentLowestY);
        return topSection == this.updatingSectionData.currentLowestY || sectionPos.y() >= topSection;
    }

    protected boolean lightOnInSection(SectionPos sectionPos) {
        return this.columnsWithSkySources.contains(SectionPos.getZeroNode(sectionPos));
    }

    protected static final class SkyDataLayerStorageMap extends DataLayerStorageMap<SkyDataLayerStorageMap> {
        int currentLowestY;
        final LightStorageMap<SectionPos, Integer> topSections;

        SkyDataLayerStorageMap(Map<SectionPos, DataLayer> layers, Map<SectionPos, Integer> topSections, int currentLowestY) {
            super(layers);
            this.topSections = topSections instanceof LightStorageMap ? (LightStorageMap<SectionPos, Integer>) topSections : new LightStorageMap<>(topSections);
            this.currentLowestY = currentLowestY;
        }

        public SkyDataLayerStorageMap copy() {
            return new SkyDataLayerStorageMap(this.map.copy(), this.topSections.copy(), this.currentLowestY);
        }
    }
}
