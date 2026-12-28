package net.minecraft.world.level.biome;

import com.google.common.hash.Hashing;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Int1088;
import net.minecraft.core.Int1088Math;
import net.minecraft.core.Int1088Scratch;
import net.minecraft.core.QuartPos;
import net.minecraft.util.LinearCongruentialGenerator;
import net.minecraft.util.Mth;

public class BiomeManager {
    public static final int CHUNK_CENTER_QUART = QuartPos.fromBlock(8);
    private static final int ZOOM_BITS = 2;
    private static final int ZOOM = 4;
    private static final int ZOOM_MASK = 3;
    private final BiomeManager.NoiseBiomeSource noiseBiomeSource;
    private final long biomeZoomSeed;
    private static final long[] MINUS_TWO = {-2L};
    private static final long[] PLUS_ONE = {1L};
    private static final ThreadLocal<AxisCache[]> WIDE_AXES = ThreadLocal.withInitial(() -> new AxisCache[] {new AxisCache(), new AxisCache()});
    private static final ThreadLocal<ZoomCache> ZOOM_CACHE = ThreadLocal.withInitial(ZoomCache::new);

    public BiomeManager(BiomeManager.NoiseBiomeSource pNoiseBiomeSource, long pBiomeZoomSeed) {
        this.noiseBiomeSource = pNoiseBiomeSource;
        this.biomeZoomSeed = pBiomeZoomSeed;
    }

    public static long obfuscateSeed(long pSeed) {
        return Hashing.sha256().hashLong(pSeed).asLong();
    }

    public BiomeManager withDifferentSource(BiomeManager.NoiseBiomeSource pNewSource) {
        return new BiomeManager(pNewSource, this.biomeZoomSeed);
    }

    public Holder<Biome> getBiome(BlockPos pPos) {
        try (Int1088Scratch xs = Int1088Scratch.acquire();
                Int1088Scratch zs = Int1088Scratch.acquire();
                Int1088Scratch nxs = Int1088Scratch.acquire();
                Int1088Scratch nzs = Int1088Scratch.acquire()) {
            return this.getBiome(pPos, xs.limbs(), zs.limbs(), nxs.limbs(), nzs.limbs());
        }
    }

    private Holder<Biome> getBiome(BlockPos pPos, long[] x, long[] z, long[] nx, long[] nz) {
        if (pPos.xLimbCount() > 1 || pPos.zLimbCount() > 1) {
            return getBiomeWide(pPos, x, z, nx, nz);
        }
        for (int word = 0; word < pPos.xLimbCount(); ++word) nx[word] = pPos.xLimb(word);
        for (int word = 0; word < pPos.zLimbCount(); ++word) nz[word] = pPos.zLimb(word);
        int xl = Int1088Math.addSaturated(nx, 0, pPos.xLimbCount(), MINUS_TWO, 0, 1, x, 0);
        int zl = Int1088Math.addSaturated(nz, 0, pPos.zLimbCount(), MINUS_TWO, 0, 1, z, 0);
        int j = pPos.getY() - 2;
        double d0 = (double) (x[0] & 3) / 4.0D;
        double d2 = (double) (z[0] & 3) / 4.0D;
        xl = Int1088Math.shiftRight(x, 0, xl, 2, x, 0);
        zl = Int1088Math.shiftRight(z, 0, zl, 2, z, 0);
        // The eight corners use only two coordinates on each horizontal axis.
        // In particular, do not re-hash every upper limb four times per corner.
        int nxl = Int1088Math.addSaturated(x, 0, xl, PLUS_ONE, 0, 1, nx, 0);
        int nzl = Int1088Math.addSaturated(z, 0, zl, PLUS_ONE, 0, 1, nz, 0);
        long seedX = net.minecraft.world.level.levelgen.synth.WorldgenCoordinate.seedCoordinate(x, 0, xl);
        long seedNextX = adjacentSeed(x, nx, nxl, seedX);
        long seedZ = net.minecraft.world.level.levelgen.synth.WorldgenCoordinate.seedCoordinate(z, 0, zl);
        long seedNextZ = adjacentSeed(z, nz, nzl, seedZ);
        return chooseBiome(j, x, xl, z, zl, nx, nxl, nz, nzl, d0, d2, seedX, seedNextX, seedZ, seedNextZ);
    }

    private Holder<Biome> getBiomeWide(BlockPos pos, long[] x, long[] z, long[] nx, long[] nz) {
        AxisCache[] caches = WIDE_AXES.get();
        AxisEntry ax = caches[0].prepare(pos, true);
        AxisEntry az = caches[1].prepare(pos, false);
        // The provider may reenter biome lookup. Lend stack scratch, never
        // cache storage, to preserve the lifetime of the borrowed views.
        System.arraycopy(ax.quart, 0, x, 0, ax.length);
        System.arraycopy(ax.next, 0, nx, 0, ax.nextLength);
        System.arraycopy(az.quart, 0, z, 0, az.length);
        System.arraycopy(az.next, 0, nz, 0, az.nextLength);
        return chooseBiome(pos.getY() - 2, x, ax.length, z, az.length, nx, ax.nextLength, nz, az.nextLength, ax.fraction, az.fraction, ax.seed, ax.nextSeed, az.seed, az.nextSeed);
    }

    private Holder<Biome> chooseBiome(int j, long[] x, int xl, long[] z, int zl, long[] nx, int nxl, long[] nz, int nzl, double d0, double d2, long seedX, long seedNextX, long seedZ, long seedNextZ) {
        int i1 = j >> 2;
        double d1 = (double) (j & 3) / 4.0D;
        int k1 = 0;
        double d3 = Double.POSITIVE_INFINITY;
        ZoomCache cache = ZOOM_CACHE.get();
        int offset = cache.prepare(this.biomeZoomSeed, seedX, seedNextX, i1, seedZ, seedNextZ);
        double[] fiddles = cache.fiddles;

        for (int l1 = 0; l1 < 8; ++l1) {
            boolean flag = (l1 & 4) == 0;
            boolean flag1 = (l1 & 2) == 0;
            boolean flag2 = (l1 & 1) == 0;
            double d4 = flag ? d0 : d0 - 1.0D;
            double d5 = flag1 ? d1 : d1 - 1.0D;
            double d6 = flag2 ? d2 : d2 - 1.0D;
            double fx = d4 + fiddles[offset++];
            double fy = d5 + fiddles[offset++];
            double fz = d6 + fiddles[offset++];
            double d7 = fz * fz + fy * fy + fx * fx;
            if (d3 > d7) {
                k1 = l1;
                d3 = d7;
            }
        }

        int i3 = (k1 & 2) == 0 ? i1 : i1 + 1;
        return this.noiseBiomeSource.getNoiseBiome((k1 & 4) == 0 ? x : nx, (k1 & 4) == 0 ? xl : nxl, i3, (k1 & 1) == 0 ? z : nz, (k1 & 1) == 0 ? zl : nzl);
    }

    /** Cache only seed-derived jitter, never provider results or borrowed coordinates. */
    private static final class ZoomCache {
        private static final int MASK = 63;
        private final long[] seeds = new long[64];
        private final long[] xs = new long[64], nextXs = new long[64];
        private final long[] zs = new long[64], nextZs = new long[64];
        private final int[] ys = new int[64];
        private final boolean[] valid = new boolean[64];
        private final double[] fiddles = new double[64 * 24];

        int prepare(long seed, long x, long nx, int y, long z, long nz) {
            int slot = (int) net.minecraft.world.level.levelgen.RandomSupport.mixStafford13(x * 31L + z * 17L + y) & MASK;
            int offset = slot * 24;
            if (valid[slot] && seeds[slot] == seed && xs[slot] == x && nextXs[slot] == nx
                    && ys[slot] == y && zs[slot] == z && nextZs[slot] == nz) return offset;
            seeds[slot] = seed;
            xs[slot] = x;
            nextXs[slot] = nx;
            ys[slot] = y;
            zs[slot] = z;
            nextZs[slot] = nz;
            valid[slot] = true;
            long startX = LinearCongruentialGenerator.next(seed, x);
            long startNextX = LinearCongruentialGenerator.next(seed, nx);
            for (int corner = 0, write = offset; corner < 8; ++corner) {
                long sx = (corner & 4) == 0 ? x : nx;
                int sy = (corner & 2) == 0 ? y : y + 1;
                long sz = (corner & 1) == 0 ? z : nz;
                long state = (corner & 4) == 0 ? startX : startNextX;
                state = LinearCongruentialGenerator.next(state, sy);
                state = LinearCongruentialGenerator.next(state, sz);
                state = LinearCongruentialGenerator.next(state, sx);
                state = LinearCongruentialGenerator.next(state, sy);
                state = LinearCongruentialGenerator.next(state, sz);
                fiddles[write++] = getFiddle(state);
                state = LinearCongruentialGenerator.next(state, seed);
                fiddles[write++] = getFiddle(state);
                state = LinearCongruentialGenerator.next(state, seed);
                fiddles[write++] = getFiddle(state);
            }
            return offset;
        }
    }

    public Holder<Biome> getNoiseBiomeAtPosition(double pX, double pY, double pZ) {
        long i = QuartPos.fromBlock(Mth.lfloor(pX));
        int j = QuartPos.fromBlock(Mth.floor(pY));
        long k = QuartPos.fromBlock(Mth.lfloor(pZ));
        return this.getNoiseBiomeAtQuart(i, j, k);
    }

    private static long adjacentSeed(long[] coordinate, long[] next, int length, long seed) {
        // No carry into the upper words, and no change in their sign-extension
        // correction: only the unhashed low word differs between these corners.
        long low = coordinate[0];
        if (low != -1L && low != Long.MAX_VALUE) return seed ^ low ^ next[0];
        return net.minecraft.world.level.levelgen.synth.WorldgenCoordinate.seedCoordinate(next, 0, length);
    }

    /** Exact horizontal transforms repeat for all heights and blocks in a column. */
    private static final class AxisCache {
        private final AxisEntry[] entries = new AxisEntry[64];

        AxisEntry prepare(BlockPos pos, boolean xAxis) {
            int count = xAxis ? pos.xLimbCount() : pos.zLimbCount();
            long low = xAxis ? pos.xLimb(0) : pos.zLimb(0);
            int slot = (int) net.minecraft.world.level.levelgen.RandomSupport.mixStafford13(low) & 63;
            AxisEntry entry = entries[slot];
            if (entry == null) entries[slot] = entry = new AxisEntry();
            boolean hit = entry.inputLength == count;
            for (int i = 0; hit && i < count; ++i) hit = entry.input[i] == (xAxis ? pos.xLimb(i) : pos.zLimb(i));
            if (hit) return entry;
            for (int i = 0; i < count; ++i) entry.input[i] = xAxis ? pos.xLimb(i) : pos.zLimb(i);
            entry.inputLength = count;
            int length = Int1088Math.addSaturated(entry.input, 0, count, MINUS_TWO, 0, 1, entry.quart, 0);
            entry.fraction = (entry.quart[0] & 3) / 4.0D;
            entry.length = Int1088Math.shiftRight(entry.quart, 0, length, 2, entry.quart, 0);
            entry.nextLength = Int1088Math.addSaturated(entry.quart, 0, entry.length, PLUS_ONE, 0, 1, entry.next, 0);
            entry.seed = net.minecraft.world.level.levelgen.synth.WorldgenCoordinate.seedCoordinate(entry.quart, 0, entry.length);
            entry.nextSeed = adjacentSeed(entry.quart, entry.next, entry.nextLength, entry.seed);
            return entry;
        }
    }

    private static final class AxisEntry {
        final long[] input = new long[Int1088.LIMBS];
        final long[] quart = new long[Int1088.LIMBS];
        final long[] next = new long[Int1088.LIMBS];
        int inputLength, length, nextLength;
        double fraction;
        long seed, nextSeed;
    }

    public Holder<Biome> getNoiseBiomeAtPosition(BlockPos pPos) {
        try (Int1088Scratch xs = Int1088Scratch.acquire();
                Int1088Scratch zs = Int1088Scratch.acquire()) {
            long[] x = xs.limbs(), z = zs.limbs();
            for (int word = 0; word < pPos.xLimbCount(); ++word) x[word] = pPos.xLimb(word);
            for (int word = 0; word < pPos.zLimbCount(); ++word) z[word] = pPos.zLimb(word);
            int xl = Int1088Math.shiftRight(x, 0, pPos.xLimbCount(), 2, x, 0);
            int zl = Int1088Math.shiftRight(z, 0, pPos.zLimbCount(), 2, z, 0);
            return this.noiseBiomeSource.getNoiseBiome(x, xl, QuartPos.fromBlock(pPos.getY()), z, zl);
        }
    }

    public Holder<Biome> getNoiseBiomeAtQuart(long pX, int pY, long pZ) {
        return this.noiseBiomeSource.getNoiseBiome(pX, pY, pZ);
    }

    public Holder<Biome> getNoiseBiomeAtQuart(Int1088 pX, int pY, Int1088 pZ) {
        return this.noiseBiomeSource.getNoiseBiome(pX, pY, pZ);
    }

    private static double getFiddle(long pSeed) {
        double d0 = (double) ((pSeed >> 24) & 1023L) / 1024.0D;
        return (d0 - 0.5D) * 0.9D;
    }

    public interface NoiseBiomeSource {
        /** Borrowed canonical limb views, valid only for this call. Never retain the arrays. */
        default Holder<Biome> getNoiseBiome(long[] x, int xl, int y, long[] z, int zl) {
            return this.getNoiseBiome(Int1088.fromLimbs(x, 0, xl), y, Int1088.fromLimbs(z, 0, zl));
        }

        default Holder<Biome> getNoiseBiome(long pX, int pY, long pZ) {
            return this.getNoiseBiome(Int1088.fromLong(pX), pY, Int1088.fromLong(pZ));
        }

        Holder<Biome> getNoiseBiome(Int1088 pX, int pY, Int1088 pZ);
    }
}
