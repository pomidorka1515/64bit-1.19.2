package net.minecraft.world.level.levelgen.carver;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.SurfaceSystem;
import net.minecraft.world.level.levelgen.WorldGenerationContext;

import java.util.Optional;
import java.util.function.Function;

public class CarvingContext extends WorldGenerationContext {
    private final RegistryAccess registryAccess;
    private final NoiseChunk noiseChunk;
    private final RandomState randomState;
    private SurfaceSystem.TopMaterial topMaterial;
    private Function<BlockPos, Holder<Biome>> biomeMapper;
    private ChunkAccess surfaceChunk;
    private boolean samplingSurface;

    public CarvingContext(NoiseBasedChunkGenerator pGenerator, RegistryAccess pRegistryAccess, LevelHeightAccessor pLevel, NoiseChunk pNoiseChunk, RandomState pRandomState) {
        super(pGenerator, pLevel);
        this.registryAccess = pRegistryAccess;
        this.noiseChunk = pNoiseChunk;
        this.randomState = pRandomState;
    }

    /**
     * @deprecated
     */
    @Deprecated
    public Optional<BlockState> topMaterial(Function<BlockPos, Holder<Biome>> pBiomeMapper, ChunkAccess pAccess, BlockPos pPos, boolean pHasFluid) {
        if (this.samplingSurface) return this.randomState.surfaceSystem().bindTopMaterial(this, pBiomeMapper, pAccess, this.noiseChunk).sample(pPos, pHasFluid);
        if (this.topMaterial == null || this.biomeMapper != pBiomeMapper || this.surfaceChunk != pAccess) {
            this.topMaterial = this.randomState.surfaceSystem().bindTopMaterial(this, pBiomeMapper, pAccess, this.noiseChunk);
            this.biomeMapper = pBiomeMapper;
            this.surfaceChunk = pAccess;
        }
        this.samplingSurface = true;
        try {
            return this.topMaterial.sample(pPos, pHasFluid);
        } finally {
            this.samplingSurface = false;
        }
    }

    /**
     * @deprecated
     */
    @Deprecated
    public RegistryAccess registryAccess() {
        return this.registryAccess;
    }

    public RandomState randomState() {
        return this.randomState;
    }
}
