package net.minecraft.world.level.levelgen;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.placement.CaveSurface;

/** First-match surface rules as a forward schedule. Failed conditions skip entire subtrees. */
final class SurfaceProgram {
    private final SurfaceRules.ConditionSource[] conditions;
    private final BlockState[] results;
    private final int[] jumps;
    @Nullable private final SurfaceRules.VerticalGradientConditionSource[] lowerRules;
    private final int ceilingDepth;

    SurfaceProgram(SurfaceRules.RuleSource source) {
        List<SurfaceRules.ConditionSource> conditions = new ArrayList<>();
        List<BlockState> results = new ArrayList<>();
        List<Integer> jumps = new ArrayList<>();
        lower(source, conditions, results, jumps);
        this.conditions = conditions.toArray(SurfaceRules.ConditionSource[]::new);
        this.results = results.toArray(BlockState[]::new);
        this.jumps = jumps.stream().mapToInt(Integer::intValue).toArray();
        List<SurfaceRules.VerticalGradientConditionSource> lowerRules = new ArrayList<>();
        this.lowerRules = collectLowerRules(source, lowerRules) ? lowerRules.toArray(SurfaceRules.VerticalGradientConditionSource[]::new) : null;
        int ceilingDepth = 0;
        for (var condition : this.conditions) ceilingDepth = Math.max(ceilingDepth, ceilingDepth(condition));
        this.ceilingDepth = ceilingDepth;
    }

    // Only skip when every branch is gated by the preliminary surface or is a
    // simple low-Y gradient. Custom rules and Nether roof rules retain the full scan.
    private static boolean collectLowerRules(SurfaceRules.RuleSource rule, List<SurfaceRules.VerticalGradientConditionSource> lowerRules) {
        if (rule instanceof SurfaceRules.SequenceRuleSource sequence) {
            for (var child : sequence.sequence()) if (!collectLowerRules(child, lowerRules)) return false;
            return true;
        }
        if (rule instanceof SurfaceRules.TestRuleSource test) {
            if (test.ifTrue() == SurfaceRules.AbovePreliminarySurface.INSTANCE) return true;
            if (test.ifTrue() instanceof SurfaceRules.VerticalGradientConditionSource gradient && test.thenRun() instanceof SurfaceRules.BlockRuleSource) {
                lowerRules.add(gradient);
                return true;
            }
        }
        return false;
    }

    private static int ceilingDepth(@Nullable SurfaceRules.ConditionSource condition) {
        if (condition instanceof SurfaceRules.NotConditionSource not) return ceilingDepth(not.target());
        if (condition instanceof SurfaceRules.StoneDepthCheck depth) {
            if (depth.surfaceType() != CaveSurface.CEILING) return 0;
            if (depth.addSurfaceDepth() || depth.secondaryDepthRange() != 0) return Integer.MAX_VALUE;
            return Math.max(0, WorldBounds.addSaturated(1, depth.offset()));
        }
        if (condition == null || condition instanceof SurfaceRules.AbovePreliminarySurface || condition instanceof SurfaceRules.BiomeConditionSource
                || condition instanceof SurfaceRules.Hole || condition instanceof SurfaceRules.NoiseThresholdConditionSource
                || condition instanceof SurfaceRules.Steep || condition instanceof SurfaceRules.Temperature
                || condition instanceof SurfaceRules.VerticalGradientConditionSource || condition instanceof SurfaceRules.WaterConditionSource
                || condition instanceof SurfaceRules.YConditionSource) return 0;
        return Integer.MAX_VALUE;
    }

    private static void lower(SurfaceRules.RuleSource rule, List<SurfaceRules.ConditionSource> conditions, List<BlockState> results, List<Integer> jumps) {
        if (rule instanceof SurfaceRules.SequenceRuleSource sequence) {
            for (var child : sequence.sequence()) lower(child, conditions, results, jumps);
        } else if (rule instanceof SurfaceRules.TestRuleSource test) {
            int index = conditions.size();
            conditions.add(test.ifTrue());
            results.add(null);
            jumps.add(0);
            lower(test.thenRun(), conditions, results, jumps);
            jumps.set(index, conditions.size());
        } else if (rule instanceof SurfaceRules.BlockRuleSource block) {
            conditions.add(null);
            results.add(block.resultState());
            jumps.add(0);
        } else if (rule == SurfaceRules.Bandlands.INSTANCE) {
            conditions.add(null);
            results.add(null);
            jumps.add(0);
        } else {
            throw new IllegalArgumentException("Unsupported surface rule: " + rule.getClass().getName());
        }
    }

    Cursor bind(SurfaceRules.Context context) {
        return new Cursor(context);
    }

    final class Cursor {
        private final SurfaceRules.Condition[] tests;
        private final SurfaceRules.Context context;
        private final int skipStart;

        Cursor(SurfaceRules.Context context) {
            this.context = context;
            tests = new SurfaceRules.Condition[conditions.length];
            for (int i = 0; i < conditions.length; ++i) {
                if (conditions[i] != null) tests[i] = conditions[i].apply(context);
            }
            long skipStart = Integer.MIN_VALUE;
            if (lowerRules != null) {
                for (var gradient : lowerRules) {
                    skipStart = Math.max(skipStart, Math.max((long) gradient.trueAtAndBelow().resolveY(context.context) + 1L, gradient.falseAtAndAbove().resolveY(context.context)));
                }
            }
            this.skipStart = (int) Math.min(skipStart, Integer.MAX_VALUE);
        }

        int skipStart() {
            return skipStart;
        }

        int skipEnd() {
            return lowerRules == null ? Integer.MIN_VALUE : context.getMinSurfaceLevel();
        }

        int stoneDepthScanMin(int surfaceMin, int minY) {
            // All ceiling predicates see the same result once their largest
            // possible depth is exceeded; no need to find the actual cave floor.
            if (ceilingDepth == Integer.MAX_VALUE) return minY;
            return Math.max(minY, WorldBounds.addSaturated(surfaceMin, -ceilingDepth));
        }

        @Nullable BlockState sample() {
            for (int i = 0; i < tests.length;) {
                if (tests[i] == null) {
                    BlockState result = results[i];
                    return result == null ? context.system.getBand(context.blockX, context.blockY, context.blockZ) : result;
                }
                i = tests[i].test() ? i + 1 : jumps[i];
            }
            return null;
        }
    }
}
