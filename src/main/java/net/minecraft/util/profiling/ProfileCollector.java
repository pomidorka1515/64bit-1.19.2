package net.minecraft.util.profiling;

import net.minecraft.util.profiling.metrics.MetricCategory;

import org.apache.commons.lang3.tuple.Pair;

import java.util.Set;

import javax.annotation.Nullable;

public interface ProfileCollector extends ProfilerFiller {
    ProfileResults getResults();

    @Nullable
    ActiveProfiler.PathEntry getEntry(String pEntryId);

    Set<Pair<String, MetricCategory>> getChartedPaths();
}
