package net.minecraft.client.multiplayer;

import com.mojang.logging.LogUtils;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.core.Int1088Math;
import net.minecraft.core.Registry;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;

@OnlyIn(Dist.CLIENT)
public class ClientChunkCache extends ChunkSource {
    static final Logger LOGGER = LogUtils.getLogger();
    private final LevelChunk emptyChunk;
    private final LevelLightEngine lightEngine;
    volatile ClientChunkCache.Storage storage;
    final ClientLevel level;

    public ClientChunkCache(ClientLevel pLevel, int pViewDistance) {
        this.level = pLevel;
        this.emptyChunk = new EmptyLevelChunk(pLevel, new ChunkPos(0, 0), pLevel.registryAccess().registryOrThrow(Registry.BIOME_REGISTRY).getHolderOrThrow(Biomes.PLAINS));
        this.lightEngine = new LevelLightEngine(this, true, pLevel.dimensionType().hasSkyLight());
        this.storage = new ClientChunkCache.Storage(calculateStorageRange(pViewDistance));
    }

    public LevelLightEngine getLightEngine() {
        return this.lightEngine;
    }

    private static boolean isValidChunk(@Nullable LevelChunk pChunk, long pX, long pZ) {
        return pChunk != null && pChunk.getPos().equals(pX, pZ);
    }

    private static boolean isValidChunk(@Nullable LevelChunk pChunk, Int1088 pX, Int1088 pZ) {
        if (pChunk == null) {
            return false;
        } else {
            ChunkPos chunkpos = pChunk.getPos();
            return chunkpos.equals(pX, pZ);
        }
    }

    public boolean isInViewRange(long chunkX, long chunkZ) {
        return this.storage.inRange(chunkX, chunkZ);
    }

    public boolean isInViewRange(Int1088 chunkX, Int1088 chunkZ) {
        return this.storage.inRange(chunkX, chunkZ);
    }

    public void drop(long i2, long j) {
        this.drop(Int1088.fromLong(i2), Int1088.fromLong(j));
    }

    public void drop(Int1088 i2, Int1088 j) {
        Storage current = this.storage;
        int i = current.getIndexIfInRange(i2, j);
        if (i >= 0) {
            LevelChunk levelchunk = current.getChunk(i);
            if (isValidChunk(levelchunk, i2, j)) {
                current.replace(i, levelchunk, (LevelChunk) null);
            }
        }
    }

    @Nullable
    public LevelChunk getChunk(long pChunkX, long pChunkZ, ChunkStatus pRequiredStatus, boolean pLoad) {
        Storage current = this.storage;
        int index = current.getIndexIfInRange(pChunkX, pChunkZ);
        if (index >= 0) {
            LevelChunk chunk = current.getChunk(index);
            if (isValidChunk(chunk, pChunkX, pChunkZ)) return chunk;
        }
        return pLoad ? this.emptyChunk : null;
    }

    @Nullable
    public LevelChunk getChunk(Int1088 pChunkX, Int1088 pChunkZ, ChunkStatus pRequiredStatus, boolean pLoad) {
        Storage current = this.storage;
        int index = current.getIndexIfInRange(pChunkX, pChunkZ);
        if (index >= 0) {
            LevelChunk levelchunk = current.getChunk(index);
            if (isValidChunk(levelchunk, pChunkX, pChunkZ)) {
                return levelchunk;
            }
        }

        return pLoad ? this.emptyChunk : null;
    }

    /** Looks up a block's chunk without creating coordinate snapshots, even for a mutable block position. */
    @Nullable
    public LevelChunk getChunkAt(BlockPos pos, boolean load) {
        LevelChunk chunk = this.storage.getChunkAt(pos);
        return chunk != null ? chunk : load ? this.emptyChunk : null;
    }

    public BlockGetter getLevel() {
        return this.level;
    }

    @Nullable
    public LevelChunk getChunk(long[] x, int xl, long[] z, int zl, ChunkStatus status, boolean load) {
        Storage current = this.storage;
        int index = current.getIndexIfInRange(x, xl, z, zl);
        if (index >= 0) {
            LevelChunk chunk = current.getChunk(index);
            if (chunk != null && chunk.getPos().equals(x, xl, z, zl)) return chunk;
        }
        return load ? this.emptyChunk : null;
    }

    @Nullable
    public LevelChunk replaceWithPacketData(long pX, long pZ, FriendlyByteBuf pBuffer, CompoundTag pTag, Consumer<ClientboundLevelChunkPacketData.BlockEntityTagOutput> pConsumer) {
        return this.replaceWithPacketData(Int1088.fromLong(pX), Int1088.fromLong(pZ), pBuffer, pTag, pConsumer);
    }

    @Nullable
    public LevelChunk replaceWithPacketData(Int1088 pX, Int1088 pZ, FriendlyByteBuf pBuffer, CompoundTag pTag, Consumer<ClientboundLevelChunkPacketData.BlockEntityTagOutput> pConsumer) {
        Storage current = this.storage;
        int i = current.getIndexIfInRange(pX, pZ);
        if (i < 0) {
            LOGGER.warn("Ignoring chunk since it's not in the view range: {}, {}", pX, pZ);
            return null;
        } else {
            LevelChunk levelchunk = current.getChunk(i);
            if (!isValidChunk(levelchunk, pX, pZ)) {
                levelchunk = new LevelChunk(this.level, new ChunkPos(pX, pZ));
                levelchunk.replaceWithPacketData(pBuffer, pTag, pConsumer);
                current.replace(i, levelchunk);
            } else {
                levelchunk.replaceWithPacketData(pBuffer, pTag, pConsumer);
            }

            this.level.onChunkLoaded(levelchunk.getPos());
            return levelchunk;
        }
    }

    public void tick(BooleanSupplier pHasTimeLeft, boolean pTickChunks) {}

    public void updateViewCenter(long pX, long pZ) {
        this.updateViewCenter(Int1088.fromLong(pX), Int1088.fromLong(pZ));
    }

    public void updateViewCenter(Int1088 pX, Int1088 pZ) {
        Storage current = this.storage;
        IndexOrigin previous = current.indexOrigin;
        if (previous.x().equals(pX) && previous.z().equals(pZ)) return;
        this.invalidateWeatherAtViewEdge(previous.x(), previous.z(), current.chunkRadius);
        current.updateIndexOrigin(pX, pZ);
        this.invalidateWeatherAtViewEdge(pX, pZ, current.chunkRadius);
    }

    public void updateViewRadius(int pViewDistance) {
        Storage previous = this.storage;
        int i = previous.chunkRadius;
        int j = calculateStorageRange(pViewDistance);
        if (i != j) {
            ClientChunkCache.Storage clientchunkcache$storage = new ClientChunkCache.Storage(j);
            IndexOrigin center = previous.indexOrigin;
            clientchunkcache$storage.updateIndexOrigin(center.x(), center.z());

            for (int k = 0; k < previous.chunks.length(); ++k) {
                LevelChunk levelchunk = previous.chunks.get(k);
                if (levelchunk != null) {
                    ChunkPos chunkpos = levelchunk.getPos();
                    int index = clientchunkcache$storage.getIndexIfInRange(chunkpos.x(), chunkpos.z());
                    if (index >= 0) {
                        clientchunkcache$storage.replace(index, levelchunk);
                    }
                }
            }

            this.storage = clientchunkcache$storage;
            this.invalidateWeatherAtViewEdge(center.x(), center.z(), Math.min(i, j));
        }
    }

    private void invalidateWeatherAtViewEdge(Int1088 x, Int1088 z, int radius) {
        if (this.level != null) this.level.invalidateWeatherAtViewEdge(x, z, radius);
    }

    private static int calculateStorageRange(int pViewDistance) {
        return Math.max(2, pViewDistance) + 3;
    }

    public String gatherStats() {
        return this.storage.chunks.length() + ", " + this.getLoadedChunksCount();
    }

    public int getLoadedChunksCount() {
        return this.storage.chunkCount;
    }

    public void onLightUpdate(LightLayer pType, SectionPos pPos) {
        var renderer = Minecraft.getInstance().levelRenderer;
        renderer.invalidateWeatherLight(this.level, pPos);
        renderer.setSectionDirty(pPos.x(), pPos.y(), pPos.z());
    }

    boolean isCurrentChunk(Int1088 x, Int1088 z, @Nullable LevelChunk expected) {
        return expected != null && this.getChunk(x, z, ChunkStatus.FULL, false) == expected;
    }

    static boolean inTrackingRange(Int1088 x, Int1088 z, Int1088 centerX, Int1088 centerZ, int radius) {
        if (radius < 0) return false;
        long dx = Int1088Math.signedDifferenceAsLong(x, centerX);
        if (dx < -radius || dx > radius) return false;
        long dz = Int1088Math.signedDifferenceAsLong(z, centerZ);
        return dz >= -radius && dz <= radius;
    }

    static int storageModulo(Int1088 value, int range) {
        return Math.floorMod(value.remainder(range), range);
    }

    /** Retains absolute ring indices: changing the anchor never relocates stored chunks. */
    static int anchoredStorageModulo(Int1088 value, Int1088 origin, int originModulo, int range) {
        // A few hardware divisions beat validating a local difference at small widths.
        if (value.limbCount() <= 3) return storageModulo(value, range);
        long delta = Int1088Math.signedDifferenceAsLong(value, origin);
        if (delta >= -Int1088Math.MAX_SAFE_LOCAL_SPAN && delta <= Int1088Math.MAX_SAFE_LOCAL_SPAN) {
            return (int) Math.floorMod(delta + originModulo, (long) range);
        }
        return storageModulo(value, range);
    }

    private record IndexOrigin(Int1088 x, Int1088 z, int xModulo, int zModulo, long[] xWords, long[] zWords) {
        IndexOrigin(Int1088 x, Int1088 z, int xModulo, int zModulo) {
            this(x, z, xModulo, zModulo, words(x), words(z));
        }

        private static long[] words(Int1088 coordinate) {
            long[] words = new long[Int1088.LIMBS];
            coordinate.copyFixed(words, 0);
            return words;
        }
    }

    @OnlyIn(Dist.CLIENT)
    final class Storage {
        final AtomicReferenceArray<LevelChunk> chunks;
        final int chunkRadius;
        private final int viewRange;
        // Publish coordinates and their residues together for concurrent chunk readers.
        private volatile IndexOrigin indexOrigin = new IndexOrigin(Int1088.ZERO, Int1088.ZERO, 0, 0);
        int chunkCount;

        Storage(int p_104474_) {
            this.chunkRadius = p_104474_;
            this.viewRange = p_104474_ * 2 + 1;
            this.chunks = new AtomicReferenceArray<>(this.viewRange * this.viewRange);
        }

        int getIndex(long pX, long pZ) {
            return (int) (Math.floorMod(pZ, (long) this.viewRange) * this.viewRange + Math.floorMod(pX, (long) this.viewRange));
        }

        // In-range deltas are bounded by radius; adding a center residue needs
        // at most one correction, not division or a second full-width subtraction.
        private int localIndex(long dx, long dz, IndexOrigin origin) {
            int x = (int) dx + origin.xModulo();
            int z = (int) dz + origin.zModulo();
            if (x < 0) x += this.viewRange;
            else if (x >= this.viewRange) x -= this.viewRange;
            if (z < 0) z += this.viewRange;
            else if (z >= this.viewRange) z -= this.viewRange;
            return z * this.viewRange + x;
        }

        int getIndexIfInRange(Int1088 x, Int1088 z) {
            return this.getIndexIfInRange(x, z, this.indexOrigin);
        }

        private int getIndexIfInRange(Int1088 x, Int1088 z, IndexOrigin origin) {
            long dx = Int1088Math.signedDifferenceAsLong(x, origin.x());
            if (dx < -this.chunkRadius || dx > this.chunkRadius) return -1;
            long dz = Int1088Math.signedDifferenceAsLong(z, origin.z());
            if (dz < -this.chunkRadius || dz > this.chunkRadius) return -1;
            return this.localIndex(dx, dz, origin);
        }

        int getIndexIfInRange(long x, long z) {
            IndexOrigin origin = this.indexOrigin;
            if (!origin.x().fitsLong() || !origin.z().fitsLong()) {
                return this.getIndexIfInRange(Int1088.fromLong(x), Int1088.fromLong(z), origin);
            }
            long cx = origin.x().lowLimb(), cz = origin.z().lowLimb();
            long dx = x - cx;
            if (((x ^ cx) & (x ^ dx)) < 0 || dx < -this.chunkRadius || dx > this.chunkRadius) return -1;
            long dz = z - cz;
            if (((z ^ cz) & (z ^ dz)) < 0 || dz < -this.chunkRadius || dz > this.chunkRadius) return -1;
            return this.localIndex(dx, dz, origin);
        }

        int getIndexIfInRange(long[] x, int xl, long[] z, int zl) {
            IndexOrigin origin = this.indexOrigin;
            long dx = Int1088Math.signedDifferenceAsLong(x, 0, xl, origin.xWords(), 0, origin.x().limbCount());
            if (dx < -this.chunkRadius || dx > this.chunkRadius) return -1;
            long dz = Int1088Math.signedDifferenceAsLong(z, 0, zl, origin.zWords(), 0, origin.z().limbCount());
            if (dz < -this.chunkRadius || dz > this.chunkRadius) return -1;
            return this.localIndex(dx, dz, origin);
        }

        @Nullable
        LevelChunk getChunkAt(BlockPos pos) {
            IndexOrigin origin = this.indexOrigin;
            long x = (pos.xLow() >>> 4) | (pos.xLimb(1) << 60);
            long z = (pos.zLow() >>> 4) | (pos.zLimb(1) << 60);
            long dx = x - origin.x().lowLimb();
            long dz = z - origin.z().lowLimb();
            if (dx < -this.chunkRadius || dx > this.chunkRadius || dz < -this.chunkRadius || dz > this.chunkRadius) return null;

            // The low words only nominate a slot. It may contain a stale chunk,
            // and neither the request nor the center may alias on upper limbs.
            LevelChunk chunk = this.getChunk(this.localIndex(dx, dz, origin));
            if (chunk == null) return null;
            ChunkPos column = chunk.getPos();
            return column.contains(pos) && matchesOffset(column, origin.x(), dx, true) && matchesOffset(column, origin.z(), dz, false) ? chunk : null;
        }

        private static boolean matchesOffset(ChunkPos column, Int1088 center, long delta, boolean x) {
            long low = center.lowLimb();
            long expected = low + delta;
            if (center.fitsLong() && (x ? column.xFitsLong() : column.zFitsLong())) {
                return ((low ^ expected) & (delta ^ expected)) >= 0;
            }
            // The low word matched in contains(). Check sign extension and
            // propagate a carry/borrow across any remaining significant limbs.
            long carry = (delta >> 63) + (Long.compareUnsigned(expected, low) < 0 ? 1L : 0L);
            int length = Math.max(center.limbCount(), x ? column.xLimbCount() : column.zLimbCount());
            long actual = x ? column.xLow() : column.zLow();
            for (int i = 1; i < length; ++i) {
                long word = center.limb(i);
                expected = word + carry;
                actual = x ? column.xLimb(i) : column.zLimb(i);
                if (actual != expected) return false;
                carry = (carry >> 63) + (Long.compareUnsigned(expected, word) < 0 ? 1L : 0L);
            }
            return (actual >> 63) == (center.limb(length - 1) >> 63) + carry;
        }

        int getIndex(Int1088 pX, Int1088 pZ) {
            IndexOrigin origin = this.indexOrigin;
            int x = anchoredStorageModulo(pX, origin.x(), origin.xModulo(), this.viewRange);
            int z = anchoredStorageModulo(pZ, origin.z(), origin.zModulo(), this.viewRange);
            return z * this.viewRange + x;
        }

        int getIndex(ChunkPos pos) {
            return this.getIndex(pos.x(), pos.z());
        }

        private void updateIndexOrigin(Int1088 x, Int1088 z) {
            IndexOrigin previous = this.indexOrigin;
            if (previous.x().equals(x) && previous.z().equals(z)) return;
            this.indexOrigin = new IndexOrigin(x, z, storageModulo(x, this.viewRange), storageModulo(z, this.viewRange));
        }

        protected void replace(int pChunkIndex, @Nullable LevelChunk pChunk) {
            LevelChunk levelchunk = this.chunks.getAndSet(pChunkIndex, pChunk);
            if (levelchunk != null) {
                --this.chunkCount;
                ClientChunkCache.this.level.unload(levelchunk);
            }

            if (pChunk != null) {
                ++this.chunkCount;
            }
        }

        protected LevelChunk replace(int pChunkIndex, LevelChunk pChunk, @Nullable LevelChunk pReplaceWith) {
            if (this.chunks.compareAndSet(pChunkIndex, pChunk, pReplaceWith) && pReplaceWith == null) {
                --this.chunkCount;
            }

            ClientChunkCache.this.level.unload(pChunk);
            return pChunk;
        }

        boolean inRange(long pX, long pZ) {
            return this.getIndexIfInRange(pX, pZ) >= 0;
        }

        boolean inRange(Int1088 pX, Int1088 pZ) {
            IndexOrigin origin = this.indexOrigin;
            return inTrackingRange(pX, pZ, origin.x(), origin.z(), this.chunkRadius);
        }

        boolean inRange(ChunkPos pos) {
            return pos.xFitsLong() && pos.zFitsLong() ? this.inRange(pos.xLow(), pos.zLow()) : this.inRange(pos.x(), pos.z());
        }

        @Nullable
        protected LevelChunk getChunk(int pChunkIndex) {
            return this.chunks.get(pChunkIndex);
        }

        private void dumpChunks(String pFilePath) {
            try {
                FileOutputStream fileoutputstream = new FileOutputStream(pFilePath);

                try {
                    ClientChunkCache.Storage snapshot = ClientChunkCache.this.storage;
                    for (int index = 0; index < snapshot.chunks.length(); ++index) {
                        LevelChunk chunk = snapshot.chunks.get(index);
                        if (chunk != null && snapshot.inRange(chunk.getPos())) {
                            ChunkPos pos = chunk.getPos();
                            fileoutputstream.write((pos.x() + "\t" + pos.z() + "\t" + chunk.isEmpty() + "\n").getBytes(StandardCharsets.UTF_8));
                        }
                    }
                } catch (Throwable throwable1) {
                    try {
                        fileoutputstream.close();
                    } catch (Throwable throwable) {
                        throwable1.addSuppressed(throwable);
                    }

                    throw throwable1;
                }

                fileoutputstream.close();
            } catch (IOException ioexception) {
                ClientChunkCache.LOGGER.error("Failed to dump chunks to file {}", pFilePath, ioexception);
            }
        }
    }
}
