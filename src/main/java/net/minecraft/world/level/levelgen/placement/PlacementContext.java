package net.minecraft.world.level.levelgen.placement;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldGenerationContext;

import java.util.Optional;

public class PlacementContext extends WorldGenerationContext {
    private final WorldGenLevel level;
    private final ChunkGenerator generator;
    private final Optional<PlacedFeature> topFeature;

    public PlacementContext(WorldGenLevel pLevel, ChunkGenerator pGenerator, Optional<PlacedFeature> pTopFeature) {
        super(pGenerator, pLevel);
        this.level = pLevel;
        this.generator = pGenerator;
        this.topFeature = pTopFeature;
    }

    public int getHeight(Heightmap.Types p_191825_, long p_191826_, long p_191827_) {
        return this.getHeight(p_191825_, Int1088.fromLong(p_191826_), Int1088.fromLong(p_191827_));
    }

    public int getHeight(Heightmap.Types type, Int1088 x, Int1088 z) {
        return this.level.getHeight(type, x, z);
    }

    public CarvingMask getCarvingMask(ChunkPos p_191822_, GenerationStep.Carving p_191823_) {
        return ((ProtoChunk) this.level.getChunk(p_191822_.x(), p_191822_.z())).getOrCreateCarvingMask(p_191823_);
    }

    public BlockState getBlockState(BlockPos p_191829_) {
        return this.level.getBlockState(p_191829_);
    }

    public int getMinBuildHeight() {
        return this.level.getMinBuildHeight();
    }

    public WorldGenLevel getLevel() {
        return this.level;
    }

    public Optional<PlacedFeature> topFeature() {
        return this.topFeature;
    }

    public ChunkGenerator generator() {
        return this.generator;
    }
}
