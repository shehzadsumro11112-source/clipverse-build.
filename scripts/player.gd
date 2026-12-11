extends CharacterBody3D
## ARIA - the sword girl. Uses res://models/Aria_FastCombo.glb (single "FastCombo" clip, 30 fps, 73 frames).
## The clip is cut into segments (dash, hit1, hit2, heavy ...) and scrubbed manually with AnimationPlayer.seek().
## Idle / run use the first pose of the clip plus a small procedural lean and bob.
## If the model or the clip is missing, a simple placeholder is built and the game still runs.

const Fx = preload("res://scripts/fx.gd")
const ProjectileScript = preload("res://scripts/projectile.gd")

const MODEL_PATH := "res://models/Aria_FastCombo.glb"
const MODEL_SCALE := 1.7
const MODEL_Y := 0.5              # model-space height of the root bone above its feet (x MODEL_SCALE)
const FPS := 30.0
const IDLE_TIME := 0.0
const EFFECT_PREFIXES := ["DashDust", "Dust", "Rock", "Shockwave", "SpinDust", "Trail"]

# [start_frame, end_frame, playback_speed, hit_fraction]
const SEG_DODGE := [0, 12, 1.05, 0.0]
const SEG_HIT1 := [11, 20, 1.2, 0.40]
const SEG_HIT2 := [22, 31, 1.2, 0.50]
const SEG_HEAVY := [34, 49, 0.95, 0.77]
const SEG_SLASH := [34, 49, 1.15, 0.77]
const SEG_SPIN := [22, 31, 0.9, 0.5]
const SEG_RUSH := [0, 13, 1.7, 0.0]

const ATTACK_SEGS := [SEG_HIT1, SEG_HIT2, SEG_HEAVY]
const ATTACK_DMG := [1.0, 1.15, 2.1]
const ATTACK_REACH := [2.7, 2.8, 3.5]
const ATTACK_LUNGE := [4.0, 4.5, 6.0]

enum State { IDLE, ATTACK, DODGE, SKILL, HURT, DEAD }

var hud = null
var game = null
var cam_rig = null
var lock_target = null

var dead: bool = false
var state: int = State.IDLE

var max_hp: float = 300.0
var hp: float = 300.0
var max_mp: float = 100.0
var mp: float = 100.0
var level: int = 1
var xp: int = 0
var xp_next: int = 100
var coins: int = 0
var atk_base: float = 22.0
var move_speed: float = 6.4

var skill_cost: Array = [35.0, 30.0, 25.0]
var skill_cd_max: Array = [3.0, 4.5, 6.5]
var skill_cd: Array = [0.0, 0.0, 0.0]

var move_input: Vector2 = Vector2.ZERO
var facing_yaw: float = 0.0

var pivot: Node3D = null
var model_root: Node3D = null
var model: Node3D = null
var anim_player: AnimationPlayer = null
var anim_name: String = ""
var meshes: Array = []
var flash_mat: StandardMaterial3D = null
var lock_marker: MeshInstance3D = null

var seg_active: bool = false
var seg_t: float = 0.0
var seg_end: float = 0.0
var seg_speed: float = 1.0

var state_t: float = 0.0
var state_dur: float = 0.0
var hit_time: float = 0.0
var hit_done: bool = true
var cur_step: int = 0
var last_step: int = -1
var combo_window: float = 0.0
var buffered: bool = false
var lunge_speed: float = 0.0
var invuln: float = 0.0
var dodge_cd: float = 0.0
var dodge_dir: Vector3 = Vector3.ZERO
var hurt_vel: Vector3 = Vector3.ZERO
var skill_idx: int = -1
var spin_angle: float = 0.0
var skill_hits_done: int = 0
var rush_hit: Array = []
var _t: float = 0.0


func _ready() -> void:
	add_to_group("player")
	collision_layer = 2
	collision_mask = 1 | 4
	var cs := CollisionShape3D.new()
	var cap := CapsuleShape3D.new()
	cap.radius = 0.42
	cap.height = 1.7
	cs.shape = cap
	cs.position = Vector3(0.0, 0.85, 0.0)
	add_child(cs)
	game = get_tree().get_first_node_in_group("game")
	_build_visual()
	_build_lock_marker()


# ================================================================= visual / animation
func _build_visual() -> void:
	pivot = Node3D.new()
	add_child(pivot)
	model_root = Node3D.new()
	pivot.add_child(model_root)

	var packed: PackedScene = null
	if ResourceLoader.exists(MODEL_PATH):
		var res = load(MODEL_PATH)
		if res is PackedScene:
			packed = res
	if packed != null:
		var inst = packed.instantiate()
		if inst is Node3D:
			model = inst
			# the model faces +X in its own space; the pivot faces -Z, so turn it +90 degrees
			model.rotation.y = PI * 0.5
			model.scale = Vector3.ONE * MODEL_SCALE
			model.position = Vector3(0.0, MODEL_Y * MODEL_SCALE, 0.0)
			model_root.add_child(model)
			_setup_animation()
			meshes = model.find_children("*", "MeshInstance3D", true, false)
	if model == null:
		_build_placeholder()


func _build_placeholder() -> void:
	var body := MeshInstance3D.new()
	var cm := CapsuleMesh.new()
	cm.radius = 0.35
	cm.height = 1.6
	body.mesh = cm
	body.material_override = Fx.solid(Color(0.7, 0.15, 0.25), 0.2)
	body.position = Vector3(0.0, 0.85, 0.0)
	model_root.add_child(body)
	var sword := MeshInstance3D.new()
	var bm := BoxMesh.new()
	bm.size = Vector3(0.08, 0.08, 1.3)
	sword.mesh = bm
	sword.material_override = Fx.solid(Color(0.8, 0.85, 0.95), 0.5, 0.3, 0.8)
	sword.position = Vector3(0.35, 1.0, -0.6)
	model_root.add_child(sword)
	meshes = [body, sword]


func _is_effect_name(n: String) -> bool:
	for p in EFFECT_PREFIXES:
		if n.begins_with(p):
			return true
	return false


func _setup_animation() -> void:
	var aps: Array = model.find_children("*", "AnimationPlayer", true, false)
	if aps.size() == 0:
		return
	anim_player = aps[0] as AnimationPlayer
	if anim_player == null:
		return
	var chosen: String = ""
	for n in anim_player.get_animation_list():
		var s: String = String(n)
		if s == "RESET":
			continue
		if chosen == "" or s == "FastCombo":
			chosen = s
	if chosen == "":
		anim_player = null
		return
	anim_name = chosen
	var anim: Animation = anim_player.get_animation(anim_name)
	if anim != null:
		_strip_root_motion(anim)
		_strip_effect_tracks(anim)
	# hide the baked-in dust / rock / trail effect nodes (we use our own particles)
	for ch in model.get_children():
		if ch is Node3D and _is_effect_name(String(ch.name)):
			ch.visible = false
	anim_player.play(anim_name)
	anim_player.pause()
	anim_player.seek(IDLE_TIME, true)


## The clip drags the character ~1.5 m forward (root bone). Keep only the vertical part.
func _strip_root_motion(anim: Animation) -> void:
	for i in range(anim.get_track_count()):
		if anim.track_get_type(i) != Animation.TYPE_POSITION_3D:
			continue
		var np: NodePath = anim.track_get_path(i)
		var sc: int = np.get_subname_count()
		if sc == 0:
			continue
		if String(np.get_subname(sc - 1)) != "root":
			continue
		var kc: int = anim.track_get_key_count(i)
		if kc == 0:
			continue
		var v0: Vector3 = anim.track_get_key_value(i, 0)
		for k in range(kc):
			var v: Vector3 = anim.track_get_key_value(i, k)
			v.x = v0.x
			v.z = v0.z
			anim.track_set_key_value(i, k, v)


func _strip_effect_tracks(anim: Animation) -> void:
	var i: int = anim.get_track_count() - 1
	while i >= 0:
		var np: NodePath = anim.track_get_path(i)
		if np.get_subname_count() == 0 and np.get_name_count() > 0:
			var nm: String = String(np.get_name(np.get_name_count() - 1))
			if _is_effect_name(nm):
				anim.remove_track(i)
		i -= 1


func _play_seg(seg: Array) -> void:
	seg_t = float(seg[0]) / FPS
	seg_end = float(seg[1]) / FPS
	seg_speed = float(seg[2])
	seg_active = true
	_apply_anim(seg_t)


func _stop_seg() -> void:
	seg_active = false
	_apply_anim(IDLE_TIME)


func _apply_anim(t: float) -> void:
	if anim_player != null:
		anim_player.seek(t, true)


func _seg_duration(seg: Array) -> float:
	return (float(seg[1]) - float(seg[0])) / FPS / float(seg[2])


func _build_lock_marker() -> void:
	lock_marker = MeshInstance3D.new()
	var tm := TorusMesh.new()
	tm.inner_radius = 0.34
	tm.outer_radius = 0.42
	tm.rings = 20
	tm.ring_segments = 8
	lock_marker.mesh = tm
	var m := StandardMaterial3D.new()
	m.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	m.albedo_color = Color(1.0, 0.2, 0.15)
	m.no_depth_test = true
	lock_marker.material_override = m
	lock_marker.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	lock_marker.visible = false
	var p := get_parent()
	if p != null:
		p.add_child.call_deferred(lock_marker)


# ================================================================= per-frame visuals
func _process(delta: float) -> void:
	_t += delta
	if dead:
		return
	if seg_active:
		seg_t += delta * seg_speed
		if seg_t >= seg_end:
			seg_t = seg_end
			seg_active = false
		_apply_anim(seg_t)

	var horiz: float = Vector2(velocity.x, velocity.z).length()
	var run_ratio: float = 0.0
	if state == State.IDLE:
		run_ratio = clampf(horiz / move_speed, 0.0, 1.0)
	model_root.position.y = absf(sin(_t * 12.0)) * 0.08 * run_ratio + sin(_t * 2.4) * 0.01 * (1.0 - run_ratio)
	model_root.rotation.x = lerpf(model_root.rotation.x, -0.24 * run_ratio, 1.0 - exp(-10.0 * delta))
	model_root.rotation.y = spin_angle

	if lock_marker != null and lock_marker.is_inside_tree():
		if lock_target != null and is_instance_valid(lock_target) and not lock_target.dead:
			lock_marker.visible = true
			lock_marker.global_position = lock_target.global_position + Vector3(0.0, float(lock_target.marker_height), 0.0)
			lock_marker.rotation.y += delta * 3.0
		else:
			lock_marker.visible = false


# ================================================================= physics / state machine
func _physics_process(delta: float) -> void:
	if dead:
		velocity.x = move_toward(velocity.x, 0.0, 25.0 * delta)
		velocity.z = move_toward(velocity.z, 0.0, 25.0 * delta)
		if not is_on_floor():
			velocity.y -= 26.0 * delta
		move_and_slide()
		return

	invuln = maxf(0.0, invuln - delta)
	dodge_cd = maxf(0.0, dodge_cd - delta)
	combo_window = maxf(0.0, combo_window - delta)
	for i in range(skill_cd.size()):
		skill_cd[i] = maxf(0.0, float(skill_cd[i]) - delta)
	mp = minf(max_mp, mp + 5.0 * delta)
	_validate_lock()

	if Input.is_action_just_pressed("ui_accept"):
		input_attack()

	if state == State.IDLE:
		_update_idle(delta)
	elif state == State.ATTACK:
		_update_attack(delta)
	elif state == State.DODGE:
		_update_dodge(delta)
	elif state == State.SKILL:
		_update_skill(delta)
	elif state == State.HURT:
		_update_hurt(delta)

	if not is_on_floor():
		velocity.y -= 26.0 * delta
	else:
		velocity.y = 0.0
	move_and_slide()
	if pivot != null:
		pivot.rotation.y = facing_yaw


func _forward() -> Vector3:
	return Vector3(-sin(facing_yaw), 0.0, -cos(facing_yaw))


func _get_input() -> Vector2:
	var v: Vector2 = move_input
	if v == Vector2.ZERO:
		v = Input.get_vector("ui_left", "ui_right", "ui_up", "ui_down")
	return v


func _cam_dir(input: Vector2) -> Vector3:
	var yaw: float = 0.0
	if cam_rig != null:
		yaw = cam_rig.yaw
	return Vector3(input.x, 0.0, input.y).rotated(Vector3.UP, yaw)


func _yaw_to(dir: Vector3) -> float:
	return atan2(-dir.x, -dir.z)


func _update_idle(delta: float) -> void:
	var input: Vector2 = _get_input()
	var dir: Vector3 = _cam_dir(input)
	var target_v: Vector3 = dir * move_speed
	velocity.x = move_toward(velocity.x, target_v.x, 48.0 * delta)
	velocity.z = move_toward(velocity.z, target_v.z, 48.0 * delta)
	if input.length() > 0.15:
		facing_yaw = lerp_angle(facing_yaw, _yaw_to(dir), 1.0 - exp(-16.0 * delta))
	elif lock_target != null and is_instance_valid(lock_target):
		var d: Vector3 = lock_target.global_position - global_position
		d.y = 0.0
		if d.length() > 0.5:
			facing_yaw = lerp_angle(facing_yaw, _yaw_to(d), 1.0 - exp(-10.0 * delta))


func _end_to_idle() -> void:
	state = State.IDLE
	spin_angle = 0.0
	collision_mask = 1 | 4
	_stop_seg()


# ----------------------------------------------------------------- attack
func input_attack() -> void:
	if dead:
		return
	if state == State.IDLE:
		_start_attack()
	elif state == State.ATTACK:
		buffered = true


func _start_attack() -> void:
	var step: int = 0
	if combo_window > 0.0 and last_step >= 0 and last_step < 2:
		step = last_step + 1
	cur_step = step
	var seg: Array = ATTACK_SEGS[step]
	state = State.ATTACK
	state_t = 0.0
	state_dur = _seg_duration(seg) + (0.14 if step == 2 else 0.03)
	hit_time = _seg_duration(seg) * float(seg[3])
	hit_done = false
	buffered = false
	lunge_speed = float(ATTACK_LUNGE[step])
	_aim_assist()
	_play_seg(seg)
	_sfx("swing", -4.0, 1.0 + 0.08 * float(step))


func _update_attack(delta: float) -> void:
	state_t += delta
	var k: float = clampf(state_t / maxf(state_dur, 0.01), 0.0, 1.0)
	var lv: Vector3 = _forward() * lunge_speed * maxf(0.0, 1.0 - k * 1.7)
	velocity.x = lv.x
	velocity.z = lv.z
	if not hit_done and state_t >= hit_time:
		hit_done = true
		_attack_hit()
	if state_t >= state_dur:
		last_step = cur_step
		combo_window = 0.5
		_end_to_idle()
		if buffered:
			buffered = false
			_start_attack()


func _attack_hit() -> void:
	var step: int = cur_step
	var dmg: float = atk_power() * float(ATTACK_DMG[step])
	var reach: float = float(ATTACK_REACH[step])
	var n: int = _damage_cone(dmg, reach, 78.0, 5.0 + float(step) * 2.5, step == 2)
	if n > 0:
		mp = minf(max_mp, mp + 4.0 * float(n))
		if game != null:
			game.hit_stop(0.075 if step == 2 else 0.045)
			game.shake(0.12 if step == 2 else 0.05, 0.18)
	if step == 2:
		Fx.ring_wave(game, global_position + _forward() * 1.8, 2.6, Color(1.0, 0.5, 0.3, 0.7), 0.35)


func atk_power() -> float:
	return atk_base + float(level - 1) * 4.0


## Damage every enemy inside a cone in front of the player. Returns number of enemies hit.
func _damage_cone(dmg: float, reach: float, half_angle_deg: float, knock: float, heavy: bool) -> int:
	var hits: int = 0
	var fwd: Vector3 = _forward()
	var cos_a: float = cos(deg_to_rad(half_angle_deg))
	for e in get_tree().get_nodes_in_group("enemies"):
		if e.dead or not e.awake:
			continue
		var to_e: Vector3 = e.global_position - global_position
		to_e.y = 0.0
		var dist: float = to_e.length()
		if dist > reach + float(e.hit_radius):
			continue
		if dist > 0.01 and fwd.dot(to_e / dist) < cos_a:
			continue
		e.take_damage(dmg, global_position, knock, heavy)
		hits += 1
	return hits


func _damage_radius(dmg: float, radius: float, knock: float, heavy: bool) -> int:
	var hits: int = 0
	for e in get_tree().get_nodes_in_group("enemies"):
		if e.dead or not e.awake:
			continue
		var to_e: Vector3 = e.global_position - global_position
		to_e.y = 0.0
		if to_e.length() <= radius + float(e.hit_radius):
			e.take_damage(dmg, global_position, knock, heavy)
			hits += 1
	return hits


func _aim_assist() -> void:
	var t = lock_target
	if t == null or not is_instance_valid(t):
		t = _nearest_enemy(5.0)
	if t != null:
		var d: Vector3 = t.global_position - global_position
		d.y = 0.0
		if d.length() > 0.1:
			facing_yaw = _yaw_to(d)
		return
	var input: Vector2 = _get_input()
	if input.length() > 0.2:
		facing_yaw = _yaw_to(_cam_dir(input))


func _nearest_enemy(max_dist: float):
	var best = null
	var best_d: float = max_dist
	for e in get_tree().get_nodes_in_group("enemies"):
		if e.dead or not e.awake:
			continue
		var d: float = global_position.distance_to(e.global_position)
		if d < best_d:
			best_d = d
			best = e
	return best


# ----------------------------------------------------------------- dodge
func input_dodge() -> void:
	if dead or dodge_cd > 0.0:
		return
	if state != State.IDLE and state != State.ATTACK and state != State.HURT:
		return
	var input: Vector2 = _get_input()
	var dir: Vector3 = _cam_dir(input)
	if dir.length() < 0.2:
		dir = _forward()
	dodge_dir = dir.normalized()
	facing_yaw = _yaw_to(dodge_dir)
	state = State.DODGE
	state_t = 0.0
	state_dur = _seg_duration(SEG_DODGE)
	invuln = maxf(invuln, state_dur * 0.95)
	dodge_cd = 0.65
	buffered = false
	combo_window = 0.0
	last_step = -1
	_play_seg(SEG_DODGE)
	_sfx("swing", -6.0, 0.7)
	if cam_rig != null:
		cam_rig.kick_fov(7.0)
	Fx.burst(game, global_position + Vector3(0.0, 0.2, 0.0), "slam")


func _update_dodge(delta: float) -> void:
	state_t += delta
	var k: float = clampf(state_t / maxf(state_dur, 0.01), 0.0, 1.0)
	var v: Vector3 = dodge_dir * 11.5 * (1.0 - k * 0.55)
	velocity.x = v.x
	velocity.z = v.z
	if state_t >= state_dur:
		_end_to_idle()


# ----------------------------------------------------------------- skills
func input_skill(i: int) -> void:
	if dead or i < 0 or i > 2:
		return
	if state != State.IDLE and state != State.ATTACK:
		return
	if float(skill_cd[i]) > 0.0:
		return
	if mp < float(skill_cost[i]):
		if hud != null:
			hud.push_notice("Not enough MP", Color(0.5, 0.7, 1.0), 1.0)
		return
	mp -= float(skill_cost[i])
	skill_cd[i] = float(skill_cd_max[i])
	skill_idx = i
	state = State.SKILL
	state_t = 0.0
	skill_hits_done = 0
	rush_hit.clear()
	buffered = false
	combo_window = 0.0
	last_step = -1
	_aim_assist()
	if i == 0:
		var dur: float = _seg_duration(SEG_SLASH)
		state_dur = dur + 0.2
		hit_time = dur * float(SEG_SLASH[3])
		hit_done = false
		_play_seg(SEG_SLASH)
		_sfx("skill", -2.0, 1.0)
	elif i == 1:
		state_dur = 0.62
		hit_done = false
		spin_angle = 0.0
		invuln = maxf(invuln, 0.5)
		_play_seg(SEG_SPIN)
		_sfx("skill", -2.0, 1.2)
	else:
		state_dur = 0.36
		invuln = maxf(invuln, 0.45)
		collision_mask = 1
		_play_seg(SEG_RUSH)
		_sfx("skill", -3.0, 1.5)
		if cam_rig != null:
			cam_rig.kick_fov(10.0)


func _update_skill(delta: float) -> void:
	state_t += delta
	if skill_idx == 0:
		var lv: Vector3 = _forward() * 2.0 * maxf(0.0, 1.0 - state_t / maxf(state_dur, 0.01))
		velocity.x = lv.x
		velocity.z = lv.z
		if not hit_done and state_t >= hit_time:
			hit_done = true
			_fire_slash_wave()
	elif skill_idx == 1:
		velocity.x = move_toward(velocity.x, 0.0, 30.0 * delta)
		velocity.z = move_toward(velocity.z, 0.0, 30.0 * delta)
		spin_angle = clampf(state_t / 0.5, 0.0, 1.0) * TAU
		var dmg: float = atk_power() * 1.7
		if skill_hits_done == 0 and state_t >= 0.12:
			skill_hits_done = 1
			_whirl_hit(dmg)
		elif skill_hits_done == 1 and state_t >= 0.34:
			skill_hits_done = 2
			_whirl_hit(dmg)
	else:
		var v: Vector3 = _forward() * 24.0
		velocity.x = v.x
		velocity.z = v.z
		for e in get_tree().get_nodes_in_group("enemies"):
			if e.dead or not e.awake or rush_hit.has(e):
				continue
			var d: Vector3 = e.global_position - global_position
			d.y = 0.0
			if d.length() < 1.9 + float(e.hit_radius):
				rush_hit.append(e)
				e.take_damage(atk_power() * 2.2, global_position, 7.0, true)
				if game != null:
					game.hit_stop(0.05)
					game.shake(0.1, 0.15)
		if fmod(state_t, 0.06) < delta:
			Fx.burst(game, global_position + Vector3(0.0, 0.3, 0.0), "pickup")
	if state_t >= state_dur:
		if skill_idx == 2:
			var n: int = _damage_radius(atk_power() * 1.6, 3.0, 8.0, true)
			Fx.ring_wave(game, global_position, 3.0, Color(1.0, 0.25, 0.3, 0.8), 0.4)
			if n > 0 and game != null:
				game.shake(0.2, 0.25)
		_end_to_idle()


func _fire_slash_wave() -> void:
	var proj = ProjectileScript.new()
	proj.kind = "wave"
	proj.from_player = true
	proj.pierce = true
	proj.radius = 1.5
	proj.damage = 70.0 + float(level) * 9.0
	proj.life = 0.8
	proj.velocity_vec = _forward() * 24.0
	if game != null:
		game.add_child(proj)
		proj.global_position = global_position + _forward() * 1.4 + Vector3(0.0, 1.0, 0.0)
		game.shake(0.22, 0.25)
	Fx.ring_wave(game, global_position + _forward() * 1.2, 3.4, Color(1.0, 0.2, 0.25, 0.8), 0.35)
	if cam_rig != null:
		cam_rig.kick_fov(8.0)


func _whirl_hit(dmg: float) -> void:
	var n: int = _damage_radius(dmg, 3.9, 8.0, true)
	Fx.ring_wave(game, global_position, 4.0, Color(0.6, 0.8, 1.0, 0.8), 0.35)
	Fx.burst(game, global_position + Vector3(0.0, 1.0, 0.0), "hit_heavy")
	if n > 0 and game != null:
		game.hit_stop(0.05)
		game.shake(0.14, 0.2)


# ----------------------------------------------------------------- hurt / death
func take_damage(amount: float, from_pos: Vector3, heavy: bool = false) -> void:
	if dead or invuln > 0.0:
		return
	hp -= amount
	invuln = 0.5
	_flash()
	if hud != null:
		hud.flash(Color(1.0, 0.0, 0.05), 0.9 if heavy else 0.55)
	if game != null:
		Fx.damage_number(game, global_position + Vector3(0.0, 2.2, 0.0), str(int(amount)), Color(1.0, 0.35, 0.3))
		game.shake(0.3 if heavy else 0.14, 0.25)
	_sfx("hurt", -2.0, 1.0)
	if hp <= 0.0:
		hp = 0.0
		_die()
		return
	if state == State.SKILL or state == State.DODGE:
		return
	if heavy or state != State.ATTACK:
		var away: Vector3 = global_position - from_pos
		away.y = 0.0
		if away.length() > 0.01:
			away = away.normalized()
		hurt_vel = away * (8.0 if heavy else 4.0)
		state = State.HURT
		state_t = 0.0
		state_dur = 0.32 if heavy else 0.22
		buffered = false
		combo_window = 0.0
		last_step = -1
		seg_active = false
		spin_angle = 0.0


func _update_hurt(delta: float) -> void:
	state_t += delta
	hurt_vel = hurt_vel.move_toward(Vector3.ZERO, 26.0 * delta)
	velocity.x = hurt_vel.x
	velocity.z = hurt_vel.z
	if state_t >= state_dur:
		_end_to_idle()


func _flash() -> void:
	if flash_mat == null:
		flash_mat = StandardMaterial3D.new()
		flash_mat.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
		flash_mat.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	flash_mat.albedo_color = Color(1.0, 0.1, 0.1, 0.55)
	for m in meshes:
		if is_instance_valid(m):
			m.material_overlay = flash_mat
	var tw := create_tween()
	tw.tween_property(flash_mat, "albedo_color:a", 0.0, 0.25)
	tw.tween_callback(_clear_flash)


func _clear_flash() -> void:
	for m in meshes:
		if is_instance_valid(m):
			m.material_overlay = null


func _die() -> void:
	dead = true
	state = State.DEAD
	collision_mask = 1
	seg_active = false
	lock_target = null
	_sfx("death", 0.0, 0.7)
	var tw := create_tween()
	tw.tween_property(model_root, "rotation:x", PI * 0.5, 0.55).set_ease(Tween.EASE_IN).set_trans(Tween.TRANS_QUAD)
	if game != null:
		game.on_player_dead()


# ----------------------------------------------------------------- lock-on
func toggle_lock() -> void:
	if dead:
		return
	if lock_target != null:
		lock_target = null
		return
	lock_target = _find_lock_target(20.0)


func _find_lock_target(max_dist: float):
	var cam_fwd: Vector3 = Vector3(0.0, 0.0, -1.0)
	if cam_rig != null:
		cam_fwd = Vector3(-sin(cam_rig.yaw), 0.0, -cos(cam_rig.yaw))
	var best = null
	var best_score: float = 1e9
	for e in get_tree().get_nodes_in_group("enemies"):
		if e.dead or not e.awake:
			continue
		var d: Vector3 = e.global_position - global_position
		d.y = 0.0
		var dist: float = d.length()
		if dist > max_dist or dist < 0.01:
			continue
		var score: float = dist - 6.0 * cam_fwd.dot(d / dist)
		if score < best_score:
			best_score = score
			best = e
	return best


func _validate_lock() -> void:
	if lock_target == null:
		return
	if not is_instance_valid(lock_target) or lock_target.dead:
		lock_target = _find_lock_target(14.0)
		return
	if global_position.distance_to(lock_target.global_position) > 30.0:
		lock_target = null


# ----------------------------------------------------------------- progression / loot
func add_xp(amount: int) -> void:
	xp += amount
	while xp >= xp_next:
		xp -= xp_next
		level += 1
		xp_next = int(float(xp_next) * 1.45) + 30
		max_hp += 40.0
		max_mp += 10.0
		atk_base += 3.0
		hp = max_hp
		mp = max_mp
		_sfx("levelup", 0.0, 1.0)
		if game != null:
			Fx.burst(game, global_position + Vector3(0.0, 0.5, 0.0), "levelup")
			Fx.ring_wave(game, global_position, 4.5, Color(0.5, 0.8, 1.0, 0.8), 0.7)
		if hud != null:
			hud.push_notice("LEVEL UP!  Lv %d" % level, Color(0.6, 0.9, 1.0), 2.4)


func collect(kind: String, value: float) -> void:
	if kind == "coin":
		coins += int(value)
		_sfx("coin", -6.0, 1.0)
	elif kind == "hp":
		var before: float = hp
		hp = minf(max_hp, hp + value)
		_sfx("coin", -4.0, 0.7)
		if game != null:
			Fx.damage_number(game, global_position + Vector3(0.0, 2.2, 0.0), "+%d" % int(hp - before), Color(0.4, 1.0, 0.45))
	elif kind == "mp":
		mp = minf(max_mp, mp + value)
		_sfx("coin", -4.0, 1.4)
		if game != null:
			Fx.damage_number(game, global_position + Vector3(0.0, 2.2, 0.0), "+%d MP" % int(value), Color(0.45, 0.7, 1.0))


func _sfx(sfx_name: String, volume_db: float = 0.0, pitch: float = 1.0) -> void:
	if game != null and game.audio != null:
		game.audio.play(sfx_name, volume_db, pitch)
