extends Node
## Loads the generated sound effects (null-safe) and plays them from a small player pool.

const FILES := {
	"swing": "res://audio/swing.wav",
	"hit": "res://audio/hit.wav",
	"skill": "res://audio/skill.wav",
	"roar": "res://audio/roar.wav",
	"coin": "res://audio/coin.wav",
	"hurt": "res://audio/hurt.wav",
	"death": "res://audio/death.wav",
	"levelup": "res://audio/levelup.wav",
	"ambient": "res://audio/ambient.wav",
}

var streams: Dictionary = {}
var pool: Array = []
var pool_idx: int = 0
var music: AudioStreamPlayer = null


func _ready() -> void:
	process_mode = Node.PROCESS_MODE_ALWAYS
	for key in FILES:
		var path: String = FILES[key]
		if ResourceLoader.exists(path):
			var s = load(path)
			if s is AudioStream:
				streams[key] = s
	for i in range(8):
		var p := AudioStreamPlayer.new()
		add_child(p)
		pool.append(p)
	if streams.has("ambient"):
		music = AudioStreamPlayer.new()
		music.stream = streams["ambient"]
		music.volume_db = -9.0
		add_child(music)
		music.finished.connect(_restart_music)
		music.play()


func _restart_music() -> void:
	if music != null:
		music.play()


func play(sfx: String, volume_db: float = 0.0, pitch: float = 1.0) -> void:
	if not streams.has(sfx) or pool.size() == 0:
		return
	var p: AudioStreamPlayer = pool[pool_idx]
	pool_idx = (pool_idx + 1) % pool.size()
	p.stream = streams[sfx]
	p.volume_db = volume_db
	p.pitch_scale = pitch * randf_range(0.94, 1.06)
	p.play()
