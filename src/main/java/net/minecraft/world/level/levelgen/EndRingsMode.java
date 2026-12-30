package net.minecraft.world.level.levelgen;

import javax.annotation.Nullable;

public final class EndRingsMode {
    public static final String LEVEL_DATA_KEY = "EndRingsMode";
    private static volatile boolean enabled = true;
    private static final ThreadLocal<Boolean> CURRENT = new ThreadLocal<>();

    private EndRingsMode() {}

    public static boolean isEnabled() {
        Boolean snapshot = CURRENT.get();
        return snapshot == null ? enabled : snapshot;
    }

    public static void setEnabled(boolean enabled) {
        EndRingsMode.enabled = enabled;
    }

    public static Scope open(boolean enabled) {
        Boolean previous = CURRENT.get();
        CURRENT.set(enabled);
        return new Scope(previous);
    }

    /** Public world queries can run inside a job that already captured the policy. */
    @Nullable public static Scope openIfAbsent(boolean enabled) {
        return CURRENT.get() == null ? open(enabled) : null;
    }

    public record Scope(Boolean previous) implements AutoCloseable {
        @Override
        public void close() {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }
}
