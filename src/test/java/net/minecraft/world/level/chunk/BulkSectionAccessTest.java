package net.minecraft.world.level.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.lang.reflect.Proxy;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelHeightAccessor;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class BulkSectionAccessTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    @Timeout(10)
    void nestedAndReusedCachesDoNotShareAcquiredSections() {
        Int1088 chunkX = Int1088.ONE.shiftLeftSaturated(96);
        Int1088 otherX = chunkX.shiftLeftSaturated(1);
        LevelHeightAccessor height = LevelHeightAccessor.create(0, 32);
        ProtoChunk first = chunk(chunkX, height);
        ProtoChunk second = chunk(otherX, height);
        BlockPos firstPos = first.getPos().getBlockAt(0, 0, 0);
        BlockPos upperPos = first.getPos().getBlockAt(0, 16, 0);
        BlockPos secondPos = second.getPos().getBlockAt(0, 0, 0);
        LevelAccessor level = level(height, first, second);

        try (BulkSectionAccess outer = BulkSectionAccess.open(level)) {
            assertSame(first.getSection(0), outer.getSection(firstPos));
            try (BulkSectionAccess inner = BulkSectionAccess.open(level)) {
                assertSame(second.getSection(0), inner.getSection(secondPos));
                assertNull(inner.getSection(second.getPos().getBlockAt(0, 32, 0)));
            }
            assertSame(second.getSection(0), outer.getSection(secondPos));
            assertSame(first.getSection(0), outer.getSection(firstPos));
            assertSame(first.getSection(1), outer.getSection(upperPos));
            assertSame(first.getSection(0), outer.getSection(firstPos));
        }

        ProtoChunk replacement = chunk(chunkX, height);
        try (BulkSectionAccess access = BulkSectionAccess.open(level(height, replacement))) {
            assertSame(replacement.getSection(0), access.getSection(firstPos));
        }
        // Previously locked sections can be acquired again.
        try (BulkSectionAccess access = BulkSectionAccess.open(level)) {
            assertSame(second.getSection(0), access.getSection(secondPos));
        }
        try (BulkSectionAccess access = BulkSectionAccess.open(level)) {
            assertSame(first.getSection(0), access.getSection(firstPos));
        }
        try (BulkSectionAccess access = BulkSectionAccess.open(level)) {
            assertSame(first.getSection(1), access.getSection(upperPos));
        }
    }

    private static ProtoChunk chunk(Int1088 x, LevelHeightAccessor height) {
        return new ProtoChunk(new ChunkPos(x, Int1088.ZERO), UpgradeData.EMPTY, height, BuiltinRegistries.BIOME, null);
    }

    private static LevelAccessor level(LevelHeightAccessor height, ProtoChunk... chunks) {
        return (LevelAccessor) Proxy.newProxyInstance(LevelAccessor.class.getClassLoader(), new Class<?>[] {LevelAccessor.class}, (proxy, method, args) -> {
            return switch (method.getName()) {
                case "getSectionsCount" -> height.getSectionsCount();
                case "getSectionIndex" -> height.getSectionIndex((int) args[0]);
                case "getChunk" -> {
                    assertEquals(Int1088.ZERO, args[1]);
                    for (ProtoChunk chunk : chunks) {
                        if (chunk.getPos().x().equals(args[0])) yield chunk;
                    }
                    throw new AssertionError("Unexpected chunk " + args[0]);
                }
                default -> throw new UnsupportedOperationException(method.toString());
            };
        });
    }
}
