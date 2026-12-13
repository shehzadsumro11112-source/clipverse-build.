// ClipVerse effect: ZoomOut (Basic)
vec3 effect(vec2 uv) { float z = 1.25 - 0.25 * smoothstep(0.0, 3.0, time); return C((uv - 0.5) / z + 0.5); }
