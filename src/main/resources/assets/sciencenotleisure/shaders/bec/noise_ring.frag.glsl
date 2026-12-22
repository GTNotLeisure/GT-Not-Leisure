#version 120

uniform sampler2D previous;
uniform vec2 uMaskSize;
uniform float weight;
uniform bool first;
void main() {
  vec2 stepUv = 0.5 / uMaskSize;
  vec2 uv = gl_FragCoord.xy * stepUv;
  vec4 c = texture2D(previous, uv);
  if (c.a > 0.5) { gl_FragColor = c; return; }
  float covered = 0.0;
  for (int y = -1; y <= 1; y++) {
    for (int x = -1; x <= 1; x++) {
      covered = max(covered, texture2D(previous, uv + vec2(float(x), float(y)) * stepUv).a);
    }
  }
  gl_FragColor = vec4(c.r, first ? covered : 0.0, covered * weight, covered);
}
