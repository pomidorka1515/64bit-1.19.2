package net.minecraft.world.level.material;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;

/** Headless bootstrap does not load datapacks. Restore tags after each fixture. */
public final class TestFluidTags implements AutoCloseable {
    private final Map<TagKey<Fluid>, List<Holder<Fluid>>> original = new HashMap<>();

    public TestFluidTags() {
        Registry.FLUID.getTags().forEach(pair -> this.original.put(pair.getFirst(), pair.getSecond().stream().toList()));
        var tags = new HashMap<>(this.original);
        tags.put(FluidTags.WATER, List.of(Fluids.WATER.builtInRegistryHolder(), Fluids.FLOWING_WATER.builtInRegistryHolder()));
        tags.put(FluidTags.LAVA, List.of(Fluids.LAVA.builtInRegistryHolder(), Fluids.FLOWING_LAVA.builtInRegistryHolder()));
        Registry.FLUID.bindTags(tags);
    }

    @Override
    public void close() {
        Registry.FLUID.resetTags();
        Registry.FLUID.bindTags(this.original);
    }
}
