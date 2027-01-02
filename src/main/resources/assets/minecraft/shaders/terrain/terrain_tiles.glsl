struct Tile {
    vec4 lower; // w: union of member flags
    vec4 upper; // w: coarse cull result for this dispatch
    uint members[64]; // section SSBO index + 1 (zero is empty)
};

uniform uvec3 FirstTileBlock, ViewTiles, TileMask, CameraBlock;

// Enumerate the current window from the camera outward along each axis, not
// in ring-slot order. Reversing this order gives blended sections a stable
// spatial back-to-front order (translucent quads within a section sort separately).
uint axisFromCamera(uint rank, uint size, int offset, int shift) {
    int pivot = clamp(offset >> shift, 0, int(size) - 1);
    int direction = offset < 0 ? 1 : (offset >> shift) >= int(size) ? -1 : (offset & (1 << (shift - 1))) != 0 ? 1 : -1;
    uint forward = uint(direction > 0 ? int(size) - 1 - pivot : pivot);
    uint backward = size - 1u - forward;
    uint paired = min(forward, backward);
    if (rank <= 2u * paired) {
        return uint(pivot + int((rank + 1u) / 2u) * ((rank & 1u) != 0u ? direction : -direction));
    }
    return uint(pivot + int(rank - paired) * (forward > backward ? direction : -direction));
}

uvec3 tileBlock(uint group) {
    uvec3 rank = uvec3(group % ViewTiles.x, (group / ViewTiles.x) % ViewTiles.y, group / (ViewTiles.x * ViewTiles.y));
    ivec3 camera = ivec3(CameraBlock - FirstTileBlock);
    uvec3 tile = uvec3(axisFromCamera(rank.x, ViewTiles.x, camera.x, 6), axisFromCamera(rank.y, ViewTiles.y, camera.y, 6),
            axisFromCamera(rank.z, ViewTiles.z, camera.z, 6));
    return FirstTileBlock + (tile << 6);
}

uint tileIndex(uvec3 block) {
    uvec3 tile = (block >> 6) & TileMask;
    return (tile.z * (TileMask.y + 1u) + tile.y) * (TileMask.x + 1u) + tile.x;
}

uint tileLane(uvec3 block, uint lane) {
    ivec3 camera = ivec3(CameraBlock - block);
    uint x = axisFromCamera(lane & 3u, 4u, camera.x, 4);
    uint y = axisFromCamera((lane >> 2) & 3u, 4u, camera.y, 4);
    uint z = axisFromCamera(lane >> 4, 4u, camera.z, 4);
    return (z * 4u + y) * 4u + x;
}
