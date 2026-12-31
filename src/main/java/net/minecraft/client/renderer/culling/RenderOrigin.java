package net.minecraft.client.renderer.culling;

import java.lang.ref.WeakReference;
import java.util.WeakHashMap;
import net.minecraft.core.Int1088;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.phys.SectorVec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/** Shared, immutable coordinate frame for primitive render-section bounds. */
@OnlyIn(Dist.CLIENT)
public final class RenderOrigin {
    static final int TILE_SIZE = 64;
    private static final long REBASE_DISTANCE = 4096;
    private final Int1088 x;
    private final Int1088 z;
    // View-ring slots retain live tiles. Old tiles must not accumulate as the
    // camera travels; the weak key is kept alive only by the tile itself.
    private final WeakHashMap<TileKey, WeakReference<Tile>> tiles = new WeakHashMap<>();

    private record TileKey(int x, int y, int z) {}

    static final class Tile {
        final TileKey key;
        final int x;
        final int y;
        final int z;
        Object classificationOwner;
        long classificationVersion;
        long classification;

        Tile(TileKey key) {
            this.key = key;
            this.x = key.x;
            this.y = key.y;
            this.z = key.z;
        }
    }

    Tile tile(long x, int y, long z) {
        // Only cache nearby sections. Distant/overflowed bounds use exact culling.
        long span = WorldBounds.MAX_SAFE_LOCAL_SPAN;
        if (x < -span || x > span || z < -span || z > span)
            return null;
        int tx = (int) x & -TILE_SIZE;
        int ty = y & -TILE_SIZE;
        int tz = (int) z & -TILE_SIZE;
        TileKey key = new TileKey(tx, ty, tz);
        WeakReference<Tile> reference = this.tiles.get(key);
        Tile tile = reference == null ? null : reference.get();
        if (tile == null) {
            tile = new Tile(key);
            this.tiles.put(key, new WeakReference<>(tile));
        }
        return tile;
    }

    public RenderOrigin(SectorVec3 position) {
        this.x = position.blockX();
        this.z = position.blockZ();
    }

    public Int1088 x() {
        return this.x;
    }

    public Int1088 z() {
        return this.z;
    }

    public boolean contains(SectorVec3 position) {
        long dx = WorldBounds.signedDifferenceAsLong(position.blockX(), this.x);
        long dz = WorldBounds.signedDifferenceAsLong(position.blockZ(), this.z);
        return dx >= -REBASE_DISTANCE && dx <= REBASE_DISTANCE && dz >= -REBASE_DISTANCE && dz <= REBASE_DISTANCE;
    }
}
