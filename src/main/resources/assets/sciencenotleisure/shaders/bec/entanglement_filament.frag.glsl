#version 120

uniform float time;
uniform float load;

varying vec2 uv;
varying vec4 tint;

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float vnoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float fbm(vec2 p) {
    float s = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        s += a * vnoise(p);
        p = mat2(1.6, -1.2, 1.2, 1.6) * p;
        a *= 0.5;
    }
    return s;
}

void main() {
    float n = fbm(vec2(uv.x * 7.0 - time * (2.6 + load * 4.2), uv.y * 4.0 + time * 1.4));
    float packet1 = pow(max(0.0, sin(uv.x * 12.56637 - time * (4.5 + load * 5.5))), 8.0);
    float packet2 = pow(max(0.0, sin(uv.x * 18.84956 - time * (6.5 + load * 6.0) + 2.1)), 10.0);
    float endFade = smoothstep(0.0, 0.08, uv.x) * smoothstep(1.0, 0.92, uv.x);

    float core = pow(n, 1.5) * 0.85 + packet1 * 1.15 + packet2 * 0.7;

    vec3 violet = vec3(0.486, 0.227, 0.929);
    vec3 iceCyan = vec3(0.0, 0.831, 1.0);
    vec3 whiteIce = vec3(0.878, 0.969, 1.0);

    vec3 col = mix(violet, iceCyan, clamp(n * 1.3, 0.0, 1.0));
    col = mix(col, whiteIce, clamp(packet1 * 0.9 + packet2 * 0.7, 0.0, 1.0));
    col *= tint.rgb * (1.25 + load * 0.55);

    float alpha = clamp((0.18 + core * 0.95) * endFade * tint.a, 0.0, 0.96);
    gl_FragColor = vec4(col, alpha);
}
