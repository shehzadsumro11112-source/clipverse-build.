// ClipVerse effect: TiltShift (Blur)
vec3 effect(vec2 uv) { float b = smoothstep(0.12, 0.45, abs(uv.y - 0.5)); vec3 s = vec3(0.0); for (int i = 0; i < 9; i++) { float a = float(i) * 0.698; s += C(uv + vec2(cos(a), sin(a)) * px * 6.0 * b); } return s / 9.0 * mix(1.0, 1.08, b); }
