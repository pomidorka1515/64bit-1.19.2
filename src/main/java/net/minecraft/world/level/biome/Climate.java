package net.minecraft.world.level.biome;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Lists;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.core.Int1088Math;
import net.minecraft.core.QuartPos;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.Mth;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;

public class Climate {
    private static final boolean DEBUG_SLOW_BIOME_SEARCH = false;
    private static final float QUANTIZATION_FACTOR = 10000.0F;
    @VisibleForTesting protected static final int PARAMETER_COUNT = 7;

    public static Climate.TargetPoint target(float pTemperature, float pHumidity, float pContinentalness, float pErosion, float pDepth, float pWeirdness) {
        return new Climate.TargetPoint(quantizeCoord(pTemperature), quantizeCoord(pHumidity), quantizeCoord(pContinentalness), quantizeCoord(pErosion), quantizeCoord(pDepth), quantizeCoord(pWeirdness));
    }

    public static Climate.ParameterPoint parameters(float pTemperature, float pHumidity, float pContinentalness, float pErosion, float pDepth, float pWeirdness, float pOffset) {
        return new Climate.ParameterPoint(
                Climate.Parameter.point(pTemperature),
                Climate.Parameter.point(pHumidity),
                Climate.Parameter.point(pContinentalness),
                Climate.Parameter.point(pErosion),
                Climate.Parameter.point(pDepth),
                Climate.Parameter.point(pWeirdness),
                quantizeCoord(pOffset));
    }

    public static Climate.ParameterPoint parameters(
            Climate.Parameter pTemperature, Climate.Parameter pHumidity, Climate.Parameter pContinentalness, Climate.Parameter pErosion, Climate.Parameter pDepth, Climate.Parameter pWeirdness, float pOffset) {
        return new Climate.ParameterPoint(pTemperature, pHumidity, pContinentalness, pErosion, pDepth, pWeirdness, quantizeCoord(pOffset));
    }

    public static long quantizeCoord(float pCoord) {
        return (long) (pCoord * 10000.0F);
    }

    public static float unquantizeCoord(long pCoord) {
        return (float) pCoord / 10000.0F;
    }

    public static Climate.Sampler empty() {
        DensityFunction densityfunction = DensityFunctions.zero();
        return new Climate.Sampler(densityfunction, densityfunction, densityfunction, densityfunction, densityfunction, densityfunction, List.of());
    }

    public static BlockPos findSpawnPosition(List<Climate.ParameterPoint> pPoints, Climate.Sampler pSampler) {
        return (new Climate.SpawnFinder(pPoints, pSampler)).result.location();
    }

    interface DistanceMetric<T> {
        long distance(Climate.RTree.Node<T> pNode, long[] pSearchedValues);
    }

    public static record Parameter(long min, long max) {
        public static final Codec<Climate.Parameter> CODEC =
                ExtraCodecs.intervalCodec(
                        Codec.floatRange(-2.0F, 2.0F),
                        "min",
                        "max",
                        (p_186833_, p_186834_) -> {
                            return p_186833_.compareTo(p_186834_) > 0
                                    ? DataResult.error("Cannon construct interval, min > max (" + p_186833_ + " > " + p_186834_ + ")")
                                    : DataResult.success(new Climate.Parameter(Climate.quantizeCoord(p_186833_), Climate.quantizeCoord(p_186834_)));
                        },
                        p_186841_ -> {
                            return Climate.unquantizeCoord(p_186841_.min());
                        },
                        p_186839_ -> {
                            return Climate.unquantizeCoord(p_186839_.max());
                        });

        public static Climate.Parameter point(float p_186821_) {
            return span(p_186821_, p_186821_);
        }

        public static Climate.Parameter span(float pMin, float pMax) {
            if (pMin > pMax) {
                throw new IllegalArgumentException("min > max: " + pMin + " " + pMax);
            } else {
                return new Climate.Parameter(Climate.quantizeCoord(pMin), Climate.quantizeCoord(pMax));
            }
        }

        public static Climate.Parameter span(Climate.Parameter pMin, Climate.Parameter pMax) {
            if (pMin.min() > pMax.max()) {
                throw new IllegalArgumentException("min > max: " + pMin + " " + pMax);
            } else {
                return new Climate.Parameter(pMin.min(), pMax.max());
            }
        }

        public String toString() {
            return this.min == this.max ? String.format(Locale.ROOT, "%d", this.min) : String.format(Locale.ROOT, "[%d-%d]", this.min, this.max);
        }

        public long distance(long p_186826_) {
            long i = p_186826_ - this.max;
            long j = this.min - p_186826_;
            return i > 0L ? i : Math.max(j, 0L);
        }

        public long distance(Climate.Parameter p_186828_) {
            long i = p_186828_.min() - this.max;
            long j = this.min - p_186828_.max();
            return i > 0L ? i : Math.max(j, 0L);
        }

        public Climate.Parameter span(@Nullable Climate.Parameter pParam) {
            return pParam == null ? this : new Climate.Parameter(Math.min(this.min, pParam.min()), Math.max(this.max, pParam.max()));
        }
    }

    public static class ParameterList<T> {
        private final List<Pair<Climate.ParameterPoint, T>> values;
        private final Climate.RTree<T> index;

        public ParameterList(List<Pair<Climate.ParameterPoint, T>> pValues) {
            this.values = pValues;
            this.index = Climate.RTree.create(pValues);
        }

        public List<Pair<Climate.ParameterPoint, T>> values() {
            return this.values;
        }

        public T findValue(Climate.TargetPoint pTargetPoint) {
            return this.findValueIndex(pTargetPoint);
        }

        @VisibleForTesting
        public T findValueBruteForce(Climate.TargetPoint pTargetPoint) {
            Iterator<Pair<Climate.ParameterPoint, T>> iterator = this.values().iterator();
            Pair<Climate.ParameterPoint, T> pair = iterator.next();
            long i = pair.getFirst().fitness(pTargetPoint);
            T t = pair.getSecond();

            while (iterator.hasNext()) {
                Pair<Climate.ParameterPoint, T> pair1 = iterator.next();
                long j = pair1.getFirst().fitness(pTargetPoint);
                if (j < i) {
                    i = j;
                    t = pair1.getSecond();
                }
            }

            return t;
        }

        public T findValueIndex(Climate.TargetPoint pTargetPoint) {
            return this.index.search(pTargetPoint);
        }

        protected T findValueIndex(Climate.TargetPoint pTargetPoint, Climate.DistanceMetric<T> pDistanceMetric) {
            return this.index.search(pTargetPoint, pDistanceMetric);
        }
    }

    public static record ParameterPoint(Climate.Parameter temperature, Climate.Parameter humidity, Climate.Parameter continentalness, Climate.Parameter erosion, Climate.Parameter depth, Climate.Parameter weirdness, long offset) {
        public static final Codec<Climate.ParameterPoint> CODEC =
                RecordCodecBuilder.create(p_186885_ -> {
                    return p_186885_
                            .group(
                                    Climate.Parameter.CODEC
                                            .fieldOf("temperature")
                                            .forGetter(p_186905_ -> {
                                                return p_186905_.temperature;
                                            }),
                                    Climate.Parameter.CODEC
                                            .fieldOf("humidity")
                                            .forGetter(p_186902_ -> {
                                                return p_186902_.humidity;
                                            }),
                                    Climate.Parameter.CODEC
                                            .fieldOf("continentalness")
                                            .forGetter(p_186897_ -> {
                                                return p_186897_.continentalness;
                                            }),
                                    Climate.Parameter.CODEC
                                            .fieldOf("erosion")
                                            .forGetter(p_186894_ -> {
                                                return p_186894_.erosion;
                                            }),
                                    Climate.Parameter.CODEC
                                            .fieldOf("depth")
                                            .forGetter(p_186891_ -> {
                                                return p_186891_.depth;
                                            }),
                                    Climate.Parameter.CODEC
                                            .fieldOf("weirdness")
                                            .forGetter(p_186888_ -> {
                                                return p_186888_.weirdness;
                                            }),
                                    Codec.floatRange(0.0F, 1.0F)
                                            .fieldOf("offset")
                                            .xmap(Climate::quantizeCoord, Climate::unquantizeCoord)
                                            .forGetter(p_186881_ -> {
                                                return p_186881_.offset;
                                            }))
                            .apply(p_186885_, Climate.ParameterPoint::new);
                });

        long fitness(Climate.TargetPoint pPoint) {
            return Mth.square(this.temperature.distance(pPoint.temperature))
                    + Mth.square(this.humidity.distance(pPoint.humidity))
                    + Mth.square(this.continentalness.distance(pPoint.continentalness))
                    + Mth.square(this.erosion.distance(pPoint.erosion))
                    + Mth.square(this.depth.distance(pPoint.depth))
                    + Mth.square(this.weirdness.distance(pPoint.weirdness))
                    + Mth.square(this.offset);
        }

        protected List<Climate.Parameter> parameterSpace() {
            return ImmutableList.of(this.temperature, this.humidity, this.continentalness, this.erosion, this.depth, this.weirdness, new Climate.Parameter(this.offset, this.offset));
        }
    }

    protected static final class RTree<T> {
        private static final int CHILDREN_PER_NODE = 10;
        // Two coordinates in this range differ by at most 1e9. Even the sum
        // of all seven squared distances then fits in a signed long.
        private static final long SAFE_COORDINATE_LIMIT = 500_000_000L;
        private final Climate.RTree.Node<T> root;
        private final long[] bounds;
        private final int[] next;
        private final Climate.RTree.Leaf<T>[] leaves;
        private final boolean bounded;
        private final ThreadLocal<SearchState<T>> lastResult = ThreadLocal.withInitial(SearchState::new);
        private final ThreadLocal<SampleScratch> searchScratch = ThreadLocal.withInitial(SampleScratch::new);

        private static final class SearchState<T> {
            Climate.RTree.Leaf<T> leaf;
            int index = -1;
        }

        private RTree(Climate.RTree.Node<T> pRoot) {
            this.root = pRoot;
            int size = countNodes(pRoot);
            this.bounds = new long[size * 14];
            this.next = new int[size];
            this.leaves = new Climate.RTree.Leaf[size];
            this.flatten(pRoot, 0);
            boolean bounded = true;
            for (long bound : this.bounds) {
                if (!safeCoordinate(bound)) {
                    bounded = false;
                    break;
                }
            }
            this.bounded = bounded;
        }

        private static int countNodes(Climate.RTree.Node<?> node) {
            int count = 1;
            if (node instanceof Climate.RTree.SubTree<?> subtree) {
                for (Climate.RTree.Node<?> child : subtree.children) count += countNodes(child);
            }
            return count;
        }

        private int flatten(Climate.RTree.Node<T> node, int index) {
            for (int axis = 0; axis < 7; ++axis) {
                this.bounds[index * 14 + axis * 2] = node.parameterSpace[axis].min;
                this.bounds[index * 14 + axis * 2 + 1] = node.parameterSpace[axis].max;
            }
            int end = index + 1;
            if (node instanceof Climate.RTree.SubTree<T> subtree) {
                for (Climate.RTree.Node<T> child : subtree.children) end = this.flatten(child, end);
            } else {
                this.leaves[index] = (Climate.RTree.Leaf<T>) node;
            }
            this.next[index] = end;
            return end;
        }

        public T search(Climate.TargetPoint target) {
            SampleScratch scratch = this.searchScratch.get().acquire();
            try {
                target.writeParameters(scratch.parameters);
                return this.search(scratch.parameters);
            } finally {
                scratch.inUse = false;
            }
        }

        private T search(long[] values) {
            if (this.leaves[0] != null) return this.leaves[0].value;
            SearchState<T> state = this.lastResult.get();
            Climate.RTree.Leaf<T> best = state.leaf;
            int bestIndex = state.index;
            boolean safe = this.isBoundedQuery(values);
            long distance = best == null ? Long.MAX_VALUE : bestIndex < 0 ? best.distance(values) : this.distance(bestIndex * 14, values, safe);
            if (safe && distance == 0) return best.value;
            // Preorder and strict comparisons preserve ties. Distant queries
            // can still overflow, so only a proven nonnegative metric can stop at zero.
            for (int index = 1; index < this.next.length;) {
                long candidate = this.distance(index * 14, values, safe);
                if (candidate < distance) {
                    Climate.RTree.Leaf<T> leaf = this.leaves[index];
                    if (leaf != null) {
                        best = leaf;
                        bestIndex = index;
                        distance = candidate;
                        if (safe && distance == 0) break;
                    }
                    ++index;
                } else {
                    index = this.next[index];
                }
            }
            state.leaf = best;
            state.index = bestIndex;
            return best.value;
        }

        private static boolean safeCoordinate(long value) {
            return value >= -SAFE_COORDINATE_LIMIT && value <= SAFE_COORDINATE_LIMIT;
        }

        private boolean isBoundedQuery(long[] values) {
            return this.bounded && safeCoordinate(values[0]) && safeCoordinate(values[1]) && safeCoordinate(values[2])
                    && safeCoordinate(values[3]) && safeCoordinate(values[4]) && safeCoordinate(values[5]) && safeCoordinate(values[6]);
        }

        private long distance(int offset, long[] values, boolean safe) {
            long[] b = this.bounds;
            long d0 = intervalDistance(values[0], b[offset], b[offset + 1]);
            long d1 = intervalDistance(values[1], b[offset + 2], b[offset + 3]);
            long d2 = intervalDistance(values[2], b[offset + 4], b[offset + 5]);
            long d3 = intervalDistance(values[3], b[offset + 6], b[offset + 7]);
            long d4 = intervalDistance(values[4], b[offset + 8], b[offset + 9]);
            long d5 = intervalDistance(values[5], b[offset + 10], b[offset + 11]);
            long d6 = intervalDistance(values[6], b[offset + 12], b[offset + 13]);
            if (safe) return d0 * d0 + d1 * d1 + d2 * d2 + d3 * d3 + d4 * d4 + d5 * d5 + d6 * d6;
            return Mth.square(d0) + Mth.square(d1) + Mth.square(d2) + Mth.square(d3) + Mth.square(d4) + Mth.square(d5) + Mth.square(d6);
        }

        private static long intervalDistance(long value, long min, long max) {
            long above = value - max;
            return above > 0L ? above : Math.max(min - value, 0L);
        }

        public static <T> Climate.RTree<T> create(List<Pair<Climate.ParameterPoint, T>> pNodes) {
            if (pNodes.isEmpty()) {
                throw new IllegalArgumentException("Need at least one value to build the search tree.");
            } else {
                int i = pNodes.get(0).getFirst().parameterSpace().size();
                if (i != 7) {
                    throw new IllegalStateException("Expecting parameter space to be 7, got " + i);
                } else {
                    List<Climate.RTree.Leaf<T>> list =
                            pNodes.stream()
                                    .map(p_186934_ -> {
                                        return new Climate.RTree.Leaf<T>(p_186934_.getFirst(), p_186934_.getSecond());
                                    })
                                    .collect(Collectors.toCollection(ArrayList::new));
                    return new Climate.RTree<>(build(i, list));
                }
            }
        }

        private static <T> Climate.RTree.Node<T> build(int pParamSpaceSize, List<? extends Climate.RTree.Node<T>> pChildren) {
            if (pChildren.isEmpty()) {
                throw new IllegalStateException("Need at least one child to build a node");
            } else if (pChildren.size() == 1) {
                return pChildren.get(0);
            } else if (pChildren.size() <= 10) {
                pChildren.sort(
                        Comparator.comparingLong(p_186916_ -> {
                            long i1 = 0L;

                            for (int j1 = 0; j1 < pParamSpaceSize; ++j1) {
                                Climate.Parameter climate$parameter = p_186916_.parameterSpace[j1];
                                i1 += Math.abs((climate$parameter.min() + climate$parameter.max()) / 2L);
                            }

                            return i1;
                        }));
                return new Climate.RTree.SubTree<>(pChildren);
            } else {
                long i = Long.MAX_VALUE;
                int j = -1;
                List<Climate.RTree.SubTree<T>> list = null;

                for (int k = 0; k < pParamSpaceSize; ++k) {
                    sort(pChildren, pParamSpaceSize, k, false);
                    List<Climate.RTree.SubTree<T>> list1 = bucketize(pChildren);
                    long l = 0L;

                    for (Climate.RTree.SubTree<T> subtree : list1) {
                        l += cost(subtree.parameterSpace);
                    }

                    if (i > l) {
                        i = l;
                        j = k;
                        list = list1;
                    }
                }

                sort(list, pParamSpaceSize, j, true);
                return new Climate.RTree.SubTree<>(
                        list.stream()
                                .map(p_186919_ -> {
                                    return build(pParamSpaceSize, Arrays.asList(p_186919_.children));
                                })
                                .collect(Collectors.toList()));
            }
        }

        private static <T> void sort(List<? extends Climate.RTree.Node<T>> pChildren, int pParamSpaceSize, int pSize, boolean pAbsolute) {
            Comparator<Climate.RTree.Node<T>> comparator = comparator(pSize, pAbsolute);

            for (int i = 1; i < pParamSpaceSize; ++i) {
                comparator = comparator.thenComparing(comparator((pSize + i) % pParamSpaceSize, pAbsolute));
            }

            pChildren.sort(comparator);
        }

        private static <T> Comparator<Climate.RTree.Node<T>> comparator(int pSize, boolean pAbsolute) {
            return Comparator.comparingLong(p_186929_ -> {
                Climate.Parameter climate$parameter = p_186929_.parameterSpace[pSize];
                long i = (climate$parameter.min() + climate$parameter.max()) / 2L;
                return pAbsolute ? Math.abs(i) : i;
            });
        }

        private static <T> List<Climate.RTree.SubTree<T>> bucketize(List<? extends Climate.RTree.Node<T>> pNodes) {
            List<Climate.RTree.SubTree<T>> list = Lists.newArrayList();
            List<Climate.RTree.Node<T>> list1 = Lists.newArrayList();
            int i = (int) Math.pow(10.0D, Math.floor(Math.log((double) pNodes.size() - 0.01D) / Math.log(10.0D)));

            for (Climate.RTree.Node<T> node : pNodes) {
                list1.add(node);
                if (list1.size() >= i) {
                    list.add(new Climate.RTree.SubTree<>(list1));
                    list1 = Lists.newArrayList();
                }
            }

            if (!list1.isEmpty()) {
                list.add(new Climate.RTree.SubTree<>(list1));
            }

            return list;
        }

        private static long cost(Climate.Parameter[] pParameters) {
            long i = 0L;

            for (Climate.Parameter climate$parameter : pParameters) {
                i += Math.abs(climate$parameter.max() - climate$parameter.min());
            }

            return i;
        }

        static <T> List<Climate.Parameter> buildParameterSpace(List<? extends Climate.RTree.Node<T>> pChildren) {
            if (pChildren.isEmpty()) {
                throw new IllegalArgumentException("SubTree needs at least one child");
            } else {
                int i = 7;
                List<Climate.Parameter> list = Lists.newArrayList();

                for (int j = 0; j < 7; ++j) {
                    list.add((Climate.Parameter) null);
                }

                for (Climate.RTree.Node<T> node : pChildren) {
                    for (int k = 0; k < 7; ++k) {
                        list.set(k, node.parameterSpace[k].span(list.get(k)));
                    }
                }

                return list;
            }
        }

        public T search(Climate.TargetPoint pTargetPoint, Climate.DistanceMetric<T> pDistanceMetric) {
            SampleScratch scratch = this.searchScratch.get().acquire();
            try {
                pTargetPoint.writeParameters(scratch.parameters);
                return this.search(scratch.parameters, pDistanceMetric);
            } finally {
                scratch.inUse = false;
            }
        }

        private T search(long[] parameters, Climate.DistanceMetric<T> pDistanceMetric) {
            SearchState<T> state = this.lastResult.get();
            Climate.RTree.Leaf<T> leaf = this.root.search(parameters, state.leaf, pDistanceMetric);
            state.leaf = leaf;
            state.index = -1;
            return leaf.value;
        }

        static final class Leaf<T> extends Climate.RTree.Node<T> {
            final T value;

            Leaf(Climate.ParameterPoint pPoint, T pValue) {
                super(pPoint.parameterSpace());
                this.value = pValue;
            }

            protected Climate.RTree.Leaf<T> search(long[] pSearchedValues, @Nullable Climate.RTree.Leaf<T> pLeaf, Climate.DistanceMetric<T> pMetric) {
                return this;
            }
        }

        abstract static class Node<T> {
            protected final Climate.Parameter[] parameterSpace;

            protected Node(List<Climate.Parameter> pParameters) {
                this.parameterSpace = pParameters.toArray(new Climate.Parameter[0]);
            }

            protected abstract Climate.RTree.Leaf<T> search(long[] pSearchedValues, @Nullable Climate.RTree.Leaf<T> pLeaf, Climate.DistanceMetric<T> pMetric);

            protected long distance(long[] pValues) {
                long i = 0L;

                for (int j = 0; j < 7; ++j) {
                    i += Mth.square(this.parameterSpace[j].distance(pValues[j]));
                }

                return i;
            }

            public String toString() {
                return Arrays.toString((Object[]) this.parameterSpace);
            }
        }

        static final class SubTree<T> extends Climate.RTree.Node<T> {
            final Climate.RTree.Node<T>[] children;

            protected SubTree(List<? extends Climate.RTree.Node<T>> pParameters) {
                this(Climate.RTree.buildParameterSpace(pParameters), pParameters);
            }

            protected SubTree(List<Climate.Parameter> p_186969_, List<? extends Climate.RTree.Node<T>> p_186970_) {
                super(p_186969_);
                this.children = p_186970_.toArray(new Climate.RTree.Node[0]);
            }

            protected Climate.RTree.Leaf<T> search(long[] pSearchedValues, @Nullable Climate.RTree.Leaf<T> pLeaf, Climate.DistanceMetric<T> pMetric) {
                long i = pLeaf == null ? Long.MAX_VALUE : pMetric.distance(pLeaf, pSearchedValues);
                Climate.RTree.Leaf<T> leaf = pLeaf;

                for (Climate.RTree.Node<T> node : this.children) {
                    long j = pMetric.distance(node, pSearchedValues);
                    if (i > j) {
                        Climate.RTree.Leaf<T> leaf1 = node.search(pSearchedValues, leaf, pMetric);
                        long k = node == leaf1 ? j : pMetric.distance(leaf1, pSearchedValues);
                        if (i > k) {
                            i = k;
                            leaf = leaf1;
                        }
                    }
                }

                return leaf;
            }
        }
    }

    @FunctionalInterface
    public interface SampleFields {
        void sample(DensityFunction.FunctionContext context, long[] target, double[] horizontal);
    }

    public static record Sampler(DensityFunction temperature, DensityFunction humidity, DensityFunction continentalness, DensityFunction erosion, DensityFunction depth, DensityFunction weirdness, List<Climate.ParameterPoint> spawnTarget, @Nullable SampleFields fields) {
        private static final ThreadLocal<SampleScratch> SCRATCH = ThreadLocal.withInitial(SampleScratch::new);

        public Sampler(DensityFunction temperature, DensityFunction humidity, DensityFunction continentalness, DensityFunction erosion, DensityFunction depth, DensityFunction weirdness, List<Climate.ParameterPoint> spawnTarget) {
            this(temperature, humidity, continentalness, erosion, depth, weirdness, spawnTarget, null);
        }

        public Climate.TargetPoint sample(Int1088 pX, int pY, Int1088 pZ) {
            SampleScratch scratch = SCRATCH.get().acquire();
            try {
                scratch.setQuart(pX, pY, pZ);
                this.sampleInto(scratch);
                return scratch.snapshot();
            } finally {
                scratch.inUse = false;
            }
        }

        public Climate.TargetPoint sample(long p_186975_, int p_186976_, long p_186977_) {
            SampleScratch scratch = SCRATCH.get().acquire();
            try {
                scratch.setQuart(p_186975_, p_186976_, p_186977_);
                this.sampleInto(scratch);
                return scratch.snapshot();
            } finally {
                scratch.inUse = false;
            }
        }

        public <T> T sampleAndFind(Int1088 x, int y, Int1088 z, Climate.ParameterList<T> parameters) {
            SampleScratch scratch = SCRATCH.get().acquire();
            try {
                scratch.setQuart(x, y, z);
                this.sampleInto(scratch);
                return parameters.index.search(scratch.parameters);
            } finally {
                scratch.inUse = false;
            }
        }

        public <T> T sampleAndFind(long x, int y, long z, Climate.ParameterList<T> parameters) {
            SampleScratch scratch = SCRATCH.get().acquire();
            try {
                scratch.setQuart(x, y, z);
                this.sampleInto(scratch);
                return parameters.index.search(scratch.parameters);
            } finally {
                scratch.inUse = false;
            }
        }

        private void sampleInto(SampleScratch scratch) {
            if (this.fields != null) {
                this.fields.sample(scratch, scratch.parameters, scratch.horizontal);
                scratch.parameters[6] = 0L;
                return;
            }
            scratch.parameters[0] = quantizeCoord((float) this.temperature.compute(scratch));
            scratch.parameters[1] = quantizeCoord((float) this.humidity.compute(scratch));
            scratch.parameters[2] = quantizeCoord((float) this.continentalness.compute(scratch));
            scratch.parameters[3] = quantizeCoord((float) this.erosion.compute(scratch));
            scratch.parameters[4] = quantizeCoord((float) this.depth.compute(scratch));
            scratch.parameters[5] = quantizeCoord((float) this.weirdness.compute(scratch));
            scratch.parameters[6] = 0L;
        }

        public BlockPos findSpawnPosition() {
            return this.spawnTarget.isEmpty() ? BlockPos.ZERO : Climate.findSpawnPosition(this.spawnTarget, this);
        }
    }

    /** Thread-confined, synchronous context. Nested sampling leases another reusable frame. */
    private static final class SampleScratch implements DensityFunction.FunctionContext {
        private final long[] input = new long[Int1088.LIMBS];
        private final long[] x = new long[Int1088.LIMBS];
        private final long[] z = new long[Int1088.LIMBS];
        private final long[] parameters = new long[PARAMETER_COUNT];
        private final double[] horizontal = new double[4];
        private int xLength;
        private int zLength;
        private int y;
        private boolean inUse;
        private SampleScratch next;

        private SampleScratch acquire() {
            SampleScratch frame = this;
            while (frame.inUse) {
                if (frame.next == null) frame.next = new SampleScratch();
                frame = frame.next;
            }
            frame.inUse = true;
            return frame;
        }

        private void setQuart(Int1088 x, int y, Int1088 z) {
            x.copyFixed(this.input, 0);
            this.xLength = Int1088Math.shiftLeftSaturated(this.input, 0, x.limbCount(), 2, this.x, 0);
            z.copyFixed(this.input, 0);
            this.zLength = Int1088Math.shiftLeftSaturated(this.input, 0, z.limbCount(), 2, this.z, 0);
            this.y = QuartPos.toBlock(y);
        }

        private void setQuart(long x, int y, long z) {
            // Preserve the long overload's existing QuartPos conversion semantics.
            this.x[0] = QuartPos.toBlock(x);
            this.z[0] = QuartPos.toBlock(z);
            this.xLength = this.zLength = 1;
            this.y = QuartPos.toBlock(y);
        }

        private Climate.TargetPoint snapshot() {
            return new Climate.TargetPoint(this.parameters[0], this.parameters[1], this.parameters[2], this.parameters[3], this.parameters[4], this.parameters[5]);
        }

        public int blockXLimbCount() {
            return this.xLength;
        }

        public long blockXLimb(int index) {
            return this.word(this.x, this.xLength, index);
        }

        public int blockY() {
            return this.y;
        }

        public int blockZLimbCount() {
            return this.zLength;
        }

        public long blockZLimb(int index) {
            return this.word(this.z, this.zLength, index);
        }

        private long word(long[] words, int length, int index) {
            if (index < 0 || index >= Int1088.LIMBS) throw new IndexOutOfBoundsException(index);
            return index < length ? words[index] : words[length - 1] >> 63;
        }
    }

    static class SpawnFinder {
        Climate.SpawnFinder.Result result;

        SpawnFinder(List<Climate.ParameterPoint> pPoints, Climate.Sampler pSampler) {
            this.result = getSpawnPositionAndFitness(pPoints, pSampler, Int1088.ZERO, Int1088.ZERO);
            this.radialSearch(pPoints, pSampler, 2048.0F, 512.0F);
            this.radialSearch(pPoints, pSampler, 512.0F, 32.0F);
        }

        private void radialSearch(List<Climate.ParameterPoint> pPoint, Climate.Sampler pSampler, float pMax, float pMin) {
            float f = 0.0F;
            float f1 = pMin;
            BlockPos blockpos = this.result.location();

            while (f1 <= pMax) {
                Int1088 i = WorldBounds.addBlockOffset(blockpos.getX(), (int) (Math.sin((double) f) * (double) f1));
                Int1088 j = WorldBounds.addBlockOffset(blockpos.getZ(), (int) (Math.cos((double) f) * (double) f1));
                Climate.SpawnFinder.Result climate$spawnfinder$result = getSpawnPositionAndFitness(pPoint, pSampler, i, j);
                if (climate$spawnfinder$result.fitness() < this.result.fitness()) {
                    this.result = climate$spawnfinder$result;
                }

                f += pMin / f1;
                if ((double) f > (Math.PI * 2D)) {
                    f = 0.0F;
                    f1 += pMin;
                }
            }
        }

        private static Climate.SpawnFinder.Result getSpawnPositionAndFitness(List<Climate.ParameterPoint> pPoints, Climate.Sampler pSampler, Int1088 pX, Int1088 pZ) {
            double d0 = Mth.square(2500.0D);
            double x = WorldBounds.signedDifference(pX, Int1088.ZERO);
            double z = WorldBounds.signedDifference(pZ, Int1088.ZERO);
            long j = (long) ((double) Mth.square(10000.0F) * Math.pow((Mth.square(x) + Mth.square(z)) / d0, 2.0D));
            Climate.TargetPoint climate$targetpoint = pSampler.sample(pX.shiftRight(2), 0, pZ.shiftRight(2));
            Climate.TargetPoint climate$targetpoint1 =
                    new Climate.TargetPoint(climate$targetpoint.temperature(), climate$targetpoint.humidity(), climate$targetpoint.continentalness(), climate$targetpoint.erosion(), 0L, climate$targetpoint.weirdness());
            long k = Long.MAX_VALUE;

            for (Climate.ParameterPoint climate$parameterpoint : pPoints) {
                k = Math.min(k, climate$parameterpoint.fitness(climate$targetpoint1));
            }

            return new Climate.SpawnFinder.Result(new BlockPos(pX, 0, pZ), j > Long.MAX_VALUE - k ? Long.MAX_VALUE : j + k);
        }

        static record Result(BlockPos location, long fitness) {}
    }

    public static record TargetPoint(long temperature, long humidity, long continentalness, long erosion, long depth, long weirdness) {
        private void writeParameters(long[] parameters) {
            parameters[0] = this.temperature;
            parameters[1] = this.humidity;
            parameters[2] = this.continentalness;
            parameters[3] = this.erosion;
            parameters[4] = this.depth;
            parameters[5] = this.weirdness;
            parameters[6] = 0L;
        }

        @VisibleForTesting
        protected long[] toParameterArray() {
            return new long[] {this.temperature, this.humidity, this.continentalness, this.erosion, this.depth, this.weirdness, 0L};
        }
    }
}
