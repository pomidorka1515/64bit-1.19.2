package net.minecraft.world.level.levelgen.synth;

import net.minecraft.SharedConstants;
import net.minecraft.client.renderer.ClientHotspotPerformanceProbe;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;

/** Complete multi-octave terrain-noise sampling, not only the vertex hash. */
public final class NoiseSamplingHotspotProbe {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NormalNoise noise = NormalNoise.create(RandomSource.create(1234), -7, 1, 1, 1, 1);
        try (var scope = GenerationContext.open(new GeneratorConfig(GeneratorMode.PATCHED, CoordinatePrecision.PRECISE))) {
            for (int bits : new int[] {0, 160, 1024})
                for (int sign : new int[] {-1, 1}) {
                    Int1088 base = bits == 0 ? Int1088.ZERO : Int1088.ONE.shiftLeftSaturated(bits).multiplySaturated(sign);
                    Int1088[] x = new Int1088[1024], z = new Int1088[1024];
                    for (int i = 0; i < x.length; ++i) {
                        x[i] = base.addSaturated((i & 31) - 16);
                        z[i] = base.negate().addSaturated((i >>> 5) - 16);
                    }
                    int count = 4096;
                    ClientHotspotPerformanceProbe.measure(
                            "normal-noise scaled bits=" + bits + " sign=" + sign,
                            count,
                            () -> {
                                double sum = 0;
                                for (int i = 0; i < count; ++i) sum += noise.getValueScaled(x[i & 1023], 0.25, (i & 127) - 64, 0.125, z[i & 1023]);
                                if (!Double.isFinite(sum))
                                    throw new AssertionError("Non-finite noise");
                                return Double.doubleToLongBits(sum);
                            });
                    ClientHotspotPerformanceProbe.measure(
                            "normal-noise shifted bits=" + bits + " sign=" + sign,
                            count,
                            () -> {
                                double sum = 0;
                                for (int i = 0; i < count; ++i) sum += noise.getValueScaledShifted(x[i & 1023], 0.25, 0.375, (i & 127) - 64, z[i & 1023], -0.625);
                                if (!Double.isFinite(sum))
                                    throw new AssertionError("Non-finite noise");
                                return Double.doubleToLongBits(sum);
                            });
                }
        }
    }
}
