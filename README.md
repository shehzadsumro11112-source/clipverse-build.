# DEMON BLADE  (Godot 4.3 stable, GDScript)

3D third-person action RPG. Player: ARIA (sword girl, `models/Aria_FastCombo.glb`).
Level: Dark Castle (2 halls + throne room), 7 demons + 1 three-phase Demon Lord boss.

## Controls (touch, landscape)
| Control | Action |
|---|---|
| Left joystick (left half of screen) | Move |
| ATTACK (right) | 3-hit combo (tap repeatedly) |
| DODGE | Roll with i-frames |
| Skill 1 | Demon Slash (35 MP, wave projectile) |
| Skill 2 | Whirlwind (30 MP, spin AoE) |
| Skill 3 | Blood Rush (25 MP, dash through enemies) |
| LOCK | Toggle lock-on to nearest demon |
| Drag on empty right side | Orbit camera |
| Pause button / Android Back | Pause menu (Resume / Restart / Quit) |

Mouse works on desktop too (touch emulated from mouse).

## Project layout
```
project.godot  export_presets.cfg  icon.svg
models/    Aria_FastCombo.glb
scenes/    Main.tscn Player.tscn Demon.tscn Boss.tscn   (main scene = Main.tscn)
scripts/   game, player, enemy, boss, hud, cam_rig, level_builder, torch, fx,
           projectile, telegraph, loot, audio_bank
textures/  stone / rune / glow / fog PNGs (generated)
audio/     WAV sfx + ambient loop (generated)
```
Everything else (level, enemies, HUD, lights, particles) is built in code.

## Animation note
The GLB has a single clip `FastCombo`. It is cut into segments by frame
(dash 0-12, hit1 11-20, hit2 22-31, heavy 34-49). Idle/run use the first pose
plus a procedural lean/bob. Root motion and baked effect-node tracks are stripped at load.

## Headless export (GitHub Actions)
```
godot --headless --import
godot --headless --check-only --script res://scripts/game.gd   # optional
mkdir -p build
godot --headless --export-debug "Android" build/DemonBlade.apk
```
Needs: Godot 4.3-stable export templates, JDK 17, Android SDK (platform-tools,
build-tools 34, platform 34, cmdline-tools) and a debug keystore configured in
Editor Settings (`export/android/debug_keystore`, `..._user`, `..._pass`) or via
`GODOT_ANDROID_KEYSTORE_DEBUG_PATH/_USER/_PASSWORD` env vars.
Preset: Android, arm64-v8a only, gradle build off, no permissions, immersive mode.

## Rendering
GL Compatibility (desktop + mobile). Glow, fog, shadows set in code (`game.gd`).
One 2048 directional shadow, max 6 torch OmniLights active + 1 sun (< 8 lights).
