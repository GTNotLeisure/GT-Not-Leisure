#version 120
varying vec2 uv;
uniform float time;

void main() {
    float h = uv.y;
    float phase = 6.2831853 * uv.x;
    float shafts = pow(0.5 + 0.5 * cos(24.0 * phase + 1.8 * h - time), 15.0);
    float threads = pow(0.5 + 0.5 * cos(96.0 * phase - 4.0 * h + time), 20.0);
    float sweep = pow(0.5 + 0.5 * cos(31.4159 * h - 4.0 * time), 30.0);
    float fade = 1.0 - smoothstep(0.56, 1.0, h);
    float light = 0.08 + 0.36 * shafts + 0.15 * threads + 0.18 * sweep;
    vec3 tint = mix(vec3(0.28, 1.0, 0.97), vec3(0.32, 0.52, 1.0), h);
    gl_FragColor = vec4(tint, light * fade * (1.0 - 0.62 * h));
}
