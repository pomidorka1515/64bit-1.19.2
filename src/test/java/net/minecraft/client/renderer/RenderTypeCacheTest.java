package net.minecraft.client.renderer;

import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class RenderTypeCacheTest {
    private static volatile RenderType sink;

    @Test
    void textureAndFlagHitsReuseTheCorrectRenderType() {
        ResourceLocation[] textures = new ResourceLocation[64];
        for (int i = 0; i < textures.length; ++i) {
            textures[i] = new ResourceLocation("test", "render_type_cache_" + i);
            RenderType outlined = RenderType.entityCutoutNoCull(textures[i], true);
            RenderType plain = RenderType.entityCutoutNoCull(textures[i], false);
            assertNotSame(plain, outlined);
            assertTrue(outlined.outline().isPresent());
            assertTrue(plain.outline().isEmpty());
            assertSame(outlined, RenderType.entityCutoutNoCull(textures[i], true));
            assertSame(plain, RenderType.entityCutoutNoCull(textures[i], false));
        }

        var memory = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(memory.isThreadAllocatedMemorySupported());
        memory.setThreadAllocatedMemoryEnabled(true);
        for (int i = 0; i < 30; ++i) lookup(textures);
        long before = memory.getCurrentThreadAllocatedBytes();
        lookup(textures);
        long bytes = memory.getCurrentThreadAllocatedBytes() - before;
        assertTrue(bytes < 2048, "25,600 render type lookups allocated " + bytes + " bytes");
    }

    private static void lookup(ResourceLocation[] textures) {
        for (int pass = 0; pass < 400; ++pass) {
            for (ResourceLocation texture : textures) {
                sink = RenderType.entityCutoutNoCull(texture, (pass & 1) == 0);
            }
        }
    }
}
