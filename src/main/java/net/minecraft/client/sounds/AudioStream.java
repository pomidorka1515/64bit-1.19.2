package net.minecraft.client.sounds;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;

import javax.sound.sampled.AudioFormat;

@OnlyIn(Dist.CLIENT)
public interface AudioStream extends Closeable {
    AudioFormat getFormat();

    ByteBuffer read(int pSize) throws IOException;
}
