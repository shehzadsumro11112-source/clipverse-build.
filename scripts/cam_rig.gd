extends Node3D
## Third-person orbit camera: smooth follow, drag-to-orbit, lock-on framing, shake and FOV kick.

var yaw: float = 0.0
var pitch: float = 0.32
var target = null       # player node
var hud = null          # provides take_cam_drag()

var arm_length: float = 5.4
var base_fov: float = 68.0

var _pitch_node: Node3D = null
var _arm: SpringArm3D = null
var cam: Camera3D = null
var _shake_t: float = 0.0
var _shake_dur: float = 0.01
var _shake_amp: float = 0.0
var _fov_kick: float = 0.0
var _first: bool = true


func _ready() -> void:
	_pitch_node = Node3D.new()
	add_child(_pitch_node)
	_arm = SpringArm3D.new()
	_arm.spring_length = arm_length
	_arm.collision_mask = 1
	_arm.margin = 0.25
	var sph := SphereShape3D.new()
	sph.radius = 0.3
	_arm.shape = sph
	_pitch_node.add_child(_arm)
	cam = Camera3D.new()
	cam.fov = base_fov
	cam.near = 0.1
	cam.far = 140.0
	_arm.add_child(cam)
	cam.current = true


func shake(amount: float, duration: float) -> void:
	if amount >= _shake_amp * (_shake_t / _shake_dur) or _shake_t <= 0.0:
		_shake_amp = amount
		_shake_dur = maxf(duration, 0.01)
		_shake_t = _shake_dur


func kick_fov(amount: float) -> void:
	_fov_kick = amount


func _process(delta: float) -> void:
	if target == null or not is_instance_valid(target):
		return
	var drag := Vector2.ZERO
	if hud != null and hud.has_method("take_cam_drag"):
		drag = hud.take_cam_drag()

	var lt = target.lock_target
	if lt != null and is_instance_valid(lt) and not lt.dead:
		var d: Vector3 = lt.global_position - target.global_position
		d.y = 0.0
		if d.length() > 0.5:
			var want_yaw: float = atan2(-d.x, -d.z)
			yaw = lerp_angle(yaw, want_yaw, 1.0 - exp(-5.0 * delta))
		pitch = lerpf(pitch, 0.30, 1.0 - exp(-4.0 * delta))
		pitch = clampf(pitch, -0.2, 1.2)
	else:
		yaw -= drag.x * 0.0058
		pitch = clampf(pitch + drag.y * 0.0042, -0.12, 1.15)

	rotation.y = yaw
	_pitch_node.rotation.x = -pitch

	var tp: Vector3 = target.global_position + Vector3(0.0, 1.5, 0.0)
	if _first:
		global_position = tp
		_first = false
	else:
		global_position = global_position.lerp(tp, 1.0 - exp(-13.0 * delta))

	# shake
	if _shake_t > 0.0:
		_shake_t -= delta
		var k: float = clampf(_shake_t / _shake_dur, 0.0, 1.0)
		var a: float = _shake_amp * k
		cam.h_offset = randf_range(-1.0, 1.0) * a
		cam.v_offset = randf_range(-1.0, 1.0) * a
		cam.rotation.z = randf_range(-1.0, 1.0) * a * 0.04
	else:
		cam.h_offset = 0.0
		cam.v_offset = 0.0
		cam.rotation.z = 0.0

	_fov_kick = move_toward(_fov_kick, 0.0, 55.0 * delta)
	cam.fov = lerpf(cam.fov, base_fov + _fov_kick, 1.0 - exp(-9.0 * delta))
