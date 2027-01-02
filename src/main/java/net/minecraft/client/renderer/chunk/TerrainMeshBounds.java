package net.minecraft.client.renderer.chunk;

import com.mojang.blaze3d.vertex.BufferBuilder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Section-local, conservative bounds calculated on the chunk build worker. */
record TerrainMeshBounds(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
    static final TerrainMeshBounds SECTION = new TerrainMeshBounds(0, 0, 0, 16, 16, 16);

    TerrainMeshBounds include(BufferBuilder.RenderedBuffer mesh) {
        ByteBuffer vertices = mesh.vertexBuffer().order(ByteOrder.nativeOrder());
        int stride = mesh.format().getVertexSize();
        float minX = this.minX, minY = this.minY, minZ = this.minZ;
        float maxX = this.maxX, maxY = this.maxY, maxZ = this.maxZ;
        for (int i = vertices.position(); i < vertices.limit(); i += stride) {
            float x = vertices.getFloat(i), y = vertices.getFloat(i + 4), z = vertices.getFloat(i + 8);
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            maxZ = Math.max(maxZ, z);
        }
        if (minX == this.minX && minY == this.minY && minZ == this.minZ && maxX == this.maxX && maxY == this.maxY && maxZ == this.maxZ) return this;
        return new TerrainMeshBounds(minX, minY, minZ, maxX, maxY, maxZ);
    }
}
