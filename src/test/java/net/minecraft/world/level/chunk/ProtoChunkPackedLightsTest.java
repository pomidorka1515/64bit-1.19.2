package net.minecraft.world.level.chunk;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import org.junit.jupiter.api.Test;

class ProtoChunkPackedLightsTest {
    @Test
    void insertionOrderAndLocalSaveFormatSurviveWideCoordinateRoundTrip() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        ChunkPos pos = new ChunkPos(Int1088.ONE.shiftLeftSaturated(1020), Int1088.fromLong(Long.MAX_VALUE).shiftRight(4));
        ProtoChunk chunk = new ProtoChunk(pos, UpgradeData.EMPTY, LevelHeightAccessor.create(-64, 384), BuiltinRegistries.BIOME, null);
        BlockPos first = pos.getBlockAt(1, -34, 15);
        BlockPos second = pos.getBlockAt(15, 20, 1);
        BlockPos third = pos.getBlockAt(4, -33, 0);
        chunk.addLight(first.mutable());
        chunk.addLight(ProtoChunk.packOffsetCoordinates(second), chunk.getSectionIndex(second.getY()));
        chunk.addLight(third);
        assertEquals(List.of(first, second, third), chunk.getLights().toList());
        var packed = chunk.getPackedLights();
        assertArrayEquals(new short[]{ProtoChunk.packOffsetCoordinates(first), ProtoChunk.packOffsetCoordinates(third)}, packed[chunk.getSectionIndex(first.getY())].toShortArray());
        assertArrayEquals(new short[]{ProtoChunk.packOffsetCoordinates(second)}, packed[chunk.getSectionIndex(second.getY())].toShortArray());
    }
}
