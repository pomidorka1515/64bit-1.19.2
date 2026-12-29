package net.minecraft.world.level.lighting;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectList;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.util.Mth;

public abstract class DynamicGraphMinFixedPoint<T> {
    private static final int NO_COMPUTED_LEVEL = 255;
    private final int levelCount;
    private final LightUpdateQueue<T> pending;
    private int firstQueuedLevel;
    private volatile boolean hasWork;

    protected DynamicGraphMinFixedPoint(int pFirstQueuedLevel, final int pWidth, final int pHeight) {
        if (pFirstQueuedLevel >= 254) {
            throw new IllegalArgumentException("Level count must be < 254.");
        } else {
            this.levelCount = pFirstQueuedLevel;
            this.pending = new LightUpdateQueue<>(pFirstQueuedLevel, Math.max(pWidth, pHeight), this::createQueuedKey);
            this.firstQueuedLevel = pFirstQueuedLevel;
        }
    }

    private int getKey(int pLevel1, int pLevel2) {
        int i = pLevel1;
        if (pLevel1 > pLevel2) {
            i = pLevel2;
        }

        if (i > this.levelCount - 1) {
            i = this.levelCount - 1;
        }

        return i;
    }

    private void checkFirstQueuedLevel(int pMaxLevel) {
        int i = this.firstQueuedLevel;
        this.firstQueuedLevel = pMaxLevel;

        for (int j = i + 1; j < pMaxLevel; ++j) {
            if (!this.pending.isEmpty(j)) {
                this.firstQueuedLevel = j;
                break;
            }
        }
    }

    protected void removeFromQueue(T p_75601_) {
        int i = this.pending.level(p_75601_);
        if (i != 255) {
            int j = this.getLevel(p_75601_);
            int k = this.getKey(j, i);
            this.dequeue(p_75601_, k, this.levelCount, true);
            this.hasWork = this.firstQueuedLevel < this.levelCount;
        }
    }

    public void removeIf(Predicate<T> pPredicate) {
        ObjectList<T> longlist = new ObjectArrayList<T>();
        for (int level = 0; level < this.levelCount; ++level) {
            for (LightUpdateQueue.Entry<T> entry = this.pending.first(level); entry != null; entry = entry.next) {
                if (pPredicate.test(entry.key)) longlist.add(entry.key);
            }
        }
        longlist.forEach((Consumer<T>) this::removeFromQueue);
    }

    private void dequeue(T pPos, int pLevel, int pMaxLevel, boolean pRemoveAll) {
        LightUpdateQueue.Entry<T> entry = this.pending.get(pPos);
        if (entry != null) {
            if (pRemoveAll) {
                this.pending.remove(entry);
                this.pending.release(entry);
            } else {
                this.pending.unlink(entry);
            }
        }
        if (this.pending.isEmpty(pLevel) && this.firstQueuedLevel == pLevel) {
            this.checkFirstQueuedLevel(pMaxLevel);
        }
    }

    /** Freeze scratch keys only when they actually need to outlive this call. */
    protected T queuedKey(T pos) {
        return pos;
    }

    /** The reusable key belongs exclusively to this entry, never to a caller. */
    protected T queuedKey(T pos, T reusable) {
        return this.queuedKey(pos);
    }

    protected boolean reuseQueuedKeys() {
        return false;
    }

    /** Called during construction; overrides must not access subclass fields. */
    protected T createQueuedKey() {
        return null;
    }

    private void enqueue(T pPos, int pLevelToSet, int pUpdateLevel) {
        LightUpdateQueue.Entry<T> entry = this.pending.get(pPos);
        if (entry == null) {
            entry = this.pending.acquire();
            entry.key = this.queuedKey(pPos, entry.reusableKey);
            if (this.reuseQueuedKeys()) entry.reusableKey = entry.key;
            this.pending.insert(entry);
        }
        entry.level = pLevelToSet;
        this.pending.enqueue(entry, pUpdateLevel);
        if (this.firstQueuedLevel > pUpdateLevel) {
            this.firstQueuedLevel = pUpdateLevel;
        }
    }

    protected void checkNode(T pLevelPos) {
        this.checkEdge(pLevelPos, pLevelPos, this.levelCount - 1, false);
    }

    protected void checkEdge(T pFromPos, T pToPos, int pNewLevel, boolean pIsDecreasing) {
        this.checkEdge(pFromPos, pToPos, pNewLevel, this.getLevel(pToPos), this.pending.level(pToPos), pIsDecreasing);
        this.hasWork = this.firstQueuedLevel < this.levelCount;
    }

    private void checkEdge(T pFromPos, T pToPos, int pNewLevel, int pPreviousLevel, int pPropagationLevel, boolean pIsDecreasing) {
        if (!this.isSource(pToPos)) {
            pNewLevel = Mth.clamp(pNewLevel, 0, this.levelCount - 1);
            pPreviousLevel = Mth.clamp(pPreviousLevel, 0, this.levelCount - 1);
            boolean flag;
            if (pPropagationLevel == 255) {
                flag = true;
                pPropagationLevel = pPreviousLevel;
            } else {
                flag = false;
            }

            int i;
            if (pIsDecreasing) {
                i = Math.min(pPropagationLevel, pNewLevel);
            } else {
                i = Mth.clamp(this.getComputedLevel(pToPos, pFromPos, pNewLevel), 0, this.levelCount - 1);
            }

            int j = this.getKey(pPreviousLevel, pPropagationLevel);
            if (pPreviousLevel != i) {
                int k = this.getKey(pPreviousLevel, i);
                if (j != k && !flag) {
                    this.dequeue(pToPos, j, k, false);
                }

                this.enqueue(pToPos, i, k);
            } else if (!flag) {
                this.dequeue(pToPos, j, this.levelCount, true);
            }
        }
    }

    protected final void checkNeighbor(T pFromPos, T pToPos, int pSourceLevel, boolean pIsDecreasing) {
        if (pIsDecreasing) {
            // Opacity and occlusion can only worsen this conservative bound.
            // Reject redundant edges before loading block states or shapes.
            int minimum = this.minimumLevelFromNeighbor(pFromPos, pToPos, pSourceLevel);
            if (minimum >= this.levelCount - 1) return;
            int pending = this.pending.level(pToPos);
            if (pending != NO_COMPUTED_LEVEL && minimum >= pending) return;
            int current = this.getLevel(pToPos);
            if (minimum >= current && pending == NO_COMPUTED_LEVEL) return;
            int proposed = Mth.clamp(this.computeLevelFromNeighbor(pFromPos, pToPos, pSourceLevel), 0, this.levelCount - 1);
            if (proposed >= this.levelCount - 1 || pending != NO_COMPUTED_LEVEL && proposed >= pending) return;
            this.checkEdge(pFromPos, pToPos, proposed, current, pending, true);
            return;
        }
        int j = Mth.clamp(this.computeLevelFromNeighbor(pFromPos, pToPos, pSourceLevel), 0, this.levelCount - 1);
        int i = this.pending.level(pToPos);
        int k;
        boolean flag;
        if (i == 255) {
            flag = true;
            k = Mth.clamp(this.getLevel(pToPos), 0, this.levelCount - 1);
        } else {
            k = i;
            flag = false;
        }

        if (j == k) {
            this.checkEdge(pFromPos, pToPos, this.levelCount - 1, flag ? k : this.getLevel(pToPos), i, false);
        }
    }

    protected final boolean hasWork() {
        return this.hasWork;
    }

    protected final int runUpdates(int pToUpdateCount) {
        if (this.firstQueuedLevel >= this.levelCount) {
            return pToUpdateCount;
        } else {
            while (this.firstQueuedLevel < this.levelCount && pToUpdateCount > 0) {
                --pToUpdateCount;
                LightUpdateQueue.Entry<T> entry = this.pending.first(this.firstQueuedLevel);
                T i = entry.key;
                this.pending.remove(entry);
                // Keep the popped entry out of the pool until callbacks finish:
                // propagation can enqueue new keys while still reading i.
                try {
                    int j = Mth.clamp(this.getLevel(i), 0, this.levelCount - 1);
                    if (this.pending.isEmpty(this.firstQueuedLevel)) {
                        this.checkFirstQueuedLevel(this.levelCount);
                    }

                    int k = entry.level;
                    if (k < j) {
                        this.setLevel(i, k);
                        this.checkNeighborsAfterUpdate(i, k, true);
                    } else if (k > j) {
                        this.enqueue(i, k, this.getKey(this.levelCount - 1, k));
                        this.setLevel(i, this.levelCount - 1);
                        this.checkNeighborsAfterUpdate(i, j, false);
                    }
                } finally {
                    this.pending.release(entry);
                }
            }

            this.hasWork = this.firstQueuedLevel < this.levelCount;
            return pToUpdateCount;
        }
    }

    public int getQueueSize() {
        return this.pending.size();
    }

    protected abstract boolean isSource(T pPos);

    protected abstract int getComputedLevel(T pPos, T pExcludedSourcePos, int pLevel);

    protected abstract void checkNeighborsAfterUpdate(T pPos, int pLevel, boolean pIsDecreasing);

    protected abstract int getLevel(T pChunkPos);

    protected abstract void setLevel(T pChunkPos, int pLevel);

    protected abstract int computeLevelFromNeighbor(T pStartPos, T pEndPos, int pStartLevel);

    /** Conservative lower bound, before opacity/shape reads; generic graphs may have arbitrary edges. */
    protected int minimumLevelFromNeighbor(T from, T to, int level) {
        return 0;
    }
}
