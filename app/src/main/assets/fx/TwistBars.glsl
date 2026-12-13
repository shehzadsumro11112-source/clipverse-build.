// ClipVerse effect: TwistBars (Distortion)
vec3 effect(vec2 uv) { float b = floor(uv.y * 10.0); return C(uv + vec2(sin(time * 3.0 + b) * 0.03, 0.0)); }
