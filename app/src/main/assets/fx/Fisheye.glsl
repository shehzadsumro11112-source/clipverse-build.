// ClipVerse effect: Fisheye (Distortion)
vec3 effect(vec2 uv) { vec2 p = uv * 2.0 - 1.0; float r = length(p); vec2 q = p * (1.0 - 0.35 * (1.0 - r * r)); return C(q * 0.5 + 0.5) * smoothstep(1.45, 1.2, r); }
