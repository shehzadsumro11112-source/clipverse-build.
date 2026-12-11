extends Node3D
## Wall torch / brazier: emissive mesh + flame particles always on,
## the real OmniLight3D is toggled by game.gd (only the nearest few are active -> mobile friendly).

const Fx = preload("res://scripts/fx.gd")

var big: bool = false
var light: OmniLight3D = null
var _phase: float = 0.0
var _base_energy: float = 1.7


func _ready() -> void:
	add_to_group("torches")
	_phase = randf() * 100.0
	var scale_f: float = 1.6 if big else 1.0

	# stand / bowl
	var stand := MeshInstance3D.new()
	var cm := CylinderMesh.new()
	cm.top_radius = 0.07 * scale_f
	cm.bottom_radius = 0.1 * scale_f
	cm.height = 0.9 if not big else 1.2
	cm.radial_segments = 8
	stand.mesh = cm
	stand.material_override = Fx.solid(Color(0.12, 0.1, 0.1), 0.0, 0.6, 0.6)
	stand.position = Vector3(0, -0.25 if not big else 0.55, 0)
	stand.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	add_child(stand)

	var bowl := MeshInstance3D.new()
	var bm := CylinderMesh.new()
	bm.top_radius = 0.28 * scale_f
	bm.bottom_radius = 0.12 * scale_f
	bm.height = 0.22 * scale_f
	bm.radial_segments = 10
	bowl.mesh = bm
	bowl.material_override = Fx.solid(Color(0.16, 0.12, 0.1), 0.0, 0.5, 0.7)
	bowl.position = Vector3(0, 0.25 if not big else 1.2, 0)
	bowl.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	add_child(bowl)

	# glowing core
	var core := MeshInstance3D.new()
	var sm := SphereMesh.new()
	sm.radius = 0.16 * scale_f
	sm.height = 0.32 * scale_f
	sm.radial_segments = 8
	sm.rings = 4
	core.mesh = sm
	core.material_override = Fx.solid(Color(1.0, 0.5, 0.12), 4.0)
	core.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	core.position = Vector3(0, 0.45 if not big else 1.4, 0)
	add_child(core)

	# flame particles
	var flame: GPUParticles3D = Fx.make_particles({
		"amount": 12 if not big else 18,
		"life": 0.8,
		"color_a": Color(1.0, 0.75, 0.3, 0.9),
		"color_b": Color(1.0, 0.15, 0.0, 0.0),
		"size": 0.55 * scale_f,
		"vel_min": 0.6,
		"vel_max": 1.6,
		"spread": 14.0,
		"gravity": Vector3(0, 1.2, 0),
		"radius": 0.1 * scale_f,
		"local": false,
	})
	flame.position = core.position
	add_child(flame)
	flame.emitting = true

	# sparks
	var sparks: GPUParticles3D = Fx.make_particles({
		"amount": 5,
		"life": 1.4,
		"color_a": Color(1.0, 0.8, 0.4, 1.0),
		"color_b": Color(1.0, 0.3, 0.05, 0.0),
		"size": 0.07,
		"vel_min": 0.8,
		"vel_max": 2.2,
		"spread": 35.0,
		"gravity": Vector3(0, 0.6, 0),
		"radius": 0.12,
		"aabb": AABB(Vector3(-3, -1, -3), Vector3(6, 6, 6)),
	})
	sparks.position = core.position
	add_child(sparks)
	sparks.emitting = true

	# light (enabled on demand)
	light = OmniLight3D.new()
	light.light_color = Color(1.0, 0.56, 0.22)
	light.light_energy = _base_energy * (1.3 if big else 1.0)
	_base_energy = light.light_energy
	light.omni_range = 11.0 if big else 8.5
	light.omni_attenuation = 1.3
	light.shadow_enabled = false
	light.position = core.position + Vector3(0, 0.3, 0)
	light.visible = false
	add_child(light)


func set_light_enabled(on: bool) -> void:
	if light != null:
		light.visible = on


func _process(_delta: float) -> void:
	if light == null or not light.visible:
		return
	var t: float = Time.get_ticks_msec() * 0.001 + _phase
	var f: float = 0.88 + sin(t * 13.0) * 0.07 + sin(t * 7.3 + 1.7) * 0.06 + randf() * 0.04
	light.light_energy = _base_energy * f
