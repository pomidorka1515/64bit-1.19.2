package net.minecraft.world.level.chunk.storage;

import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StreamTagVisitor;
import net.minecraft.util.ExceptionCollector;
import net.minecraft.world.level.ChunkPos;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.annotation.Nullable;

public final class RegionFileStorage implements AutoCloseable {
    public static final String ANVIL_EXTENSION = ".mca";
    private static final int MAX_CACHE_SIZE = 256;
    private final Object2ObjectLinkedOpenHashMap<RegionPos, RegionFile> regionCache = new Object2ObjectLinkedOpenHashMap<>();
    private final Path storageRoot;
    private final boolean sync;

    RegionFileStorage(Path pFolder, boolean pSync) {
        this.storageRoot = pFolder;
        this.sync = pSync;
    }

    private RegionFile getRegionFile(ChunkPos pChunkPos) throws IOException {
        RegionPos i = new RegionPos(pChunkPos.getRegionX(), pChunkPos.getRegionZ());
        RegionFile regionfile = this.regionCache.getAndMoveToFirst(i);
        if (regionfile != null) {
            return regionfile;
        } else {
            Path path = RegionPaths.regionFile(this.storageRoot, i);
            try {
                Files.createDirectories(path.getParent());
            } catch (IOException e) {
                throw new IOException("Cannot create region path " + path + "; long-path support is required", e);
            }
            RegionFile regionfile1 = new RegionFile(path, this.storageRoot, this.sync);
            this.regionCache.putAndMoveToFirst(i, regionfile1);
            if (this.regionCache.size() > MAX_CACHE_SIZE) {
                this.regionCache.removeLast().close();
            }
            return regionfile1;
        }
    }

    @Nullable
    public CompoundTag read(ChunkPos pChunkPos) throws IOException {
        RegionFile regionfile = this.getRegionFile(pChunkPos);
        DataInputStream datainputstream = regionfile.getChunkDataInputStream(pChunkPos);

        CompoundTag compoundtag;
        label43:
        {
            try {
                if (datainputstream == null) {
                    compoundtag = null;
                    break label43;
                }

                compoundtag = NbtIo.read(datainputstream);
            } catch (Throwable throwable1) {
                if (datainputstream != null) {
                    try {
                        datainputstream.close();
                    } catch (Throwable throwable) {
                        throwable1.addSuppressed(throwable);
                    }
                }

                throw throwable1;
            }

            if (datainputstream != null) {
                datainputstream.close();
            }

            return compoundtag;
        }

        if (datainputstream != null) {
            datainputstream.close();
        }

        return compoundtag;
    }

    public void scanChunk(ChunkPos pChunkPos, StreamTagVisitor pVisitor) throws IOException {
        RegionFile regionfile = this.getRegionFile(pChunkPos);
        DataInputStream datainputstream = regionfile.getChunkDataInputStream(pChunkPos);

        try {
            if (datainputstream != null) {
                NbtIo.parse(datainputstream, pVisitor);
            }
        } catch (Throwable throwable1) {
            if (datainputstream != null) {
                try {
                    datainputstream.close();
                } catch (Throwable throwable) {
                    throwable1.addSuppressed(throwable);
                }
            }

            throw throwable1;
        }

        if (datainputstream != null) {
            datainputstream.close();
        }
    }

    protected void write(ChunkPos pChunkPos, @Nullable CompoundTag pChunkData) throws IOException {
        RegionFile regionfile = this.getRegionFile(pChunkPos);
        if (pChunkData == null) {
            regionfile.clear(pChunkPos);
        } else {
            DataOutputStream dataoutputstream = regionfile.getChunkDataOutputStream(pChunkPos);

            try {
                NbtIo.write(pChunkData, dataoutputstream);
            } catch (Throwable throwable1) {
                if (dataoutputstream != null) {
                    try {
                        dataoutputstream.close();
                    } catch (Throwable throwable) {
                        throwable1.addSuppressed(throwable);
                    }
                }

                throw throwable1;
            }

            if (dataoutputstream != null) {
                dataoutputstream.close();
            }
        }
    }

    public void close() throws IOException {
        ExceptionCollector<IOException> exceptioncollector = new ExceptionCollector<>();

        for (RegionFile regionfile : this.regionCache.values()) {
            try {
                regionfile.close();
            } catch (IOException ioexception) {
                exceptioncollector.add(ioexception);
            }
        }

        exceptioncollector.throwIfPresent();
    }

    public void flush() throws IOException {
        for (RegionFile regionfile : this.regionCache.values()) {
            regionfile.flush();
        }
    }
}
