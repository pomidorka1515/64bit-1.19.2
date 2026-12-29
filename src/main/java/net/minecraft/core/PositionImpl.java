package net.minecraft.core;

import net.minecraft.world.phys.SectorVec3;

public class PositionImpl implements Position {
    public SectorVec3 exactPosition() {
        return SectorVec3.fromApproximate(this.x, this.y, this.z);
    }

    protected final double x;
    protected final double y;
    protected final double z;

    public PositionImpl(double pX, double pY, double pZ) {
        this.x = pX;
        this.y = pY;
        this.z = pZ;
    }

    public double y() {
        return this.y;
    }
}
