package net.minecraft.world.level.lighting;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;

/**
 * Thread-confined, bounded immutable lighting keys, indexed by section and the
 * exact 12-bit local block address. Eviction never mutates a key owned by a queue.
 * Pages are allocated lazily; at most 256 * 4096 references are retained.
 */
final class LightBlockKeyCache {
    private final SectionPos[] sections = new SectionPos[256];
    private final BlockPos[][] pages = new BlockPos[256][];

    BlockPos immutable(BlockPos pos) {
        if (!(pos instanceof BlockPos.MutableBlockPos)) return pos;
        SectionPos section = SectionPos.of(pos);
        int slot = section.spatialHash() & (this.sections.length - 1);
        BlockPos[] page = this.pages[slot];
        if (page == null) {
            this.pages[slot] = page = new BlockPos[4096];
            this.sections[slot] = section;
        } else if (!section.equals(this.sections[slot])) {
            java.util.Arrays.fill(page, null);
            this.sections[slot] = section;
        }
        int local = SectionPos.sectionRelativePos(pos) & 4095;
        BlockPos key = page[local];
        if (key == null) {
            // Do not populate a second thread-local cache on this owned-key path.
            page[local] = key = new BlockPos(pos);
        }
        return key;
    }
}
