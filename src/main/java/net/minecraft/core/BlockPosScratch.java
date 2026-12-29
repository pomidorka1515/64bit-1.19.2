package net.minecraft.core;

import java.util.ArrayDeque;

/**
 * Scoped, thread-confined positions for synchronous queries. Neither the position nor this lease may escape the try-with-resources scope. Use an immutable copy for retained keys/results. Nested queries always borrow a different position.
 */
public final class BlockPosScratch implements AutoCloseable {
    private static final int RETAINED_LIMIT = 16;
    private static final ThreadLocal<ArrayDeque<BlockPosScratch>> POOL = ThreadLocal.withInitial(() -> new ArrayDeque<>(RETAINED_LIMIT));

    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final Thread owner = Thread.currentThread();
    private boolean borrowed;

    private BlockPosScratch() {}

    public static BlockPosScratch acquire() {
        BlockPosScratch scratch = POOL.get().pollFirst();
        if (scratch == null)
            scratch = new BlockPosScratch();
        scratch.borrowed = true;
        return scratch;
    }

    public BlockPos.MutableBlockPos pos() {
        this.checkOwner();
        if (!this.borrowed)
            throw new IllegalStateException("Scratch is closed");
        return this.pos;
    }

    private void checkOwner() {
        if (Thread.currentThread() != this.owner)
            throw new IllegalStateException("Scratch belongs to another thread");
    }

    @Override
    public void close() {
        this.checkOwner();
        if (!this.borrowed)
            return;
        this.borrowed = false;
        // Drop cached immutable coordinate/section/chunk objects between uses.
        this.pos.set(0L, 0, 0L);
        ArrayDeque<BlockPosScratch> pool = POOL.get();
        if (pool.size() < RETAINED_LIMIT)
            pool.push(this);
    }
}
