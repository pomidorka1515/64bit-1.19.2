package net.minecraft.core;

import net.minecraft.world.phys.SectorVec3;

public interface Position {
    SectorVec3 exactPosition();

    double y();
}
