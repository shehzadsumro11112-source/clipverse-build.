// ClipVerse effect: Thermal (Basic)
vec3 effect(vec2 uv) { float l = luma(C(uv)); return hsv2rgb(vec3(0.7 - l * 0.7, 1.0, 0.4 + l * 0.6)); }
