#version 120

varying vec2 uv;
varying vec4 tint;

void main() {
    float d = dot(uv, uv);
    float intensity = exp2(-10.0 * d) + 0.14 * max(0.0, 1.0 - d);
    gl_FragColor = vec4(tint.rgb, tint.a * intensity);
}
