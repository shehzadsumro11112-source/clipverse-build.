extends Node3D
## Flying projectile. kind "fireball" (enemy) or "wave" (player's Demon Slash).
## Set the public vars BEFORE add_child().

const Fx = preload("res://scripts/fx.gd")

var kind: String = "fireball"
var velocity_vec: Vector3 = Vector3.ZERO
var damage: float = 10.0
var life: float = 4.0
var from_player: bool = false
var pierce: bool = false
var radius: float = 0.5
var game = null

var _hit_list: Array = []
var _trail: GPUParticles3D = null


func _ready() -> void:
	game = get_tree().get_first_node_in_group("game")
	var mi := MeshInstance3D.new()
	mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	var sm := SphereMesh.new()
	sm.radial_segments = 12
	sm.rings = 6
	if kind == "wave":
		sm.radius = 1.0
		sm.height = 2.0
		mi.mesh = sm
		mi.scale = Vector3(radius * 1.6, 0.22, 0.55)
		mi.material_override = Fx.solid(Color(1.0, 0.15, 0.2), 5.0)
		var yaw: float = atan2(-velocity_vec.x, -velocity_vec.z)
		rotation.y = yaw
	else:
		sm.radius = 0.32
		sm.height = 0.64
		mi.mesh = sm
		mi.material_override = Fx.solid(Color(1.0, 0.45, 0.1), 4.0)
	add_child(mi)

	var col_a := Color(1.0, 0.5, 0.15, 0.9)
	var col_b := Color(0.9, 0.1, 0.0, 0.0)
	if kind == "wave":
		col_a = Color(1.0, 0.25, 0.3, 0.9)
		col_b = Color(0.5, 0.0, 0.2, 0.0)
	_trail = Fx.make_particles({
		"amount": 18,
		"life": 0.45,
		"color_a": col_a,
		"color_b": col_b,
		"size": 0.5 if kind == "wave" else 0.4,
		"vel_min": 0.2,
		"vel_max": 0.8,
		"spread": 180.0,
		"gravity": Vector3.ZERO,
		"radius": 0.35,
		"local": false,
	})
	add_child(_trail)
	_trail.emitting = true


func _physics_process(delta: float) -> void:
	global_position += velocity_vec * delta
	life -= delta
	if life <= 0.0:
		queue_free()
		return
	if global_position.y < 0.0 or absf(global_position.x) > 40.0:
		_explode()
		return
	if from_player:
		for e in get_tree().get_nodes_in_group("enemies"):
			if e.dead or _hit_list.has(e):
				continue
			var d: Vector3 = e.global_position - global_position
			d.y = 0.0
			if d.length() < radius + e.hit_radius + 0.3 and absf(e.global_position.y + 1.0 - global_position.y) < 3.0:
				_hit_list.append(e)
				e.take_damage(damage, global_position - velocity_vec.normalized(), 6.0, true)
				if not pierce:
					_explode()
					return
	else:
		var pl = get_tree().get_first_node_in_group("player")
		if pl != null and not pl.dead:
			var c: Vector3 = pl.global_position + Vector3(0, 1.0, 0)
			if c.distance_to(global_position) < radius + 0.55:
				pl.take_damage(damage, global_position - velocity_vec.normalized(), false)
				_explode()


func _explode() -> void:
	Fx.burst(get_parent(), global_position, "explode" if not from_player else "hit_heavy")
	queue_free()
