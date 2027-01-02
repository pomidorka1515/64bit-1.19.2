package net.minecraft.world.level.lighting;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LightChunkGetter;

import java.util.HashMap;
import java.util.Map;

public class BlockLightSectionStorage extends LayerLightSectionStorage<BlockLightSectionStorage.BlockDataLayerStorageMap> {
    protected BlockLightSectionStorage(LightChunkGetter pChunkSource) {
        super(LightLayer.BLOCK, pChunkSource, new BlockLightSectionStorage.BlockDataLayerStorageMap(new HashMap<>()));
    }

    protected int getLightValue(BlockPos pLevelPos) {
        DataLayer datalayer = this.visibleSectionData.map.getSection(pLevelPos, pLevelPos.getY() >> SectionPos.SECTION_BITS,
                LightStorageMap.sectionAxisHash(pLevelPos, true), LightStorageMap.sectionAxisHash(pLevelPos, false), null);
        return datalayer == null ? 0 : datalayer.get(SectionPos.sectionRelative(pLevelPos.xLimb(0)), SectionPos.sectionRelative(pLevelPos.getY()), SectionPos.sectionRelative(pLevelPos.zLimb(0)));
    }

    protected static final class BlockDataLayerStorageMap extends DataLayerStorageMap<BlockLightSectionStorage.BlockDataLayerStorageMap> {
        public BlockDataLayerStorageMap(Map<SectionPos, DataLayer> p_75515_) {
            super(p_75515_);
        }

        public BlockLightSectionStorage.BlockDataLayerStorageMap copy() {
            return new BlockLightSectionStorage.BlockDataLayerStorageMap(this.map.copy());
        }
    }
}
