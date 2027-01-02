#version 150

#moj_import <fog.glsl>

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform int FogShape;
uniform float GameTime;
uniform ivec3 CameraBlock;
uniform vec3 CameraFraction;
uniform int Radius;
uniform float RainLevel;
uniform usampler2D ColumnSampler;
uniform sampler2D LightSampler;

out float vertexDistance;
out vec2 texCoord;
out vec4 vertexColor;
flat out int precipitation;

const int CORNERS[6] = int[6](0, 1, 2, 2, 3, 0);
const float TAU = 6.28318530718;

float random01(uint seed) {
    seed ^= seed >> 16u;
    seed *= 0x7feb352du;
    seed ^= seed >> 15u;
    seed *= 0x846ca68bu;
    seed ^= seed >> 16u;
    return float(seed >> 8u) / 16777216.0;
}

void main() {
    int diameter = 2 * Radius + 1;
    ivec2 offset = ivec2(gl_InstanceID % diameter, gl_InstanceID / diameter) - ivec2(Radius);
    ivec2 texel = (CameraBlock.xz + offset) & ivec2(31);
    uint column = texelFetch(ColumnSampler, texel, 0).r;
    precipitation = int((column >> 20u) & 3u);

    // The center column has no billboard direction (the legacy quad was degenerate).
    if (precipitation == 0 || all(equal(offset, ivec2(0)))) {
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }

    int height = int(column & 4095u);
    if (height >= 2048) height -= 4096;
    int bottom = max(height, CameraBlock.y - Radius);
    int top = CameraBlock.y + Radius;
    int corner = CORNERS[gl_VertexID];
    bool right = corner == 1 || corner == 2;
    bool upper = corner < 2;
    vec2 center = vec2(offset) + vec2(0.5) - CameraFraction.xz;
    vec2 direction = normalize(vec2(-offset.y, offset.x));
    vec2 horizontal = center + direction * (right ? 0.5 : -0.5);
    vec3 position = vec3(horizontal.x, float((upper ? top : bottom) - CameraBlock.y) - CameraFraction.y, horizontal.y);
    gl_Position = ProjMat * ModelViewMat * vec4(position, 1.0);
    vertexDistance = fog_distance(ModelViewMat, position, FogShape);

    uint seed = column >> 22u;
    bool snow = precipitation == 2;
    texCoord = vec2(right ? 1.0 : 0.0, float(upper ? bottom : top) * 0.25);
    if (snow) {
        float phase = random01(seed + 1u) * TAU;
        float swayTime = GameTime * (TAU / 4096.0);
        texCoord.x += random01(seed + 1024u) + 0.35 * sin(swayTime * 29.0 + phase);
        texCoord.y += random01(seed + 2048u) - mod(GameTime, 512.0) / 512.0 + 0.15 * sin(swayTime * 17.0 + phase);
    } else {
        float scroll = mod(GameTime + float(seed & 31u), 32.0) / 32.0;
        texCoord.y -= scroll * (3.0 + random01(seed));
    }

    ivec2 light = ivec2((column >> 12u) & 15u, (column >> 16u) & 15u);
    if (snow) light = (light * 3 + 15) / 4;
    float distanceSquared = dot(center, center) / float(Radius * Radius);
    float alpha = clamp((0.5 + (1.0 - distanceSquared) * (snow ? 0.3 : 0.5)) * RainLevel, 0.0, 1.0);
    vertexColor = texelFetch(LightSampler, light, 0) * vec4(1.0, 1.0, 1.0, alpha);
}
