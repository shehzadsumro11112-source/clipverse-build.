// ClipVerse effect: Fog (Nature)
vec3 effect(vec2 uv) { vec3 c = C(uv); float f = noise(uv * vec2(ratio, 1.0) * 3.0 + vec2(time * 0.15, 0.0)) * 0.6 + noise(uv * 7.0 - vec2(time * 0.1, 0.0)) * 0.4; return mix(c, vec3(0.85, 0.88, 0.92), f * 0.55 * smoothstep(1.0, 0.2, uv.y)); }
