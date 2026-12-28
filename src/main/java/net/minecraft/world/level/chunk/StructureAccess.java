package net.minecraft.world.level.chunk;

import it.unimi.dsi.fastutil.objects.ObjectSet;

import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;

import java.util.Map;

import javax.annotation.Nullable;

public interface StructureAccess {
    @Nullable
    StructureStart getStartForStructure(Structure pStructure);

    void setStartForStructure(Structure pStructure, StructureStart pStructureStart);

    ObjectSet<ChunkPos> getReferencesForStructure(Structure pStructure);

    void addReferenceForStructure(Structure pStructure, ChunkPos pReference);

    Map<Structure, ObjectSet<ChunkPos>> getAllReferences();

    void setAllReferences(Map<Structure, ObjectSet<ChunkPos>> pStructureReferencesMap);
}
