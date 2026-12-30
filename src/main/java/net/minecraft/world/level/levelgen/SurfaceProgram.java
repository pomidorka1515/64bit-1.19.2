package net.minecraft.world.level.levelgen;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.world.level.block.state.BlockState;

/** First-match surface rules as a forward schedule. Failed conditions skip entire subtrees. */
final class SurfaceProgram {
    private final SurfaceRules.ConditionSource[] conditions;
    private final BlockState[] results;
    private final int[] jumps;

    SurfaceProgram(SurfaceRules.RuleSource source) {
        List<SurfaceRules.ConditionSource> conditions = new ArrayList<>();
        List<BlockState> results = new ArrayList<>();
        List<Integer> jumps = new ArrayList<>();
        lower(source, conditions, results, jumps);
        this.conditions = conditions.toArray(SurfaceRules.ConditionSource[]::new);
        this.results = results.toArray(BlockState[]::new);
        this.jumps = jumps.stream().mapToInt(Integer::intValue).toArray();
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

        Cursor(SurfaceRules.Context context) {
            this.context = context;
            tests = new SurfaceRules.Condition[conditions.length];
            for (int i = 0; i < conditions.length; ++i) {
                if (conditions[i] != null) tests[i] = conditions[i].apply(context);
            }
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
