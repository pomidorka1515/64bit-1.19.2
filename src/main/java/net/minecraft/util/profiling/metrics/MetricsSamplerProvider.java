package net.minecraft.util.profiling.metrics;

import net.minecraft.util.profiling.ProfileCollector;

import java.util.Set;
import java.util.function.Supplier;

public interface MetricsSamplerProvider {
    Set<MetricSampler> samplers(Supplier<ProfileCollector> pProfiles);
}
