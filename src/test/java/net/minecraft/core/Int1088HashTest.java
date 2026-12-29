package net.minecraft.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import it.unimi.dsi.fastutil.HashCommon;
import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;

class Int1088HashTest {
    // Independent original algorithm: also locks down every unrolled suffix constant.
    private static long reference(long[] words, int offset, int length) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < Int1088.LIMBS; ++i) {
            long word = i < length ? words[offset + i] : words[offset + length - 1] >> 63;
            h = (h ^ HashCommon.murmurHash3(word + 0x9e3779b97f4a7c15L * (i + 1))) * 0x100000001b3L;
        }
        return HashCommon.murmurHash3(h);
    }

    @Test
    void everyWidthSignOffsetAndPaddingMatchesOriginalHash() {
        Random random = new Random(0x1088faceL);
        long[] words = new long[21];
        for (int length = 1; length <= 17; ++length) {
            for (int sample = 0; sample < 1000; ++sample) {
                for (int i = 0; i < length; ++i) words[2 + i] = random.nextLong();
                long expected = reference(words, 2, length);
                assertEquals(expected, Int1088Math.hash(words, 2, length));
                assertEquals(Long.hashCode(expected), Int1088Math.hashXZ(words, 2, length));
                Int1088 value = Int1088.fromLimbs(words, 2, length);
                assertEquals(expected, value.hash());
                assertEquals(expected, value.hash());
                Arrays.fill(words, 2 + length, 19, words[1 + length] >> 63);
                assertEquals(expected, Int1088Math.hash(words, 2, 17));
                if (length == 1)
                    assertEquals(expected, Int1088Math.hash(words[2]));
                if (length <= 2)
                    assertEquals(expected, Int1088Math.hash(words[2], words[3]));
            }
        }
    }

    @Test
    void signedLongBoundariesAndRedundantSecondLimbMatchOriginalHash() {
        for (long low : new long[] {0, 1, -1, Long.MIN_VALUE, Long.MAX_VALUE}) {
            long[] words = {low, low >> 63};
            assertEquals(reference(words, 0, 1), Int1088Math.hash(low));
            assertEquals(reference(words, 0, 1), Int1088Math.hash(low, low >> 63));
            for (long high : new long[] {0, 1, -1, Long.MIN_VALUE, Long.MAX_VALUE}) {
                words[1] = high;
                assertEquals(reference(words, 0, 2), Int1088Math.hash(low, high));
            }
        }
    }
}
