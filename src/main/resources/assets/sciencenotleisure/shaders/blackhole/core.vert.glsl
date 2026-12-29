#version 120

uniform float radius;

varying vec2 position;
varying vec2 axis;
varying float elevation;
varying float azimuth;

void main() {
    vec3 center = gl_ModelViewMatrix[3].xyz;
    vec3 view = normalize(-center);
    vec3 normal = normalize(gl_ModelViewMatrix[1].xyz);
    vec3 line = cross(normal, view);
    vec2 tangent = line.xy;
    axis = dot(tangent, tangent) < 0.000001 ? vec2(1.0, 0.0) : normalize(tangent);
    elevation = dot(normal, view);
    vec2 polar = vec2(dot(view, gl_ModelViewMatrix[2].xyz), dot(view, gl_ModelViewMatrix[0].xyz));
    azimuth = dot(polar, polar) < 0.000001 ? 0.0 : atan(polar.y, polar.x);
    position = gl_Vertex.xy;
    gl_Position = gl_ProjectionMatrix * vec4(center + vec3(position * radius, 0.0), 1.0);
}
