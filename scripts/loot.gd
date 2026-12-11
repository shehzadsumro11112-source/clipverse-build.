extends Node3D
## Dropped loot: kind "coin", "hp" (health orb) or "mp" (mana orb). Pops out, then magnets to the player.
## Set kind/value BEFORE add_child().

const Fx = preload("res://scripts/fx.gd")

var kind: String = "coin"
var value: float = 1.0

var _vel: Vector3 = Vector3.ZERO
var _grounded: bool = false
var _age: float = 0.0
var _spin: float = 0.0
var _mesh: MeshInstance3D = null
var _player = null


func _ready() -> void:
	add_to_group("loot")
	_player = get_tree().get_first_node_in_group("player")
	_mesh = MeshInstance3D.new()
	_mesh.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	if kind == "coin":
		var cm := CylinderMesh.new()
		cm.top_radius = 0.2
		cm.bottom_radius = 0.2
		cm.height = 0.05
		cm.radial_segments = 12
		_mesh.mesh = cm
		_mesh.material_override = Fx.solid(Color(1.0, 0.8, 0.15), 1.6, 0.3, 0.8)
		_mesh.rotation.x = PI * 0.5
	else:
		var sm := SphereMesh.new()
		sm.radius = 0.2
		sm.height = 0.4
		sm.radial_segments = 10
		sm.rings = 5
		_mesh.mesh = sm
		if kind == "hp":
			_mesh.material_override = Fx.solid(Color(1.0, 0.1, 0.15), 3.0)
		else:
			_mesh.material_override = Fx.solid(Color(0.2, 0.5, 1.0), 3.0)
	add_child(_mesh)
	_vel = Vector3(randf_range(-2.5, 2.5), randf_range(4.0, 6.5), randf_range(-2.5, 2.5))


func _physics_process(delta: float) -> void:
	_age += delta
	_spin += delta * 4.0
	if kind == "coin":
		_mesh.rotation = Vector3(PI * 0.5, _spin, 0.0)
	if not _grounded:
		_vel.y -= 18.0 * delta
		global_position += _vel * delta
		if global_position.y <= 0.45 and _vel.y < 0.0:
			global_position.y = 0.45
			_grounded = true
	else:
		global_position.y = 0.45 + sin(_age * 3.0) * 0.06
	if _player == null or not is_instance_valid(_player):
		_player = get_tree().get_first_node_in_group("player")
		return
	if _player.dead:
		return
	if _age < 0.5:
		return
	var to_p: Vector3 = _player.global_position + Vector3(0, 0.8, 0) - global_position
	var dist: float = to_p.length()
	if dist < 4.5:
		var spd: float = 11.0 + (4.5 - dist) * 3.0
		global_position += to_p.normalized() * spd * delta
		_grounded = true
	if dist < 0.9:
		_player.collect(kind, value)
		Fx.burst(get_parent(), global_position, "pickup")
		queue_free()
	elif _age > 40.0:
		queue_free()
