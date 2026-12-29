package net.minecraft.world.level.biome;

import com.mojang.datafixers.util.Pair;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.SharedConstants;
import net.minecraft.client.renderer.HotspotMeasurement;
import net.minecraft.server.Bootstrap;

/** Real overworld parameter tree, with preallocated targets to isolate search cost. */
public final class ClimateSearchPerformanceProbe {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        List<Pair<Climate.ParameterPoint, Integer>> entries = new ArrayList<>();
        new OverworldBiomeBuilder().addBiomes(pair -> entries.add(Pair.of(pair.getFirst(), entries.size())));
        Climate.ParameterList<Integer> parameters = new Climate.ParameterList<>(entries);
        Random random = new Random(1234);
        for (boolean coherent : new boolean[] {true, false}) {
            Climate.TargetPoint[] targets = new Climate.TargetPoint[4096];
            for (int i = 0; i < targets.length; ++i) {
                if (coherent) {
                    float t = (float) Math.sin(i * 0.007);
                    targets[i] = Climate.target(t, t * 0.7F, t * 0.8F, -t * 0.9F, (i & 63) / 32.0F - 1, -t);
                } else {
                    targets[i] = Climate.target(random.nextFloat() * 2 - 1, random.nextFloat() * 2 - 1,
                            random.nextFloat() * 2 - 1, random.nextFloat() * 2 - 1,
                            random.nextFloat() * 2 - 1, random.nextFloat() * 2 - 1);
                }
            }
            HotspotMeasurement.measure("climate coherent=" + coherent, () -> {
                long checksum = 0;
                for (int i = 0; i < HotspotMeasurement.OPERATIONS; ++i) checksum += parameters.findValue(targets[i & 4095]);
                return checksum;
            });
        }
    }
}
