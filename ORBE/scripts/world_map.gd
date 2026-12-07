extends Node2D
class_name WorldMap

## Câmera, desenho e escolha do país.
## O preenchimento usa os triângulos já cortados com os furos (earcut no gerador).
## O contorno usa os anéis originais, então a linha da fronteira é a do dado,
## não uma aproximação do triângulo.

signal country_picked(info: Dictionary)
signal hover_changed(info: Dictionary)
signal geo_moved(lon: float, lat: float)
signal catalog_ready(rows: Array)

const MAP_PATH := "res://data/countries.json"

var _doc: Dictionary = {}
var _index := CountryIndex.new()
var _cam := Camera2D.new()
var _fills: Array = []
var _strokes: Array = []
var _labels: Node2D
var _hover := -1
var _selected := -1
var _stroke_w := 1.0
var _stroke_zoom := -1.0
var _drag := false
var _moved := false
var _press := Vector2.ZERO
var _touches := {}
var _pinch := 0.0
var _min_z := 0.08
var _max_z := 8.0
var _fly: Tween

func _ready() -> void:
	_cam.name = "Camera"
	add_child(_cam)
	_cam.make_current()
	get_viewport().size_changed.connect(_fit_if_needed)
	set_process(false)

func boot() -> void:
	if not FileAccess.file_exists(MAP_PATH):
		push_error("Arquivo de fronteiras ausente: %s" % MAP_PATH)
		return
	var parsed = JSON.parse_string(FileAccess.get_file_as_string(MAP_PATH))
	if typeof(parsed) != TYPE_DICTIONARY:
		push_error("Fronteiras inválidas")
		return
	_doc = parsed
	_index.load_doc(_doc)
	_build_view()
	_emit_catalog()
	_fit_now()
	_refresh_strokes()
	_redraw_labels()

func _build_view() -> void:
	var sea := SeaNode.new()
	sea.name = "Mar"
	sea.z_index = -1
	_sea_mat = ShaderMaterial.new()
	_sea_mat.shader = load("res://shaders/sea.gdshader")
	sea.material = _sea_mat
	add_child(sea)

	var clouds := CloudNode.new()
	clouds.name = "Nuvens"
	clouds.z_index = 2
	_cloud_mat = ShaderMaterial.new()
	_cloud_mat.shader = load("res://shaders/clouds.gdshader")
	clouds.material = _cloud_mat
	add_child(clouds)
	randomize()
	var sess_seed := Vector2(randf(), randf())
	_cloud_mat.set_shader_parameter("seed_off", sess_seed)
	_sea_mat.set_shader_parameter("seed_off", sess_seed)
	set_quality(_quality)
	var fill_root := Node2D.new()
	fill_root.name = "Preenchimento"
	fill_root.z_index = 1
	add_child(fill_root)
	var stroke_root := Node2D.new()
	stroke_root.name = "Fronteiras"
	stroke_root.z_index = 2
	add_child(stroke_root)
	for country in _index.countries:
		var fill := FillNode.new()
		fill.meshes = _meshes_for(country)
		fill.color = GeoMath.land_color(country.id, float(country.lat), false, false)
		fill_root.add_child(fill)
		_fills.append(fill)

		var stroke := StrokeNode.new()
		stroke.rings = _closed_rings(country)
		stroke_root.add_child(stroke)
		_strokes.append(stroke)

	_labels = LabelNode.new()
	_labels.name = "Rótulos"
	_labels.z_index = 3
	_labels.items = _label_items()
	add_child(_labels)
	set_process(true)  # nuvens e animação do mar precisam de atualização contínua

func _meshes_for(country: Dictionary) -> Array:
	var meshes: Array = []
	var packed: Array = country.packed
	for part in country.parts:
		var pts := PackedVector2Array()
		for ring_i in part.rings:
			var ring: PackedVector2Array = packed[int(ring_i)]
			var offset := pts.size()
			pts.resize(offset + ring.size())
			for i in ring.size():
				pts[offset + i] = ring[i]
		var idx := PackedInt32Array()
		var tris: Array = part.tris
		idx.resize(tris.size())
		for i in tris.size():
			idx[i] = int(tris[i])
		if idx.size() >= 3:
			var mesh := TriMesh.new()
			mesh.pts = pts
			mesh.idx = idx
			meshes.append(mesh)
	return meshes

func _closed_rings(country: Dictionary) -> Array:
	var out: Array = []
	for ring in country.packed:
		if ring.size() < 2:
			continue
		var closed: Array = ring.duplicate()
		closed.append(ring[0])
		out.append(closed)
	return out

func _label_items() -> Array:
	var items: Array = []
	for country in _index.countries:
		items.append({
			"id": country.id,
			"name": country.name,
			"rank": int(country.rank),
			"area": float(country.area),
			"pos": Vector2(country.label[0], country.label[1]),
			"bbox": country.bbox,
			"fitw": float(country.get("fitw", 0.0)),
		})
	items.sort_custom(func(a, b): return float(a.area) > float(b.area))
	return items

func _emit_catalog() -> void:
	var rows: Array = []
	for country in _index.countries:
		rows.append({
			"id": country.id,
			"name": country.name,
			"en": country.en,
			"fold": GeoMath.fold(str(country.name) + " " + str(country.en)),
		})
	rows.sort_custom(func(a, b): return str(a.name) < str(b.name))
	catalog_ready.emit(rows)

func _fit_zoom() -> float:
	var view := get_viewport_rect().size
	if view.x < 2.0 or view.y < 2.0:
		return 0.12
	return minf(view.x / float(_doc.w), view.y / float(_doc.h)) * 0.94

func _fit_now() -> void:
	_min_z = _fit_zoom() * 0.86
	_max_z = maxf(_min_z * 24.0, 4.0)
	_cam.zoom = Vector2(_fit_zoom(), _fit_zoom())
	_cam.position = Vector2(float(_doc.w) * 0.5, float(_doc.h) * 0.5)

var _last_aspect := 0.0
var _sea_mat: ShaderMaterial
var _cloud_mat: ShaderMaterial
## Perfil atual: 0 = Performance, 1 = High, 2 = Ultra.
var _quality := 1
var auto_quality := true
var _slow_t := 0.0
var _fast_t := 0.0

func _fit_if_needed() -> void:
	if _doc.is_empty():
		return
	var vp := get_viewport_rect().size
	var aspect := vp.x / maxf(vp.y, 1.0)
	var rotated := _last_aspect > 0.0 and absf(aspect / _last_aspect - 1.0) > 0.15
	_last_aspect = aspect
	_min_z = _fit_zoom() * 0.86
	if rotated or _cam.zoom.x < _min_z:
		reset_view()
	else:
		_clamp_camera()

func reset_view() -> void:
	_kill_fly()
	_fit_now()
	_refresh_strokes()
	_redraw_labels()

## Botão "Mundo": volta à visão global e limpa a seleção (o painel fecha).
func world_view() -> void:
	clear_selection()
	reset_view()

## Fecha o painel e remove o destaque do país selecionado.
func clear_selection() -> void:
	if _selected >= 0:
		_select(-1, false)

func zoom_button(factor: float) -> void:
	var view := get_viewport_rect().size
	_zoom_at(view * 0.5, factor)

func focus_id(id: String) -> void:
	var idx := _index.by_id(id)
	if idx < 0:
		return
	_select(idx, true)

func _select(idx: int, fly: bool) -> void:
	_paint_selected(_selected, false)
	_selected = idx
	_paint_selected(idx, true)
	var info := {} if idx < 0 else _info(_index.countries[idx])
	country_picked.emit(info)
	if _labels:
		_labels.selected_id = "" if idx < 0 else _index.countries[idx].id
		_redraw_labels()
	if fly and idx >= 0:
		_fly_to(_index.countries[idx])

func _paint_selected(idx: int, on: bool) -> void:
	if idx < 0 or idx >= _fills.size():
		return
	var country: Dictionary = _index.countries[idx]
	_fills[idx].color = GeoMath.land_color(country.id, float(country.lat), idx == _hover, on)
	_fills[idx].queue_redraw()
	_strokes[idx].strong = on or idx == _hover
	_strokes[idx].queue_redraw()

func _info(country: Dictionary) -> Dictionary:
	return {
		"id": country.id,
		"iso2": country.iso2,
		"name": country.name,
		"continent": country.continent,
		"pop": country.pop,
		"areaKm": country.areaKm,
		"capital": country.capital,
	}

func _fly_to(country: Dictionary) -> void:
	# focus = bbox da parte de maior área; o bbox total pode cruzar o antimeridiano (Fiji, EUA, NZ)
	var b: Array = country.get("focus", country.bbox)
	var center := Vector2((float(b[0]) + float(b[2])) * 0.5, (float(b[1]) + float(b[3])) * 0.5)
	var span := Vector2(maxf(float(b[2]) - float(b[0]), 24.0), maxf(float(b[3]) - float(b[1]), 24.0))
	var view := get_viewport_rect().size
	var z := minf(view.x / span.x, view.y / span.y) * 0.72
	z = clampf(z, _min_z, _max_z)
	center = _clamp_center(center, z)
	_kill_fly()
	_fly = create_tween()
	_fly.set_parallel(true)
	_fly.tween_property(_cam, "position", center, 0.42).set_trans(Tween.TRANS_CUBIC).set_ease(Tween.EASE_OUT)
	_fly.tween_property(_cam, "zoom", Vector2(z, z), 0.42).set_trans(Tween.TRANS_CUBIC).set_ease(Tween.EASE_OUT)
	set_process(true)

func _kill_fly() -> void:
	if _fly and is_instance_valid(_fly):
		_fly.kill()
	_fly = null

var _last_zoom := -1.0
var _settle := 0.0

# Redesenhar ~540 mil vértices de borda a cada frame derruba o FPS no celular.
# Aqui os traços só são refeitos quando o zoom muda muito (saltos de 40%)
# ou quando o zoom para por 0,15 s.
func _process(dt: float) -> void:
	_update_clouds()
	_auto_quality(dt)
	var z := _cam.zoom.x
	var ratio := z / maxf(_stroke_zoom, 0.00001)
	if absf(ratio - 1.0) < 0.00001:
		return
	if ratio > 1.4 or ratio < 0.7:
		_settle = 0.0
		_last_zoom = z
		_refresh_strokes()
		_redraw_labels()
		return
	if absf(z - _last_zoom) > 0.0000001:
		_settle = 0.0
	else:
		_settle += dt
	_last_zoom = z
	if _settle >= 0.15:
		_settle = 0.0
		_refresh_strokes()
		_redraw_labels()

## Uniformes das nuvens em coordenadas de tela: a câmera precisa ir para a GPU a cada frame.
func _update_clouds() -> void:
	if _cloud_mat == null:
		return
	_cloud_mat.set_shader_parameter("cam_pos", _cam.position)
	_cloud_mat.set_shader_parameter("cam_zoom", _cam.zoom.x)
	_cloud_mat.set_shader_parameter("view_size", get_viewport_rect().size)
	_cloud_mat.set_shader_parameter("zoom_rel", _cam.zoom.x / maxf(_fit_zoom(), 0.0001))

## Qualidade visual: 0 = leve (mais rápido), 1 = completo (mais detalhe, mais GPU).
func set_quality(level: int) -> void:
	_quality = clampi(level, 0, 2)
	if _sea_mat:
		_sea_mat.set_shader_parameter("quality", _quality)
	if _cloud_mat:
		_cloud_mat.set_shader_parameter("quality", _quality)

## Liga ou desliga o ajuste automático de qualidade pela taxa de quadros.
func set_auto_quality(on: bool) -> void:
	auto_quality = on
	_slow_t = 0.0
	_fast_t = 0.0

## Ajusta o perfil sozinho: reduz se a taxa cair abaixo de 60% da atualização da tela
## por 1,5 s; sobe se ficar acima de 95% por 6 s. Assim um celular de 60 Hz e um de 120 Hz
## usam a mesma regra, cada um na própria meta.
func _auto_quality(dt: float) -> void:
	if not auto_quality:
		return
	var refresh := DisplayServer.screen_get_refresh_rate()
	if refresh <= 0.0:
		refresh = 60.0
	var fps := Engine.get_frames_per_second()
	if fps < refresh * 0.60:
		_fast_t = 0.0
		_slow_t += dt
		if _slow_t >= 1.5 and _quality > 0:
			_slow_t = 0.0
			set_quality(_quality - 1)
	elif fps >= refresh * 0.95:
		_slow_t = 0.0
		_fast_t += dt
		if _fast_t >= 6.0 and _quality < 2:
			_fast_t = 0.0
			set_quality(_quality + 1)
	else:
		_slow_t = 0.0
		_fast_t = 0.0

func _refresh_strokes() -> void:
	# Os contornos são hairline: o zoom não os afeta, nada a redesenhar.
	_stroke_zoom = _cam.zoom.x
	set_process(true)

func _redraw_labels() -> void:
	if _labels == null:
		return
	_labels.zoom = _cam.zoom.x
	_labels.queue_redraw()

func _screen_to_world(screen: Vector2) -> Vector2:
	var view := get_viewport_rect().size
	return _cam.position + (screen - view * 0.5) / _cam.zoom

func _zoom_at(screen: Vector2, factor: float) -> void:
	_kill_fly()
	var before := _screen_to_world(screen)
	var z := clampf(_cam.zoom.x * factor, _min_z, _max_z)
	_cam.zoom = Vector2(z, z)
	var after := _screen_to_world(screen)
	_cam.position += before - after
	_clamp_camera()
	set_process(true)
	_emit_geo(screen)

func _clamp_camera() -> void:
	_cam.position = _clamp_center(_cam.position, _cam.zoom.x)

## Centro de câmera válido para um zoom: o mapa ocupa pelo menos 35% da tela
## em cada eixo; se a tela for maior que o mapa, centraliza.
func _clamp_center(c: Vector2, z: float) -> Vector2:
	var view := get_viewport_rect().size / maxf(z, 0.00001)
	return Vector2(_clamp_axis(c.x, view.x, float(_doc.w)), _clamp_axis(c.y, view.y, float(_doc.h)))

func _clamp_axis(c: float, view: float, size: float) -> float:
	if view >= size:
		return size * 0.5
	var margin := view * 0.15
	return clampf(c, -margin, size + margin)

func _hover_at(screen: Vector2) -> void:
	var world := _screen_to_world(screen)
	var idx := _index.pick(world)
	if idx == _hover:
		return
	var prev := _hover
	_hover = idx
	_repaint_hot(prev)
	_repaint_hot(idx)
	hover_changed.emit({} if idx < 0 else _info(_index.countries[idx]))

func _repaint_hot(idx: int) -> void:
	if idx < 0 or idx >= _fills.size():
		return
	var country: Dictionary = _index.countries[idx]
	var selected := idx == _selected
	_fills[idx].color = GeoMath.land_color(country.id, float(country.lat), idx == _hover, selected)
	_fills[idx].queue_redraw()
	_strokes[idx].strong = selected or idx == _hover
	_strokes[idx].queue_redraw()

func _click(screen: Vector2) -> void:
	var idx := _index.pick(_screen_to_world(screen))
	_select(idx, false)

func _emit_geo(screen: Vector2) -> void:
	if _doc.is_empty():
		return
	var world := _screen_to_world(screen)
	if world.x < 0.0 or world.y < 0.0 or world.x > float(_doc.w) or world.y > float(_doc.h):
		geo_moved.emit(NAN, NAN)  # fora do mapa: o HUD mostra "Fora do mapa"
		return
	var geo := GeoMath.invert(float(_doc.k), float(_doc.dx), float(_doc.dy), world.x, world.y)
	geo_moved.emit(geo.x, geo.y)

func _unhandled_input(event: InputEvent) -> void:
	if _doc.is_empty():
		return
	if event is InputEventMouseButton:
		var button := event as InputEventMouseButton
		if button.button_index == MOUSE_BUTTON_WHEEL_UP and button.pressed:
			_zoom_at(button.position, 1.12)
		elif button.button_index == MOUSE_BUTTON_WHEEL_DOWN and button.pressed:
			_zoom_at(button.position, 1.0 / 1.12)
		elif button.button_index == MOUSE_BUTTON_LEFT:
			if button.pressed:
				_drag = true
				_moved = false
				_press = button.position
				_kill_fly()
			else:
				if _drag and not _moved:
					_click(button.position)
				_drag = false
	elif event is InputEventMouseMotion:
		var motion := event as InputEventMouseMotion
		if _drag:
			if motion.relative.length() > 0.0:
				if _press.distance_to(motion.position) > 5.0:
					_moved = true
				_cam.position -= motion.relative / _cam.zoom
				_clamp_camera()
		else:
			_hover_at(motion.position)
		_emit_geo(motion.position)
	elif event is InputEventMagnifyGesture:
		var magnify := event as InputEventMagnifyGesture
		_zoom_at(magnify.position, magnify.factor)
	elif event is InputEventScreenTouch:
		var touch := event as InputEventScreenTouch
		if touch.pressed:
			_touches[touch.index] = touch.position
			_press = touch.position
			_moved = false
			_pinch = 0.0
			_kill_fly()
		else:
			_touches.erase(touch.index)
			_pinch = 0.0
			if _touches.is_empty() and not _moved:
				_click(touch.position)
	elif event is InputEventScreenDrag:
		var drag := event as InputEventScreenDrag
		_touches[drag.index] = drag.position
		_moved = true
		if _touches.size() == 1:
			_cam.position -= drag.relative / _cam.zoom
			_clamp_camera()
			_emit_geo(drag.position)
		elif _touches.size() >= 2:
			var pts: Array = _touches.values()
			var dist: float = pts[0].distance_to(pts[1])
			if _pinch > 1.0:
				_zoom_at((pts[0] + pts[1]) * 0.5, dist / _pinch)
			_pinch = dist
	elif event is InputEventKey and event.pressed and not event.echo:
		var key := event as InputEventKey
		match key.keycode:
			KEY_ESCAPE:
				_select(-1, false)
			KEY_EQUAL, KEY_KP_ADD:
				zoom_button(1.18)
			KEY_MINUS, KEY_KP_SUBTRACT:
				zoom_button(1.0 / 1.18)
			KEY_0, KEY_HOME:
				reset_view()

class TriMesh:
	var pts: PackedVector2Array
	var idx: PackedInt32Array
	var cols := PackedColorArray()
	var cols_color := Color(0.0, 0.0, 0.0, -1.0)  # sentinela: ainda sem cor

class FillNode extends Node2D:
	var meshes: Array = []
	var color := Color.WHITE
	func _draw() -> void:
		for mesh in meshes:
			# só recria o array de cores quando a cor do país muda
			if mesh.cols_color != color or mesh.cols.size() != mesh.pts.size():
				mesh.cols = PackedColorArray()
				mesh.cols.resize(mesh.pts.size())
				mesh.cols.fill(color)
				mesh.cols_color = color
			RenderingServer.canvas_item_add_triangle_array(get_canvas_item(), mesh.idx, mesh.pts, mesh.cols)

class StrokeNode extends Node2D:
	var rings: Array = []
	var strong := false
	# Largura negativa = linha fina de 1 px, sem escala pela câmera.
	# Assim o zoom não exige redesenhar os contornos (ganho de FPS).
	const HAIRLINE := -1.0
	func _draw() -> void:
		var col := Color(0.878, 0.694, 0.353, 0.95) if strong else Color(0.91, 0.941, 0.918, 0.62)
		for ring in rings:
			draw_polyline(ring, col, HAIRLINE, true)

class SeaNode extends Node2D:
	# Retângulo que cobre todo o mapa com folga; o shader faz o resto na GPU.
	const RECT := Rect2(-2000.0, -2000.0, 13600.0, 9000.0)
	# Cor de reserva: se o shader não compilar, o mar aparece azul, nunca branco.
	const FALLBACK := Color(0.02, 0.12, 0.18, 1.0)
	func _draw() -> void:
		draw_rect(RECT, FALLBACK)

class CloudNode extends Node2D:
	const RECT := Rect2(-20000.0, -20000.0, 60000.0, 50000.0)
	# Transparente de reserva: se o shader falhar, nuvens somem em vez de cobrir o mapa.
	const FALLBACK := Color(0.0, 0.0, 0.0, 0.0)
	func _draw() -> void:
		draw_rect(RECT, FALLBACK)

class LabelNode extends Node2D:
	var items: Array = []
	var zoom := 1.0
	var selected_id := ""
	# Nome nunca passa das divisões do país: o tamanho é limitado pela corda horizontal (fitw).
	const MAX_PX := 15.0   # tamanho máximo na tela
	const MIN_PX := 7.0    # abaixo disso o texto fica ilegível
	const FILL := 0.80     # o texto ocupa no máximo 80% da corda do país
	func _draw() -> void:
		var font := ThemeDB.fallback_font
		if font == null:
			return
		var placed: Array[Rect2] = []
		var shown := 0
		for item in items:
			var chosen: bool = item.id == selected_id
			var text := str(item.name)
			var unit_w := font.get_string_size(text, HORIZONTAL_ALIGNMENT_LEFT, -1, 100).x / 100.0
			if unit_w <= 0.0:
				continue
			var fit := float(item.fitw)
			var px := MAX_PX
			if fit > 0.0:
				var world_fit := fit * FILL / unit_w
				px = minf(MAX_PX, world_fit * zoom)
			if px < MIN_PX and not chosen:
				continue
			px = maxf(px, MIN_PX)
			var world_size := px / maxf(zoom, 0.0001)
			var text_w_world := unit_w * world_size
			var pos: Vector2 = item.pos
			var box := Rect2(pos * zoom - Vector2(unit_w * px * 0.5, px * 0.6), Vector2(unit_w * px, px * 1.2))
			if not chosen:
				var clash := false
				for other in placed:
					if other.intersects(box):
						clash = true
						break
				if clash:
					continue
				placed.append(box)
			var origin := pos - Vector2(text_w_world * 0.5, world_size * 0.32)
			var shadow := world_size * 0.06
			draw_string(font, origin + Vector2(shadow, shadow), text, HORIZONTAL_ALIGNMENT_LEFT, -1, int(world_size), Color(0.02, 0.07, 0.09, 0.8))
			draw_string(font, origin, text, HORIZONTAL_ALIGNMENT_LEFT, -1, int(maxf(world_size, 1.0)), Color(0.93, 0.96, 0.93, 0.94))
			shown += 1
			if shown >= 160 and not chosen:
				break
