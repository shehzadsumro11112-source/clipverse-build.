// ClipVerse effect: Noir (Retro)
vec3 effect(vec2 uv) { float l = luma(C(uv)); l = smoothstep(0.08, 0.92, l); l *= 1.0 - smoothstep(0.35, 0.85, length(uv - 0.5)); return vec3(l) + (rnd(uv * 300.0 + time) - 0.5) * 0.06; }
