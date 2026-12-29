package net.minecraft.world.entity;

import java.lang.reflect.Field;
import net.minecraft.server.level.ServerLevel;
import sun.misc.Unsafe;

/** Minimal server-side flag for NBT-only tests; no world/chunk operations are supported. */
public final class EntityLoadingTestLevel {
    private EntityLoadingTestLevel() {}

    public static ServerLevel create() {
        try {
            Field field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            return (ServerLevel) ((Unsafe) field.get(null)).allocateInstance(ServerLevel.class);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }
}
