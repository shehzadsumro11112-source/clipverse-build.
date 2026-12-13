// ClipVerse effect: Underwater (Nature)
vec3 effect(vec2 uv) { vec2 w = vec2(sin(uv.y * 20.0 + time * 2.0), cos(uv.x * 20.0 + time * 1.7)) * 0.004; vec3 c = C(uv + w) * vec3(0.6, 0.9, 1.05); float caus = pow(noise(uv * 12.0 + time * 0.8) * noise(uv * 9.0 - time * 0.6) * 2.0, 3.0); return c + vec3(0.4, 0.7, 0.8) * caus * 0.5; }
