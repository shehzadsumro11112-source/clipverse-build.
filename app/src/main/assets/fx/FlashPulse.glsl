// ClipVerse effect: FlashPulse (Light)
vec3 effect(vec2 uv) { float f = pow(abs(sin(time * 3.0)), 12.0); return C(uv) + f * 0.6; }
