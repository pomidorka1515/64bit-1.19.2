package net.minecraft.world.level.levelgen.structure.templatesystem;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import org.junit.jupiter.api.Test;

class StructureTemplateInt1088Test {
    @Test
    void shapeUpdatesKeepFacePositionsExactAtTheWorldLimit() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Int1088 x = Int1088.MAX.addSaturated(-1), z = Int1088.MIN;
        BitSetDiscreteVoxelShape shape = new BitSetDiscreteVoxelShape(2, 1, 1);
        shape.fill(0, 0, 0);
        shape.fill(1, 0, 0);
        List<BlockPos> expected = new ArrayList<>();
        shape.forAllFaces((direction, dx, dy, dz) -> {
            BlockPos face = new BlockPos(x.addSaturated(dx), 64 + dy, z.addSaturated(dz));
            expected.add(face);
            expected.add(face.relative(direction));
        });
        List<BlockPos> reads = new ArrayList<>();
        LevelAccessor level = (LevelAccessor) Proxy.newProxyInstance(LevelAccessor.class.getClassLoader(), new Class<?>[] {LevelAccessor.class}, (proxy, method, args) -> {
            if (!method.getName().equals("getBlockState")) throw new AssertionError(method);
            reads.add(new BlockPos((BlockPos) args[0]));
            return Blocks.STONE.defaultBlockState();
        });
        StructureTemplate.updateShapeAtEdge(level, 2, shape, x, 64, z);
        assertEquals(expected, reads);
    }

    @Test
    void transformsKeepFullWidthCoordinates() {
        Int1088 x = Int1088.of(Long.MAX_VALUE, 42L);
        Int1088 z = Int1088.of(Long.MIN_VALUE, -17L);
        BlockPos position = new BlockPos(x, 12, z);
        assertEquals(position, StructureTemplate.transform(position, Mirror.NONE, Rotation.NONE, BlockPos.ZERO));
        assertEquals(new BlockPos(Int1088.ZERO.subtractSaturated(z), 12, x), StructureTemplate.transform(position, Mirror.NONE, Rotation.CLOCKWISE_90, BlockPos.ZERO));
        assertEquals(new BlockPos(x, 12, Int1088.ZERO.subtractSaturated(z)), StructureTemplate.transform(position, Mirror.LEFT_RIGHT, Rotation.NONE, BlockPos.ZERO));
    }

    @Test
    void localTemplateDataLoadsIntAndLongListsWithoutNarrowing() {
        for (boolean longs : new boolean[] {false, true}) {
            CompoundTag tag = new CompoundTag();
            ListTag size = new ListTag();
            for (int value : new int[] {17, 3, 29}) {
                size.add(longs ? LongTag.valueOf(value) : IntTag.valueOf(value));
            }
            tag.put("size", size);
            StructureTemplate template = new StructureTemplate();
            template.load(tag);
            assertEquals(new BlockPos(17, 3, 29), new BlockPos(template.getSize()));
        }
    }

    @Test
    void oversizedLocalCoordinatesAreRejected() {
        CompoundTag tag = new CompoundTag();
        ListTag size = new ListTag();
        size.add(LongTag.valueOf(1L << 40));
        size.add(LongTag.valueOf(1));
        size.add(LongTag.valueOf(1));
        tag.put("size", size);
        assertThrows(ArithmeticException.class, () -> new StructureTemplate().load(tag));
    }
}
