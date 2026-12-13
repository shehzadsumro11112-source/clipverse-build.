// ClipVerse effect: HeatHazeFx (Distortion)
vec3 effect(vec2 uv) { vec2 w = vec2(noise(vec2(uv.x * 20.0, uv.y * 30.0 - time * 4.0)) - 0.5, 0.0) * 0.012; return C(uv + w); }
