extends "res://scripts/enemy.gd"
## DEMON LORD - 3 phase boss. Every big attack is announced by a red ground telegraph.
## Phase 1: Slam, Fire Rain.  Phase 2 (<67% HP): + Charge, shockwave fireballs.  Phase 3 (<34% HP): faster, summons demons.

enum Atk { NONE, SLAM, CHARGE, RAIN }

var phase: int = 1
var atk: int = Atk.NONE
var atk_t: float = 0.0
var atk_wind: float = 1.0
var fired: bool = false
var last_atk: int = Atk.NONE
var charge_dir: Vector3 = Vector3.ZERO
var charge_hit: bool = false
var slam_r: float = 5.5
var rain_points: Array = []
var teles: Array = []
var phase_pause: float = 0.0
var cd: float = 2.0


func _configure() -> void:
	kind = Kind.BOSS
	max_hp = 1900.0
	dmg = 30.0
	move_speed = 3.3
	attack_range = 4.5
	aggro_range = 200.0
	hit_radius = 1.6
	xp_reward = 500
	loot_coins = 45
	marker_height = 6.4
	vis_scale = 3.0
	armor = true
	awake = false


func _build_visual() -> void:
	_build_demon(Color(0.2, 0.04, 0.08), Color(1.0, 0.2, 0.1), vis_scale, true)
	# wings
	var wing_mat: StandardMaterial3D = Fx.solid(Color(0.12, 0.02, 0.05), 0.4, 0.8)
	var wm := BoxMesh.new()
	wm.size = Vector3(0.08, 1.5, 0.9)
	for sx in [-1.0, 1.0]:
		var w := MeshInstance3D.new()
		w.mesh = wm
		w.material_override = wing_mat
		w.position = Vector3(0.55 * sx, 1.8, 0.4)
		w.rotation.z = -0.55 * sx
		w.rotation.y = 0.5 * sx
		vis.add_child(w)
	# crown spikes
	var sm := CylinderMesh.new()
	sm.top_radius = 0.0
	sm.bottom_radius = 0.05
	sm.height = 0.3
	sm.radial_segments = 5
	for i in range(5):
		var sp := MeshInstance3D.new()
		sp.mesh = sm
		sp.material_override = eye_mat
		var a: float = -0.6 + float(i) * 0.3
		sp.position = Vector3(sin(a) * 0.3, 2.28 + cos(a) * 0.05, -0.05)
		sp.rotation.z = -a * 0.6
		vis.add_child(sp)
	# shoulder spikes
	var shm := CylinderMesh.new()
	shm.top_radius = 0.0
	shm.bottom_radius = 0.12
	shm.height = 0.5
	shm.radial_segments = 6
	for sx2 in [-1.0, 1.0]:
		var sh := MeshInstance3D.new()
		sh.mesh = shm
		sh.material_override = wing_mat
		sh.position = Vector3(0.62 * sx2, 1.9, 0.0)
		sh.rotation.z = -1.0 * sx2
		vis.add_child(sh)


func wake() -> void:
	if awake:
		return
	awake = true
	cd = 2.2
	Fx.ring_wave(game, global_position, 9.0, Color(1.0, 0.25, 0.1, 0.8), 0.9)
	if game != null:
		game.shake(0.5, 1.0)
		if game.audio != null:
			game.audio.play("roar", 3.0, 0.8)
		if game.hud != null:
			game.hud.push_notice("THE DEMON LORD AWAKENS", Color(1.0, 0.3, 0.2), 2.8)
			game.hud.show_boss(self)


# ------------------------------------------------------------------ AI
func _ai(delta: float) -> void:
	var to_p: Vector3 = player.global_position - global_position
	to_p.y = 0.0
	var dist: float = to_p.length()
	var dir: Vector3 = Vector3.ZERO
	if dist > 0.001:
		dir = to_p / dist
	_update_phase()
	if phase_pause > 0.0:
		phase_pause -= delta
		pose = 1
		_face(dir, delta, 4.0)
		return
	if atk == Atk.NONE:
		pose = 0
		_face(dir, delta, 6.0)
		var spd: float = move_speed * (1.0 + 0.25 * float(phase - 1))
		if dist > 4.0:
			want = dir * spd
		cd -= delta
		if cd <= 0.0:
			_start_attack(dist, dir)
	else:
		_run_attack(delta, dir, dist)


func _update_phase() -> void:
	var frac: float = hp / max_hp
	var np: int = 1
	if frac < 0.34:
		np = 3
	elif frac < 0.67:
		np = 2
	if np <= phase:
		return
	phase = np
	phase_pause = 1.7
	_cancel_attack()
	cd = 1.0
	Fx.ring_wave(game, global_position, 11.0, Color(1.0, 0.2, 0.1, 0.8), 0.8)
	Fx.burst(game, global_position + Vector3(0.0, 2.5, 0.0), "explode")
	if game != null:
		game.shake(0.55, 0.9)
		if game.audio != null:
			game.audio.play("roar", 3.0, 0.7 if phase == 2 else 0.6)
		if game.hud != null:
			game.hud.push_notice("PHASE %d" % phase, Color(1.0, 0.45, 0.25), 2.0)
		if phase == 3:
			game.spawn_demon(0, global_position + Vector3(-5.0, 0.3, 4.0))
			game.spawn_demon(0, global_position + Vector3(5.0, 0.3, 4.0))


func _start_attack(dist: float, dir: Vector3) -> void:
	var pool: Array = [Atk.SLAM, Atk.RAIN]
	if dist < 8.0:
		pool.append(Atk.SLAM)
	if phase >= 2:
		pool.append(Atk.CHARGE)
		pool.append(Atk.CHARGE)
	if phase >= 3:
		pool.append(Atk.RAIN)
	var pick: int = pool.pick_random()
	for i in range(4):
		if pick != last_atk:
			break
		pick = pool.pick_random()
	atk = pick
	last_atk = pick
	atk_t = 0.0
	fired = false
	charge_hit = false
	var speed_f: float = 1.0 - 0.14 * float(phase - 1)
	if atk == Atk.SLAM:
		atk_wind = 1.15 * speed_f
		slam_r = 5.5 + 0.8 * float(phase - 1)
		_tele_circle(global_position, slam_r, atk_wind)
	elif atk == Atk.CHARGE:
		atk_wind = 1.05 * speed_f
		charge_dir = dir
		_tele_line(global_position, charge_dir, 17.0, 3.6, atk_wind)
	else:
		atk_wind = 1.4 * speed_f
		rain_points.clear()
		rain_points.append(player.global_position)
		for i in range(1 + phase):
			var off := Vector3(randf_range(-6.0, 6.0), 0.0, randf_range(-6.0, 6.0))
			var p: Vector3 = player.global_position + off
			p.x = clampf(p.x, -15.0, 15.0)
			p.z = clampf(p.z, -102.0, -72.0)
			rain_points.append(p)
		for pt in rain_points:
			_tele_circle(pt, 2.7, atk_wind)


func _run_attack(delta: float, dir: Vector3, dist: float) -> void:
	atk_t += delta
	if atk == Atk.SLAM:
		pose = 1 if atk_t < atk_wind else 2
		if atk_t < atk_wind:
			_face(dir, delta, 3.0)
		if not fired and atk_t >= atk_wind:
			fired = true
			_do_slam(dist)
		if atk_t >= atk_wind + 0.8:
			_end_attack(1.5)
	elif atk == Atk.CHARGE:
		if atk_t < atk_wind:
			pose = 1
			_face(charge_dir, delta, 12.0)
		elif atk_t < atk_wind + 0.7:
			pose = 2
			want = charge_dir * 22.0
			if not fired:
				fired = true
				if game != null:
					game.shake(0.25, 0.7)
			if not charge_hit and dist < 3.3 and absf(player.global_position.y - global_position.y) < 2.5:
				charge_hit = true
				player.take_damage(dmg * 1.2, global_position, true)
			if is_on_wall() and atk_t > atk_wind + 0.15:
				atk_t = atk_wind + 0.7
				if game != null:
					game.shake(0.4, 0.4)
				Fx.burst(game, global_position + Vector3(0.0, 1.5, 0.0), "slam")
		else:
			pose = 0
			if atk_t >= atk_wind + 0.7 + 0.8:
				_end_attack(1.3)
	elif atk == Atk.RAIN:
		pose = 1 if atk_t < atk_wind else 2
		_face(dir, delta, 3.0)
		if not fired and atk_t >= atk_wind:
			fired = true
			_do_rain()
		if atk_t >= atk_wind + 0.7:
			_end_attack(1.4)
	else:
		_end_attack(1.0)


func _end_attack(next_cd: float) -> void:
	atk = Atk.NONE
	cd = next_cd * (1.0 - 0.12 * float(phase - 1))
	pose = 0


func _cancel_attack() -> void:
	for t in teles:
		if is_instance_valid(t):
			t.queue_free()
	teles.clear()
	atk = Atk.NONE


func _do_slam(dist: float) -> void:
	Fx.ring_wave(game, global_position, slam_r, Color(1.0, 0.35, 0.1, 0.85), 0.45)
	Fx.burst(game, global_position + _fwd() * 2.0, "slam")
	if game != null:
		game.shake(0.55, 0.45)
		if game.audio != null:
			game.audio.play("hit", 3.0, 0.5)
	if dist <= slam_r and absf(player.global_position.y - global_position.y) < 2.5:
		player.take_damage(dmg, global_position, true)
	if phase >= 2:
		var n: int = 4 if phase == 2 else 8
		for i in range(n):
			var a: float = TAU * float(i) / float(n) + 0.4
			var proj = ProjectileScript.new()
			proj.kind = "fireball"
			proj.from_player = false
			proj.damage = dmg * 0.55
			proj.radius = 0.5
			proj.life = 2.6
			proj.velocity_vec = Vector3(cos(a), 0.0, sin(a)) * 9.0
			if game != null:
				game.add_child(proj)
				proj.global_position = global_position + Vector3(0.0, 1.0, 0.0) + proj.velocity_vec.normalized() * 2.0


func _do_rain() -> void:
	if game != null:
		game.shake(0.3, 0.35)
		if game.audio != null:
			game.audio.play("skill", 0.0, 0.6)
	for pt in rain_points:
		var p: Vector3 = pt
		Fx.burst(game, p + Vector3(0.0, 0.5, 0.0), "explode")
		Fx.ring_wave(game, p, 2.7, Color(1.0, 0.4, 0.1, 0.85), 0.4)
		var d: Vector3 = player.global_position - p
		d.y = 0.0
		if d.length() <= 2.7:
			player.take_damage(dmg * 0.85, p, true)


func _tele_circle(pos: Vector3, r: float, dur: float) -> void:
	if game == null:
		return
	var t = TelegraphScript.new()
	t.shape = "circle"
	t.size_a = r
	t.duration = dur
	game.add_child(t)
	t.global_position = Vector3(pos.x, 0.0, pos.z)
	teles.append(t)


func _tele_line(pos: Vector3, dir: Vector3, length: float, width: float, dur: float) -> void:
	if game == null:
		return
	var t = TelegraphScript.new()
	t.shape = "line"
	t.size_a = length
	t.size_b = width
	t.duration = dur
	game.add_child(t)
	t.global_position = Vector3(pos.x, 0.0, pos.z)
	t.rotation.y = atan2(-dir.x, -dir.z)
	teles.append(t)


func _on_death() -> void:
	_cancel_attack()
	if game != null:
		Fx.ring_wave(game, global_position, 12.0, Color(1.0, 0.6, 0.3, 0.9), 1.0)
		Fx.burst(game, global_position + Vector3(0.0, 3.0, 0.0), "explode")
		game.on_boss_dead(self)
