package net.minecraft.server.packs.resources;

import net.minecraft.util.profiling.ProfilerFiller;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

public abstract class SimplePreparableReloadListener<T> implements PreparableReloadListener {
    public final CompletableFuture<Void> reload(
            PreparableReloadListener.PreparationBarrier pStage, ResourceManager pResourceManager, ProfilerFiller pPreparationsProfiler, ProfilerFiller pReloadProfiler, Executor pBackgroundExecutor, Executor pGameExecutor) {
        return CompletableFuture.supplyAsync(
                        () -> {
                            return this.prepare(pResourceManager, pPreparationsProfiler);
                        },
                        pBackgroundExecutor)
                .thenCompose(pStage::wait)
                .thenAcceptAsync(
                        p_10792_ -> {
                            this.apply(p_10792_, pResourceManager, pReloadProfiler);
                        },
                        pGameExecutor);
    }

    protected abstract T prepare(ResourceManager pResourceManager, ProfilerFiller pProfiler);

    protected abstract void apply(T pObject, ResourceManager pResourceManager, ProfilerFiller pProfiler);
}
