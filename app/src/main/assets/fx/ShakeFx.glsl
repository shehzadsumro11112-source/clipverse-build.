// ClipVerse effect: ShakeFx (Basic)
vec3 effect(vec2 uv) { vec2 j = vec2(noise(vec2(time * 8.0, 1.0)) - 0.5, noise(vec2(1.0, time * 8.0)) - 0.5) * 0.04; return C((uv - 0.5) * 0.94 + 0.5 + j); }
