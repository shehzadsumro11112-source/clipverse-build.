extends RefCounted
## Stateless helpers: materials, particles, floating text. Every function is static.


static func load_tex(path: String) -> Texture2D:
	if ResourceLoader.exists(path):
		var r = load(path)
		if r is Texture2D:
			return r
	return null


static func solid(color: Color, emission: float = 0.0, rough: float = 0.8, metal: float = 0.0) -> StandardMaterial3D:
	var m := StandardMaterial3D.new()
	m.albedo_color = color
	m.roughness = rough
	m.metallic = metal
	if emission > 0.0:
		m.emission_enabled = true
		m.emission = color
		m.emission_energy_multiplier = emission
	return m


## Unshaded additive material, good for flames, sparks, energy.
static func glow_mat(color: Color, tex: Texture2D = null) -> StandardMaterial3D:
	var m := StandardMaterial3D.new()
	m.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	m.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	m.blend_mode = BaseMaterial3D.BLEND_MODE_ADD
	m.cull_mode = BaseMaterial3D.CULL_DISABLED
	m.vertex_color_use_as_albedo = true
	m.billboard_mode = BaseMaterial3D.BILLBOARD_PARTICLES
	m.billboard_keep_scale = true
	m.albedo_color = color
	if tex != null:
		m.albedo_texture = tex
	return m


## cfg keys: amount, life, one_shot, explosive, local, color_a, color_b, size, vel_min, vel_max,
## spread, gravity (Vector3), dir (Vector3), radius (sphere), box (Vector3), shrink (bool), tex, aabb (AABB)
static func make_particles(cfg: Dictionary) -> GPUParticles3D:
	var p := GPUParticles3D.new()
	p.amount = int(cfg.get("amount", 16))
	p.lifetime = float(cfg.get("life", 0.6))
	p.one_shot = bool(cfg.get("one_shot", false))
	p.explosiveness = float(cfg.get("explosive", 0.0))
	p.local_coords = bool(cfg.get("local", false))
	p.emitting = false
	var aabb: AABB = cfg.get("aabb", AABB(Vector3(-4, -4, -4), Vector3(8, 8, 8)))
	p.visibility_aabb = aabb

	var pm := ParticleProcessMaterial.new()
	var dir: Vector3 = cfg.get("dir", Vector3.UP)
	pm.direction = dir
	pm.spread = float(cfg.get("spread", 25.0))
	pm.initial_velocity_min = float(cfg.get("vel_min", 1.0))
	pm.initial_velocity_max = float(cfg.get("vel_max", 3.0))
	var grav: Vector3 = cfg.get("gravity", Vector3(0, -2.0, 0))
	pm.gravity = grav
	var size: float = float(cfg.get("size", 0.3))
	pm.scale_min = size * 0.6
	pm.scale_max = size
	var radius: float = float(cfg.get("radius", 0.0))
	var box: Vector3 = cfg.get("box", Vector3.ZERO)
	if box != Vector3.ZERO:
		pm.emission_shape = ParticleProcessMaterial.EMISSION_SHAPE_BOX
		pm.emission_box_extents = box
	elif radius > 0.0:
		pm.emission_shape = ParticleProcessMaterial.EMISSION_SHAPE_SPHERE
		pm.emission_sphere_radius = radius

	var ca: Color = cfg.get("color_a", Color(1, 1, 1, 1))
	var cb: Color = cfg.get("color_b", Color(1, 1, 1, 0))
	var grad := Gradient.new()
	grad.set_color(0, ca)
	grad.set_color(1, cb)
	var gt := GradientTexture1D.new()
	gt.gradient = grad
	pm.color_ramp = gt

	if bool(cfg.get("shrink", true)):
		var curve := Curve.new()
		curve.add_point(Vector2(0.0, 1.0))
		curve.add_point(Vector2(1.0, 0.0))
		var ct := CurveTexture.new()
		ct.curve = curve
		pm.scale_curve = ct

	p.process_material = pm
	var quad := QuadMesh.new()
	quad.size = Vector2(1.0, 1.0)
	var tex: Texture2D = cfg.get("tex", null)
	if tex == null:
		tex = load_tex("res://textures/soft_glow.png")
	quad.material = glow_mat(Color(1, 1, 1, 1), tex)
	p.draw_pass_1 = quad
	return p


static func _free_later(node: Node, seconds: float) -> void:
	if node == null or not node.is_inside_tree():
		return
	var tm: SceneTreeTimer = node.get_tree().create_timer(seconds)
	tm.timeout.connect(node.queue_free)


## One-shot particle burst at a world position.
static func burst(parent: Node, pos: Vector3, kind: String) -> void:
	if parent == null or not parent.is_inside_tree():
		return
	var cfg: Dictionary = {"one_shot": true, "explosive": 1.0}
	match kind:
		"hit":
			cfg.merge({"amount": 12, "life": 0.35, "color_a": Color(1.0, 0.85, 0.45, 1.0), "color_b": Color(1.0, 0.2, 0.05, 0.0), "size": 0.16, "vel_min": 3.0, "vel_max": 7.0, "spread": 180.0, "gravity": Vector3(0, -9, 0)})
		"hit_heavy":
			cfg.merge({"amount": 22, "life": 0.5, "color_a": Color(1.0, 0.9, 0.5, 1.0), "color_b": Color(1.0, 0.15, 0.05, 0.0), "size": 0.22, "vel_min": 4.0, "vel_max": 10.0, "spread": 180.0, "gravity": Vector3(0, -10, 0)})
		"death":
			cfg.merge({"amount": 28, "life": 0.9, "color_a": Color(0.8, 0.2, 1.0, 1.0), "color_b": Color(0.4, 0.0, 0.2, 0.0), "size": 0.35, "vel_min": 1.5, "vel_max": 5.0, "spread": 180.0, "gravity": Vector3(0, 1.5, 0), "radius": 0.4})
		"slam":
			cfg.merge({"amount": 30, "life": 0.8, "color_a": Color(1.0, 0.55, 0.2, 1.0), "color_b": Color(0.3, 0.1, 0.05, 0.0), "size": 0.45, "vel_min": 3.0, "vel_max": 9.0, "spread": 90.0, "gravity": Vector3(0, -6, 0), "dir": Vector3.UP, "radius": 0.8})
		"pickup":
			cfg.merge({"amount": 10, "life": 0.5, "color_a": Color(1.0, 0.9, 0.3, 1.0), "color_b": Color(1.0, 0.6, 0.1, 0.0), "size": 0.14, "vel_min": 1.0, "vel_max": 3.0, "spread": 180.0, "gravity": Vector3(0, 2, 0)})
		"levelup":
			cfg.merge({"amount": 40, "life": 1.2, "color_a": Color(0.6, 0.9, 1.0, 1.0), "color_b": Color(0.2, 0.4, 1.0, 0.0), "size": 0.25, "vel_min": 2.0, "vel_max": 6.0, "spread": 40.0, "gravity": Vector3(0, -1.0, 0), "radius": 0.6})
		"explode":
			cfg.merge({"amount": 36, "life": 0.7, "color_a": Color(1.0, 0.6, 0.15, 1.0), "color_b": Color(0.6, 0.05, 0.0, 0.0), "size": 0.55, "vel_min": 3.0, "vel_max": 9.0, "spread": 180.0, "gravity": Vector3(0, -3, 0), "radius": 0.5})
		_:
			cfg.merge({"amount": 10, "life": 0.4, "color_a": Color(1, 1, 1, 1), "color_b": Color(1, 1, 1, 0), "size": 0.15, "vel_min": 2.0, "vel_max": 5.0, "spread": 180.0})
	var p: GPUParticles3D = make_particles(cfg)
	parent.add_child(p)
	p.global_position = pos
	p.emitting = true
	_free_later(p, float(cfg["life"]) + 0.4)


## Flat expanding ring on the ground (shockwaves, skill impacts).
static func ring_wave(parent: Node, pos: Vector3, radius: float, color: Color, dur: float = 0.45) -> void:
	if parent == null or not parent.is_inside_tree():
		return
	var mi := MeshInstance3D.new()
	var cm := CylinderMesh.new()
	cm.top_radius = 1.0
	cm.bottom_radius = 1.0
	cm.height = 0.08
	cm.radial_segments = 24
	cm.rings = 1
	mi.mesh = cm
	var mat := StandardMaterial3D.new()
	mat.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	mat.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	mat.blend_mode = BaseMaterial3D.BLEND_MODE_ADD
	mat.albedo_color = color
	mi.material_override = mat
	mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	parent.add_child(mi)
	mi.global_position = Vector3(pos.x, 0.08, pos.z)
	mi.scale = Vector3(0.2, 1.0, 0.2)
	var tw := mi.create_tween()
	tw.set_parallel(true)
	tw.tween_property(mi, "scale", Vector3(radius, 1.0, radius), dur).set_ease(Tween.EASE_OUT).set_trans(Tween.TRANS_CUBIC)
	tw.tween_property(mat, "albedo_color:a", 0.0, dur)
	tw.chain().tween_callback(mi.queue_free)


## Floating damage / info number.
static func damage_number(parent: Node, pos: Vector3, text: String, color: Color, size: float = 1.0) -> void:
	if parent == null or not parent.is_inside_tree():
		return
	var l := Label3D.new()
	l.text = text
	l.modulate = color
	l.outline_modulate = Color(0, 0, 0, 1)
	l.outline_size = 10
	l.font_size = int(54.0 * size)
	l.pixel_size = 0.011
	l.billboard = BaseMaterial3D.BILLBOARD_ENABLED
	l.no_depth_test = true
	l.shaded = false
	parent.add_child(l)
	var start := pos + Vector3(randf_range(-0.35, 0.35), 0.0, randf_range(-0.35, 0.35))
	l.global_position = start
	var tw := l.create_tween()
	tw.set_parallel(true)
	tw.tween_property(l, "global_position:y", start.y + 1.5, 0.85).set_ease(Tween.EASE_OUT).set_trans(Tween.TRANS_CUBIC)
	tw.tween_property(l, "modulate:a", 0.0, 0.5).set_delay(0.4)
	tw.chain().tween_callback(l.queue_free)
