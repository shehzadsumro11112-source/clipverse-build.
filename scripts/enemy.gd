extends CharacterBody3D
## Demon enemies: GRUNT (melee), BRUTE (slow, ground slam), CASTER (fireballs). Built from simple meshes.
## boss.gd extends this script and overrides _configure(), _build_visual() and _ai().
## Set `kind` BEFORE add_child().

const Fx = preload("res://scripts/fx.gd")
const ProjectileScript = preload("res://scripts/projectile.gd")
const TelegraphScript = preload("res://scripts/telegraph.gd")

enum Kind { GRUNT, BRUTE, CASTER, BOSS }
enum AI { IDLE, CHASE, WINDUP, RECOVER, STAGGER, DEAD }

var kind: int = 0
var max_hp: float = 70.0
var hp: float = 70.0
var dmg: float = 14.0
var move_speed: float = 3.6
var attack_range: float = 1.9
var aggro_range: float = 15.0
var hit_radius: float = 0.55
var xp_reward: int = 25
var loot_coins: int = 3
var marker_height: float = 2.4
var windup_time: float = 0.55
var recover_time: float = 0.6
var atk_cd_time: float = 1.2
var vis_scale: float = 1.0
var dead: bool = false
var awake: bool = true
var armor: bool = false

var ai_state: int = AI.IDLE
var state_t: float = 0.0
var atk_cd: float = 0.5
var want: Vector3 = Vector3.ZERO
var kb: Vector3 = Vector3.ZERO
var pose: int = 0                 # 0 idle, 1 wind-up (arm raised), 2 strike (arm down)
var strafe_sign: float = 1.0

var player = null
var game = null
var vis: Node3D = null
var arm_r: Node3D = null
var arm_l: Node3D = null
var leg_l: Node3D = null
var leg_r: Node3D = null
var body_mat: StandardMaterial3D = null
var eye_mat: StandardMaterial3D = null
var col_shape: CollisionShape3D = null
var flash_t: float = 0.0
var _t: float = 0.0


func _ready() -> void:
	collision_layer = 4
	collision_mask = 1 | 2 | 4
	add_to_group("enemies")
	game = get_tree().get_first_node_in_group("game")
	player = get_tree().get_first_node_in_group("player")
	strafe_sign = 1.0 if randf() < 0.5 else -1.0
	atk_cd = randf_range(0.4, 1.4)
	_t = randf() * 10.0
	_configure()
	hp = max_hp
	_build_collision()
	_build_visual()


# ------------------------------------------------------------------ hooks (overridden by the boss)
func _configure() -> void:
	if kind == Kind.BRUTE:
		max_hp = 230.0
		dmg = 30.0
		move_speed = 2.6
		attack_range = 2.5
		hit_radius = 0.95
		xp_reward = 80
		loot_coins = 8
		marker_height = 3.5
		windup_time = 0.95
		recover_time = 0.9
		atk_cd_time = 1.6
		vis_scale = 1.55
		armor = true
	elif kind == Kind.CASTER:
		max_hp = 60.0
		dmg = 16.0
		move_speed = 3.0
		attack_range = 12.0
		hit_radius = 0.5
		xp_reward = 45
		loot_coins = 5
		marker_height = 2.6
		windup_time = 0.85
		recover_time = 0.7
		atk_cd_time = 2.3
		vis_scale = 0.95
	else:
		max_hp = 75.0
		dmg = 14.0
		move_speed = 3.7
		attack_range = 1.9
		hit_radius = 0.55
		xp_reward = 28
		loot_coins = 3
		marker_height = 2.4
		windup_time = 0.55
		recover_time = 0.6
		atk_cd_time = 1.2
		vis_scale = 1.0


func _build_visual() -> void:
	if kind == Kind.BRUTE:
		_build_demon(Color(0.28, 0.1, 0.1), Color(1.0, 0.25, 0.1), vis_scale, true)
	elif kind == Kind.CASTER:
		_build_demon(Color(0.22, 0.1, 0.32), Color(0.8, 0.3, 1.0), vis_scale, false)
	else:
		_build_demon(Color(0.45, 0.1, 0.1), Color(1.0, 0.8, 0.15), vis_scale, true)


func _on_death() -> void:
	if game != null:
		game.on_enemy_killed(self)


# ------------------------------------------------------------------ building
func _build_collision() -> void:
	col_shape = CollisionShape3D.new()
	var cap := CapsuleShape3D.new()
	cap.radius = maxf(hit_radius * 0.8, 0.4)
	cap.height = 1.9 * vis_scale
	col_shape.shape = cap
	col_shape.position = Vector3(0.0, cap.height * 0.5, 0.0)
	add_child(col_shape)


func _mesh(parent: Node3D, mesh: Mesh, mat: Material, pos: Vector3) -> MeshInstance3D:
	var mi := MeshInstance3D.new()
	mi.mesh = mesh
	mi.material_override = mat
	mi.position = pos
	parent.add_child(mi)
	return mi


func _build_demon(body_col: Color, glow_col: Color, s: float, horns: bool) -> void:
	vis = Node3D.new()
	vis.scale = Vector3.ONE * s
	add_child(vis)
	body_mat = Fx.solid(body_col, 0.0, 0.75)
	body_mat.emission_enabled = true
	body_mat.emission = Color(1.0, 0.25, 0.2)
	body_mat.emission_energy_multiplier = 0.0
	var dark_mat: StandardMaterial3D = Fx.solid(body_col.darkened(0.45), 0.0, 0.8)
	eye_mat = Fx.solid(glow_col, 3.0)

	# legs
	var lm := CapsuleMesh.new()
	lm.radius = 0.12
	lm.height = 0.85
	leg_l = Node3D.new()
	leg_l.position = Vector3(-0.17, 0.85, 0.0)
	vis.add_child(leg_l)
	_mesh(leg_l, lm, dark_mat, Vector3(0.0, -0.42, 0.0))
	leg_r = Node3D.new()
	leg_r.position = Vector3(0.17, 0.85, 0.0)
	vis.add_child(leg_r)
	_mesh(leg_r, lm, dark_mat, Vector3(0.0, -0.42, 0.0))

	# torso + belly plate
	var tm := CapsuleMesh.new()
	tm.radius = 0.38
	tm.height = 1.1
	_mesh(vis, tm, body_mat, Vector3(0.0, 1.25, 0.0))
	var bm := BoxMesh.new()
	bm.size = Vector3(0.45, 0.5, 0.12)
	_mesh(vis, bm, dark_mat, Vector3(0.0, 1.2, -0.34))

	# head
	var hm := SphereMesh.new()
	hm.radius = 0.27
	hm.height = 0.54
	hm.radial_segments = 12
	hm.rings = 6
	_mesh(vis, hm, body_mat, Vector3(0.0, 1.95, 0.0))
	var em := SphereMesh.new()
	em.radius = 0.05
	em.height = 0.1
	em.radial_segments = 6
	em.rings = 3
	_mesh(vis, em, eye_mat, Vector3(-0.1, 1.99, -0.23))
	_mesh(vis, em, eye_mat, Vector3(0.1, 1.99, -0.23))

	# horns
	if horns:
		var hornm := CylinderMesh.new()
		hornm.top_radius = 0.0
		hornm.bottom_radius = 0.07
		hornm.height = 0.45
		hornm.radial_segments = 6
		var h1: MeshInstance3D = _mesh(vis, hornm, dark_mat, Vector3(-0.18, 2.27, 0.0))
		h1.rotation.z = 0.4
		var h2: MeshInstance3D = _mesh(vis, hornm, dark_mat, Vector3(0.18, 2.27, 0.0))
		h2.rotation.z = -0.4

	# arms with claws
	var am := CapsuleMesh.new()
	am.radius = 0.1
	am.height = 0.8
	var cm := CylinderMesh.new()
	cm.top_radius = 0.0
	cm.bottom_radius = 0.07
	cm.height = 0.35
	cm.radial_segments = 5
	arm_r = Node3D.new()
	arm_r.position = Vector3(0.5, 1.6, 0.0)
	vis.add_child(arm_r)
	_mesh(arm_r, am, body_mat, Vector3(0.0, -0.4, 0.0))
	var claw_r: MeshInstance3D = _mesh(arm_r, cm, eye_mat, Vector3(0.0, -0.95, -0.05))
	claw_r.rotation.x = PI
	arm_l = Node3D.new()
	arm_l.position = Vector3(-0.5, 1.6, 0.0)
	vis.add_child(arm_l)
	_mesh(arm_l, am, body_mat, Vector3(0.0, -0.4, 0.0))
	var claw_l: MeshInstance3D = _mesh(arm_l, cm, eye_mat, Vector3(0.0, -0.95, -0.05))
	claw_l.rotation.x = PI

	if kind == Kind.CASTER:
		# glowing orb between the hands
		var om := SphereMesh.new()
		om.radius = 0.16
		om.height = 0.32
		om.radial_segments = 8
		om.rings = 4
		_mesh(vis, om, eye_mat, Vector3(0.0, 1.55, -0.65))


# ------------------------------------------------------------------ frame update
func _process(delta: float) -> void:
	if vis == null:
		return
	_t += delta
	if dead:
		return
	var moving: bool = Vector2(velocity.x, velocity.z).length() > 0.6
	var swing: float = sin(_t * 9.0) * 0.7 if moving else 0.0
	if leg_l != null:
		leg_l.rotation.x = lerpf(leg_l.rotation.x, swing, 1.0 - exp(-14.0 * delta))
		leg_r.rotation.x = lerpf(leg_r.rotation.x, -swing, 1.0 - exp(-14.0 * delta))
	var arm_target: float = 0.15 + sin(_t * 2.0) * 0.05
	var arm_speed: float = 8.0
	if pose == 1:
		arm_target = 2.7
		arm_speed = 7.0
	elif pose == 2:
		arm_target = 0.35
		arm_speed = 30.0
	if arm_r != null:
		arm_r.rotation.x = lerpf(arm_r.rotation.x, arm_target, 1.0 - exp(-arm_speed * delta))
		var lt: float = arm_target if kind == Kind.CASTER or kind == Kind.BOSS else 0.15
		arm_l.rotation.x = lerpf(arm_l.rotation.x, lt, 1.0 - exp(-arm_speed * delta))
	var hover: float = 0.0
	if kind == Kind.CASTER:
		hover = 0.35 + sin(_t * 2.2) * 0.1
	vis.position.y = hover + (absf(sin(_t * 9.0)) * 0.05 if moving else 0.0)
	flash_t = maxf(0.0, flash_t - delta)
	if body_mat != null:
		body_mat.emission_energy_multiplier = flash_t * 14.0 + (0.8 if pose == 1 else 0.0)
	if eye_mat != null:
		eye_mat.emission_energy_multiplier = 3.0 + (4.0 if pose == 1 else 0.0)


func _physics_process(delta: float) -> void:
	if dead:
		return
	if player == null or not is_instance_valid(player):
		player = get_tree().get_first_node_in_group("player")
		return
	if not is_on_floor():
		velocity.y -= 26.0 * delta
	else:
		velocity.y = 0.0
	want = Vector3.ZERO
	if awake and not player.dead:
		_ai(delta)
	else:
		pose = 0
	kb = kb.move_toward(Vector3.ZERO, 22.0 * delta)
	velocity.x = want.x + kb.x
	velocity.z = want.z + kb.z
	move_and_slide()


# ------------------------------------------------------------------ AI
func _fwd() -> Vector3:
	var y: float = vis.rotation.y if vis != null else 0.0
	return Vector3(-sin(y), 0.0, -cos(y))


func _face(dir: Vector3, delta: float, speed: float) -> void:
	if vis != null and dir.length() > 0.01:
		vis.rotation.y = lerp_angle(vis.rotation.y, atan2(-dir.x, -dir.z), 1.0 - exp(-speed * delta))


func _set_state(s: int) -> void:
	ai_state = s
	state_t = 0.0


func _separation() -> Vector3:
	var push := Vector3.ZERO
	for o in get_tree().get_nodes_in_group("enemies"):
		if o == self or o.dead:
			continue
		var d: Vector3 = global_position - o.global_position
		d.y = 0.0
		var l: float = d.length()
		if l < 1.7 and l > 0.001:
			push += d / l * (1.7 - l)
	return push.limit_length(1.5)


func _ai(delta: float) -> void:
	state_t += delta
	atk_cd = maxf(0.0, atk_cd - delta)
	var to_p: Vector3 = player.global_position - global_position
	to_p.y = 0.0
	var dist: float = to_p.length()
	var dir: Vector3 = Vector3.ZERO
	if dist > 0.001:
		dir = to_p / dist

	if ai_state == AI.IDLE:
		pose = 0
		if dist < aggro_range:
			_set_state(AI.CHASE)
	elif ai_state == AI.CHASE:
		pose = 0
		_face(dir, delta, 10.0)
		if kind == Kind.CASTER:
			if dist < 6.0:
				want = -dir * move_speed
			elif dist > 10.5:
				want = dir * move_speed
			else:
				want = dir.rotated(Vector3.UP, PI * 0.5) * move_speed * 0.45 * strafe_sign
			if atk_cd <= 0.0 and dist < 14.0:
				_begin_windup()
		else:
			if dist > attack_range * 0.85:
				want = dir * move_speed
			elif atk_cd <= 0.0:
				_begin_windup()
		want += _separation() * 1.6
	elif ai_state == AI.WINDUP:
		pose = 1
		_face(dir, delta, 4.0)
		if state_t >= windup_time:
			_do_strike(dist, dir)
	elif ai_state == AI.RECOVER:
		pose = 2 if state_t < 0.25 else 0
		if state_t >= recover_time:
			_set_state(AI.CHASE)
	elif ai_state == AI.STAGGER:
		pose = 0
		if state_t >= 0.35:
			_set_state(AI.CHASE)


func _begin_windup() -> void:
	_set_state(AI.WINDUP)
	if kind == Kind.BRUTE:
		var tele = TelegraphScript.new()
		tele.shape = "circle"
		tele.size_a = 3.0
		tele.duration = windup_time
		if game != null:
			game.add_child(tele)
			tele.global_position = Vector3(global_position.x, 0.0, global_position.z)


func _do_strike(dist: float, dir: Vector3) -> void:
	pose = 2
	if kind == Kind.CASTER:
		var proj = ProjectileScript.new()
		proj.kind = "fireball"
		proj.from_player = false
		proj.damage = dmg
		proj.radius = 0.45
		proj.life = 3.5
		var muzzle: Vector3 = global_position + _fwd() * 0.8 + Vector3(0.0, 1.6, 0.0)
		var target_pos: Vector3 = player.global_position + Vector3(0.0, 1.0, 0.0)
		proj.velocity_vec = (target_pos - muzzle).normalized() * 12.0
		if game != null:
			game.add_child(proj)
			proj.global_position = muzzle
	elif kind == Kind.BRUTE:
		Fx.ring_wave(game, global_position, 3.0, Color(1.0, 0.4, 0.15, 0.8), 0.35)
		Fx.burst(game, global_position + _fwd() * 1.0, "slam")
		if game != null:
			game.shake(0.2, 0.25)
		if dist <= 3.0 + 0.4 and absf(player.global_position.y - global_position.y) < 2.0:
			player.take_damage(dmg, global_position, true)
	else:
		if dist <= attack_range + 0.7 and _fwd().dot(dir) > 0.2 and absf(player.global_position.y - global_position.y) < 2.0:
			player.take_damage(dmg, global_position, false)
	atk_cd = atk_cd_time
	_set_state(AI.RECOVER)


# ------------------------------------------------------------------ damage / death
func take_damage(amount: float, from_pos: Vector3, knock: float = 5.0, heavy: bool = false) -> void:
	if dead or not awake:
		return
	hp -= amount
	flash_t = 0.16
	var pos_top: Vector3 = global_position + Vector3(0.0, marker_height, 0.0)
	if game != null:
		Fx.damage_number(game, pos_top, str(int(amount)), Color(1.0, 0.72, 0.2) if heavy else Color(1.0, 0.97, 0.8), 1.3 if heavy else 1.0)
		Fx.burst(game, global_position + Vector3(0.0, 1.2 * vis_scale, 0.0), "hit_heavy" if heavy else "hit")
		if game.audio != null:
			game.audio.play("hit", -2.0, 1.0)
	if ai_state == AI.IDLE:
		_set_state(AI.CHASE)
	var away: Vector3 = global_position - from_pos
	away.y = 0.0
	if away.length() > 0.01:
		away = away.normalized()
	if hp <= 0.0:
		kb = away * knock
		_die()
		return
	if kind == Kind.BOSS:
		return
	if not armor:
		kb = away * knock
		_set_state(AI.STAGGER)
		pose = 0
	elif heavy:
		kb = away * knock * 0.5
		_set_state(AI.STAGGER)
		pose = 0


func _die() -> void:
	if dead:
		return
	dead = true
	ai_state = AI.DEAD
	remove_from_group("enemies")
	collision_layer = 0
	collision_mask = 1
	if game != null:
		Fx.burst(game, global_position + Vector3(0.0, 1.0, 0.0), "death")
		if game.audio != null:
			game.audio.play("death", -2.0, 0.9 if kind != Kind.CASTER else 1.2)
	_on_death()
	if vis != null:
		var tw := create_tween()
		tw.tween_property(vis, "rotation:x", -PI * 0.5, 0.35).set_ease(Tween.EASE_IN).set_trans(Tween.TRANS_QUAD)
		tw.tween_property(vis, "scale", Vector3.ONE * 0.01, 0.6).set_delay(0.9)
		tw.tween_callback(queue_free)
	else:
		queue_free()
