package net.minecraft.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.Random;

class Int1088EqualsTest {
    @Test
    void comparesEveryLimbOfDistinctInstances() {
        Random random = new Random(1088);
        for (int length = 1; length <= Int1088.LIMBS; ++length) {
            for (int sample = 0; sample < 32; ++sample) {
                long[] words = new long[length];
                for (int i = 0; i < length; ++i) words[i] = random.nextLong();
                Int1088 value = Int1088.of(words);
                Int1088 copy = value.copy();
                assertNotSame(value, copy);
                assertTrue(value.equals(copy));
                assertTrue(copy.equals(value));
                assertEquals(value.hashCode(), copy.hashCode());
                for (int i = 0; i < length; ++i) {
                    words[i] ^= 1;
                    Int1088 different = Int1088.of(words);
                    assertFalse(value.equals(different), "mismatch at limb " + i);
                    assertFalse(different.equals(value));
                    words[i] ^= 1;
                }
            }
        }
    }

    @Test
    void handlesIdentityTypeAndCanonicalLength() {
        assertTrue(Int1088.ZERO.equals(Int1088.ZERO));
        assertFalse(Int1088.ZERO.equals(null));
        assertFalse(Int1088.ZERO.equals(0L));
        for (int length = 1; length <= Int1088.LIMBS; ++length) {
            long[] words = new long[length];
            words[length - 1] = 1;
            Int1088 positive = Int1088.of(words);
            words[length - 1] = -1;
            Int1088 negative = Int1088.of(words);
            assertTrue(positive.equals(positive.copy()));
            assertTrue(negative.equals(negative.copy()));
            if (length < Int1088.LIMBS) {
                long[] extended = new long[length + 1];
                System.arraycopy(words, 0, extended, 0, length);
                // Same low limbs, but a different sign-extension word is not equal.
                assertFalse(negative.equals(Int1088.of(extended)));
                extended[length] = -1;
                assertTrue(negative.equals(Int1088.of(extended).copy()));
            }
        }
    }
}
