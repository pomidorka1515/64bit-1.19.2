package net.minecraft.client.renderer.chunk;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.lwjgl.opengl.GL20C;

/** Links internal GL programs, outside the resource-pack shader namespace. */
final class GpuRenderProgram {
    static int link(String name, int type) {
        return link(name, type, null, 0);
    }

    static int link(String first, int firstType, String second, int secondType) {
        int program = GL20C.glCreateProgram();
        boolean linked = false;
        try {
            attach(program, first, firstType);
            if (second != null) attach(program, second, secondType);
            GL20C.glLinkProgram(program);
            if (GL20C.glGetProgrami(program, GL20C.GL_LINK_STATUS) == 0) {
                throw new IllegalStateException(first + ": " + GL20C.glGetProgramInfoLog(program));
            }
            linked = true;
            return program;
        } finally {
            if (!linked) GL20C.glDeleteProgram(program);
        }
    }

    private static void attach(int program, String name, int type) {
        String source = read(name);
        for (String header : new String[] {"hiz_test.glsl", "terrain_tiles.glsl", "block_entity_instances.glsl"}) {
            String include = "#include \"" + header + "\"";
            if (source.contains(include)) source = source.replace(include, read(header));
        }
        int shader = GL20C.glCreateShader(type);
        try {
            GL20C.glShaderSource(shader, source);
            GL20C.glCompileShader(shader);
            if (GL20C.glGetShaderi(shader, GL20C.GL_COMPILE_STATUS) == 0) {
                throw new IllegalStateException(name + ": " + GL20C.glGetShaderInfoLog(shader));
            }
            GL20C.glAttachShader(program, shader);
        } finally {
            GL20C.glDeleteShader(shader);
        }
    }

    private static String read(String name) {
        String path = "/assets/minecraft/shaders/terrain/" + name;
        try (var stream = GpuRenderProgram.class.getResourceAsStream(path)) {
            if (stream == null) throw new IOException("Missing " + path);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new IllegalStateException("Unable to load GPU renderer shader " + name, failure);
        }
    }
}
