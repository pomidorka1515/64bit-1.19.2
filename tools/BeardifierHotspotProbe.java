package net.minecraft.world.level.levelgen;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.SharedConstants;
import net.minecraft.client.renderer.ClientHotspotPerformanceProbe;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pools.JigsawJunction;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;

/** Structure-heavy chunk density traversal, including full-width broken terrain. */
public final class BeardifierHotspotProbe {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        for (int bits : new int[] {0, 64, 160, 1024}) {
            Int1088 base = bits == 0 ? Int1088.ZERO : Int1088.ONE.shiftLeftSaturated(bits);
            ObjectArrayList<Beardifier.Rigid> pieces = new ObjectArrayList<>();
            ObjectArrayList<JigsawJunction> junctions = new ObjectArrayList<>();
            for (int i = 0; i < 16; ++i) {
                Int1088 p = base.addSaturated(i - 8);
                pieces.add(new Beardifier.Rigid(new BoundingBox(p, 40, p, p.addSaturated(8), 80, p.addSaturated(8)), TerrainAdjustment.values()[i & 3], 2));
                junctions.add(new JigsawJunction(p, 64, p, 0, StructureTemplatePool.Projection.RIGID));
            }
            Beardifier beardifier = new Beardifier(pieces.iterator(), junctions.iterator());
            DensityFunction.SinglePointContext[] contexts = new DensityFunction.SinglePointContext[16 * 16 * 96];
            int index = 0;
            for (int x = 0; x < 16; ++x)
                for (int z = 0; z < 16; ++z)
                    for (int y = 0; y < 96; ++y) contexts[index++] = new DensityFunction.SinglePointContext(base.addSaturated(x), y, base.addSaturated(z));
            ClientHotspotPerformanceProbe.measure(
                    "beardifier bits=" + bits,
                    contexts.length,
                    () -> {
                        double sum = 0;
                        for (var context : contexts) sum += beardifier.compute(context);
                        return Double.doubleToRawLongBits(sum);
                    });
            double checksum = 0;
            long fingerprint = 1;
            for (var context : contexts) {
                double value = beardifier.compute(context);
                checksum += value;
                fingerprint = fingerprint * 31 + Double.doubleToRawLongBits(value);
            }
            Bootstrap.realStdoutPrintln("checksum bits=" + bits + " " + Long.toHexString(Double.doubleToRawLongBits(checksum)));
            Bootstrap.realStdoutPrintln("per-sample fingerprint bits=" + bits + " " + Long.toHexString(fingerprint));
        }
    }
}
