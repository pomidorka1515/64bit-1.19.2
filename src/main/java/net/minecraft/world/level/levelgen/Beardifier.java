package net.minecraft.world.level.levelgen;

import com.google.common.annotations.VisibleForTesting;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectList;
import it.unimi.dsi.fastutil.objects.ObjectListIterator;

import net.minecraft.Util;
import net.minecraft.core.Int1088;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pools.JigsawJunction;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;

public class Beardifier implements DensityFunctions.BeardifierOrMarker {
    public static final int BEARD_KERNEL_RADIUS = 12;
    private static final int BEARD_KERNEL_SIZE = 24;
    private static final float[] BEARD_KERNEL =
            Util.make(
                    new float[13824],
                    p_158082_ -> {
                        for (int i = 0; i < 24; ++i) {
                            for (int j = 0; j < 24; ++j) {
                                for (int k = 0; k < 24; ++k) {
                                    p_158082_[i * 24 * 24 + j * 24 + k] = (float) computeBeardContribution(j - 12, k - 12, i - 12);
                                }
                            }
                        }
                    });
    private final Rigid[] pieces;
    private final JigsawJunction[] junctions;
    // Chunk-owned horizontal working set. Density filling visits the same X/Z
    // at many heights; structure distances do not depend on Y.
    private final double[] pieceX, pieceZ, junctionX, junctionZ;
    private final long[] lastX = new long[Int1088.LIMBS], lastZ = new long[Int1088.LIMBS];
    private int lastXLength, lastZLength;

    public static Beardifier forStructuresInChunk(StructureManager pStructureManager, ChunkPos pChunkPos) {
        Int1088 i = pChunkPos.getMinBlockX();
        Int1088 j = pChunkPos.getMinBlockZ();
        ObjectList<Beardifier.Rigid> objectlist = new ObjectArrayList<>(10);
        ObjectList<JigsawJunction> objectlist1 = new ObjectArrayList<>(32);
        pStructureManager
                .startsForStructure(
                        pChunkPos,
                        p_223941_ -> {
                            return p_223941_.terrainAdaptation() != TerrainAdjustment.NONE;
                        })
                .forEach(p_223936_ -> {
                    TerrainAdjustment terrainadjustment = p_223936_.getStructure().terrainAdaptation();

                    for (StructurePiece structurepiece : p_223936_.getPieces()) {
                        if (structurepiece.isCloseToChunk(pChunkPos, 12)) {
                            if (structurepiece instanceof PoolElementStructurePiece) {
                                PoolElementStructurePiece poolelementstructurepiece = (PoolElementStructurePiece) structurepiece;
                                StructureTemplatePool.Projection structuretemplatepool$projection = poolelementstructurepiece.getElement().getProjection();
                                if (structuretemplatepool$projection == StructureTemplatePool.Projection.RIGID) {
                                    objectlist.add(new Beardifier.Rigid(poolelementstructurepiece.getBoundingBox(), terrainadjustment, poolelementstructurepiece.getGroundLevelDelta()));
                                }

                                for (JigsawJunction jigsawjunction : poolelementstructurepiece.getJunctions()) {
                                    Int1088 k = jigsawjunction.getSourceX();
                                    Int1088 l = jigsawjunction.getSourceZ();
                                    if (k.compareTo(WorldBounds.subtractBlockOffset(i, 12L)) > 0
                                            && l.compareTo(WorldBounds.subtractBlockOffset(j, 12L)) > 0
                                            && k.compareTo(WorldBounds.addBlockOffset(i, 27L)) < 0
                                            && l.compareTo(WorldBounds.addBlockOffset(j, 27L)) < 0) {
                                        objectlist1.add(jigsawjunction);
                                    }
                                }
                            } else {
                                objectlist.add(new Beardifier.Rigid(structurepiece.getBoundingBox(), terrainadjustment, 0));
                            }
                        }
                    }
                });
        return new Beardifier(objectlist.iterator(), objectlist1.iterator());
    }

    @VisibleForTesting
    public Beardifier(ObjectListIterator<Beardifier.Rigid> pPieceIterator, ObjectListIterator<JigsawJunction> pJunctionIterator) {
        ObjectArrayList<Rigid> pieces = new ObjectArrayList<>();
        ObjectArrayList<JigsawJunction> junctions = new ObjectArrayList<>();
        while (pPieceIterator.hasNext()) pieces.add(pPieceIterator.next());
        while (pJunctionIterator.hasNext()) junctions.add(pJunctionIterator.next());
        pPieceIterator.back(Integer.MAX_VALUE);
        pJunctionIterator.back(Integer.MAX_VALUE);
        this.pieces = pieces.toArray(new Rigid[0]);
        this.junctions = junctions.toArray(new JigsawJunction[0]);
        this.pieceX = new double[this.pieces.length];
        this.pieceZ = new double[this.pieces.length];
        this.junctionX = new double[this.junctions.length];
        this.junctionZ = new double[this.junctions.length];
    }

    public double compute(DensityFunction.FunctionContext pContext) {
        if (this.pieces.length == 0 && this.junctions.length == 0) return 0.0D;
        updateHorizontal(pContext, true);
        updateHorizontal(pContext, false);
        int j = pContext.blockY();

        double d0;
        double d1;
        int pieceIndex = 0;
        for (d0 = 0.0D; pieceIndex < this.pieces.length; d0 += d1, ++pieceIndex) {
            Beardifier.Rigid beardifier$rigid = this.pieces[pieceIndex];
            BoundingBox boundingbox = beardifier$rigid.box();
            int l = beardifier$rigid.groundLevelDelta();
            double i1 = this.pieceX[pieceIndex];
            double j1 = this.pieceZ[pieceIndex];
            int k1 = boundingbox.minY() + l;
            int l1 = j - k1;
            int i3;
            switch (beardifier$rigid.terrainAdjustment()) {
                case NONE:
                    i3 = 0;
                    break;
                case BURY:
                case BEARD_THIN:
                    i3 = l1;
                    break;
                case BEARD_BOX:
                    i3 = Math.max(0, Math.max(k1 - j, j - boundingbox.maxY()));
                    break;
                default:
                    throw new IncompatibleClassChangeError();
            }

            int i2 = i3;
            switch (beardifier$rigid.terrainAdjustment()) {
                case NONE:
                    d1 = 0.0D;
                    break;
                case BURY:
                    d1 = getBuryContribution(i1, i2, j1);
                    break;
                case BEARD_THIN:
                case BEARD_BOX:
                    d1 = getBeardContribution(i1, i2, j1, l1) * 0.8D;
                    break;
                default:
                    throw new IncompatibleClassChangeError();
            }
        }

        for (int index = 0; index < this.junctions.length; ++index) {
            JigsawJunction jigsawjunction = this.junctions[index];
            double j2 = this.junctionX[index];
            int k2 = j - jigsawjunction.getSourceGroundY();
            double l2 = this.junctionZ[index];
            d0 += getBeardContribution(j2, k2, l2, k2) * 0.4D;
        }

        return d0;
    }

    boolean isEmpty() {
        return this.pieces.length == 0 && this.junctions.length == 0;
    }

    private void updateHorizontal(DensityFunction.FunctionContext context, boolean x) {
        long[] words = x ? this.lastX : this.lastZ;
        int length = x ? context.blockXLimbCount() : context.blockZLimbCount();
        boolean changed = length != (x ? this.lastXLength : this.lastZLength);
        for (int i = 0; i < length; ++i) {
            long word = x ? context.blockXLimb(i) : context.blockZLimb(i);
            changed |= words[i] != word;
            words[i] = word;
        }
        if (!changed) return;
        if (x) this.lastXLength = length;
        else this.lastZLength = length;
        double[] distances = x ? this.pieceX : this.pieceZ;
        for (int i = 0; i < this.pieces.length; ++i) {
            BoundingBox box = this.pieces[i].box();
            distances[i] = Math.max(0.0D, Math.max(-difference(words, length, x ? box.minX() : box.minZ()), difference(words, length, x ? box.maxX() : box.maxZ())));
        }
        distances = x ? this.junctionX : this.junctionZ;
        for (int i = 0; i < this.junctions.length; ++i) {
            JigsawJunction junction = this.junctions[i];
            distances[i] = difference(words, length, x ? junction.getSourceX() : junction.getSourceZ());
        }
    }

    /** Exact local subtraction; remote differences saturate without aliasing a limb. */
    @VisibleForTesting
    static double difference(long[] words, int length, Int1088 value) {
        if (length == 1 && value.fitsLong()) {
            long a = words[0], b = value.lowLimb(), result = a - b;
            if (((a ^ b) & (a ^ result)) < 0L) return a < 0L ? -Double.MAX_VALUE : Double.MAX_VALUE;
            return (double) result;
        }
        long low = 0L, borrow = 0L, sign = 0L, top = 0L;
        boolean fits = true;
        int count = Math.min(Int1088.LIMBS, Math.max(length, value.limbCount()) + 1);
        long sourceTop = words[length - 1] >> 63;
        for (int index = 0; index < count; ++index) {
            long a = index < length ? words[index] : sourceTop;
            long b = value.limb(index);
            long first = a - b;
            long result = first - borrow;
            borrow = (Long.compareUnsigned(a, b) < 0 || borrow != 0 && first == 0L) ? 1L : 0L;
            if (index == 0) {
                low = result;
                sign = result >> 63;
            } else if (result != sign) fits = false;
            top = result;
        }
        if (((sourceTop ^ value.limb(Int1088.LIMBS - 1)) & (sourceTop ^ top)) < 0L) return sourceTop < 0L ? -Double.MAX_VALUE : Double.MAX_VALUE;
        return fits ? (double) low : top < 0L ? -Double.MAX_VALUE : Double.MAX_VALUE;
    }

    public double minValue() {
        return Double.NEGATIVE_INFINITY;
    }

    public double maxValue() {
        return Double.POSITIVE_INFINITY;
    }

    private static double getBuryContribution(double pX, int pY, double pZ) {
        double d0 = Mth.length(pX, (double) pY / 2.0D, pZ);
        return Mth.clampedMap(d0, 0.0D, 6.0D, 1.0D, 0.0D);
    }

    private static double getBeardContribution(double p_223926_, int p_223927_, double p_223928_, int p_223929_) {
        double i = p_223926_ + 12.0D;
        int j = p_223927_ + 12;
        double k = p_223928_ + 12.0D;
        if (isInKernelRange(i) && isInKernelRange(j) && isInKernelRange(k)) {
            double d0 = (double) p_223929_ + 0.5D;
            double d1 = Mth.lengthSquared(p_223926_, d0, p_223928_);
            double d2 = -d0 * Mth.fastInvSqrt(d1 / 2.0D) / 2.0D;
            return d2 * (double) BEARD_KERNEL[(int) (k * 24.0D * 24.0D + i * 24.0D + j)];
        } else {
            return 0.0D;
        }
    }

    private static boolean isInKernelRange(double p_223920_) {
        return p_223920_ >= 0 && p_223920_ < 24;
    }

    private static double computeBeardContribution(int pX, int pY, int pZ) {
        return computeBeardContribution(pX, (double) pY + 0.5D, pZ);
    }

    private static double computeBeardContribution(int p_223922_, double p_223923_, int p_223924_) {
        double d0 = Mth.lengthSquared((double) p_223922_, p_223923_, (double) p_223924_);
        return Math.pow(Math.E, -d0 / 16.0D);
    }

    @VisibleForTesting
    public static record Rigid(BoundingBox box, TerrainAdjustment terrainAdjustment, int groundLevelDelta) {}
}
