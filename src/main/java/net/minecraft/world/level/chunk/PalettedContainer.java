package net.minecraft.world.level.chunk;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArraySet;
import it.unimi.dsi.fastutil.ints.IntSet;

import net.minecraft.core.IdMap;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.util.BitStorage;
import net.minecraft.util.CrudeIncrementalIntIdentityHashBiMap;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.Mth;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.util.ThreadingDetector;
import net.minecraft.util.ZeroBitStorage;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.function.Predicate;
import java.util.stream.LongStream;

import javax.annotation.Nullable;

public class PalettedContainer<T> implements PaletteResize<T>, PalettedContainerRO<T> {
    private static final int MIN_PALETTE_BITS = 0;
    private static final ThreadLocal<PackingScratch> PACKING_SCRATCH = ThreadLocal.withInitial(PackingScratch::new);

    private static final class PackingScratch {
        int[] values = new int[4096];
        int[] remap = new int[256];
        final CrudeIncrementalIntIdentityHashBiMap<Object> ids = CrudeIncrementalIntIdentityHashBiMap.create(256);
        boolean inUse;
    }

    private final IdMap<T> registry;
    private volatile PalettedContainer.Data<T> data;
    private final PalettedContainer.Strategy strategy;
    private final ThreadingDetector threadingDetector = new ThreadingDetector("PalettedContainer");

    public void acquire() {
        this.threadingDetector.checkAndLock();
    }

    public void release() {
        this.threadingDetector.checkAndUnlock();
    }

    public static <T> Codec<PalettedContainer<T>> codecRW(IdMap<T> pRegistry, Codec<T> pCodec, PalettedContainer.Strategy pStrategy, T pValue) {
        PalettedContainerRO.Unpacker<T, PalettedContainer<T>> unpacker = PalettedContainer::unpack;
        return codec(pRegistry, pCodec, pStrategy, pValue, unpacker);
    }

    public static <T> Codec<PalettedContainerRO<T>> codecRO(IdMap<T> pRegistry, Codec<T> pCodec, PalettedContainer.Strategy pStrategy, T pValue) {
        PalettedContainerRO.Unpacker<T, PalettedContainerRO<T>> unpacker =
                (p_238265_, p_238266_, p_238267_) -> {
                    return unpack(p_238265_, p_238266_, p_238267_)
                            .map(p_238264_ -> {
                                return p_238264_;
                            });
                };
        return codec(pRegistry, pCodec, pStrategy, pValue, unpacker);
    }

    private static <T, C extends PalettedContainerRO<T>> Codec<C> codec(IdMap<T> pRegistry, Codec<T> pCodec, PalettedContainer.Strategy pStrategy, T pValue, PalettedContainerRO.Unpacker<T, C> pUnpacker) {
        return RecordCodecBuilder.<PalettedContainerRO.PackedData<T>>create(
                        p_188047_ -> {
                            return p_188047_
                                    .group(
                                            pCodec.mapResult(ExtraCodecs.orElsePartial(pValue)).listOf().fieldOf("palette").forGetter(PalettedContainerRO.PackedData::paletteEntries),
                                            Codec.LONG_STREAM.optionalFieldOf("data").forGetter(PalettedContainerRO.PackedData::storage))
                                    .apply(p_188047_, PalettedContainerRO.PackedData::new);
                        })
                .<C>comapFlatMap(
                        p_238262_ -> {
                            return pUnpacker.read(pRegistry, pStrategy, p_238262_);
                        },
                        p_238263_ -> {
                            return p_238263_.pack(pRegistry, pStrategy);
                        });
    }

    public PalettedContainer(IdMap<T> pRegistry, PalettedContainer.Strategy pStrategy, PalettedContainer.Configuration<T> pConfiguration, BitStorage pStorage, List<T> pValues) {
        this.registry = pRegistry;
        this.strategy = pStrategy;
        this.data = new PalettedContainer.Data<>(pConfiguration, pStorage, pConfiguration.factory().create(pConfiguration.bits(), pRegistry, this, pValues));
    }

    private PalettedContainer(IdMap<T> pRegistry, PalettedContainer.Strategy pStrategy, PalettedContainer.Data<T> pData) {
        this.registry = pRegistry;
        this.strategy = pStrategy;
        // Copied palettes must resize this container, not the source of the snapshot.
        this.data = pData.copy(this);
    }

    public PalettedContainer(IdMap<T> pRegistry, T pPalette, PalettedContainer.Strategy pStrategy) {
        this.strategy = pStrategy;
        this.registry = pRegistry;
        this.data = this.createOrReuseData((PalettedContainer.Data<T>) null, 0);
        this.data.palette.idFor(pPalette);
    }

    private PalettedContainer.Data<T> createOrReuseData(@Nullable PalettedContainer.Data<T> pData, int pId) {
        PalettedContainer.Configuration<T> configuration = this.strategy.getConfiguration(this.registry, pId);
        return pData != null && configuration.equals(pData.configuration()) ? pData : configuration.createData(this.registry, this, this.strategy.size());
    }

    public int onResize(int pBits, T pObjectAdded) {
        PalettedContainer.Data<T> data = this.data;
        PalettedContainer.Data<T> data1 = this.createOrReuseData(data, pBits);
        data1.copyFrom(data.palette, data.storage);
        this.data = data1;
        return data1.palette.idFor(pObjectAdded);
    }

    public T getAndSet(long pX, int pY, long pZ, T pState) {
        this.acquire();

        Object object;
        try {
            object = this.getAndSet(this.strategy.getIndex(pX, pY, pZ), pState);
        } finally {
            this.release();
        }

        return (T) object;
    }

    public T getAndSetUnchecked(long pX, int pY, long pZ, T pState) {
        return this.getAndSet(this.strategy.getIndex(pX, pY, pZ), pState);
    }

    /** Replaces all entries in O(1). The caller must hold this container's lock. */
    void fill(T value) {
        Data<T> data = this.createOrReuseData(null, 0);
        data.palette.idFor(value);
        this.data = data;
    }

    /** Fills a local box while counting the old state categories for section bookkeeping. */
    long fillBox(int x, int y, int z, int width, int height, int depth, T value) {
        return this.fillBox(x, y, z, width, height, depth, value, false);
    }

    /** The caller holds the lock and may prove that all replaced states are air. */
    long fillBox(int x, int y, int z, int width, int height, int depth, T value, boolean hasOnlyAir) {
        int id = this.data.palette.idFor(value);
        // idFor may resize and replace data, including on the air-only path.
        Data<T> data = this.data;
        if (hasOnlyAir) {
            for (int dy = 0; dy < height; ++dy) {
                for (int dz = 0; dz < depth; ++dz) {
                    int index = this.strategy.getIndex(x, y + dy, z + dz);
                    for (int dx = 0; dx < width; ++dx) {
                        data.storage.set(index + dx, id);
                    }
                }
            }
            return 0;
        }
        Palette<T> palette = data.palette;
        int oldNonEmpty = 0, oldTicking = 0, oldFluid = 0;
        for (int dy = 0; dy < height; ++dy) {
            for (int dz = 0; dz < depth; ++dz) {
                int index = this.strategy.getIndex(x, y + dy, z + dz);
                for (int dx = 0; dx < width; ++dx) {
                    int oldId = data.storage.get(index + dx);
                    BlockState old = (BlockState) palette.valueFor(oldId);
                    if (!old.isAir()) {
                        ++oldNonEmpty;
                        if (old.isRandomlyTicking()) ++oldTicking;
                    }
                    if (!old.getFluidState().isEmpty()) ++oldFluid;
                    data.storage.set(index + dx, id);
                }
            }
        }
        return (long) oldNonEmpty | (long) oldTicking << 13 | (long) oldFluid << 26;
    }

    private T getAndSet(int pIndex, T pState) {
        int i = this.data.palette.idFor(pState);
        // idFor may resize and replace data; capture it only after that call.
        PalettedContainer.Data<T> data = this.data;
        int j = data.storage.getAndSet(pIndex, i);
        return data.palette.valueFor(j);
    }

    public void set(long pX, int pY, long pZ, T pState) {
        this.acquire();

        try {
            this.set(this.strategy.getIndex(pX, pY, pZ), pState);
        } finally {
            this.release();
        }
    }

    private void set(int pIndex, T pState) {
        int i = this.data.palette.idFor(pState);
        this.data.storage.set(pIndex, i);
    }

    public T get(long pX, int pY, long pZ) {
        return this.get(this.strategy.getIndex(pX, pY, pZ));
    }

    protected T get(int pIndex) {
        PalettedContainer.Data<T> data = this.data;
        if (data.storage instanceof ZeroBitStorage) {
            // Retain ZeroBitStorage's index validation, but avoid making the
            // storage.get call site polymorphic for uniform sections.
            data.storage.get(pIndex);
            return data.palette.valueFor(0);
        }
        if (data.palette instanceof LinearPalette<T> palette) {
            return palette.valueFor(data.storage.get(pIndex));
        }
        return data.palette.valueFor(data.storage.get(pIndex));
    }

    public void getAll(Consumer<T> pConsumer) {
        PalettedContainer.Data<T> data = this.data;
        Palette<T> palette = data.palette;
        IntSet intset = new IntArraySet();
        data.storage.getAll(intset::add);
        intset.forEach(p_238274_ -> {
            pConsumer.accept(palette.valueFor(p_238274_));
        });
    }

    public void read(FriendlyByteBuf pBuffer) {
        this.acquire();

        try {
            int i = pBuffer.readByte();
            PalettedContainer.Data<T> data = this.createOrReuseData(this.data, i);
            data.palette.read(pBuffer);
            if (data.storage instanceof SimpleBitStorage simple) simple.readRaw(pBuffer);
            else pBuffer.readLongArray(data.storage.getRaw());
            this.data = data;
        } finally {
            this.release();
        }
    }

    public void write(FriendlyByteBuf pBuffer) {
        this.acquire();

        try {
            this.data.write(pBuffer);
        } finally {
            this.release();
        }
    }

    private static <T> DataResult<PalettedContainer<T>> unpack(IdMap<T> p_188068_, PalettedContainer.Strategy p_188069_, PalettedContainerRO.PackedData<T> p_238258_) {
        List<T> list = p_238258_.paletteEntries();
        int i = p_188069_.size();
        int j = p_188069_.calculateBitsForSerialization(p_188068_, list.size());
        PalettedContainer.Configuration<T> configuration = p_188069_.getConfiguration(p_188068_, j);
        BitStorage bitstorage;
        if (j == 0) {
            bitstorage = new ZeroBitStorage(i);
        } else {
            Optional<LongStream> optional = p_238258_.storage();
            if (optional.isEmpty()) {
                return DataResult.error("Missing values for non-zero storage");
            }

            long[] along = optional.get().toArray();

            try {
                if (configuration.factory() == PalettedContainer.Strategy.GLOBAL_PALETTE_FACTORY) {
                    Palette<T> palette =
                            new HashMapPalette<>(
                                    p_188068_,
                                    j,
                                    (p_238278_, p_238279_) -> {
                                        return 0;
                                    },
                                    list);
                    SimpleBitStorage simplebitstorage = new SimpleBitStorage(j, i, along);
                    int[] aint = new int[i];
                    simplebitstorage.unpack(aint);
                    swapPalette(
                            aint,
                            p_238283_ -> {
                                return p_188068_.getId(palette.valueFor(p_238283_));
                            });
                    bitstorage = new SimpleBitStorage(configuration.bits(), i, aint);
                } else {
                    bitstorage = SimpleBitStorage.ofOwned(configuration.bits(), i, along);
                }
            } catch (SimpleBitStorage.InitializationException simplebitstorage$initializationexception) {
                return DataResult.error("Failed to read PalettedContainer: " + simplebitstorage$initializationexception.getMessage());
            }
        }

        return DataResult.success(new PalettedContainer<>(p_188068_, p_188069_, configuration, bitstorage, list));
    }

    public PalettedContainerRO.PackedData<T> pack(IdMap<T> p_188065_, PalettedContainer.Strategy p_188066_) {
        this.acquire();
        PackingScratch scratch = PACKING_SCRATCH.get();
        // Registry/strategy implementations may reenter packing on this thread.
        if (scratch.inUse) scratch = new PackingScratch();
        scratch.inUse = true;
        try {
            Data<T> data = this.data;
            if (data.palette.getSize() == 1) {
                return new PalettedContainerRO.PackedData<>(List.of(data.palette.valueFor(0)), Optional.empty());
            }
            int i = p_188066_.size();
            if (scratch.values.length < i) scratch.values = new int[i];
            int paletteSize = data.palette.getSize();
            if (scratch.remap.length < paletteSize) scratch.remap = new int[paletteSize];
            Arrays.fill(scratch.remap, 0, paletteSize, -1);
            int[] aint = scratch.values;
            data.storage.unpack(aint);
            List<T> entries = new ArrayList<>(Math.min(paletteSize, 16));
            for (int index = 0; index < i; ++index) {
                int oldId = aint[index];
                int id = scratch.remap[oldId];
                if (id == -1) {
                    T value = data.palette.valueFor(oldId);
                    // Also coalesce duplicate values in palettes read from the network.
                    int existing = scratch.ids.getId(value);
                    if (existing == -1) {
                        id = entries.size();
                        entries.add(value);
                        scratch.ids.add(value);
                    } else {
                        id = existing;
                    }
                    scratch.remap[oldId] = id;
                }
                aint[index] = id;
            }
            int j = p_188066_.calculateBitsForSerialization(p_188065_, entries.size());
            Optional<LongStream> optional;
            if (j != 0) {
                SimpleBitStorage simplebitstorage = new SimpleBitStorage(j, i, aint);
                optional = Optional.of(Arrays.stream(simplebitstorage.getRaw()));
            } else {
                optional = Optional.empty();
            }

            return new PalettedContainerRO.PackedData<>(entries, optional);
        } finally {
            scratch.ids.clear();
            scratch.inUse = false;
            this.release();
        }
    }

    private static <T> void swapPalette(int[] pBits, IntUnaryOperator pOperator) {
        int i = -1;
        int j = -1;

        for (int k = 0; k < pBits.length; ++k) {
            int l = pBits[k];
            if (l != i) {
                i = l;
                j = pOperator.applyAsInt(l);
            }

            pBits[k] = j;
        }
    }

    public int getSerializedSize() {
        return this.data.getSerializedSize();
    }

    public boolean maybeHas(Predicate<T> pPredicate) {
        return this.data.palette.maybeHas(pPredicate);
    }

    public PalettedContainer<T> copy() {
        this.acquire();
        try {
            return new PalettedContainer<>(this.registry, this.strategy, this.data);
        } finally {
            this.release();
        }
    }

    public PalettedContainer<T> recreate() {
        return new PalettedContainer<>(this.registry, this.data.palette.valueFor(0), this.strategy);
    }

    public void count(PalettedContainer.CountConsumer<T> pCountConsumer) {
        PalettedContainer.Data<T> data = this.data;
        int paletteSize = data.palette.getSize();
        if (paletteSize == 1) {
            pCountConsumer.accept(data.palette.valueFor(0), data.storage.getSize());
        } else if (!(data.palette instanceof GlobalPalette)) {
            // Local IDs are dense and small: no hashing for every block in a section.
            int[] counts = new int[paletteSize];
            data.storage.getAll(id -> ++counts[id]);
            for (int id = 0; id < counts.length; ++id) {
                if (counts[id] != 0) {
                    pCountConsumer.accept(data.palette.valueFor(id), counts[id]);
                }
            }
        } else {
            Int2IntOpenHashMap int2intopenhashmap = new Int2IntOpenHashMap();
            data.storage.getAll(p_238269_ -> {
                int2intopenhashmap.addTo(p_238269_, 1);
            });
            int2intopenhashmap
                    .int2IntEntrySet()
                    .forEach(p_238271_ -> {
                        pCountConsumer.accept(data.palette.valueFor(p_238271_.getIntKey()), p_238271_.getIntValue());
                    });
        }
    }

    static record Configuration<T>(Palette.Factory factory, int bits) {
        public PalettedContainer.Data<T> createData(IdMap<T> pRegistry, PaletteResize<T> pPaletteResize, int pSize) {
            BitStorage bitstorage = (BitStorage) (this.bits == 0 ? new ZeroBitStorage(pSize) : new SimpleBitStorage(this.bits, pSize));
            Palette<T> palette = this.factory.create(this.bits, pRegistry, pPaletteResize, List.of());
            return new PalettedContainer.Data<>(this, bitstorage, palette);
        }
    }

    @FunctionalInterface
    public interface CountConsumer<T> {
        void accept(T pState, int pCount);
    }

    static record Data<T>(PalettedContainer.Configuration<T> configuration, BitStorage storage, Palette<T> palette) {
        public void copyFrom(Palette<T> pPalette, BitStorage pBitStorage) {
            if (pBitStorage instanceof ZeroBitStorage) {
                // A fresh palette assigns its first value ID zero. Fresh storage
                // is already zeroed, so expanding uniform air needs no voxel reads.
                int id = this.palette.idFor(pPalette.valueFor(0));
                if (id != 0) {
                    for (int i = 0, size = pBitStorage.getSize(); i < size; ++i) {
                        this.storage.set(i, id);
                    }
                }
                return;
            }
            if (!(pPalette instanceof GlobalPalette)) {
                // Translate each used palette entry once, not once per voxel. Lazily
                // assign IDs to retain first-use order (and therefore wire layout).
                int[] remap = new int[pPalette.getSize()];
                Arrays.fill(remap, -1);
                for (int i = 0, size = pBitStorage.getSize(); i < size; ++i) {
                    int oldId = pBitStorage.get(i);
                    int newId = remap[oldId];
                    if (newId == -1) {
                        newId = this.palette.idFor(pPalette.valueFor(oldId));
                        remap[oldId] = newId;
                    }
                    this.storage.set(i, newId);
                }
                return;
            }
            for (int i = 0, size = pBitStorage.getSize(); i < size; ++i) {
                T t = pPalette.valueFor(pBitStorage.get(i));
                this.storage.set(i, this.palette.idFor(t));
            }
        }

        public int getSerializedSize() {
            int length = this.storage instanceof SimpleBitStorage simple ? simple.getRawLength() : this.storage.getRaw().length;
            return 1 + this.palette.getSerializedSize() + FriendlyByteBuf.getVarIntSize(length) + length * 8;
        }

        public void write(FriendlyByteBuf pBuffer) {
            pBuffer.writeByte(this.storage.getBits());
            this.palette.write(pBuffer);
            if (this.storage instanceof SimpleBitStorage simple) simple.writeRaw(pBuffer);
            else pBuffer.writeLongArray(this.storage.getRaw());
        }

        public PalettedContainer.Data<T> copy() {
            return new PalettedContainer.Data<>(this.configuration, this.storage.copy(), this.palette.copy());
        }

        public PalettedContainer.Data<T> copy(PaletteResize<T> pResizeHandler) {
            return new PalettedContainer.Data<>(this.configuration, this.storage.copy(), this.palette.copy(pResizeHandler));
        }
    }

    public abstract static class Strategy {
        public static final Palette.Factory SINGLE_VALUE_PALETTE_FACTORY = SingleValuePalette::create;
        public static final Palette.Factory LINEAR_PALETTE_FACTORY = LinearPalette::create;
        public static final Palette.Factory HASHMAP_PALETTE_FACTORY = HashMapPalette::create;
        static final Palette.Factory GLOBAL_PALETTE_FACTORY = GlobalPalette::create;
        public static final PalettedContainer.Strategy SECTION_STATES =
                new PalettedContainer.Strategy(4) {
                    public <A> PalettedContainer.Configuration<A> getConfiguration(IdMap<A> p_188157_, int p_188158_) {
                        PalettedContainer.Configuration palettedcontainer$configuration;
                        switch (p_188158_) {
                            case 0:
                                palettedcontainer$configuration = new PalettedContainer.Configuration(SINGLE_VALUE_PALETTE_FACTORY, p_188158_);
                                break;
                            case 1:
                            case 2:
                            case 3:
                            case 4:
                                palettedcontainer$configuration = new PalettedContainer.Configuration(LINEAR_PALETTE_FACTORY, 4);
                                break;
                            case 5:
                            case 6:
                            case 7:
                            case 8:
                                palettedcontainer$configuration = new PalettedContainer.Configuration(HASHMAP_PALETTE_FACTORY, p_188158_);
                                break;
                            default:
                                palettedcontainer$configuration = new PalettedContainer.Configuration(PalettedContainer.Strategy.GLOBAL_PALETTE_FACTORY, Mth.ceillog2(p_188157_.size()));
                        }

                        return palettedcontainer$configuration;
                    }
                };
        public static final PalettedContainer.Strategy SECTION_BIOMES =
                new PalettedContainer.Strategy(2) {
                    public <A> PalettedContainer.Configuration<A> getConfiguration(IdMap<A> p_188162_, int p_188163_) {
                        PalettedContainer.Configuration palettedcontainer$configuration;
                        switch (p_188163_) {
                            case 0:
                                palettedcontainer$configuration = new PalettedContainer.Configuration(SINGLE_VALUE_PALETTE_FACTORY, p_188163_);
                                break;
                            case 1:
                            case 2:
                            case 3:
                                palettedcontainer$configuration = new PalettedContainer.Configuration(LINEAR_PALETTE_FACTORY, p_188163_);
                                break;
                            default:
                                palettedcontainer$configuration = new PalettedContainer.Configuration(PalettedContainer.Strategy.GLOBAL_PALETTE_FACTORY, Mth.ceillog2(p_188162_.size()));
                        }

                        return palettedcontainer$configuration;
                    }
                };
        private final int sizeBits;

        Strategy(int pSizeBits) {
            this.sizeBits = pSizeBits;
        }

        public int size() {
            return 1 << this.sizeBits * 3;
        }

        public int getIndex(long pX, int pY, long pZ) {
            return (int) ((pY << this.sizeBits | pZ) << this.sizeBits | pX);
        }

        public abstract <A> PalettedContainer.Configuration<A> getConfiguration(IdMap<A> pRegistry, int pId);

        <A> int calculateBitsForSerialization(IdMap<A> pRegistry, int pSize) {
            int i = Mth.ceillog2(pSize);
            PalettedContainer.Configuration<A> configuration = this.getConfiguration(pRegistry, i);
            return configuration.factory() == GLOBAL_PALETTE_FACTORY ? i : configuration.bits();
        }
    }
}
