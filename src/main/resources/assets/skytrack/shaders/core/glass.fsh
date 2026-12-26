#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;

// rg: position inside the panel (0..1), b: blur radius, a: corner radius (both in pixels / 255)
layout(location = 0) in vec4 vertexColor;

layout(location = 0) out vec4 fragColor;

const int TAPS = 48;
const float GOLDEN_ANGLE = 2.39996323;

void main() {
    vec2 texel = 1.0 / vec2(textureSize(Sampler0, 0));
    float blur = vertexColor.b * 255.0;
    vec3 sum = vec3(0.0);
    float total = 0.0;
    for (int i = 0; i < TAPS; i++) {
        float t = (float(i) + 0.5) / float(TAPS);
        float angle = float(i) * GOLDEN_ANGLE;
        float weight = exp(-2.0 * t);
        vec2 offset = vec2(cos(angle), sin(angle)) * sqrt(t) * blur;
        sum += texture(Sampler0, (gl_FragCoord.xy + offset) * texel).rgb * weight;
        total += weight;
    }

    // Rounded corners
    vec2 size = 1.0 / max(vec2(length(vec2(dFdx(vertexColor.r), dFdy(vertexColor.r))),
                               length(vec2(dFdx(vertexColor.g), dFdy(vertexColor.g)))), vec2(1e-6));
    float corner = vertexColor.a * 255.0;
    vec2 q = abs(vertexColor.rg - 0.5) * size - size * 0.5 + corner;
    float distance = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - corner;
    fragColor = vec4(sum / total, clamp(0.5 - distance, 0.0, 1.0));
}
