package net.minecraft.world.level.chunk;

import static org.junit.jupiter.api.Assertions.*;

import io.netty.buffer.Unpooled;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import net.minecraft.SharedConstants;
import net.minecraft.core.IdMap;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.BitStorage;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.util.ZeroBitStorage;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class LevelChunkSectionFillTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void airOnlyBoxDoesNotReadStorageEvenWithUnusedPaletteEntries() throws Exception {
        var entries = List.of(Blocks.STONE.defaultBlockState(), Blocks.CAVE_AIR.defaultBlockState(), Blocks.VOID_AIR.defaultBlockState());
        int[] ids = new int[4096];
        for (int i = 0; i < ids.length; ++i) ids[i] = 1 + i % 2;
        var storage = new ReadTrackingStorage(new SimpleBitStorage(4, ids.length, ids));
        var states = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, PalettedContainer.Strategy.SECTION_STATES,
                new PalettedContainer.Configuration<>(ReadTrackingPalette::new, 4), storage, entries);
        var section = new LevelChunkSection(0, states, emptySection().getBiomes());
        assertTrue(section.hasOnlyAir());
        var palette = (ReadTrackingPalette<?>) data(states).palette();
        palette.reads = 0;
        palette.forbidReads = true;
        storage.forbidReads = true;
        section.fillBox(4, 8, 12, 4, 8, 4, Blocks.STONE.defaultBlockState());
        storage.forbidReads = false;
        palette.forbidReads = false;
        assertEquals(0, palette.reads);
        assertEquals(0, storage.reads);
        assertEquals(128, storage.writes);
        assertEquals(128, count(section, "nonEmptyBlockCount"));
        for (int x = 0; x < 16; ++x) for (int y = 0; y < 16; ++y) for (int z = 0; z < 16; ++z) {
            var expected = x >= 4 && x < 8 && y >= 8 && z >= 12
                    ? entries.get(0) : entries.get(1 + (y * 256 + z * 16 + x) % 2);
            assertSame(expected, section.getBlockState(x, y, z));
        }
    }

    @Test
    void fillingFreshAirSurvivesPaletteResizeAndLaterOverlappingFills() throws Exception {
        var actual = emptySection();
        var expected = emptySection();
        var values = List.of(Blocks.STONE.defaultBlockState(), Blocks.WATER.defaultBlockState(), Blocks.LAVA.defaultBlockState(),
                Blocks.OAK_LEAVES.defaultBlockState(), Blocks.AIR.defaultBlockState(), Blocks.CAVE_AIR.defaultBlockState());
        Random random = new Random(0xF111B0L);
        for (int step = 0; step < 96; ++step) {
            int x = random.nextInt(16), y = random.nextInt(16), z = random.nextInt(16);
            int width = 1 + random.nextInt(16 - x), height = 1 + random.nextInt(16 - y), depth = 1 + random.nextInt(16 - z);
            var value = values.get(step % values.size());
            actual.fillBox(x, y, z, width, height, depth, value);
            fillReference(expected, x, y, z, width, height, depth, value);
            assertSectionEquals(expected, actual);
        }
    }

    @Test
    void expandingUniformAirDoesNotReadAnyOfThe4096OldIds() throws Exception {
        var storage = new ZeroBitStorage(4096) {
            @Override
            public int get(int index) {
                return fail("Uniform palette expansion must not read per-block IDs");
            }
        };
        var states = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, PalettedContainer.Strategy.SECTION_STATES,
                PalettedContainer.Strategy.SECTION_STATES.getConfiguration(Block.BLOCK_STATE_REGISTRY, 0), storage,
                List.of(Blocks.AIR.defaultBlockState()));
        var actual = new LevelChunkSection(0, states, emptySection().getBiomes());
        var expected = emptySection();
        actual.fillBox(0, 0, 0, 4, 8, 4, Blocks.STONE.defaultBlockState());
        fillReference(expected, 0, 0, 0, 4, 8, 4, Blocks.STONE.defaultBlockState());
        assertSectionEquals(expected, actual);
    }

    @Test
    void airOnlyFillCapturesStorageAfterGrowingAFullPalette() throws Exception {
        List<BlockState> entries = new ArrayList<>();
        entries.add(Blocks.AIR.defaultBlockState());
        for (BlockState state : Block.BLOCK_STATE_REGISTRY) {
            if (entries.size() == 16) break;
            if (!entries.contains(state)) entries.add(state);
        }
        var replacement = Blocks.DIAMOND_BLOCK.defaultBlockState();
        assertFalse(entries.contains(replacement));
        var states = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, PalettedContainer.Strategy.SECTION_STATES,
                PalettedContainer.Strategy.SECTION_STATES.getConfiguration(Block.BLOCK_STATE_REGISTRY, 4),
                new SimpleBitStorage(4, 4096), entries);
        var actual = new LevelChunkSection(0, states, emptySection().getBiomes());
        var expected = emptySection();
        actual.fillBox(12, 8, 12, 4, 8, 4, replacement);
        fillReference(expected, 12, 8, 12, 4, 8, 4, replacement);
        assertSectionEquals(expected, actual);
    }

    @Test
    void fullFillNeverReadsOrWritesOldStorageAndResetsEveryCounter() throws Exception {
        var storage = new ReadTrackingStorage(new SimpleBitStorage(4, 4096));
        var states = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, PalettedContainer.Strategy.SECTION_STATES,
                PalettedContainer.Strategy.SECTION_STATES.getConfiguration(Block.BLOCK_STATE_REGISTRY, 4), storage,
                List.of(Blocks.LAVA.defaultBlockState()));
        var actual = new LevelChunkSection(0, states, emptySection().getBiomes());
        storage.forbidReads = true;
        actual.fill(Blocks.STONE.defaultBlockState());
        assertEquals(0, storage.reads);
        assertEquals(0, storage.writes);
        assertUniformPalette(actual, Blocks.STONE.defaultBlockState());
        for (var value : List.of(Blocks.WATER.defaultBlockState(), Blocks.OAK_LEAVES.defaultBlockState(),
                Blocks.LAVA.defaultBlockState(), Blocks.AIR.defaultBlockState(), Blocks.STONE.defaultBlockState())) {
            var expected = emptySection();
            fillReference(expected, 0, 0, 0, 16, 16, 16, value);
            actual.fillBox(0, 0, 0, 16, 16, 16, value);
            assertSectionEquals(expected, actual);
            assertUniformPalette(actual, value);
        }
    }

    @Test
    void halfSectionKeepsTheOtherHalfAndUncheckedFillsUseTheExistingLock() throws Exception {
        var actual = emptySection();
        var expected = emptySection();
        actual.setBlockState(3, 14, 7, Blocks.LAVA.defaultBlockState());
        expected.setBlockState(3, 14, 7, Blocks.LAVA.defaultBlockState());
        actual.acquire();
        try {
            actual.fillBoxUnchecked(0, 0, 0, 16, 8, 16, Blocks.STONE.defaultBlockState());
        } finally {
            actual.release();
        }
        fillReference(expected, 0, 0, 0, 16, 8, 16, Blocks.STONE.defaultBlockState());
        assertSectionEquals(expected, actual);
        actual.acquire();
        try {
            actual.fillUnchecked(Blocks.STONE.defaultBlockState());
        } finally {
            actual.release();
        }
        fillReference(expected, 0, 0, 0, 16, 16, 16, Blocks.STONE.defaultBlockState());
        assertSectionEquals(expected, actual);
        assertUniformPalette(actual, Blocks.STONE.defaultBlockState());
    }

    @Test
    void compactFillPreservesSnapshotsAndOwnsSubsequentPaletteResizes() throws Exception {
        var section = emptySection();
        section.setBlockState(1, 2, 3, Blocks.LAVA.defaultBlockState());
        var before = section.getStates().copy();
        section.fill(Blocks.STONE.defaultBlockState());
        var after = section.getStates().copy();
        section.setBlockState(0, 0, 0, Blocks.WATER.defaultBlockState());
        after.set(15, 15, 15, Blocks.DIAMOND_BLOCK.defaultBlockState());
        assertSame(Blocks.LAVA.defaultBlockState(), before.get(1, 2, 3));
        assertSame(Blocks.AIR.defaultBlockState(), before.get(0, 0, 0));
        assertSame(Blocks.WATER.defaultBlockState(), section.getBlockState(0, 0, 0));
        assertSame(Blocks.STONE.defaultBlockState(), section.getBlockState(15, 15, 15));
        assertSame(Blocks.STONE.defaultBlockState(), after.get(0, 0, 0));
        assertSame(Blocks.DIAMOND_BLOCK.defaultBlockState(), after.get(15, 15, 15));
    }

    private static LevelChunkSection emptySection() {
        return new LevelChunkSection(0, BuiltinRegistries.BIOME);
    }

    private static void fillReference(LevelChunkSection section, int x, int y, int z, int width, int height, int depth, BlockState state) {
        for (int dx = 0; dx < width; ++dx) for (int dy = 0; dy < height; ++dy) for (int dz = 0; dz < depth; ++dz) {
            section.setBlockState(x + dx, y + dy, z + dz, state);
        }
    }

    private static void assertSectionEquals(LevelChunkSection expected, LevelChunkSection actual) throws Exception {
        for (String field : List.of("nonEmptyBlockCount", "tickingBlockCount", "tickingFluidCount")) {
            assertEquals(count(expected, field), count(actual, field), field);
        }
        for (int x = 0; x < 16; ++x) for (int y = 0; y < 16; ++y) for (int z = 0; z < 16; ++z) {
            assertSame(expected.getBlockState(x, y, z), actual.getBlockState(x, y, z));
        }
    }

    private static int count(LevelChunkSection section, String name) throws Exception {
        Field field = LevelChunkSection.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.getShort(section);
    }

    private static void assertUniformPalette(LevelChunkSection section, BlockState value) throws Exception {
        var data = data(section.getStates());
        assertInstanceOf(SingleValuePalette.class, data.palette());
        assertInstanceOf(ZeroBitStorage.class, data.storage());
        assertSame(value, data.palette().valueFor(0));
        var packed = section.getStates().pack(Block.BLOCK_STATE_REGISTRY, PalettedContainer.Strategy.SECTION_STATES);
        assertEquals(List.of(value), packed.paletteEntries());
        assertTrue(packed.storage().isEmpty());
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            section.write(buffer);
            assertEquals(section.getSerializedSize(), buffer.readableBytes());
            var restored = emptySection();
            restored.read(buffer);
            assertEquals(0, buffer.readableBytes());
            assertEquals(count(section, "nonEmptyBlockCount"), count(restored, "nonEmptyBlockCount"));
            for (int x = 0; x < 16; ++x) for (int y = 0; y < 16; ++y) for (int z = 0; z < 16; ++z) {
                assertSame(value, restored.getBlockState(x, y, z));
            }
        } finally {
            buffer.release();
        }
    }

    private static PalettedContainer.Data<?> data(PalettedContainer<?> container) throws Exception {
        Field field = PalettedContainer.class.getDeclaredField("data");
        field.setAccessible(true);
        return (PalettedContainer.Data<?>) field.get(container);
    }

    private static final class ReadTrackingStorage implements BitStorage {
        private final BitStorage delegate;
        boolean forbidReads;
        int reads, writes;

        ReadTrackingStorage(BitStorage delegate) { this.delegate = delegate; }

        @Override
        public int get(int index) {
            if (forbidReads) fail("Air-only/full fills must not read old storage");
            ++reads;
            return delegate.get(index);
        }

        @Override
        public void set(int index, int value) { ++writes; delegate.set(index, value); }
        @Override
        public int getAndSet(int index, int value) { int old = get(index); set(index, value); return old; }
        @Override
        public long[] getRaw() { return delegate.getRaw(); }
        @Override
        public int getSize() { return delegate.getSize(); }
        @Override
        public int getBits() { return delegate.getBits(); }
        @Override
        public void getAll(IntConsumer consumer) { delegate.getAll(consumer); }
        @Override
        public void unpack(int[] values) { delegate.unpack(values); }
        @Override
        public BitStorage copy() { return new ReadTrackingStorage(delegate.copy()); }
    }

    private static final class ReadTrackingPalette<T> implements Palette<T> {
        private final Palette<T> delegate;
        boolean forbidReads;
        int reads;

        ReadTrackingPalette(int bits, IdMap<T> registry, PaletteResize<T> resize, List<T> entries) {
            delegate = LinearPalette.create(bits, registry, resize, entries);
        }

        @Override
        public T valueFor(int id) {
            if (forbidReads) fail("Air-only fills must not resolve old palette entries");
            ++reads;
            return delegate.valueFor(id);
        }

        @Override
        public int idFor(T value) { return delegate.idFor(value); }
        @Override
        public boolean maybeHas(Predicate<T> predicate) { return delegate.maybeHas(predicate); }
        @Override
        public void read(FriendlyByteBuf buffer) { delegate.read(buffer); }
        @Override
        public void write(FriendlyByteBuf buffer) { delegate.write(buffer); }
        @Override
        public int getSerializedSize() { return delegate.getSerializedSize(); }
        @Override
        public int getSize() { return delegate.getSize(); }
        @Override
        public Palette<T> copy() { return delegate.copy(); }
        @Override
        public Palette<T> copy(PaletteResize<T> resize) { return delegate.copy(resize); }
    }
}
