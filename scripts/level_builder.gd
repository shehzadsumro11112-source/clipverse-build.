extends RefCounted
## Builds the dark castle (halls, pillars, throne room) with simple meshes and box colliders.
## Everything is created in code so there are no hand-written scene dependencies.
## World layout: the player advances along -Z. Hall A -> Hall B -> Boss arena.

const Fx = preload("res://scripts/fx.gd")
const TorchScript = preload("res://scripts/torch.gd")

const WALL_H := 11.0


static func _stone(albedo_path: String, normal_path: String, tint: Color, tile: float) -> StandardMaterial3D:
	var m := StandardMaterial3D.new()
	m.albedo_color = tint
	m.roughness = 0.92
	var a: Texture2D = Fx.load_tex(albedo_path)
	if a != null:
		m.albedo_texture = a
	var n: Texture2D = Fx.load_tex(normal_path)
	if n != null:
		m.normal_enabled = true
		m.normal_texture = n
		m.normal_scale = 1.0
	m.uv1_triplanar = true
	m.uv1_world_triplanar = true
	m.uv1_scale = Vector3(tile, tile, tile)
	return m


static func _box(parent: Node3D, center: Vector3, size: Vector3, mat: Material, collide: bool = true, shadow: bool = true) -> MeshInstance3D:
	var mi := MeshInstance3D.new()
	var bm := BoxMesh.new()
	bm.size = size
	mi.mesh = bm
	mi.material_override = mat
	mi.position = center
	if not shadow:
		mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	parent.add_child(mi)
	if collide:
		var body := StaticBody3D.new()
		body.collision_layer = 1
		body.collision_mask = 0
		var cs := CollisionShape3D.new()
		var bs := BoxShape3D.new()
		bs.size = size
		cs.shape = bs
		body.add_child(cs)
		mi.add_child(body)
	return mi


static func _pillar(parent: Node3D, x: float, z: float, height: float, radius: float, mat: Material) -> void:
	var mi := MeshInstance3D.new()
	var cm := CylinderMesh.new()
	cm.top_radius = radius * 0.92
	cm.bottom_radius = radius
	cm.height = height
	cm.radial_segments = 14
	cm.rings = 1
	mi.mesh = cm
	mi.material_override = mat
	mi.position = Vector3(x, height * 0.5, z)
	parent.add_child(mi)
	var body := StaticBody3D.new()
	body.collision_layer = 1
	body.collision_mask = 0
	var cs := CollisionShape3D.new()
	var shp := CylinderShape3D.new()
	shp.radius = radius
	shp.height = height
	cs.shape = shp
	body.add_child(cs)
	mi.add_child(body)
	# base and cap (no collision)
	var base := MeshInstance3D.new()
	var bb := BoxMesh.new()
	bb.size = Vector3(radius * 2.7, 0.5, radius * 2.7)
	base.mesh = bb
	base.material_override = mat
	base.position = Vector3(x, 0.25, z)
	parent.add_child(base)
	var cap := MeshInstance3D.new()
	cap.mesh = bb
	cap.material_override = mat
	cap.position = Vector3(x, height - 0.25, z)
	parent.add_child(cap)


static func _torch(parent: Node3D, pos: Vector3, torches: Array, big: bool = false) -> void:
	var t: Node3D = TorchScript.new()
	t.set("big", big)
	parent.add_child(t)
	t.position = pos
	torches.append(t)


static func _banner(parent: Node3D, pos: Vector3, yaw: float, mat: Material) -> void:
	var mi := MeshInstance3D.new()
	var bm := BoxMesh.new()
	bm.size = Vector3(1.6, 4.2, 0.06)
	mi.mesh = bm
	mi.material_override = mat
	mi.position = pos
	mi.rotation.y = yaw
	mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	parent.add_child(mi)
	var trim := MeshInstance3D.new()
	var tm := BoxMesh.new()
	tm.size = Vector3(1.9, 0.14, 0.12)
	trim.mesh = tm
	trim.material_override = Fx.solid(Color(0.75, 0.55, 0.15), 0.0, 0.4, 0.8)
	trim.position = Vector3(0, 2.1, 0)
	mi.add_child(trim)


## Returns: {spawn, torches, enemy_spawns, boss_pos, boss_trigger_z}
static func build(parent: Node3D) -> Dictionary:
	var root := Node3D.new()
	root.name = "Castle"
	parent.add_child(root)

	var wall_mat := _stone("res://textures/stone_wall_albedo.png", "res://textures/stone_wall_normal.png", Color(0.62, 0.6, 0.66), 0.28)
	var floor_mat := _stone("res://textures/stone_floor_albedo.png", "res://textures/stone_floor_normal.png", Color(0.7, 0.68, 0.74), 0.25)
	var pillar_mat := _stone("res://textures/stone_wall_albedo.png", "res://textures/stone_wall_normal.png", Color(0.5, 0.48, 0.55), 0.4)
	var cloth_mat := Fx.solid(Color(0.45, 0.04, 0.08), 0.15, 0.95)
	var torches: Array = []

	# ---------------- floors ----------------
	_box(root, Vector3(0, -0.5, -18), Vector3(16, 1, 52), floor_mat)      # Hall A z 8 .. -44
	_box(root, Vector3(0, -0.5, -57), Vector3(24, 1, 26), floor_mat)      # Hall B z -44 .. -70
	_box(root, Vector3(0, -0.5, -87), Vector3(33, 1, 34), floor_mat)      # Arena  z -70 .. -104

	# ---------------- walls ----------------
	var wy := WALL_H * 0.5 - 0.5
	_box(root, Vector3(0, wy, 8.5), Vector3(18, WALL_H, 1), wall_mat)                       # start wall
	_box(root, Vector3(-8.5, wy, -17.75), Vector3(1, WALL_H, 52.5), wall_mat)               # hall A left
	_box(root, Vector3(8.5, wy, -17.75), Vector3(1, WALL_H, 52.5), wall_mat)                # hall A right
	_box(root, Vector3(-10.5, wy, -44.5), Vector3(4.5, WALL_H, 1), wall_mat)                # A->B shoulders
	_box(root, Vector3(10.5, wy, -44.5), Vector3(4.5, WALL_H, 1), wall_mat)
	_box(root, Vector3(-12.5, wy, -57), Vector3(1, WALL_H, 26), wall_mat)                   # hall B
	_box(root, Vector3(12.5, wy, -57), Vector3(1, WALL_H, 26), wall_mat)
	_box(root, Vector3(-14.5, wy, -70.5), Vector3(5, WALL_H, 1), wall_mat)                  # B->arena shoulders
	_box(root, Vector3(14.5, wy, -70.5), Vector3(5, WALL_H, 1), wall_mat)
	_box(root, Vector3(-17, wy, -87), Vector3(1, WALL_H + 1, 34), wall_mat)                 # arena
	_box(root, Vector3(17, wy, -87), Vector3(1, WALL_H + 1, 34), wall_mat)
	_box(root, Vector3(0, wy + 0.5, -104.5), Vector3(35, WALL_H + 1, 1), wall_mat)          # back wall
	# gate lintel (arch look) between hall B and the arena
	_box(root, Vector3(0, 8.4, -70.5), Vector3(24, 2.4, 1.6), wall_mat, false)
	_box(root, Vector3(-11.4, 4.0, -70.5), Vector3(1.4, 8.0, 1.6), pillar_mat, true)
	_box(root, Vector3(11.4, 4.0, -70.5), Vector3(1.4, 8.0, 1.6), pillar_mat, true)
	# low parapets so enemies / player never fall off the world
	_box(root, Vector3(0, 0.5, 9.5), Vector3(20, 3, 1), wall_mat, true, false)

	# ---------------- pillars + torches ----------------
	for z in [-8.0, -18.0, -28.0, -38.0]:
		for sx in [-1.0, 1.0]:
			var px: float = 5.0 * sx
			_pillar(root, px, z, 9.0, 0.9, pillar_mat)
			_torch(root, Vector3(px - sx * 1.08, 2.7, z), torches)
	for z in [-50.0, -58.0, -66.0]:
		for sx in [-1.0, 1.0]:
			var px2: float = 7.5 * sx
			_pillar(root, px2, z, 9.0, 1.0, pillar_mat)
			_torch(root, Vector3(px2 - sx * 1.18, 2.7, z), torches)
	for z in [-80.0, -96.0]:
		for sx in [-1.0, 1.0]:
			var px3: float = 11.0 * sx
			_pillar(root, px3, z, 10.0, 1.1, pillar_mat)
			_torch(root, Vector3(px3 - sx * 1.28, 2.8, z), torches)
	# braziers
	_torch(root, Vector3(-3.5, 0.0, 2.0), torches, true)
	_torch(root, Vector3(3.5, 0.0, 2.0), torches, true)
	_torch(root, Vector3(0, 0.0, -57.0), torches, true)
	_torch(root, Vector3(-14.5, 0.0, -100.0), torches, true)
	_torch(root, Vector3(14.5, 0.0, -100.0), torches, true)
	_torch(root, Vector3(-6.0, 0.0, -98.0), torches, true)
	_torch(root, Vector3(6.0, 0.0, -98.0), torches, true)

	# ---------------- banners ----------------
	for z in [-14.0, -23.0, -33.0, -41.0]:
		_banner(root, Vector3(-7.9, 5.3, z), PI * 0.5, cloth_mat)
		_banner(root, Vector3(7.9, 5.3, z), -PI * 0.5, cloth_mat)
	for z in [-54.0, -62.0]:
		_banner(root, Vector3(-11.9, 5.3, z), PI * 0.5, cloth_mat)
		_banner(root, Vector3(11.9, 5.3, z), -PI * 0.5, cloth_mat)
	for z in [-78.0, -88.0, -98.0]:
		_banner(root, Vector3(-16.4, 5.8, z), PI * 0.5, cloth_mat)
		_banner(root, Vector3(16.4, 5.8, z), -PI * 0.5, cloth_mat)

	# ---------------- throne ----------------
	var steps_mat := floor_mat
	_box(root, Vector3(0, 0.25, -99.5), Vector3(12, 0.5, 8), steps_mat)
	_box(root, Vector3(0, 0.75, -101.0), Vector3(9, 0.5, 5), steps_mat)
	_box(root, Vector3(0, 2.8, -103.6), Vector3(3.6, 4.6, 1.2), pillar_mat)
	_box(root, Vector3(0, 1.45, -102.0), Vector3(3.0, 1.0, 2.2), pillar_mat)
	var gem := MeshInstance3D.new()
	var gm := SphereMesh.new()
	gm.radius = 0.35
	gm.height = 0.7
	gem.mesh = gm
	gem.material_override = Fx.solid(Color(1.0, 0.1, 0.1), 3.0)
	gem.position = Vector3(0, 4.6, -102.9)
	root.add_child(gem)

	# ---------------- boss rune circle ----------------
	var rune_tex: Texture2D = Fx.load_tex("res://textures/rune_circle.png")
	var rune := MeshInstance3D.new()
	var pm := PlaneMesh.new()
	pm.size = Vector2(26, 26)
	rune.mesh = pm
	var rm := StandardMaterial3D.new()
	rm.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	rm.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	rm.blend_mode = BaseMaterial3D.BLEND_MODE_ADD
	rm.albedo_color = Color(1.0, 0.35, 0.2, 0.85)
	if rune_tex != null:
		rm.albedo_texture = rune_tex
	rune.material_override = rm
	rune.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	rune.position = Vector3(0, 0.03, -88.0)
	root.add_child(rune)

	# ---------------- rubble ----------------
	var rubble_mat := _stone("res://textures/stone_wall_albedo.png", "res://textures/stone_wall_normal.png", Color(0.4, 0.38, 0.44), 0.8)
	var rng := RandomNumberGenerator.new()
	rng.seed = 1337
	for i in range(26):
		var side: float = -1.0 if rng.randf() < 0.5 else 1.0
		var rz: float = rng.randf_range(-96.0, 4.0)
		var half_w: float = 7.0
		if rz < -44.0:
			half_w = 11.0
		if rz < -70.0:
			half_w = 15.5
		var rx: float = side * (half_w - rng.randf_range(0.0, 1.4))
		var s: Vector3 = Vector3(rng.randf_range(0.4, 1.3), rng.randf_range(0.3, 0.9), rng.randf_range(0.4, 1.2))
		var rb := _box(root, Vector3(rx, s.y * 0.4, rz), s, rubble_mat, true, true)
		rb.rotation.y = rng.randf_range(0.0, PI)
		rb.rotation.z = rng.randf_range(-0.2, 0.2)

	# ---------------- low fog sprites (cheap volumetric look) ----------------
	var fog_tex: Texture2D = Fx.load_tex("res://textures/fog_soft.png")
	if fog_tex != null:
		var fm := StandardMaterial3D.new()
		fm.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
		fm.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
		fm.cull_mode = BaseMaterial3D.CULL_DISABLED
		fm.albedo_texture = fog_tex
		fm.albedo_color = Color(0.55, 0.5, 0.75, 0.16)
		fm.billboard_mode = BaseMaterial3D.BILLBOARD_ENABLED
		fm.billboard_keep_scale = true
		fm.no_depth_test = false
		var fog_pos: Array = [
			Vector3(-3, 1.3, -6), Vector3(4, 1.0, -16), Vector3(-2, 1.4, -26), Vector3(3, 1.1, -36),
			Vector3(-5, 1.2, -48), Vector3(5, 1.3, -58), Vector3(-6, 1.1, -68), Vector3(0, 1.3, -78),
			Vector3(-8, 1.2, -88), Vector3(7, 1.0, -92)]
		for fp in fog_pos:
			var q := MeshInstance3D.new()
			var qm := QuadMesh.new()
			qm.size = Vector2(11, 3.2)
			q.mesh = qm
			q.material_override = fm
			q.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
			root.add_child(q)
			q.position = fp
			var tw := q.create_tween()
			tw.set_loops()
			tw.tween_property(q, "position:x", fp.x + 2.5, 7.0 + randf() * 3.0).set_trans(Tween.TRANS_SINE)
			tw.tween_property(q, "position:x", fp.x - 2.5, 7.0 + randf() * 3.0).set_trans(Tween.TRANS_SINE)

	var spawns: Array = [
		{"kind": 0, "pos": Vector3(-3.0, 0.2, -20.0)},
		{"kind": 0, "pos": Vector3(3.0, 0.2, -24.0)},
		{"kind": 0, "pos": Vector3(0.0, 0.2, -32.0)},
		{"kind": 2, "pos": Vector3(-3.5, 0.2, -40.0)},
		{"kind": 0, "pos": Vector3(4.0, 0.2, -50.0)},
		{"kind": 1, "pos": Vector3(0.0, 0.2, -56.0)},
		{"kind": 2, "pos": Vector3(5.0, 0.2, -63.0)},
	]
	return {
		"spawn": Vector3(0, 0.3, 4.0),
		"torches": torches,
		"enemy_spawns": spawns,
		"boss_pos": Vector3(0, 0.3, -90.0),
		"boss_trigger_z": -73.5,
	}
