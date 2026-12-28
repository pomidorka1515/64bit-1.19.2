package net.minecraft.world.level.chunk;

import net.minecraft.core.IdMap;
import net.minecraft.network.FriendlyByteBuf;

import java.util.List;
import java.util.function.Predicate;

public interface Palette<T> {
    int idFor(T pState);

    boolean maybeHas(Predicate<T> pFilter);

    T valueFor(int pId);

    void read(FriendlyByteBuf pBuffer);

    void write(FriendlyByteBuf pBuffer);

    int getSerializedSize();

    int getSize();

    Palette<T> copy();

    // Copies mutable palette state and binds growth to the destination owner.
    Palette<T> copy(PaletteResize<T> pResizeHandler);

    public interface Factory {
        <A> Palette<A> create(int pBits, IdMap<A> pRegistry, PaletteResize<A> pResizeHandler, List<A> pValues);
    }
}
