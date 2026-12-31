package net.minecraft.world.level.chunk;

import java.util.function.Predicate;
import net.minecraft.core.Holder;
import net.minecraft.core.Int1088;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

public class LevelChunkSection {
    public static final int SECTION_WIDTH = 16;
    public static final int SECTION_HEIGHT = 16;
    public static final int SECTION_SIZE = 4096;
    public static final int BIOME_CONTAINER_BITS = 2;
    private final int bottomBlockY;
    private short nonEmptyBlockCount;
    private short tickingBlockCount;
    private short tickingFluidCount;
    private final PalettedContainer<BlockState> states;
    private PalettedContainerRO<Holder<Biome>> biomes;

    public LevelChunkSection(int pSectionY, PalettedContainer<BlockState> pStates, PalettedContainerRO<Holder<Biome>> pBiomes) {
        this.bottomBlockY = getBottomBlockY(pSectionY);
        this.states = pStates;
        this.biomes = pBiomes;
        this.recalcBlockCounts();
    }

    public LevelChunkSection(int pSectionY, Registry<Biome> pBiomeRegistry) {
        this.bottomBlockY = getBottomBlockY(pSectionY);
        this.states = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
        this.biomes = new PalettedContainer<>(pBiomeRegistry.asHolderIdMap(), pBiomeRegistry.getHolderOrThrow(Biomes.PLAINS), PalettedContainer.Strategy.SECTION_BIOMES);
    }

    public static int getBottomBlockY(int pSectionY) {
        return pSectionY << 4;
    }

    public BlockState getBlockState(int pX, int pY, int pZ) {
        return this.states.get(pX, pY, pZ);
    }

    public FluidState getFluidState(int pX, int pY, int pZ) {
        return this.states.get(pX, pY, pZ).getFluidState();
    }

    public void acquire() {
        this.states.acquire();
    }

    public void release() {
        this.states.release();
    }

    public BlockState setBlockState(int pX, int pY, int pZ, BlockState pState) {
        return this.setBlockState(pX, pY, pZ, pState, true);
    }

    public BlockState setBlockState(long pX, int pY, long pZ, BlockState pState, boolean pUseLocks) {
        BlockState blockstate;
        if (pUseLocks) {
            blockstate = this.states.getAndSet(pX, pY, pZ, pState);
        } else {
            blockstate = this.states.getAndSetUnchecked(pX, pY, pZ, pState);
        }

        FluidState fluidstate = blockstate.getFluidState();
        FluidState fluidstate1 = pState.getFluidState();
        if (!blockstate.isAir()) {
            --this.nonEmptyBlockCount;
            if (blockstate.isRandomlyTicking()) {
                --this.tickingBlockCount;
            }
        }

        if (!fluidstate.isEmpty()) {
            --this.tickingFluidCount;
        }

        if (!pState.isAir()) {
            ++this.nonEmptyBlockCount;
            if (pState.isRandomlyTicking()) {
                ++this.tickingBlockCount;
            }
        }

        if (!fluidstate1.isEmpty()) {
            ++this.tickingFluidCount;
        }

        return blockstate;
    }

    /** Replaces the entire section using a single-value palette. */
    public void fill(BlockState state) {
        this.states.acquire();
        try {
            this.fillUnchecked(state);
        } finally {
            this.states.release();
        }
    }

    /** The caller must already hold this section's lock. */
    public void fillUnchecked(BlockState state) {
        this.states.fill(state);
        this.nonEmptyBlockCount = (short) (state.isAir() ? 0 : SECTION_SIZE);
        this.tickingBlockCount = (short) (state.isRandomlyTicking() ? SECTION_SIZE : 0);
        this.tickingFluidCount = (short) (state.getFluidState().isEmpty() ? 0 : SECTION_SIZE);
    }

    public void fillBox(int x, int y, int z, int width, int height, int depth, BlockState state) {
        this.states.acquire();
        try {
            this.fillBoxUnchecked(x, y, z, width, height, depth, state);
        } finally {
            this.states.release();
        }
    }

    /** The caller must already hold this section's lock. */
    public void fillBoxUnchecked(int x, int y, int z, int width, int height, int depth, BlockState state) {
        if (x == 0 && y == 0 && z == 0 && width == SECTION_WIDTH && height == SECTION_HEIGHT && depth == SECTION_WIDTH) {
            this.fillUnchecked(state);
            return;
        }
        int count = width * height * depth;
        long old = this.states.fillBox(x, y, z, width, height, depth, state, this.hasOnlyAir());
        this.nonEmptyBlockCount += (short) ((state.isAir() ? 0 : count) - (int) (old & 8191L));
        this.tickingBlockCount += (short) ((state.isRandomlyTicking() ? count : 0) - (int) ((old >>> 13) & 8191L));
        this.tickingFluidCount += (short) ((!state.getFluidState().isEmpty() ? count : 0) - (int) ((old >>> 26) & 8191L));
    }

    public boolean hasOnlyAir() {
        return this.nonEmptyBlockCount == 0;
    }

    public boolean isRandomlyTicking() {
        return this.isRandomlyTickingBlocks() || this.isRandomlyTickingFluids();
    }

    public boolean isRandomlyTickingBlocks() {
        return this.tickingBlockCount > 0;
    }

    public boolean isRandomlyTickingFluids() {
        return this.tickingFluidCount > 0;
    }

    public int bottomBlockY() {
        return this.bottomBlockY;
    }

    public void recalcBlockCounts() {
        class BlockCounter implements PalettedContainer.CountConsumer<BlockState> {
            public int nonEmptyBlockCount;
            public int tickingBlockCount;
            public int tickingFluidCount;

            public void accept(BlockState p_204444_, int p_204445_) {
                FluidState fluidstate = p_204444_.getFluidState();
                if (!p_204444_.isAir()) {
                    this.nonEmptyBlockCount += p_204445_;
                    if (p_204444_.isRandomlyTicking()) {
                        this.tickingBlockCount += p_204445_;
                    }
                }

                if (!fluidstate.isEmpty()) {
                    this.nonEmptyBlockCount += p_204445_;
                    if (fluidstate.isRandomlyTicking()) {
                        this.tickingFluidCount += p_204445_;
                    }
                }
            }
        }

        BlockCounter levelchunksection$1blockcounter = new BlockCounter();
        this.states.count(levelchunksection$1blockcounter);
        this.nonEmptyBlockCount = (short) levelchunksection$1blockcounter.nonEmptyBlockCount;
        this.tickingBlockCount = (short) levelchunksection$1blockcounter.tickingBlockCount;
        this.tickingFluidCount = (short) levelchunksection$1blockcounter.tickingFluidCount;
    }

    public PalettedContainer<BlockState> getStates() {
        return this.states;
    }

    public PalettedContainerRO<Holder<Biome>> getBiomes() {
        return this.biomes;
    }

    public void read(FriendlyByteBuf pBuffer) {
        this.nonEmptyBlockCount = pBuffer.readShort();
        this.states.read(pBuffer);
        PalettedContainer<Holder<Biome>> palettedcontainer = this.biomes.recreate();
        palettedcontainer.read(pBuffer);
        this.biomes = palettedcontainer;
    }

    public void write(FriendlyByteBuf pBuffer) {
        pBuffer.writeShort(this.nonEmptyBlockCount);
        this.states.write(pBuffer);
        this.biomes.write(pBuffer);
    }

    public int getSerializedSize() {
        return 2 + this.states.getSerializedSize() + this.biomes.getSerializedSize();
    }

    public boolean maybeHas(Predicate<BlockState> pPredicate) {
        return this.states.maybeHas(pPredicate);
    }

    public Holder<Biome> getNoiseBiome(long pX, int pY, long pZ) {
        return this.biomes.get(pX, pY, pZ);
    }

    public void fillBiomesFromNoise(BiomeResolver pResolver, Climate.Sampler pSampler, Int1088 pX, Int1088 pZ) {
        PalettedContainer<Holder<Biome>> palettedcontainer = this.biomes.recreate();
        int i = QuartPos.fromBlock(this.bottomBlockY());
        Int1088[] xs = new Int1088[4];
        Int1088[] zs = new Int1088[4];
        for (int offset = 0; offset < 4; ++offset) {
            xs[offset] = pX.addSaturated(offset);
            zs[offset] = pZ.addSaturated(offset);
        }

        for (int k = 0; k < 4; ++k) {
            for (int l = 0; l < 4; ++l) {
                for (int i1 = 0; i1 < 4; ++i1) {
                    palettedcontainer.getAndSetUnchecked(k, l, i1, pResolver.getNoiseBiome(xs[k], i + l, zs[i1], pSampler));
                }
            }
        }

        this.biomes = palettedcontainer;
    }
}
