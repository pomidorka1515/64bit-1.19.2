package net.minecraft.network.protocol.game;

import net.minecraft.core.Int1088;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.lighting.LevelLightEngine;

import java.util.BitSet;

import javax.annotation.Nullable;

public class ClientboundLevelChunkWithLightPacket implements Packet<ClientGamePacketListener> {
    private final Int1088 x;
    private final Int1088 z;
    private final ClientboundLevelChunkPacketData chunkData;
    private final ClientboundLightUpdatePacketData lightData;

    public ClientboundLevelChunkWithLightPacket(LevelChunk pLevelChunk, LevelLightEngine pLevelLightEngine, @Nullable BitSet pSkyLight, @Nullable BitSet pBlockLight, boolean pTrustEdges) {
        ChunkPos chunkpos = pLevelChunk.getPos();
        this.x = chunkpos.x();
        this.z = chunkpos.z();
        this.chunkData = new ClientboundLevelChunkPacketData(pLevelChunk);
        this.lightData = new ClientboundLightUpdatePacketData(chunkpos, pLevelLightEngine, pSkyLight, pBlockLight, pTrustEdges);
    }

    public ClientboundLevelChunkWithLightPacket(FriendlyByteBuf pBuffer) {
        ChunkPos chunkpos = pBuffer.readChunkPos();
        this.x = chunkpos.x();
        this.z = chunkpos.z();
        this.chunkData = new ClientboundLevelChunkPacketData(pBuffer, this.x, this.z);
        this.lightData = new ClientboundLightUpdatePacketData(pBuffer, this.x, this.z);
    }

    public void write(FriendlyByteBuf pBuffer) {
        pBuffer.writeChunkPos(new ChunkPos(this.x, this.z));
        this.chunkData.write(pBuffer);
        this.lightData.write(pBuffer);
    }

    public void handle(ClientGamePacketListener pHandler) {
        pHandler.handleLevelChunkWithLight(this);
    }

    public Int1088 getX() {
        return this.x;
    }

    public Int1088 getZ() {
        return this.z;
    }

    public ClientboundLevelChunkPacketData getChunkData() {
        return this.chunkData;
    }

    public ClientboundLightUpdatePacketData getLightData() {
        return this.lightData;
    }
}
