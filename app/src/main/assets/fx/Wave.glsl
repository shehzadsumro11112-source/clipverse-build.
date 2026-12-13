// ClipVerse effect: Wave (Distortion)
vec3 effect(vec2 uv) { return C(uv + vec2(sin(uv.y * 12.0 + time * 3.0) * 0.015, cos(uv.x * 10.0 + time * 2.0) * 0.01)); }
