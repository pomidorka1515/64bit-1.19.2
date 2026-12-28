package net.minecraft.world.level.lighting;

import static org.junit.jupiter.api.Assertions.*;

import io.netty.buffer.Unpooled;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.core.SectionPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LightChunkGetter;

import org.junit.jupiter.api.Test;

import java.util.BitSet;

class LightPacketSnapshotTest {
    @Test
    void retainedLayersSurviveCowUpdatesAndRepeatedEncodesAcrossMaskWords() {
        LightChunkGetter source =
                new LightChunkGetter() {
                    public BlockGetter getChunkForLighting(Int1088 x, Int1088 z) {
                        return EmptyBlockGetter.INSTANCE;
                    }

                    public BlockGetter getLevel() {
                        return EmptyBlockGetter.INSTANCE;
                    }
                };
        BlockLightEngine light = new BlockLightEngine(source);
        ChunkPos chunk = new ChunkPos(Int1088.ONE.shiftLeftSaturated(160), Int1088.fromLong(-23));
        BitSet selected = new BitSet();
        int[] indices = {0, 63, 64, 65, 127, 128, 129};
        for (int index : indices) {
            selected.set(index);
            SectionPos section = SectionPos.of(chunk, index);
            DataLayer data = new DataLayer();
            data.set(0, 0, 0, 7);
            light.storage.updatingSectionData.setLayer(section, data);
            light.storage.changedSections.add(section);
        }
        light.storage.swapSectionMap();
        LevelLightEngine engine =
                new LevelLightEngine(source, false, false) {
                    public int getMinLightSection() {
                        return 0;
                    }

                    public int getLightSectionCount() {
                        return 192;
                    }

                    public LayerLightEventListener getLayerListener(LightLayer layer) {
                        return light;
                    }
                };
        DataLayer published = light.getDataLayerData(SectionPos.of(chunk, 64));
        ClientboundLightUpdatePacketData packet = new ClientboundLightUpdatePacketData(chunk, engine, selected, selected, true);
        assertSame(published.getData(), packet.getSkyUpdates().get(2));
        assertSame(published.getData(), packet.getBlockUpdates().get(2));

        FriendlyByteBuf expected = new FriendlyByteBuf(Unpooled.buffer());
        FriendlyByteBuf actual = new FriendlyByteBuf(Unpooled.buffer());
        try {
            expected.writeBoolean(true);
            expected.writeBitSet(selected);
            expected.writeBitSet(selected);
            expected.writeBitSet(new BitSet());
            expected.writeBitSet(new BitSet());
            for (int layer = 0; layer < 2; ++layer) {
                expected.writeVarInt(indices.length);
                for (int index : indices) {
                    byte[] bytes = new byte[DataLayer.SIZE];
                    bytes[0] = 7;
                    expected.writeByteArray(bytes);
                }
            }
            for (int iteration = 0; iteration < 3; ++iteration) {
                // Exercise the real storage write barrier and publication path,
                // not a direct mutation of an already-published layer's bytes.
                for (int index : indices) {
                    BlockPos position = SectionPos.of(chunk, index).origin();
                    light.storage.setStoredLevel(position, iteration + 8);
                }
                light.storage.swapSectionMap();
                assertNotSame(published, light.getDataLayerData(SectionPos.of(chunk, 64)));
                assertEquals(7, published.get(0, 0, 0));
                actual.clear();
                packet.write(actual);
                assertEquals(expected, actual);
                ClientboundLightUpdatePacketData decoded = new ClientboundLightUpdatePacketData(actual, chunk.x(), chunk.z());
                assertEquals(selected, decoded.getSkyYMask());
                assertEquals(selected, decoded.getBlockYMask());
                assertEquals(indices.length, decoded.getSkyUpdates().size());
                assertFalse(actual.isReadable());
                actual.clear();
                decoded.write(actual);
                assertEquals(expected, actual);
            }
        } finally {
            expected.release();
            actual.release();
        }
    }
}
