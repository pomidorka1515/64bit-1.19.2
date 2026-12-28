package net.minecraft.world.level.levelgen.structure;

import net.minecraft.core.Int1088;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;

import java.util.Optional;

public abstract class SinglePieceStructure extends Structure {
    private final SinglePieceStructure.PieceConstructor constructor;
    private int width;
    private int depth;

    protected SinglePieceStructure(SinglePieceStructure.PieceConstructor pConstructor, int pWidth, int pDepth, Structure.StructureSettings pSettings) {
        super(pSettings);
        this.constructor = pConstructor;
        this.width = pWidth;
        this.depth = pDepth;
    }

    public Optional<Structure.GenerationStub> findGenerationPoint(Structure.GenerationContext pContext) {
        return getLowestY(pContext, this.width, this.depth) < pContext.chunkGenerator().getSeaLevel()
                ? Optional.empty()
                : onTopOfChunkCenter(
                        pContext,
                        Heightmap.Types.WORLD_SURFACE_WG,
                        p_226545_ -> {
                            this.generatePieces(p_226545_, pContext);
                        });
    }

    private void generatePieces(StructurePiecesBuilder pBuilder, Structure.GenerationContext pContext) {
        ChunkPos chunkpos = pContext.chunkPos();
        pBuilder.addPiece(this.constructor.construct(pContext.random(), chunkpos.getMinBlockX(), chunkpos.getMinBlockZ()));
    }

    @FunctionalInterface
    protected interface PieceConstructor {
        StructurePiece construct(WorldgenRandom p_226550_, Int1088 p_226551_, Int1088 p_226552_);
    }
}
