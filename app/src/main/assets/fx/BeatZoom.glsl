// ClipVerse effect: BeatZoom (Party)
vec3 effect(vec2 uv) { float b = pow(1.0 - fract(time * 2.0), 4.0); return C((uv - 0.5) / (1.0 + 0.12 * b) + 0.5) + b * 0.08; }
