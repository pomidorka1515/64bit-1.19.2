package net.minecraft.world.level.levelgen;

import java.util.Arrays;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;
import net.minecraft.world.level.levelgen.synth.GenerationContext;
import net.minecraft.world.level.levelgen.synth.GeneratorConfig;

/** Two X faces, one cell of squeezed density. No vertical or horizontal world coordinate is stored in a local index. */
final class TerrainSlices {
    // Only primitive storage survives a job. One parked buffer per geometry;
    // nested synchronous queries borrow another, never the active job's arrays.
    private static final ThreadLocal<Buffers[]> FREE = ThreadLocal.withInitial(() -> new Buffers[6]);
    private final TerrainKernel kernel;
    private final TerrainKernel.Columns columns;
    private final Field terrain, toggle, thickness, ridgeA, ridgeB, vein, veinA, veinB;
    private final Field[] fields;
    private final int width, height, stride;
    private final double[] cell;
    private final boolean column;
    private final Buffers buffers;
    private final int bufferSlot;
    private double oreX, oreY, oreZ;
    private BlendedNoise.Column baseColumn;
    private BlendedNoise.VerticalSamples verticalSamples;
    private GeneratorConfig verticalConfig;

    TerrainSlices(NoiseChunk chunk, TerrainKernel kernel, TerrainKernel.Columns columns) {
        this.kernel = kernel;
        this.columns = columns;
        width = chunk.cellWidth;
        height = chunk.cellHeight;
        stride = chunk.cellCountY + 1;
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
        final int sliceSize;

        Buffers(int fieldCount, int sliceSize, int cellSize) {
            this.sliceSize = sliceSize;
            this.slices = new double[fieldCount * 2][sliceSize];
            this.cell = new double[cellSize];
        }
    }

    void fill(NoiseChunk c, boolean left, int z) {
        CaveFields caves = kernel.caves;
        Blender blender = c.getBlender();
        c.inCellY = 0;
        c.cellStartBlockY = 0;
        double offset = caves == null ? 0 : columns.offset.compute(c);
        double factor = caves == null ? 0 : columns.factor.compute(c);
        double jagged = caves == null ? 0 : columns.jaggedTerm(c);
        double island = kernel.islands == null ? 0 : kernel.islands.compute(c);
        var config = GenerationContext.current();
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
            int index = z * stride + i;
            double bottom = kernel.bottom(y), top = kernel.top(y);
            double value = 0;
            if (bottom != 0 && top != 0) {
                if (caves != null) {
                    double d = TerrainKernel.gradient(y) + offset + jagged;
                    double slope = TerrainKernel.scale(d == 0 ? 0 : d * factor);
                    value = Double.isNaN(slope) ? slope : caves.select(c, slope + base(c, i, prepared));
                } else {
                    value = base(c, i, prepared);
                    if (kernel.islands != null) value = island + value;
                }
            }
            double density = blender.blendDensity(c, kernel.slide(value, bottom, top));
            terrain.set(left, index, density);
            // Every cell using this corner interpolates to NaN and can only
            // emit air/fluid. Neither noodle nor ore fields can affect it.
            if (caves != null && !Double.isNaN(density)) fillSecondary(caves, c, left, index, TerrainKernel.rangeY(y));
        }
    }

    private double base(NoiseChunk context, int layer, boolean prepared) {
        return prepared ? baseColumn.sample(verticalSamples, layer) : kernel.base.compute(context);
    }

    private void fillSecondary(CaveFields caves, NoiseChunk c, boolean left, int index, double y) {
        boolean noodle = y >= -60 && y < 321;
        toggle.set(left, index, noodle ? caves.noodle.compute(c) : -1);
        thickness.set(left, index, noodle ? CaveFields.thickness(caves.noodleThickness.compute(c)) : 0);
        ridgeA.set(left, index, noodle ? caves.noodleA.compute(c) : 0);
        ridgeB.set(left, index, noodle ? caves.noodleB.compute(c) : 0);
        boolean ore = y >= -60 && y < 51;
        vein.set(left, index, ore ? caves.vein.compute(c) : 0);
        veinA.set(left, index, ore ? caves.veinA.compute(c) : 0);
        veinB.set(left, index, ore ? caves.veinB.compute(c) : 0);
    }

    void swap() {
        for (Field field : fields) {
            double[] old = field.left;
            field.left = field.right;
            field.right = old;
        }
    }

    void select(int y, int z) {
        int sliceIndex = z * stride + y;
        terrain.load(sliceIndex, stride);
        if (terrain.hasNaN()) {
            // Even a zero interpolation weight multiplies its difference by
            // NaN, so one bad corner contaminates the entire cell.
            Arrays.fill(cell, Double.NaN);
            return;
        }
        for (int field = 1; field < fields.length; ++field) fields[field].load(sliceIndex, stride);
        if (column) return;
        // With all corners safely in the disabled range, every interior toggle
        // is negative too. Keep the margin so rounding cannot cross a boundary.
        boolean carve = toggle != null && !toggle.allBetween(-999999, -1.0E-12);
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
        if (!column) return cell[((height - 1 - y) * width + x) * width + z];
        double fx = (double) x / width, fy = (double) y / height, fz = (double) z / width;
        double d = TerrainKernel.squeeze(terrain.xyz(fx, fy, fz));
        return toggle == null || Double.isNaN(d) || d < kernel.caves.minNoodle ? d : carve(d, fx, fy, fz);
    }

    void oreX(double x) { oreX = x; }
    void oreY(double y) { oreY = y; }
    void oreZ(double z) { oreZ = z; }
    double vein() { return vein.yxz(oreX, oreY, oreZ); }
    double ridges() {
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

        boolean hasNaN() {
            return Double.isNaN(a) || Double.isNaN(b) || Double.isNaN(c) || Double.isNaN(d)
                    || Double.isNaN(e) || Double.isNaN(f) || Double.isNaN(g) || Double.isNaN(h);
        }

        // The cell cache used X-Y-Z, whereas ore was sampled from the live Y-X-Z cursor.
        double front(double x, double y) { return Mth.lerp2(x, y, a, b, c, d); }
        double back(double x, double y) { return Mth.lerp2(x, y, e, f, g, h); }
        static double interpolate(double z, double front, double back) { return Mth.lerp(z, front, back); }
        double xyz(double x, double y, double z) { return interpolate(z, front(x, y), back(x, y)); }
        double yxz(double x, double y, double z) { return interpolate(z, Mth.lerp2(y, x, a, c, b, d), Mth.lerp2(y, x, e, g, f, h)); }
    }
}
