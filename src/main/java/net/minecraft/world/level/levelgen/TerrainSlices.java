package net.minecraft.world.level.levelgen;

import java.util.Arrays;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;
import net.minecraft.world.level.levelgen.synth.GenerationContext;
import net.minecraft.world.level.levelgen.synth.GeneratorConfig;

/** Two X faces, one cell of squeezed density. No vertical or horizontal world coordinate is stored in a local index. */
final class TerrainSlices {
    static final int CELL_NONE = 0, CELL_AIR = 1, CELL_STONE = 2;

    // One parked buffer per geometry; seed-bound columns are reset on owner changes.
    // nested synchronous queries borrow another, never the active job's arrays.
    private static final ThreadLocal<Buffers[]> FREE = ThreadLocal.withInitial(() -> new Buffers[6]);
    private final NoiseChunk chunk;
    private final TerrainKernel kernel;
    private final TerrainKernel.Columns columns;
    private final Field terrain, toggle, thickness, ridgeA, ridgeB, vein, veinA, veinB;
    private final Field[] fields;
    private final int width, height, stride, firstY;
    private final double[] cell;
    private final boolean column;
    private final boolean noBeardifier, noBlending, oreEnabled;
    private final Buffers buffers;
    private final int bufferSlot;
    private double oreX, oreY, oreZ;
    private BlendedNoise.Column baseColumn;
    private BlendedNoise.VerticalSamples verticalSamples;
    private GeneratorConfig verticalConfig;
    private CaveFields.Column[] leftColumns, rightColumns;
    private byte[] leftSampled, rightSampled;
    private boolean carveCell;
    private int selectedY, selectedZ;
    private boolean oreLoaded;
    private boolean airDensityPrepared;
    private int cellKind;
    private static final int PRIMARY = 1, NOODLE = 2, VEIN = 4;

    TerrainSlices(NoiseChunk chunk, TerrainKernel kernel, TerrainKernel.Columns columns) {
        this.chunk = chunk;
        this.kernel = kernel;
        this.columns = columns;
        noBeardifier = chunk.hasNoBeardifier();
        noBlending = chunk.hasNoBlending();
        oreEnabled = chunk.hasOreVeins();
        width = chunk.cellWidth;
        height = chunk.cellHeight;
        stride = chunk.cellCountY + 1;
        firstY = chunk.cellNoiseMinY * height;
        column = chunk.cellCountXZ == 1;
        int size = (chunk.cellCountXZ + 1) * stride;
        int fieldCount = kernel.caves == null ? 1 : 8;
        int cellSize = column ? 0 : width * width * height;
        bufferSlot = (column ? 3 : 0) + (kernel.caves != null ? 0 : width == 4 ? 1 : 2);
        Buffers[] free = FREE.get();
        Buffers parked = free[bufferSlot];
        free[bufferSlot] = null;
        buffers = parked != null && parked.sliceSize == size && parked.cell.length == cellSize
                ? parked : new Buffers(fieldCount, size, cellSize);
        cell = buffers.cell;
        terrain = new Field(buffers, 0);
        if (kernel.caves != null) {
            toggle = new Field(buffers, 1);
            thickness = new Field(buffers, 2);
            ridgeA = new Field(buffers, 3);
            ridgeB = new Field(buffers, 4);
            vein = new Field(buffers, 5);
            veinA = new Field(buffers, 6);
            veinB = new Field(buffers, 7);
            fields = new Field[]{terrain, toggle, thickness, ridgeA, ridgeB, vein, veinA, veinB};
            if (buffers.caves != kernel.caves || buffers.leftColumns.length != chunk.cellCountXZ + 1) {
                buffers.caves = kernel.caves;
                buffers.leftColumns = new CaveFields.Column[chunk.cellCountXZ + 1];
                buffers.rightColumns = new CaveFields.Column[buffers.leftColumns.length];
            }
            leftColumns = buffers.leftColumns;
            rightColumns = buffers.rightColumns;
            leftSampled = buffers.sampled[0];
            rightSampled = buffers.sampled[1];
        } else {
            toggle = thickness = ridgeA = ridgeB = vein = veinA = veinB = null;
            fields = new Field[]{terrain};
        }
    }

    void recycle() {
        FREE.get()[bufferSlot] = buffers;
    }

    private static final class Buffers {
        final double[][] slices;
        final double[] cell;
        final byte[][] sampled;
        final int sliceSize;
        CaveFields caves;
        CaveFields.Column[] leftColumns, rightColumns;

        Buffers(int fieldCount, int sliceSize, int cellSize) {
            this.sliceSize = sliceSize;
            this.slices = new double[fieldCount * 2][sliceSize];
            this.cell = new double[cellSize];
            this.sampled = fieldCount == 1 ? null : new byte[2][sliceSize];
        }
    }

    void fill(NoiseChunk c, boolean left, int z) {
        CaveFields caves = kernel.caves;
        Blender blender = c.getBlender();
        c.inCellY = 0;
        c.cellStartBlockY = 0;
        var config = GenerationContext.current();
        CaveFields.Column caveFaceColumn = null;
        if (caves != null) {
            CaveFields.VerticalSamples heights = caves.verticalSamples(config);
            CaveFields.Column[] face = left ? leftColumns : rightColumns;
            if (face[z] == null) face[z] = caves.new Column();
            caveFaceColumn = face[z];
            caveFaceColumn.prepare(c.latticeX(), c.latticeZ(), heights);
            Arrays.fill(left ? leftSampled : rightSampled, z * stride, (z + 1) * stride, (byte) 0);
        }
        double offset = caves == null ? 0 : columns.offset.compute(c);
        double factor = caves == null ? 0 : columns.factor.compute(c);
        double jagged = caves == null ? 0 : columns.jaggedTerm(c);
        double island = kernel.islands == null ? 0 : kernel.islands.compute(c);
        boolean prepared = BlendedNoise.usePreparedColumn(config);
        if (prepared) {
            if (baseColumn == null) baseColumn = kernel.base.new Column();
            if (verticalConfig != config) {
                verticalSamples = kernel.verticalSamples(config, c.cellNoiseMinY * height, height, stride);
                verticalConfig = config;
            }
            baseColumn.prepare(c.latticeX(), c.latticeZ(), config);
        }
        for (int i = 0; i < stride; ++i) {
            int y = (c.cellNoiseMinY + i) * height;
            c.cellStartBlockY = y;
            if (caveFaceColumn != null) caveFaceColumn.atY(y);
            int index = z * stride + i;
            double bottom = kernel.bottom(y), top = kernel.top(y);
            double value = 0;
            if (bottom != 0 && top != 0) {
                if (caves != null) {
                    double d = TerrainKernel.gradient(y) + offset + jagged;
                    double slope = TerrainKernel.scale(d == 0 ? 0 : d * factor);
                    value = Double.isNaN(slope) ? slope : caves.select(caveFaceColumn, slope + base(c, i, prepared));
                } else {
                    value = base(c, i, prepared);
                    if (kernel.islands != null) value = island + value;
                }
            }
            double density = blender.blendDensity(c, kernel.slide(value, bottom, top));
            terrain.set(left, index, density);
        }
    }

    private double base(NoiseChunk context, int layer, boolean prepared) {
        return prepared ? baseColumn.sample(verticalSamples, layer) : kernel.base.compute(context);
    }

    private void fillSecondary(boolean left, int y, int z, int requested) {
        byte[] sampled = left ? leftSampled : rightSampled;
        CaveFields.Column context = (left ? leftColumns : rightColumns)[z];
        CaveFields caves = kernel.caves;
        for (int dy = 0; dy <= 1; ++dy) {
            int index = z * stride + y + dy;
            int missing = requested & ~sampled[index];
            if (missing == 0) continue;
            int blockY = firstY + (y + dy) * height;
            context.atY(blockY);
            double rangeY = TerrainKernel.rangeY(blockY);
            boolean noodle = rangeY >= -60 && rangeY < 321;
            boolean ore = rangeY >= -60 && rangeY < 51;
            if ((missing & PRIMARY) != 0) {
                toggle.set(left, index, noodle ? caves.noodle.compute(context) : -1);
                vein.set(left, index, ore ? caves.vein.compute(context) : 0);
            }
            if ((missing & NOODLE) != 0) {
                thickness.set(left, index, noodle ? CaveFields.thickness(caves.noodleThickness.compute(context)) : 0);
                ridgeA.set(left, index, noodle ? caves.noodleA.compute(context) : 0);
                ridgeB.set(left, index, noodle ? caves.noodleB.compute(context) : 0);
            }
            if ((missing & VEIN) != 0) {
                veinA.set(left, index, ore ? caves.veinA.compute(context) : 0);
                veinB.set(left, index, ore ? caves.veinB.compute(context) : 0);
            }
            sampled[index] |= (byte) requested;
        }
    }

    private void fillSecondary(int y, int z, int requested) {
        for (int dz = 0; dz <= 1; ++dz) {
            fillSecondary(true, y, z + dz, requested);
            fillSecondary(false, y, z + dz, requested);
        }
    }

    void swap() {
        for (Field field : fields) {
            double[] old = field.left;
            field.left = field.right;
            field.right = old;
        }
        CaveFields.Column[] oldColumns = leftColumns;
        leftColumns = rightColumns;
        rightColumns = oldColumns;
        byte[] oldSampled = leftSampled;
        leftSampled = rightSampled;
        rightSampled = oldSampled;
    }

    void select(int y, int z) {
        selectedY = y;
        selectedZ = z;
        oreLoaded = false;
        airDensityPrepared = false;
        carveCell = false;
        cellKind = CELL_NONE;
        int sliceIndex = z * stride + y;
        terrain.load(sliceIndex, stride);
        if (terrain.hasNaN()) {
            // Even a zero interpolation weight multiplies its difference by
            // NaN, so one bad corner contaminates the entire cell.
            Arrays.fill(cell, Double.NaN);
            return;
        }
        int cellBottom = firstY + y * height;
        boolean aboveNoodleCeiling = kernel.caves != null && cellBottom > Math.max(51, kernel.seaLevel);
        // Point columns still consume exact densities; do not scan a whole
        // chunk's surface neighborhood for a shortcut only bulk fills can use.
        if (noBeardifier && noBlending && terrain.allAtMost(0.0D)
                && (kernel.caves == null ? kernel.islands != null || cellBottom > kernel.seaLevel
                        : aboveNoodleCeiling && (cellBottom > kernel.topTo || !column && cellBottom > chunk.fluidCeiling()))) {
            cellKind = CELL_AIR;
            return;
        }
        boolean possibleOre = oreEnabled && cellBottom <= 50 && cellBottom + height - 1 >= -60;
        if (kernel.caves != null) {
            // Match the per-block minNoodle shortcut for every interpolated
            // density, with a margin for the three lerps. The -0.1 sky test
            // alone is insufficient: squeezing can still leave noodles active.
            boolean sky = aboveNoodleCeiling
                    && terrain.allBetween(-1.0E6, -0.1)
                    && TerrainKernel.squeeze(terrain.maximum()) < kernel.caves.minNoodle - 1.0E-8;
            if (!sky) {
                fillSecondary(y, z, PRIMARY);
                toggle.load(sliceIndex, stride);
                vein.load(sliceIndex, stride);
                // Include extrapolated/non-finite toggles: the range-choice
                // branch also carves below -1000000 and for NaN.
                // The bulk path already used this disabled-range shortcut.
                // Point columns previously always interpolated the toggle;
                // use a larger margin for their possible cancellation error.
                carveCell = !toggle.allBetween(-999999, column ? -1.0E-8 : -1.0E-12);
                boolean ore = !vein.allBetween(-0.4 + 1.0E-12, 0.4 - 1.0E-12)
                        && !terrain.allBetween(-Double.MAX_VALUE, -1.0E-12);
                int requested = (carveCell ? NOODLE : 0) | (ore ? VEIN : 0);
                if (requested != 0) fillSecondary(y, z, requested);
                if (carveCell) {
                    thickness.load(sliceIndex, stride);
                    ridgeA.load(sliceIndex, stride);
                    ridgeB.load(sliceIndex, stride);
                }
                if (ore) {
                    veinA.load(sliceIndex, stride);
                    veinB.load(sliceIndex, stride);
                    oreLoaded = true;
                }
            }
        }
        if (noBeardifier && !possibleOre && !carveCell && terrain.allAbove(0.0D)) {
            cellKind = CELL_STONE;
            return;
        }
        if (column) return;
        boolean carve = carveCell;
        double minNoodle = carve ? kernel.caves.minNoodle : 0;
        int index = 0;
        for (int dy = height - 1; dy >= 0; --dy) {
            double fy = (double) dy / height;
            for (int dx = 0; dx < width; ++dx) {
                double fx = (double) dx / width;
                double front = terrain.front(fx, fy), back = terrain.back(fx, fy);
                for (int dz = 0; dz < width; ++dz) {
                    double fz = (double) dz / width;
                    double density = TerrainKernel.squeeze(Field.interpolate(fz, front, back));
                    cell[index++] = carve && !(density < minNoodle) ? carve(density, fx, fy, fz) : density;
                }
            }
        }
    }

    private double carve(double density, double x, double y, double z) {
        double t = toggle.xyz(x, y, z);
        if (t >= -1000000 && t < 0) return Math.min(density, 64);
        double size = thickness.xyz(x, y, z);
        double a = Math.abs(ridgeA.xyz(x, y, z));
        double ridge = a > kernel.caves.noodleB.maxValue() ? a : Math.max(a, Math.abs(ridgeB.xyz(x, y, z)));
        return Math.min(density, size + ridge * 1.5);
    }

    double density(int x, int y, int z) {
        double fx = (double) x / width, fy = (double) y / height, fz = (double) z / width;
        if (cellKind == CELL_AIR && !airDensityPrepared) prepareAirDensity();
        if (!column && cellKind == CELL_NONE) return cell[((height - 1 - y) * width + x) * width + z];
        double d = TerrainKernel.squeeze(terrain.xyz(fx, fy, fz));
        return !carveCell || Double.isNaN(d) || d < kernel.caves.minNoodle ? d : carve(d, fx, fy, fz);
    }

    private void prepareAirDensity() {
        airDensityPrepared = true;
        if (kernel.caves == null) return;
        fillSecondary(selectedY, selectedZ, PRIMARY);
        int index = selectedZ * stride + selectedY;
        toggle.load(index, stride);
        carveCell = !toggle.allBetween(-999999, column ? -1.0E-8 : -1.0E-12);
        if (carveCell) {
            fillSecondary(selectedY, selectedZ, NOODLE);
            thickness.load(index, stride);
            ridgeA.load(index, stride);
            ridgeB.load(index, stride);
        }
    }

    int cellKind() { return cellKind; }

    void oreX(double x) { oreX = x; }
    void oreY(double y) { oreY = y; }
    void oreZ(double z) { oreZ = z; }
    double vein() { return vein.yxz(oreX, oreY, oreZ); }
    double ridges() {
        // Structure density and aquifer pressure can make an otherwise negative
        // terrain cell solid. Preserve that consumer even when its terrain gate failed.
        if (!oreLoaded) {
            fillSecondary(selectedY, selectedZ, VEIN);
            int index = selectedZ * stride + selectedY;
            veinA.load(index, stride);
            veinB.load(index, stride);
            oreLoaded = true;
        }
        double a = Math.abs(veinA.yxz(oreX, oreY, oreZ));
        return (a > kernel.caves.veinB.maxValue() ? a : Math.max(a, Math.abs(veinB.yxz(oreX, oreY, oreZ)))) + (double) -0.08F;
    }

    private static final class Field {
        double[] left, right;
        double a, b, c, d, e, f, g, h;

        Field(Buffers buffers, int field) {
            left = buffers.slices[2 * field];
            right = buffers.slices[2 * field + 1];
        }

        void set(boolean first, int i, double value) { (first ? left : right)[i] = value; }

        void load(int i, int stride) {
            a = left[i]; b = right[i]; c = left[i + 1]; d = right[i + 1];
            i += stride;
            e = left[i]; f = right[i]; g = left[i + 1]; h = right[i + 1];
        }

        boolean allBetween(double min, double max) {
            return a >= min && a <= max && b >= min && b <= max && c >= min && c <= max && d >= min && d <= max
                    && e >= min && e <= max && f >= min && f <= max && g >= min && g <= max && h >= min && h <= max;
        }

        boolean allAtMost(double max) {
            return a <= max && b <= max && c <= max && d <= max && e <= max && f <= max && g <= max && h <= max;
        }

        boolean allAbove(double min) {
            return a > min && b > min && c > min && d > min && e > min && f > min && g > min && h > min;
        }

        boolean hasNaN() {
            return Double.isNaN(a) || Double.isNaN(b) || Double.isNaN(c) || Double.isNaN(d)
                    || Double.isNaN(e) || Double.isNaN(f) || Double.isNaN(g) || Double.isNaN(h);
        }

        double maximum() {
            return Math.max(Math.max(Math.max(a, b), Math.max(c, d)), Math.max(Math.max(e, f), Math.max(g, h)));
        }

        // The cell cache used X-Y-Z, whereas ore was sampled from the live Y-X-Z cursor.
        double front(double x, double y) { return Mth.lerp2(x, y, a, b, c, d); }
        double back(double x, double y) { return Mth.lerp2(x, y, e, f, g, h); }
        static double interpolate(double z, double front, double back) { return Mth.lerp(z, front, back); }
        double xyz(double x, double y, double z) { return interpolate(z, front(x, y), back(x, y)); }
        double yxz(double x, double y, double z) { return interpolate(z, Mth.lerp2(y, x, a, c, b, d), Mth.lerp2(y, x, e, g, f, h)); }
    }
}
