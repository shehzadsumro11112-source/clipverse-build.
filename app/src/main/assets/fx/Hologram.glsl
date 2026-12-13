// ClipVerse effect: Hologram (Glitch)
vec3 effect(vec2 uv) { vec3 c = C(uv + vec2(sin(uv.y * 50.0 + time * 10.0) * 0.003, 0.0)); float l = luma(c); vec3 h = vec3(0.2, 0.9, 1.0) * l * 1.3; h *= 0.75 + 0.25 * sin(uv.y * 400.0 - time * 30.0); return h + vec3(0.0, 0.05, 0.1); }
