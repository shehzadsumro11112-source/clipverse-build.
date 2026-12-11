extends Node3D
## Ground warning marker for boss attacks. A red outline with a fill that grows until the hit lands.
## Usage: var t = TelegraphScript.new(); t.shape = "circle"; t.size_a = radius; t.duration = 1.2; parent.add_child(t)
## shape "circle": size_a = radius.  shape "line": size_a = length, size_b = width (extends along local -Z).

var shape: String = "circle"
var size_a: float = 4.0
var size_b: float = 2.0
var duration: float = 1.0
var color: Color = Color(1.0, 0.12, 0.08, 1.0)

var _t: float = 0.0
var _fill_pivot: Node3D = null
var _fill_mat: StandardMaterial3D = null


func _ready() -> void:
	var outline_mat := _make_mat(Color(color.r, color.g, color.b, 0.28))
	_fill_mat = _make_mat(Color(color.r, color.g, color.b, 0.5))
	_fill_pivot = Node3D.new()
	add_child(_fill_pivot)
	if shape == "line":
		var ob := MeshInstance3D.new()
		var bm := BoxMesh.new()
		bm.size = Vector3(size_b, 0.04, size_a)
		ob.mesh = bm
		ob.material_override = outline_mat
		ob.position = Vector3(0, 0.05, -size_a * 0.5)
		ob.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		add_child(ob)
		var fb := MeshInstance3D.new()
		var fm := BoxMesh.new()
		fm.size = Vector3(size_b, 0.05, size_a)
		fb.mesh = fm
		fb.material_override = _fill_mat
		fb.position = Vector3(0, 0.06, -size_a * 0.5)
		fb.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		_fill_pivot.add_child(fb)
		_fill_pivot.scale = Vector3(1.0, 1.0, 0.01)
	else:
		var oc := MeshInstance3D.new()
		var cm := CylinderMesh.new()
		cm.top_radius = size_a
		cm.bottom_radius = size_a
		cm.height = 0.04
		cm.radial_segments = 32
		cm.rings = 1
		oc.mesh = cm
		oc.material_override = outline_mat
		oc.position = Vector3(0, 0.05, 0)
		oc.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		add_child(oc)
		var fc := MeshInstance3D.new()
		var fcm := CylinderMesh.new()
		fcm.top_radius = size_a
		fcm.bottom_radius = size_a
		fcm.height = 0.05
		fcm.radial_segments = 32
		fcm.rings = 1
		fc.mesh = fcm
		fc.material_override = _fill_mat
		fc.position = Vector3(0, 0.06, 0)
		fc.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		_fill_pivot.add_child(fc)
		_fill_pivot.scale = Vector3(0.01, 1.0, 0.01)


func _make_mat(c: Color) -> StandardMaterial3D:
	var m := StandardMaterial3D.new()
	m.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	m.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	m.blend_mode = BaseMaterial3D.BLEND_MODE_ADD
	m.cull_mode = BaseMaterial3D.CULL_DISABLED
	m.albedo_color = c
	return m


func _process(delta: float) -> void:
	_t += delta
	var p: float = clampf(_t / maxf(duration, 0.01), 0.0, 1.0)
	if _fill_pivot != null:
		if shape == "line":
			_fill_pivot.scale = Vector3(1.0, 1.0, maxf(p, 0.01))
		else:
			var s: float = maxf(p, 0.01)
			_fill_pivot.scale = Vector3(s, 1.0, s)
	if _t >= duration:
		queue_free()
