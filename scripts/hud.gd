extends CanvasLayer
## Touch HUD: floating joystick (left), ATTACK / DODGE / 3 skills / LOCK (right), camera drag (right empty area),
## HP / MP / XP bars, boss bar, notices, pause / game over / victory menus. All drawn with one Control.

signal attack_pressed
signal dodge_pressed
signal skill_pressed(index: int)
signal lock_pressed

enum Menu { NONE, PAUSE, DEAD, WON }

const STICK_RADIUS := 95.0
const SKILL_LABELS := ["SLASH", "SPIN", "RUSH"]

var player = null
var game = null
var boss = null
var move_vec: Vector2 = Vector2.ZERO
var menu: int = Menu.NONE

var ctrl: Control = null
var font: Font = null
var vs: Vector2 = Vector2(1280, 720)
var btn: Dictionary = {}
var roles: Dictionary = {}
var held: Dictionary = {}
var stick_idx: int = -1
var stick_origin: Vector2 = Vector2.ZERO
var stick_pos: Vector2 = Vector2.ZERO
var flash_t: float = 0.0
var flash_color: Color = Color(1, 0, 0, 1)
var notices: Array = []
var _cam_drag: Vector2 = Vector2.ZERO
var _time: float = 0.0


func _ready() -> void:
	process_mode = Node.PROCESS_MODE_ALWAYS
	layer = 10
	font = ThemeDB.fallback_font
	ctrl = Control.new()
	ctrl.set_anchors_preset(Control.PRESET_FULL_RECT)
	ctrl.mouse_filter = Control.MOUSE_FILTER_IGNORE
	add_child(ctrl)
	ctrl.draw.connect(_draw_ui)
	_layout()


func _notification(what: int) -> void:
	if what == NOTIFICATION_WM_GO_BACK_REQUEST or what == NOTIFICATION_APPLICATION_FOCUS_OUT:
		open_pause()


# --------------------------------------------------------------- API
func take_cam_drag() -> Vector2:
	var d := _cam_drag
	_cam_drag = Vector2.ZERO
	return d


func push_notice(text: String, color: Color = Color(1, 1, 1, 1), dur: float = 2.2) -> void:
	notices.append({"text": text, "color": color, "t": dur, "dur": dur})
	if notices.size() > 3:
		notices.remove_at(0)


func flash(color: Color, strength: float = 1.0) -> void:
	flash_color = color
	flash_t = clampf(strength, 0.0, 1.0)


func show_boss(b) -> void:
	boss = b


func show_end(won: bool) -> void:
	menu = Menu.WON if won else Menu.DEAD
	_reset_touches()


func open_pause() -> void:
	if menu != Menu.NONE:
		return
	if game != null and game.state != 0:
		return
	menu = Menu.PAUSE
	_reset_touches()
	get_tree().paused = true


func _reset_touches() -> void:
	roles.clear()
	held.clear()
	stick_idx = -1
	move_vec = Vector2.ZERO


# --------------------------------------------------------------- layout
func _layout() -> void:
	vs = get_viewport().get_visible_rect().size
	var w: float = vs.x
	var h: float = vs.y
	btn = {
		"attack": {"c": Vector2(w - 150.0, h - 150.0), "r": 84.0},
		"dodge": {"c": Vector2(w - 300.0, h - 92.0), "r": 52.0},
		"s1": {"c": Vector2(w - 335.0, h - 215.0), "r": 50.0},
		"s2": {"c": Vector2(w - 255.0, h - 312.0), "r": 50.0},
		"s3": {"c": Vector2(w - 138.0, h - 350.0), "r": 50.0},
		"lock": {"c": Vector2(w - 62.0, h * 0.40), "r": 38.0},
		"pause": {"c": Vector2(w - 46.0, 46.0), "r": 30.0},
	}


func _button_at(pos: Vector2) -> String:
	for key in btn:
		var c: Vector2 = btn[key]["c"]
		var r: float = btn[key]["r"]
		if pos.distance_to(c) <= r + 14.0:
			return String(key)
	return ""


func _menu_buttons() -> Array:
	var out: Array = []
	var cx: float = vs.x * 0.5
	var cy: float = vs.y * 0.5
	if menu == Menu.PAUSE:
		out.append({"name": "resume", "label": "RESUME", "rect": Rect2(cx - 150.0, cy - 40.0, 300.0, 70.0)})
		out.append({"name": "restart", "label": "RESTART", "rect": Rect2(cx - 150.0, cy + 45.0, 300.0, 70.0)})
		out.append({"name": "quit", "label": "QUIT", "rect": Rect2(cx - 150.0, cy + 130.0, 300.0, 70.0)})
	elif menu == Menu.DEAD or menu == Menu.WON:
		out.append({"name": "restart", "label": "RESTART", "rect": Rect2(cx - 150.0, cy + 40.0, 300.0, 76.0)})
	return out


# --------------------------------------------------------------- input
func _input(event: InputEvent) -> void:
	if event is InputEventScreenTouch:
		var t := event as InputEventScreenTouch
		if t.pressed:
			_touch_down(t.index, t.position)
		else:
			_touch_up(t.index)
	elif event is InputEventScreenDrag:
		var d := event as InputEventScreenDrag
		_touch_move(d.index, d.position, d.relative)


func _touch_down(idx: int, pos: Vector2) -> void:
	if menu != Menu.NONE:
		_menu_press(pos)
		return
	var name_hit: String = _button_at(pos)
	if name_hit != "":
		roles[idx] = "btn:" + name_hit
		held[name_hit] = true
		_press_button(name_hit)
		return
	if pos.x < vs.x * 0.45:
		if stick_idx == -1:
			stick_idx = idx
			stick_origin = pos
			stick_pos = pos
			roles[idx] = "stick"
			move_vec = Vector2.ZERO
		else:
			roles[idx] = "none"
	else:
		roles[idx] = "cam"


func _touch_up(idx: int) -> void:
	if not roles.has(idx):
		return
	var role: String = roles[idx]
	roles.erase(idx)
	if role == "stick":
		stick_idx = -1
		move_vec = Vector2.ZERO
	elif role.begins_with("btn:"):
		held.erase(role.substr(4))


func _touch_move(idx: int, pos: Vector2, rel: Vector2) -> void:
	if menu != Menu.NONE or not roles.has(idx):
		return
	var role: String = roles[idx]
	if role == "stick":
		stick_pos = pos
		var v: Vector2 = pos - stick_origin
		var vlen: float = v.length()
		if vlen > STICK_RADIUS:
			stick_origin += v.normalized() * (vlen - STICK_RADIUS)
			v = pos - stick_origin
			vlen = v.length()
		var m: Vector2 = v / STICK_RADIUS
		if m.length() < 0.12:
			m = Vector2.ZERO
		move_vec = m.limit_length(1.0)
	elif role == "cam":
		_cam_drag += rel


func _press_button(name_hit: String) -> void:
	if name_hit == "attack":
		attack_pressed.emit()
	elif name_hit == "dodge":
		dodge_pressed.emit()
	elif name_hit == "s1":
		skill_pressed.emit(0)
	elif name_hit == "s2":
		skill_pressed.emit(1)
	elif name_hit == "s3":
		skill_pressed.emit(2)
	elif name_hit == "lock":
		lock_pressed.emit()
	elif name_hit == "pause":
		open_pause()


func _menu_press(pos: Vector2) -> void:
	for b in _menu_buttons():
		var rect: Rect2 = b["rect"]
		if rect.has_point(pos):
			var nm: String = b["name"]
			if nm == "resume":
				menu = Menu.NONE
				get_tree().paused = false
			elif nm == "restart":
				if game != null:
					game.restart()
			elif nm == "quit":
				get_tree().quit()
			return


# --------------------------------------------------------------- update
func _process(delta: float) -> void:
	_time += delta
	_layout()
	flash_t = maxf(0.0, flash_t - delta * 2.2)
	for n in notices:
		n["t"] = float(n["t"]) - delta
	notices = notices.filter(func(n): return float(n["t"]) > 0.0)
	if ctrl != null:
		ctrl.queue_redraw()


# --------------------------------------------------------------- drawing
func _text(pos: Vector2, s: String, size: int, col: Color, align: HorizontalAlignment = HORIZONTAL_ALIGNMENT_LEFT, w: float = -1.0) -> void:
	if font == null:
		return
	ctrl.draw_string_outline(font, pos, s, align, w, size, 6, Color(0, 0, 0, 0.9))
	ctrl.draw_string(font, pos, s, align, w, size, col)


func _bar(rect: Rect2, frac: float, fill: Color, back: Color) -> void:
	ctrl.draw_rect(rect, back)
	var f: float = clampf(frac, 0.0, 1.0)
	ctrl.draw_rect(Rect2(rect.position, Vector2(rect.size.x * f, rect.size.y)), fill)
	ctrl.draw_rect(rect, Color(1, 1, 1, 0.35), false, 2.0)


func _pie(c: Vector2, r: float, frac: float, col: Color) -> void:
	if frac < 0.02:
		return
	var pts := PackedVector2Array()
	pts.append(c)
	var steps: int = 28
	var a0: float = -PI * 0.5
	for i in range(steps + 1):
		var a: float = a0 + TAU * clampf(frac, 0.0, 1.0) * float(i) / float(steps)
		pts.append(c + Vector2(cos(a), sin(a)) * r)
	ctrl.draw_colored_polygon(pts, col)


func _draw_ui() -> void:
	if player != null and is_instance_valid(player):
		_draw_bars()
	_draw_boss_bar()
	_draw_controls()
	_draw_notices()
	if flash_t > 0.0:
		ctrl.draw_rect(Rect2(Vector2.ZERO, vs), Color(flash_color.r, flash_color.g, flash_color.b, flash_t * 0.38))
	if menu != Menu.NONE:
		_draw_menu()


func _draw_bars() -> void:
	var x: float = 26.0
	var y: float = 20.0
	var hp_frac: float = float(player.hp) / maxf(float(player.max_hp), 1.0)
	var low: bool = hp_frac < 0.3
	var hp_col := Color(0.85, 0.1, 0.16)
	if low:
		hp_col = hp_col.lerp(Color(1.0, 0.45, 0.4), 0.5 + 0.5 * sin(_time * 8.0))
	_bar(Rect2(x, y, 380.0, 28.0), hp_frac, hp_col, Color(0.15, 0.02, 0.04, 0.75))
	_text(Vector2(x + 10.0, y + 22.0), "HP  %d / %d" % [int(ceil(player.hp)), int(player.max_hp)], 20, Color(1, 1, 1))
	_bar(Rect2(x, y + 36.0, 300.0, 20.0), float(player.mp) / maxf(float(player.max_mp), 1.0), Color(0.15, 0.4, 0.95), Color(0.02, 0.05, 0.15, 0.75))
	_text(Vector2(x + 10.0, y + 53.0), "MP  %d" % int(player.mp), 16, Color(0.85, 0.92, 1.0))
	_bar(Rect2(x, y + 62.0, 300.0, 9.0), float(player.xp) / maxf(float(player.xp_next), 1.0), Color(0.75, 0.55, 1.0), Color(0.1, 0.05, 0.15, 0.75))
	_text(Vector2(x, y + 102.0), "Lv %d     Coins %d" % [int(player.level), int(player.coins)], 22, Color(1.0, 0.9, 0.5))
	if game != null:
		_text(Vector2(x, y + 130.0), "Demons left: %d" % int(game.enemies_alive), 18, Color(1.0, 0.65, 0.6))


func _draw_boss_bar() -> void:
	if boss == null or not is_instance_valid(boss):
		return
	if boss.dead or not boss.awake:
		return
	var w: float = minf(vs.x * 0.46, 640.0)
	var x: float = (vs.x - w) * 0.5
	var y: float = 24.0
	_text(Vector2(x, y), "DEMON LORD  -  Phase %d" % int(boss.phase), 24, Color(1.0, 0.75, 0.7), HORIZONTAL_ALIGNMENT_LEFT)
	_bar(Rect2(x, y + 8.0, w, 24.0), float(boss.hp) / maxf(float(boss.max_hp), 1.0), Color(0.7, 0.05, 0.1), Color(0.1, 0.0, 0.02, 0.8))


func _draw_controls() -> void:
	# joystick
	if stick_idx != -1:
		ctrl.draw_circle(stick_origin, STICK_RADIUS, Color(1, 1, 1, 0.10))
		ctrl.draw_arc(stick_origin, STICK_RADIUS, 0.0, TAU, 48, Color(1, 1, 1, 0.45), 3.0)
		var knob: Vector2 = stick_origin + (stick_pos - stick_origin).limit_length(STICK_RADIUS)
		ctrl.draw_circle(knob, 40.0, Color(1, 1, 1, 0.38))
	else:
		var hint: Vector2 = Vector2(vs.x * 0.13, vs.y - 160.0)
		ctrl.draw_arc(hint, STICK_RADIUS, 0.0, TAU, 48, Color(1, 1, 1, 0.16), 3.0)
		ctrl.draw_circle(hint, 36.0, Color(1, 1, 1, 0.10))

	var mp_now: float = 0.0
	if player != null and is_instance_valid(player):
		mp_now = float(player.mp)

	for key in btn:
		var name_hit: String = String(key)
		var c: Vector2 = btn[key]["c"]
		var r: float = btn[key]["r"]
		var pressed: bool = held.has(name_hit)
		var base := Color(0.08, 0.08, 0.12, 0.55)
		var ring := Color(1, 1, 1, 0.55)
		var label: String = ""
		var lsize: int = 20
		if name_hit == "attack":
			base = Color(0.55, 0.07, 0.1, 0.6)
			ring = Color(1.0, 0.5, 0.4, 0.8)
			label = "ATTACK"
			lsize = 24
		elif name_hit == "dodge":
			base = Color(0.1, 0.25, 0.3, 0.6)
			label = "DODGE"
		elif name_hit == "lock":
			label = "LOCK"
			lsize = 16
			if player != null and is_instance_valid(player) and player.lock_target != null:
				base = Color(0.6, 0.45, 0.05, 0.75)
				ring = Color(1.0, 0.85, 0.3, 0.95)
		elif name_hit == "pause":
			label = "II"
			lsize = 24
		else:
			var si: int = int(name_hit.substr(1)) - 1
			label = SKILL_LABELS[si]
			lsize = 17
			base = Color(0.18, 0.08, 0.28, 0.65)
			ring = Color(0.8, 0.5, 1.0, 0.85)
			if player != null and is_instance_valid(player):
				var cd: float = float(player.skill_cd[si])
				var cd_max: float = maxf(float(player.skill_cd_max[si]), 0.01)
				if mp_now < float(player.skill_cost[si]):
					base = Color(0.05, 0.05, 0.1, 0.65)
					ring = Color(0.3, 0.4, 0.8, 0.6)
				if cd > 0.0:
					_pie(c, r - 3.0, cd / cd_max, Color(0, 0, 0, 0.6))
		if pressed:
			base = base.lightened(0.35)
		ctrl.draw_circle(c, r, base)
		ctrl.draw_arc(c, r, 0.0, TAU, 40, ring, 3.0)
		# overlay cooldown pie again on top of the base for skills
		if name_hit.begins_with("s") and player != null and is_instance_valid(player):
			var si2: int = int(name_hit.substr(1)) - 1
			var cd2: float = float(player.skill_cd[si2])
			if cd2 > 0.0:
				_pie(c, r - 3.0, cd2 / maxf(float(player.skill_cd_max[si2]), 0.01), Color(0, 0, 0, 0.55))
		_text(c + Vector2(-r, float(lsize) * 0.35), label, lsize, Color(1, 1, 1, 0.95), HORIZONTAL_ALIGNMENT_CENTER, r * 2.0)
		if name_hit.begins_with("s") and player != null and is_instance_valid(player):
			var si3: int = int(name_hit.substr(1)) - 1
			_text(c + Vector2(-r, r * 0.72), "%d MP" % int(player.skill_cost[si3]), 13, Color(0.6, 0.8, 1.0), HORIZONTAL_ALIGNMENT_CENTER, r * 2.0)


func _draw_notices() -> void:
	var i: int = 0
	for n in notices:
		var t: float = float(n["t"])
		var dur: float = maxf(float(n["dur"]), 0.01)
		var a: float = clampf(minf(t / 0.5, (dur - t) / 0.25 + 0.2), 0.0, 1.0)
		var col: Color = n["color"]
		col.a = a
		_text(Vector2(0.0, vs.y * 0.24 + float(i) * 52.0), String(n["text"]), 44, col, HORIZONTAL_ALIGNMENT_CENTER, vs.x)
		i += 1


func _draw_menu() -> void:
	ctrl.draw_rect(Rect2(Vector2.ZERO, vs), Color(0, 0, 0, 0.62))
	var cx: float = vs.x * 0.5
	var cy: float = vs.y * 0.5
	var title: String = "PAUSED"
	var col := Color(1, 1, 1)
	if menu == Menu.DEAD:
		title = "GAME OVER"
		col = Color(1.0, 0.25, 0.25)
	elif menu == Menu.WON:
		title = "VICTORY"
		col = Color(1.0, 0.85, 0.35)
	_text(Vector2(0.0, cy - 110.0), title, 84, col, HORIZONTAL_ALIGNMENT_CENTER, vs.x)
	if menu == Menu.WON:
		_text(Vector2(0.0, cy - 50.0), "The Demon Lord has fallen.", 30, Color(0.9, 0.9, 1.0), HORIZONTAL_ALIGNMENT_CENTER, vs.x)
		if player != null and is_instance_valid(player):
			_text(Vector2(0.0, cy - 12.0), "Level %d   Coins %d" % [int(player.level), int(player.coins)], 26, Color(1.0, 0.9, 0.5), HORIZONTAL_ALIGNMENT_CENTER, vs.x)
	for b in _menu_buttons():
		var rect: Rect2 = b["rect"]
		ctrl.draw_rect(rect, Color(0.2, 0.04, 0.07, 0.9))
		ctrl.draw_rect(rect, Color(1.0, 0.45, 0.3, 0.9), false, 3.0)
		_text(Vector2(rect.position.x, rect.position.y + rect.size.y * 0.66), String(b["label"]), 34, Color(1, 1, 1), HORIZONTAL_ALIGNMENT_CENTER, rect.size.x)
