#version 120

uniform float radius;
uniform float time;
uniform float size;
uniform bool steam;

varying vec2 uv;
varying vec4 tint;

void main() {
    uv = gl_Vertex.xy;
    float id = gl_Vertex.z;
    vec4 seed = fract(id * vec4(0.75487767, 0.56984029, 0.43857803, 0.85667488));
    float phase = fract(seed.x + time * (0.032 + seed.y * 0.055));
    float r = 4.68 - 3.52 * phase;
    float a = 6.2831853 * seed.z + 4.4 * phase + 4.7 * phase * phase;
    float tilt = (seed.w - 0.5) * mix(0.16, 1.24, step(0.62, seed.y));
    float h = sin(a + id) * tilt * (r - 0.65);
    vec2 orbit = vec2(cos(a), sin(a));
    vec3 pos = vec3(r * orbit.x, h, r * orbit.y);
    vec3 velocity = vec3(-orbit.y, cos(a + id) * tilt, orbit.x);
    vec4 eye = gl_ModelViewMatrix * vec4(radius * pos, 1.0);
    vec2 tangent = (gl_ModelViewMatrix * vec4(velocity, 0.0)).xy;
    tangent *= inversesqrt(max(0.00001, dot(tangent, tangent)));
    float flare = seed.z * seed.z;
    float width = clamp(0.009 + 0.018 * flare, 1.25 / size, 4.2 / size);
    float lengthScale = 1.2 + 3.6 * phase * phase + seed.w * 0.8;
    eye.xy += radius * width * (uv.x * tangent * lengthScale + uv.y * vec2(-tangent.y, tangent.x));
    gl_Position = gl_ProjectionMatrix * eye;
    float fade = smoothstep(0.0, 0.14, phase) * (1.0 - smoothstep(0.84, 1.0, phase));
    vec3 center = gl_ModelViewMatrix[3].xyz;
    vec2 projected = eye.xy * (center.z / min(eye.z, -0.01)) - center.xy;
    fade *= smoothstep(0.87, 1.55, length(projected) / radius);
    float sparkle = 0.76 + 0.24 * sin(3.0 * time + id);
    vec3 color = steam ? vec3(1.0, 0.32, 0.05) : vec3(0.32, 0.45, 1.0);
    tint = vec4(mix(color, vec3(1.0, 0.92, 0.71), flare * phase),
        fade * sparkle * (0.39 + flare) * smoothstep(12.0, 35.0, size));
}
