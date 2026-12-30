package net.minecraft.world.level.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.io.InputStream;
import java.util.EnumSet;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class ProtoChunkHeightmapTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void primesAndUpdatesOnlyRequiredHeightmapsAtEveryStatus() {
        for (ChunkStatus status : ChunkStatus.getStatusList()) {
            ProtoChunk chunk = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.EMPTY, LevelHeightAccessor.create(-64, 384), BuiltinRegistries.BIOME, null);
            chunk.setLightEngine(new LevelLightEngine(new LightChunkGetter() {
                @Override
                public BlockGetter getChunkForLighting(Int1088 x, Int1088 z) {
                    return chunk;
                }

                @Override
                public BlockGetter getLevel() {
                    return chunk;
                }
            }, false, false));
            BlockPos lower = new BlockPos(3, 10, 5);
            BlockPos upper = new BlockPos(3, 20, 5);
            // Seed terrain without heightmaps, then exercise lazy priming for this status.
            chunk.getSection(chunk.getSectionIndex(lower.getY())).setBlockState(3, lower.getY() & 15, 5, Blocks.STONE.defaultBlockState());
            chunk.setStatus(status);
            chunk.setBlockState(upper, Blocks.STONE.defaultBlockState(), false);
            EnumSet<Heightmap.Types> actual = EnumSet.noneOf(Heightmap.Types.class);
            for (var entry : chunk.getHeightmaps()) {
                actual.add(entry.getKey());
                assertEquals(21, entry.getValue().getFirstAvailable(3, 5), status.toString());
            }
            assertEquals(status.heightmapsAfter(), actual, status.toString());
            chunk.setBlockState(upper, Blocks.AIR.defaultBlockState(), false);
            for (var entry : chunk.getHeightmaps()) {
                assertEquals(11, entry.getValue().getFirstAvailable(3, 5), status.toString());
            }
        }
    }

    @Test
    void primingResolvesEachHeightmapIndependentlyInEachColumn() {
        ProtoChunk chunk = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.EMPTY, LevelHeightAccessor.create(-64, 384), BuiltinRegistries.BIOME, null);
        chunk.getSection(chunk.getSectionIndex(0)).setBlockState(0, 3, 0, Blocks.WATER.defaultBlockState());
        chunk.getSection(chunk.getSectionIndex(0)).setBlockState(0, 1, 0, Blocks.STONE.defaultBlockState());
        chunk.getSection(chunk.getSectionIndex(0)).setBlockState(0, 5, 2, Blocks.OAK_LEAVES.defaultBlockState());
        chunk.getSection(chunk.getSectionIndex(0)).setBlockState(0, 2, 2, Blocks.STONE.defaultBlockState());
        chunk.getSection(chunk.getSectionIndex(0)).setBlockState(0, 8, 3, Blocks.WATER.defaultBlockState());

        Heightmap.primeHeightmaps(chunk, EnumSet.allOf(Heightmap.Types.class));

        for (Heightmap.Types type : Heightmap.Types.values()) {
            Heightmap map = chunk.getOrCreateHeightmapUnprimed(type);
            assertEquals(-64, map.getFirstAvailable(0, 1), type.toString());
            for (int z : new int[] {0, 2, 3}) {
                int height = -64;
                for (int y = 15; y >= 0; --y) {
                    if (type.isOpaque().test(chunk.getBlockState(new BlockPos(0, y, z)))) {
                        height = y + 1;
                        break;
                    }
                }
                assertEquals(height, map.getFirstAvailable(0, z), type + " at z=" + z);
            }
        }
    }

    @Test
    void setBlockStateDoesNotAllocateEnumIteratorsOrValuesArrays() throws Exception {
        try (InputStream stream = ProtoChunk.class.getResourceAsStream("ProtoChunk.class")) {
            new ClassReader(stream).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                    if (!name.equals("setBlockState"))
                        return null;
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override
                        public void visitMethodInsn(int opcode, String owner, String called, String desc, boolean isInterface) {
                            assertNotEquals("iterator", called, "Block writes must not create iterators");
                            if (owner.equals("net/minecraft/world/level/levelgen/Heightmap$Types")) {
                                assertNotEquals("values", called, "Block writes must not clone the enum array");
                            }
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
    }
}
