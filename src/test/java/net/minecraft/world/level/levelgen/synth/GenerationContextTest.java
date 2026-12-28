package net.minecraft.world.level.levelgen.synth;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class GenerationContextTest {
    @Test
    void swapPreservesAbsentBindingAndRestoresAfterFailure() {
        GeneratorConfig initial = GenerationContext.swap(null);
        try {
            var patched = new GeneratorConfig(GeneratorMode.PATCHED, CoordinatePrecision.PRECISE);
            assertNull(GenerationContext.swap(patched));
            assertSame(patched, GenerationContext.current());
            assertSame(patched, GenerationContext.swap(null));
            assertSame(GeneratorConfig.DEFAULT, GenerationContext.current());
            assertNull(GenerationContext.swap(null));

            var outer = new GeneratorConfig(GeneratorMode.BIT_64, CoordinatePrecision.LOSSY);
            try (var ignored = GenerationContext.open(outer)) {
                var failure = new IllegalStateException("sampling failed");
                assertSame(
                        failure,
                        assertThrows(
                                IllegalStateException.class,
                                () -> {
                                    GeneratorConfig previous = GenerationContext.swap(patched);
                                    try {
                                        assertSame(patched, GenerationContext.current());
                                        throw failure;
                                    } finally {
                                        GenerationContext.swap(previous);
                                    }
                                }));
                assertSame(outer, GenerationContext.current());
            }
            assertNull(GenerationContext.swap(null));
        } finally {
            GenerationContext.swap(initial);
        }
    }
}
