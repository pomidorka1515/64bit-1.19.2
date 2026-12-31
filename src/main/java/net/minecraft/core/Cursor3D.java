package net.minecraft.core;

import java.util.Arrays;
import java.util.Objects;

public class Cursor3D {
    public static final int TYPE_INSIDE = 0;
    public static final int TYPE_FACE = 1;
    public static final int TYPE_EDGE = 2;
    public static final int TYPE_CORNER = 3;
    private Int1088 originX;
    private int originY;
    private Int1088 originZ;
    private Int1088 endX;
    private int endY;
    private Int1088 endZ;
    private long narrowX, narrowZ;
    private long[] x;
    private int y;
    private long[] z;
    private boolean started;
    private boolean done;
    private long spanX, spanZ;
    private long offsetX, offsetZ;
    private boolean narrow;

    public Cursor3D(long pOriginX, int pOriginY, long pOriginZ, long pEndX, int pEndY, long pEndZ) {
        this(Int1088.fromLong(pOriginX), pOriginY, Int1088.fromLong(pOriginZ), Int1088.fromLong(pEndX), pEndY, Int1088.fromLong(pEndZ));
    }

    public Cursor3D(Int1088 pOriginX, int pOriginY, Int1088 pOriginZ, Int1088 pEndX, int pEndY, Int1088 pEndZ) {
        this.reset(pOriginX, pOriginY, pOriginZ, pEndX, pEndY, pEndZ);
    }

    public void reset(Int1088 pOriginX, int pOriginY, Int1088 pOriginZ, Int1088 pEndX, int pEndY, Int1088 pEndZ) {
        this.originX = pOriginX;
        this.originY = this.y = pOriginY;
        this.originZ = pOriginZ;
        this.endX = pEndX;
        this.endY = pEndY;
        this.endZ = pEndZ;
        this.narrow = pOriginX.fitsLong() && pEndX.fitsLong() && pOriginZ.fitsLong() && pEndZ.fitsLong();
        if (this.narrow) {
            this.narrowX = pOriginX.lowLimb();
            this.narrowZ = pOriginZ.lowLimb();
        } else {
            // Reuse storage across resets; ordinary-coordinate cursors need no
            // limb arrays, and span checks never need a subtraction buffer.
            if (this.x == null) {
                this.x = new long[Int1088.LIMBS];
                this.z = new long[Int1088.LIMBS];
            }
            pOriginX.copyFixed(this.x, 0);
            pOriginZ.copyFixed(this.z, 0);
            this.spanX = localSpan(pOriginX, pEndX);
            this.spanZ = localSpan(pOriginZ, pEndZ);
        }
        this.offsetX = this.offsetZ = 0;
        this.started = false;
        this.done = pEndX.compareTo(pOriginX) < 0 || pEndY < pOriginY || pEndZ.compareTo(pOriginZ) < 0;
    }

    public boolean advance() {
        return this.narrow ? this.advanceNarrow() : this.advanceWide();
    }

    private boolean advanceWide() {
        if (this.done) {
            return false;
        }
        if (!this.started) {
            this.started = true;
        } else if (!atEndX()) {
            increment(this.x);
            if (this.spanX >= 0) ++this.offsetX;
        } else if (this.y < this.endY) {
            this.originX.copyFixed(this.x, 0);
            this.offsetX = 0;
            ++this.y;
        } else if (!atEndZ()) {
            this.originX.copyFixed(this.x, 0);
            this.offsetX = 0;
            this.y = this.originY;
            increment(this.z);
            if (this.spanZ >= 0) ++this.offsetZ;
        } else {
            this.done = true;
            return false;
        }
        return true;
    }

    private boolean advanceNarrow() {
        if (this.done) return false;
        if (!this.started) {
            this.started = true;
        } else if (this.narrowX != this.endX.lowLimb()) {
            ++this.narrowX;
        } else if (this.y < this.endY) {
            this.narrowX = this.originX.lowLimb();
            this.offsetX = 0;
            ++this.y;
        } else if (this.narrowZ != this.endZ.lowLimb()) {
            this.narrowX = this.originX.lowLimb();
            this.offsetX = 0;
            this.y = this.originY;
            ++this.narrowZ;
        } else {
            this.done = true;
            return false;
        }
        return true;
    }

    public Int1088 nextX() {
        return this.narrow ? Int1088.fromLong(this.narrowX) : Int1088.fromFixedLimbs(this.x);
    }

    public long nextXLimb(int index) {
        Objects.checkIndex(index, Int1088.LIMBS);
        return this.narrow ? (index == 0 ? this.narrowX : this.narrowX >> 63) : this.x[index];
    }

    public int nextY() {
        return this.y;
    }

    public Int1088 nextZ() {
        return this.narrow ? Int1088.fromLong(this.narrowZ) : Int1088.fromFixedLimbs(this.z);
    }

    public long nextZLimb(int index) {
        Objects.checkIndex(index, Int1088.LIMBS);
        return this.narrow ? (index == 0 ? this.narrowZ : this.narrowZ >> 63) : this.z[index];
    }

    /** Copies the full address into a reusable block iterator cursor. */
    void copyPosition(long[] x, long[] z) {
        if (this.narrow) {
            Arrays.fill(x, this.narrowX >> 63);
            Arrays.fill(z, this.narrowZ >> 63);
            x[0] = this.narrowX;
            z[0] = this.narrowZ;
        } else {
            System.arraycopy(this.x, 0, x, 0, Int1088.LIMBS);
            System.arraycopy(this.z, 0, z, 0, Int1088.LIMBS);
        }
    }

    // A negative sentinel selects endpoint-checked limb carry for spans larger
    // than a signed long. Bounded offsets never overflow, even at Long.MAX_VALUE.
    private static long localSpan(Int1088 origin, Int1088 end) {
        long low = end.lowLimb() - origin.lowLimb();
        if (low < 0) return -1;
        long borrow = Long.compareUnsigned(end.lowLimb(), origin.lowLimb()) < 0 ? 1L : 0L;
        return end.hasLocalDifference(origin, low, borrow) ? low : -1;
    }

    private boolean atEndX() {
        return this.spanX >= 0 ? this.offsetX == this.spanX : equals(this.x, this.endX);
    }

    private boolean atEndZ() {
        return this.spanZ >= 0 ? this.offsetZ == this.spanZ : equals(this.z, this.endZ);
    }

    private static boolean equals(long[] words, Int1088 value) {
        for (int i = 0; i < Int1088.LIMBS; ++i) if (words[i] != value.limb(i)) return false;
        return true;
    }

    private static void increment(long[] words) {
        for (int i = 0; i < words.length; ++i) if (++words[i] != 0) break;
    }

    public int getNextType() {
        int type = 0;
        if (this.narrow) {
            if (this.narrowX == this.originX.lowLimb() || this.narrowX == this.endX.lowLimb()) ++type;
            if (this.y == this.originY || this.y == this.endY) ++type;
            if (this.narrowZ == this.originZ.lowLimb() || this.narrowZ == this.endZ.lowLimb()) ++type;
            return type;
        }
        if ((this.spanX >= 0 ? this.offsetX == 0 : equals(this.x, this.originX)) || atEndX()) ++type;
        if (this.y == this.originY || this.y == this.endY) ++type;
        if ((this.spanZ >= 0 ? this.offsetZ == 0 : equals(this.z, this.originZ)) || atEndZ()) ++type;
        return type;
    }
}
