package net.minecraft.network.protocol.game;

import java.util.AbstractList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.Int1088;
import net.minecraft.core.SectionPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.LevelLightEngine;

public class ClientboundLightUpdatePacketData {
    private static final DataLayer[] NO_LAYERS = new DataLayer[0];
    private final long[] skyYMask;
    private final long[] blockYMask;
    private final long[] emptySkyYMask;
    private final long[] emptyBlockYMask;
    // Published lighting layers are COW: retain only the selected layers, not
    // the whole storage snapshot or a private 2048-byte copy of every section.
    private final DataLayer[] skyUpdates;
    private final DataLayer[] blockUpdates;
    // Received payloads retain the wire arrays (including the decoder's existing
    // <= 2048 byte length semantics). Outgoing packets never allocate these.
    @Nullable
    private final byte[][] decodedSkyUpdates;
    @Nullable
    private final byte[][] decodedBlockUpdates;
    private final boolean trustEdges;

    public ClientboundLightUpdatePacketData(ChunkPos pChunkPos, LevelLightEngine pLevelLightEngine, @Nullable BitSet pSkyLight, @Nullable BitSet pBlockLight, boolean pTrustEdges) {
        this.trustEdges = pTrustEdges;
        int sectionCount = pLevelLightEngine.getLightSectionCount();
        int wordCount = (sectionCount + 63) >>> 6;
        this.skyYMask = new long[wordCount];
        this.blockYMask = new long[wordCount];
        this.emptySkyYMask = new long[wordCount];
        this.emptyBlockYMask = new long[wordCount];
        this.decodedSkyUpdates = null;
        this.decodedBlockUpdates = null;
        DataLayer[] skyLayers = new DataLayer[sectionCount];
        DataLayer[] blockLayers = new DataLayer[sectionCount];
        int skyCount = 0;
        int blockCount = 0;

        for (int i = 0; i < sectionCount; ++i) {
            if (pSkyLight == null || pSkyLight.get(i)) {
                DataLayer layer = prepareSectionData(pChunkPos, pLevelLightEngine, LightLayer.SKY, i, this.skyYMask, this.emptySkyYMask);
                if (layer != null) skyLayers[skyCount++] = layer;
            }

            if (pBlockLight == null || pBlockLight.get(i)) {
                DataLayer layer = prepareSectionData(pChunkPos, pLevelLightEngine, LightLayer.BLOCK, i, this.blockYMask, this.emptyBlockYMask);
                if (layer != null) blockLayers[blockCount++] = layer;
            }
        }
        this.skyUpdates = compact(skyLayers, skyCount);
        this.blockUpdates = compact(blockLayers, blockCount);
    }

    public ClientboundLightUpdatePacketData(FriendlyByteBuf p_195737_, Int1088 p_195738_, Int1088 p_195739_) {
        this.trustEdges = p_195737_.readBoolean();
        this.skyYMask = p_195737_.readLongArray();
        this.blockYMask = p_195737_.readLongArray();
        this.emptySkyYMask = p_195737_.readLongArray();
        this.emptyBlockYMask = p_195737_.readLongArray();
        this.skyUpdates = NO_LAYERS;
        this.blockUpdates = NO_LAYERS;
        this.decodedSkyUpdates = readUpdates(p_195737_);
        this.decodedBlockUpdates = readUpdates(p_195737_);
    }

    public void write(FriendlyByteBuf pBuffer) {
        pBuffer.writeBoolean(this.trustEdges);
        writeMask(pBuffer, this.skyYMask);
        writeMask(pBuffer, this.blockYMask);
        writeMask(pBuffer, this.emptySkyYMask);
        writeMask(pBuffer, this.emptyBlockYMask);
        writeUpdates(pBuffer, this.skyUpdates, this.decodedSkyUpdates);
        writeUpdates(pBuffer, this.blockUpdates, this.decodedBlockUpdates);
    }

    @Nullable
    private static DataLayer prepareSectionData(ChunkPos p_195742_, LevelLightEngine p_195743_, LightLayer p_195744_, int p_195745_, long[] p_195746_, long[] p_195747_) {
        DataLayer datalayer = p_195743_.getLayerListener(p_195744_).getDataLayerData(SectionPos.of(p_195742_, p_195743_.getMinLightSection() + p_195745_));
        if (datalayer != null) {
            if (datalayer.isEmpty()) {
                p_195747_[p_195745_ >>> 6] |= 1L << (p_195745_ & 63);
            } else {
                p_195746_[p_195745_ >>> 6] |= 1L << (p_195745_ & 63);
                return datalayer;
            }
        }
        return null;
    }

    private static DataLayer[] compact(DataLayer[] layers, int count) {
        return count == 0 ? NO_LAYERS : count == layers.length ? layers : Arrays.copyOf(layers, count);
    }

    private static byte[][] readUpdates(FriendlyByteBuf buffer) {
        byte[][] updates = new byte[buffer.readVarInt()][];
        for (int i = 0; i < updates.length; ++i) updates[i] = buffer.readByteArray(DataLayer.SIZE);
        return updates;
    }

    private static void writeMask(FriendlyByteBuf buffer, long[] mask) {
        // BitSet's wire form omits trailing zero words, even for a tall world
        // whose selected sections only occupy the first word.
        int length = mask.length;
        while (length > 0 && mask[length - 1] == 0L) --length;
        buffer.writeVarInt(length);
        for (int i = 0; i < length; ++i) buffer.writeLong(mask[i]);
    }

    private static void writeUpdates(FriendlyByteBuf buffer, DataLayer[] layers, @Nullable byte[][] decoded) {
        if (decoded != null) {
            buffer.writeVarInt(decoded.length);
            for (byte[] data : decoded) buffer.writeByteArray(data);
        } else {
            buffer.writeVarInt(layers.length);
            for (DataLayer layer : layers) buffer.writeByteArray(layer.getData());
        }
    }

    private static List<byte[]> updatesView(DataLayer[] layers, @Nullable byte[][] decoded) {
        // Compatibility for client-side consumers; never used by encoding.
        return new AbstractList<byte[]>() {
            public byte[] get(int index) {
                return decoded != null ? decoded[index] : layers[index].getData();
            }

            public int size() {
                return decoded != null ? decoded.length : layers.length;
            }
        };
    }

    public BitSet getSkyYMask() {
        return BitSet.valueOf(this.skyYMask);
    }

    public BitSet getEmptySkyYMask() {
        return BitSet.valueOf(this.emptySkyYMask);
    }

    public List<byte[]> getSkyUpdates() {
        return updatesView(this.skyUpdates, this.decodedSkyUpdates);
    }

    public BitSet getBlockYMask() {
        return BitSet.valueOf(this.blockYMask);
    }

    public BitSet getEmptyBlockYMask() {
        return BitSet.valueOf(this.emptyBlockYMask);
    }

    public List<byte[]> getBlockUpdates() {
        return updatesView(this.blockUpdates, this.decodedBlockUpdates);
    }

    public boolean getTrustEdges() {
        return this.trustEdges;
    }
}
