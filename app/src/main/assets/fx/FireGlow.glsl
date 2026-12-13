// ClipVerse effect: FireGlow (Nature)
vec3 effect(vec2 uv) { vec3 c = C(uv); float n = noise(vec2(uv.x * 8.0, uv.y * 4.0 - time * 3.0)); float h = smoothstep(0.45, 0.0, uv.y - n * 0.18); vec3 fire = mix(vec3(1.0, 0.2, 0.0), vec3(1.0, 0.85, 0.2), smoothstep(0.0, 0.3, h * n)); return mix(c, 1.0 - (1.0 - c) * (1.0 - fire), h * 0.85); }
