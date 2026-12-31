package net.minecraft.network.protocol.game;

import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.EndRingsMode;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;
import net.minecraft.world.level.levelgen.synth.GenerationContext;
import net.minecraft.world.level.levelgen.synth.GeneratorConfig;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

/** On-demand server diagnostics. Sampling never requests or generates chunks. */
public final class WorldgenDebug {
    public static final ResourceLocation CHANNEL = new ResourceLocation("minecraft", "worldgen_debug");

    private WorldgenDebug() {}

    public static ClientboundCustomPayloadPacket sample(ServerPlayer player) {
        BlockPos pos = player.blockPosition();
        ServerChunkCache chunks = player.getLevel().getChunkSource();
        var data = player.getServer().getWorldData();
        try (var ignored = EndRingsMode.open(data.endRings())) {
            return sample(player.getLevel().dimension().location(), chunks.getGenerator(), chunks.randomState(), pos, data.generatorConfig());
        }
    }

    static ClientboundCustomPayloadPacket sample(ResourceLocation dimension, ChunkGenerator generator, RandomState randomState, BlockPos pos, GeneratorConfig config) {
        List<String> lines = new ArrayList<>();
        if (generator instanceof FlatLevelSource) {
            return createPacket(dimension, lines);
        }

        BlendedNoise.beginDebugCapture();
        ImprovedNoise.beginDebugCapture();
        try (var ignored = GenerationContext.open(config)) {
            // Include all generator F3 diagnostics in the same payload as the noise captures.
            lines.add(config.debugLine(EndRingsMode.isEnabled()));
            generator.addDebugScreenInfo(lines, randomState, pos);
            int blendedSampleY = generator instanceof NoiseBasedChunkGenerator noiseGenerator && noiseGenerator.stable(NoiseGeneratorSettings.NETHER) ? 127 : 255;
            if (pos.getY() > blendedSampleY) {
                // The density router can skip blended noise at the upper slide boundary too.
                // Sample it directly for display only, retaining the player's full X/Z.
                var context = new DensityFunction.SinglePointContext(pos.getX(), blendedSampleY, pos.getZ());
                randomState
                        .router()
                        .finalDensity()
                        .mapAll(
                                new DensityFunction.Visitor() {
                                    public DensityFunction apply(DensityFunction function) {
                                        if (function instanceof BlendedNoise noise)
                                            noise.compute(context);
                                        return function;
                                    }
                                });
            }
            lines.add(BlendedNoise.getDebugString2());
            lines.add(BlendedNoise.getDebugString());
            if (pos.getY() >= 256) {
                // ImprovedNoise is also sampled by later router diagnostics, not just
                // BlendedNoise. Replay the full diagnostic order at 255 so its last
                // captured sample matches the actual F3 payload at that height.
                generator.addDebugScreenInfo(new ArrayList<>(), randomState, new BlockPos(pos.getX(), 255, pos.getZ()));
            }
            lines.add(ImprovedNoise.getDebugString());
            lines.add(ImprovedNoise.getDebugString2());
        } finally {
            ImprovedNoise.endDebugCapture();
            BlendedNoise.endDebugCapture();
        }
        // The End does not use the biome surface-info noise sampled by this probe.
        if (!(generator instanceof NoiseBasedChunkGenerator noiseGenerator && noiseGenerator.stable(NoiseGeneratorSettings.END))) {
            SimplexNoise.beginDebugCapture();
            try (var ignored = GenerationContext.open(config)) {
                Biome.BIOME_INFO_NOISE.getValueScaled(pos.getX(), pos.getZ(), 1.0D, false);
                lines.add(SimplexNoise.getDebugString());
            } finally {
                SimplexNoise.endDebugCapture();
            }
        }
        return createPacket(dimension, lines);
    }

    private static ClientboundCustomPayloadPacket createPacket(ResourceLocation dimension, List<String> lines) {
        FriendlyByteBuf data = new FriendlyByteBuf(Unpooled.buffer());
        data.writeResourceLocation(dimension);
        data.writeVarInt(lines.size());
        for (String line : lines) data.writeUtf(line);
        return new ClientboundCustomPayloadPacket(CHANNEL, data);
    }
}
