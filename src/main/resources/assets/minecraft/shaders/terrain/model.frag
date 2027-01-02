#version 430 core

layout(binding = 0) uniform sampler2D Diffuse;
uniform bool Cutout;
uniform vec4 ColorModulator, FogColor;
uniform float FogStart, FogEnd;

in float vertexDistance;
in float shade;
in vec4 lightMapColor, overlayColor;
in vec2 texCoord;
out vec4 fragColor;

void main() {
    vec4 color = texture(Diffuse, texCoord);
    if (Cutout && color.a < 0.1) discard;
    color *= vec4(vec3(shade), 1.0) * ColorModulator;
    color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);
    color *= lightMapColor;
    if (vertexDistance > FogStart) {
        float fog = vertexDistance < FogEnd ? smoothstep(FogStart, FogEnd, vertexDistance) : 1.0;
        color.rgb = mix(color.rgb, FogColor.rgb, fog * FogColor.a);
    }
    fragColor = color;
}
