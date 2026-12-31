package net.minecraft.client.renderer.chunk;

import net.minecraft.core.Direction;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.Set;

@OnlyIn(Dist.CLIENT)
public class VisibilitySet {
    private static final int FACINGS = Direction.values().length;
    private static final long[] FACE_CONNECTIONS = new long[1 << FACINGS];
    private long data;

    static {
        for (int mask = 0; mask < FACE_CONNECTIONS.length; ++mask) {
            long connections = 0;
            for (int face = 0; face < FACINGS; ++face) {
                if ((mask & (1 << face)) != 0) connections |= (long) mask << (face * FACINGS);
            }
            FACE_CONNECTIONS[mask] = connections;
        }
    }

    /** Adds all pairs of section faces reached by one connected component. */
    void add(int faceMask) {
        this.data |= FACE_CONNECTIONS[faceMask];
    }

    public void add(Set<Direction> pFaces) {
        for (Direction direction : pFaces) {
            for (Direction direction1 : pFaces) {
                this.set(direction, direction1, true);
            }
        }
    }

    public void set(Direction pFace, Direction pOtherFace, boolean pVisible) {
        long mask = 1L << (pFace.ordinal() + pOtherFace.ordinal() * FACINGS) | 1L << (pOtherFace.ordinal() + pFace.ordinal() * FACINGS);
        if (pVisible) this.data |= mask;
        else this.data &= ~mask;
    }

    public void setAll(boolean pVisible) {
        this.data = pVisible ? (1L << (FACINGS * FACINGS)) - 1 : 0;
    }

    public boolean visibilityBetween(Direction pFace, Direction pOtherFace) {
        return (this.data & 1L << (pFace.ordinal() + pOtherFace.ordinal() * FACINGS)) != 0;
    }

    boolean visibleFromAny(int pFaceMask, Direction pOtherFace) {
        return ((this.data >>> (pOtherFace.ordinal() * FACINGS)) & pFaceMask) != 0;
    }

    public String toString() {
        StringBuilder stringbuilder = new StringBuilder();
        stringbuilder.append(' ');

        for (Direction direction : Direction.values()) {
            stringbuilder.append(' ').append(direction.toString().toUpperCase().charAt(0));
        }

        stringbuilder.append('\n');

        for (Direction direction2 : Direction.values()) {
            stringbuilder.append(direction2.toString().toUpperCase().charAt(0));

            for (Direction direction1 : Direction.values()) {
                if (direction2 == direction1) {
                    stringbuilder.append("  ");
                } else {
                    boolean flag = this.visibilityBetween(direction2, direction1);
                    stringbuilder.append(' ').append((char) (flag ? 'Y' : 'n'));
                }
            }

            stringbuilder.append('\n');
        }

        return stringbuilder.toString();
    }
}
