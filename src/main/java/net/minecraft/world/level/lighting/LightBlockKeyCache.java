package net.minecraft.world.level.lighting;

import java.util.Arrays;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;

/**
 * Thread-confined, bounded immutable lighting keys, indexed by section and the exact 12-bit local block address. Eviction never mutates a key owned by a queue. Four-way section buckets avoid clearing whole pages when neighboring sections
 * collide. Pages are allocated lazily; at most 256 * 4096 references are retained.
 */
final class LightBlockKeyCache {
    private final SectionPos[] sections = new SectionPos[256];
    private final BlockPos[][] pages = new BlockPos[256][];
    private final byte[] victims = new byte[64];
    private int lastSlot;

    BlockPos immutable(BlockPos pos) {
        if (!(pos instanceof BlockPos.MutableBlockPos))
            return pos;
        int slot = this.lastSlot;
        SectionPos section = this.sections[slot];
        if (section == null || !section.contains(pos)) {
            long x = (pos.xLow() >>> 4) | (pos.xLimb(1) << 60);
            long z = (pos.zLow() >>> 4) | (pos.zLimb(1) << 60);
            long hash = x * 0x9e3779b97f4a7c15L + z * 0xc2b2ae3d27d4eb4fL + (pos.getY() >> 4) * 0x165667b19e3779f9L;
            int bucket = (int) (hash ^ (hash >>> 32)) & 63;
            int first = bucket << 2;
            slot = first;
            for (; slot < first + 4; ++slot) {
                section = this.sections[slot];
                if (section == null || section.contains(pos))
                    break;
            }
            if (slot == first + 4) {
                slot = first + this.victims[bucket];
                this.victims[bucket] = (byte) ((this.victims[bucket] + 1) & 3);
                section = null;
            }
            if (section == null) {
                this.sections[slot] = SectionPos.of(pos);
                if (this.pages[slot] != null)
                    Arrays.fill(this.pages[slot], null);
            }
            this.lastSlot = slot;
        }
        BlockPos[] page = this.pages[slot];
        if (page == null) {
            this.pages[slot] = page = new BlockPos[4096];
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
