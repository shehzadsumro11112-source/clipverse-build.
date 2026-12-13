// ClipVerse effect: RippleFx (Distortion)
vec3 effect(vec2 uv) { vec2 p = asp(uv); float r = length(p); vec2 d = p / max(r, 0.001) * sin(r * 40.0 - time * 8.0) * 0.008 * smoothstep(0.9, 0.0, r); return C(uv + vec2(d.x / ratio, d.y)); }
