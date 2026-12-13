// ClipVerse effect: ColorStrobe (Party)
vec3 effect(vec2 uv) { vec3 col = hsv2rgb(vec3(floor(time * 8.0) / 6.0, 0.8, 1.0)); return C(uv) * mix(vec3(1.0), col * 1.4, 0.6); }
