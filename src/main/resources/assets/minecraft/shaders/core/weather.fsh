#version 150

#moj_import <fog.glsl>

uniform sampler2D RainSampler;
uniform sampler2D SnowSampler;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;

in float vertexDistance;
in vec2 texCoord;
in vec4 vertexColor;
flat in int precipitation;
out vec4 fragColor;

void main() {
    // Explicit gradients keep sampling defined across adjacent rain/snow primitives.
    vec2 dx = dFdx(texCoord);
    vec2 dy = dFdy(texCoord);
    vec4 color = (precipitation == 2 ? textureGrad(SnowSampler, texCoord, dx, dy)
                                   : textureGrad(RainSampler, texCoord, dx, dy)) * vertexColor;
    if (color.a < 0.1) discard;
    fragColor = linear_fog(color, vertexDistance, FogStart, FogEnd, FogColor);
}
