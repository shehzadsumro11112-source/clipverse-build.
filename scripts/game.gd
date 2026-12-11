extends Node3D
## Main scene script: builds the world, spawns everything and coordinates game feel
## (hit stop, slow motion, screen shake), loot, win / lose and restart.

const LevelBuilder = preload("res://scripts/level_builder.gd")
const Fx = preload("res://scripts/fx.gd")
const AudioBankScript = preload("res://scripts/audio_bank.gd")
const HudScript = preload("res://scripts/hud.gd")
const CamRigScript = preload("res://scripts/cam_rig.gd")
const LootScript = preload("res://scripts/loot.gd")
const PlayerScene: PackedScene = preload("res://scenes/Player.tscn")
const DemonScene: PackedScene = preload("res://scenes/Demon.tscn")
const BossScene: PackedScene = preload("res://scenes/Boss.tscn")

const MAX_TORCH_LIGHTS := 6

enum GameState { PLAYING, DEAD, WON }

var state: int = GameState.PLAYING
var player = null
var cam_rig = null
var hud = null
var boss = null
var audio = null
var torches: Array = []
var level: Dictionary = {}
var enemies_alive: int = 0
var boss_engaged: bool = false
var boss_trigger_z: float = -73.5
var embers: GPUParticles3D = null

var _torch_timer: float = 0.0
var _ts_restore_ms: int = 0
var _ts_priority: int = 0
var _end_at_ms: int = 0
var _end_won: bool = false


func _ready() -> void:
	randomize()
	Engine.time_scale = 1.0
	get_tree().paused = false
	get_viewport().msaa_3d = Viewport.MSAA_2X
	add_to_group("game")
	_setup_environment()
	audio = AudioBankScript.new()
	add_child(audio)
	level = LevelBuilder.build(self)
	torches = level.get("torches", [])
	boss_trigger_z = float(level.get("boss_trigger_z", -73.5))
	_spawn_player()
	_spawn_camera()
	_spawn_hud()
	_spawn_enemies()
	_setup_embers()
	_update_torch_lights()
	hud.push_notice("Fight through the castle", Color(1.0, 0.85, 0.6), 3.0)


# ------------------------------------------------------------------ setup
func _setup_environment() -> void:
	var env := Environment.new()
	env.background_mode = Environment.BG_SKY
	var sky := Sky.new()
	var sm := ProceduralSkyMaterial.new()
	sm.sky_top_color = Color(0.02, 0.03, 0.09)
	sm.sky_horizon_color = Color(0.10, 0.07, 0.15)
	sm.ground_bottom_color = Color(0.02, 0.02, 0.04)
	sm.ground_horizon_color = Color(0.10, 0.07, 0.15)
	sky.sky_material = sm
	env.sky = sky
	env.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
	env.ambient_light_color = Color(0.22, 0.24, 0.38)
	env.ambient_light_energy = 0.75
	env.tonemap_mode = Environment.TONE_MAPPER_FILMIC
	env.fog_enabled = true
	env.fog_light_color = Color(0.11, 0.09, 0.17)
	env.fog_density = 0.017
	env.glow_enabled = true
	env.glow_intensity = 0.85
	env.glow_bloom = 0.08
	env.glow_hdr_threshold = 0.9
	env.adjustment_enabled = true
	env.adjustment_contrast = 1.08
	env.adjustment_saturation = 1.12
	var we := WorldEnvironment.new()
	we.environment = env
	add_child(we)

	var moon := DirectionalLight3D.new()
	moon.light_color = Color(0.55, 0.65, 1.0)
	moon.light_energy = 0.6
	moon.shadow_enabled = true
	moon.directional_shadow_mode = DirectionalLight3D.SHADOW_ORTHOGONAL
	moon.directional_shadow_max_distance = 38.0
	moon.rotation_degrees = Vector3(-58.0, 28.0, 0.0)
	add_child(moon)


func _spawn_player() -> void:
	player = PlayerScene.instantiate()
	add_child(player)
	player.global_position = level.get("spawn", Vector3(0.0, 0.3, 4.0))
	player.game = self


func _spawn_camera() -> void:
	cam_rig = CamRigScript.new()
	cam_rig.target = player
	add_child(cam_rig)
	player.cam_rig = cam_rig


func _spawn_hud() -> void:
	hud = HudScript.new()
	hud.player = player
	hud.game = self
	add_child(hud)
	cam_rig.hud = hud
	player.hud = hud
	hud.attack_pressed.connect(player.input_attack)
	hud.dodge_pressed.connect(player.input_dodge)
	hud.skill_pressed.connect(player.input_skill)
	hud.lock_pressed.connect(player.toggle_lock)


func _spawn_enemies() -> void:
	var spawns: Array = level.get("enemy_spawns", [])
	for sp in spawns:
		var p: Vector3 = sp["pos"]
		spawn_demon(int(sp["kind"]), p)
	boss = BossScene.instantiate()
	add_child(boss)
	boss.global_position = level.get("boss_pos", Vector3(0.0, 0.3, -90.0))
	enemies_alive += 1


func _setup_embers() -> void:
	embers = Fx.make_particles({
		"amount": 60,
		"life": 6.0,
		"color_a": Color(1.0, 0.55, 0.2, 0.9),
		"color_b": Color(1.0, 0.2, 0.05, 0.0),
		"size": 0.07,
		"vel_min": 0.2,
		"vel_max": 0.8,
		"spread": 180.0,
		"gravity": Vector3(0.0, 0.25, 0.0),
		"box": Vector3(16.0, 3.0, 16.0),
		"aabb": AABB(Vector3(-20.0, -6.0, -20.0), Vector3(40.0, 14.0, 40.0)),
		"shrink": false,
	})
	add_child(embers)
	embers.emitting = true


# ------------------------------------------------------------------ per frame
func _process(delta: float) -> void:
	if _ts_restore_ms > 0 and Time.get_ticks_msec() >= _ts_restore_ms:
		Engine.time_scale = 1.0
		_ts_restore_ms = 0
		_ts_priority = 0
	if _end_at_ms > 0 and Time.get_ticks_msec() >= _end_at_ms:
		_end_at_ms = 0
		hud.show_end(_end_won)
	if player == null or not is_instance_valid(player):
		return
	player.move_input = hud.move_vec
	if embers != null:
		embers.global_position = player.global_position + Vector3(0.0, 3.0, 0.0)
	_torch_timer -= delta
	if _torch_timer <= 0.0:
		_torch_timer = 0.25
		_update_torch_lights()
	if not boss_engaged and state == GameState.PLAYING and boss != null and is_instance_valid(boss):
		if player.global_position.z < boss_trigger_z:
			boss_engaged = true
			boss.wake()


func _update_torch_lights() -> void:
	if player == null or not is_instance_valid(player):
		return
	var ranked: Array = []
	for t in torches:
		if is_instance_valid(t):
			var d: float = t.global_position.distance_squared_to(player.global_position)
			ranked.append([d, t])
	ranked.sort_custom(func(a, b): return a[0] < b[0])
	for i in range(ranked.size()):
		var t2 = ranked[i][1]
		t2.set_light_enabled(i < MAX_TORCH_LIGHTS)


# ------------------------------------------------------------------ game feel API (used by other scripts)
func hit_stop(seconds: float) -> void:
	if _ts_priority >= 2:
		return
	Engine.time_scale = 0.06
	_ts_restore_ms = Time.get_ticks_msec() + int(seconds * 1000.0)
	_ts_priority = 1


func slow_mo(scale_f: float, seconds: float) -> void:
	Engine.time_scale = scale_f
	_ts_restore_ms = Time.get_ticks_msec() + int(seconds * 1000.0)
	_ts_priority = 2


func shake(amount: float, duration: float) -> void:
	if cam_rig != null:
		cam_rig.shake(amount, duration)


func spawn_demon(kind_id: int, pos: Vector3) -> void:
	var e = DemonScene.instantiate()
	e.kind = kind_id
	add_child(e)
	e.global_position = pos
	enemies_alive += 1


func spawn_loot(pos: Vector3, coins: int, rich: bool) -> void:
	for i in range(coins):
		var l = LootScript.new()
		l.kind = "coin"
		l.value = 2.0
		add_child(l)
		l.global_position = pos + Vector3(0.0, 1.0, 0.0)
	if randf() < (1.0 if rich else 0.35):
		var h = LootScript.new()
		h.kind = "hp"
		h.value = 60.0 if rich else 35.0
		add_child(h)
		h.global_position = pos + Vector3(0.0, 1.0, 0.0)
	if randf() < (1.0 if rich else 0.3):
		var m = LootScript.new()
		m.kind = "mp"
		m.value = 40.0
		add_child(m)
		m.global_position = pos + Vector3(0.0, 1.0, 0.0)


func on_enemy_killed(e) -> void:
	enemies_alive = maxi(0, enemies_alive - 1)
	if player != null and is_instance_valid(player):
		player.add_xp(int(e.xp_reward))
	spawn_loot(e.global_position, int(e.loot_coins), false)
	if enemies_alive == 1 and not boss_engaged and boss != null and is_instance_valid(boss):
		slow_mo(0.3, 1.0)
		if hud != null:
			hud.push_notice("The hall is clear - enter the throne room", Color(1.0, 0.8, 0.5), 3.5)
	else:
		hit_stop(0.08)
	shake(0.12, 0.2)


func on_boss_dead(b) -> void:
	enemies_alive = maxi(0, enemies_alive - 1)
	if state != GameState.PLAYING:
		return
	state = GameState.WON
	if player != null and is_instance_valid(player):
		player.add_xp(int(b.xp_reward))
	spawn_loot(b.global_position, int(b.loot_coins), true)
	slow_mo(0.2, 2.3)
	shake(0.6, 1.2)
	if hud != null:
		hud.push_notice("DEMON LORD DEFEATED", Color(1.0, 0.85, 0.35), 3.0)
	_end_won = true
	_end_at_ms = Time.get_ticks_msec() + 3200


func on_player_dead() -> void:
	if state != GameState.PLAYING:
		return
	state = GameState.DEAD
	slow_mo(0.3, 1.5)
	_end_won = false
	_end_at_ms = Time.get_ticks_msec() + 1900


func restart() -> void:
	Engine.time_scale = 1.0
	get_tree().paused = false
	get_tree().reload_current_scene()
