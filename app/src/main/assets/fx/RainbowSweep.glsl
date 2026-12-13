// ClipVerse effect: RainbowSweep (Light)
vec3 effect(vec2 uv) { vec3 c = C(uv); float band = smoothstep(0.25, 0.0, abs(fract(uv.x * 0.6 - uv.y * 0.3 - time * 0.3) - 0.5)); return mix(c, c * hsv2rgb(vec3(fract(uv.x - time * 0.2), 0.7, 1.3)), band * 0.8); }
