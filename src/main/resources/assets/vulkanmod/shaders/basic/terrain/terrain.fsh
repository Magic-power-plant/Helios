#version 450

#include "light.glsl"
#include "fog.glsl"

layout(binding = 2) uniform sampler2D Sampler0;

layout(push_constant) uniform TerrainConstants {
    layout(offset = 12) float AlphaCutout;
    layout(offset = 80) vec4 FogColor;
    float FogEnvironmentalStart;
    float FogEnvironmentalEnd;
    float FogRenderDistanceStart;
    float FogRenderDistanceEnd;
};

layout(location = 0) in vec4 vertexColor;
layout(location = 1) in vec2 texCoord0;
#ifdef CUTOUT_VERTEX_FOG
layout(location = 2) in float fogValue;
#else
layout(location = 2) in float sphericalVertexDistance;
layout(location = 3) in float cylindricalVertexDistance;
#endif

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 color = texture(Sampler0, texCoord0) * vertexColor;
    if (color.a < AlphaCutout) {
        discard;
    }
#ifdef CUTOUT_VERTEX_FOG
    fragColor = vec4(mix(color.rgb, FogColor.rgb, fogValue * FogColor.a), color.a);
#else
#ifdef CUTOUT_SHARED_FOG
    // The stock fog ranges coincide. A monotone ramp commutes with max after interpolation.
    if (FogEnvironmentalStart == FogRenderDistanceStart && FogEnvironmentalEnd == FogRenderDistanceEnd) {
        float value = linear_fog_value(max(sphericalVertexDistance, cylindricalVertexDistance),
                                      FogEnvironmentalStart, FogEnvironmentalEnd);
        fragColor = vec4(mix(color.rgb, FogColor.rgb, value * FogColor.a), color.a);
        return;
    }
#endif
    fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
#endif
}
