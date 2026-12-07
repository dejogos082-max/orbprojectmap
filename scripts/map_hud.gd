extends CanvasLayer
class_name MapHud

## Painel do mapa: busca, ficha do país e os botões de câmera.
## O desenho e o teste de clique ficam em WorldMap; aqui só a interface.

signal search_chosen(id: String)
signal reset_view
signal zoom_in
signal zoom_out
signal card_closed

var _catalog: Array = []
var _query: LineEdit
var _results: VBoxContainer
var _card: PanelContainer
var _name: Label
var _meta: Label
var _hover: Label
var _geo: Label

func _ready() -> void:
	layer = 20
	var root := Control.new()
	root.set_anchors_preset(Control.PRESET_FULL_RECT)
	root.mouse_filter = Control.MOUSE_FILTER_IGNORE
	add_child(root)

	var bar := PanelContainer.new()
	bar.set_anchors_preset(Control.PRESET_TOP_WIDE)
	bar.offset_left = 16
	bar.offset_top = 14
	bar.offset_right = -16
	bar.offset_bottom = 78
	bar.add_theme_stylebox_override("panel", _panel())
	bar.mouse_filter = Control.MOUSE_FILTER_STOP
	root.add_child(bar)

	var row := HBoxContainer.new()
	row.add_theme_constant_override("separation", 12)
	bar.add_child(row)

	var title_box := VBoxContainer.new()
	var title := Label.new()
	title.text = "ORBE"
	title.add_theme_font_size_override("font_size", 22)
	title.add_theme_color_override("font_color", Color(0.91, 0.941, 0.918))
	title_box.add_child(title)
	var sub := Label.new()
	sub.text = "Mapa mundial"
	sub.add_theme_font_size_override("font_size", 13)
	sub.add_theme_color_override("font_color", Color(0.604, 0.686, 0.651))
	title_box.add_child(sub)
	row.add_child(title_box)

	_query = LineEdit.new()
	_query.placeholder_text = "Buscar país"
	_query.custom_minimum_size = Vector2(0, 44)
	_query.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	_query.text_changed.connect(_on_query)
	row.add_child(_query)

	var world := Button.new()
	world.text = "Mundo"
	world.custom_minimum_size = Vector2(88, 44)
	world.pressed.connect(func(): reset_view.emit())
	row.add_child(world)

	_results = VBoxContainer.new()
	_results.position = Vector2(16, 84)
	_results.custom_minimum_size = Vector2(360, 0)
	_results.mouse_filter = Control.MOUSE_FILTER_STOP
	root.add_child(_results)

	var zooms := HBoxContainer.new()
	zooms.position = Vector2(16, 96)
	zooms.set_anchors_preset(Control.PRESET_BOTTOM_LEFT)
	zooms.offset_left = 16
	zooms.offset_top = -72
	zooms.offset_right = 180
	zooms.offset_bottom = -16
	zooms.add_theme_constant_override("separation", 8)
	root.add_child(zooms)
	_zoom_button(zooms, "+", func(): zoom_in.emit())
	_zoom_button(zooms, "−", func(): zoom_out.emit())

	_hover = Label.new()
	_hover.set_anchors_preset(Control.PRESET_CENTER_TOP)
	_hover.offset_top = 88
	_hover.offset_bottom = 116
	_hover.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	_hover.add_theme_color_override("font_color", Color(0.91, 0.941, 0.918))
	_hover.mouse_filter = Control.MOUSE_FILTER_IGNORE
	root.add_child(_hover)

	_geo = Label.new()
	_geo.set_anchors_preset(Control.PRESET_BOTTOM_LEFT)
	_geo.offset_left = 16
	_geo.offset_top = -108
	_geo.offset_right = 280
	_geo.offset_bottom = -80
	_geo.add_theme_font_size_override("font_size", 13)
	_geo.add_theme_color_override("font_color", Color(0.604, 0.686, 0.651))
	_geo.mouse_filter = Control.MOUSE_FILTER_IGNORE
	root.add_child(_geo)

	_card = PanelContainer.new()
	_card.set_anchors_preset(Control.PRESET_BOTTOM_RIGHT)
	_card.offset_left = -340
	_card.offset_top = -210
	_card.offset_right = -16
	_card.offset_bottom = -16
	_card.add_theme_stylebox_override("panel", _panel())
	_card.visible = false
	_card.mouse_filter = Control.MOUSE_FILTER_STOP
	root.add_child(_card)
	var card_box := VBoxContainer.new()
	card_box.add_theme_constant_override("separation", 4)
	_card.add_child(card_box)
	var close := Button.new()
	close.text = "Fechar"
	close.size_flags_horizontal = Control.SIZE_SHRINK_END
	close.custom_minimum_size = Vector2(0, 36)
	close.pressed.connect(func(): card_closed.emit())
	card_box.add_child(close)
	_name = Label.new()
	_name.add_theme_font_size_override("font_size", 26)
	_name.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	card_box.add_child(_name)
	_meta = Label.new()
	_meta.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	_meta.add_theme_color_override("font_color", Color(0.78, 0.86, 0.82))
	card_box.add_child(_meta)

	var hint := Label.new()
	hint.text = "Arraste · roda ou pinça para zoom · clique no país"
	hint.set_anchors_preset(Control.PRESET_BOTTOM_WIDE)
	hint.offset_top = -36
	hint.offset_bottom = -12
	hint.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	hint.add_theme_font_size_override("font_size", 13)
	hint.add_theme_color_override("font_color", Color(0.604, 0.686, 0.651, 0.9))
	hint.mouse_filter = Control.MOUSE_FILTER_IGNORE
	root.add_child(hint)
	get_viewport().size_changed.connect(_layout)
	_layout()

## Larguras relativas à tela: funciona em celular estreito e ao girar.
func _layout() -> void:
	var vp := get_viewport().get_visible_rect().size
	_results.custom_minimum_size = Vector2(minf(360.0, vp.x - 32.0), 0)
	_card.offset_left = -minf(340.0, vp.x * 0.92)

func set_catalog(rows: Array) -> void:
	_catalog = rows

func set_country(info: Dictionary) -> void:
	if info.is_empty():
		_card.visible = false
		return
	_card.visible = true
	var code := str(info.iso2) if str(info.iso2) != "" else str(info.id)
	_name.text = "%s  %s" % [code, info.name]
	var lines: PackedStringArray = []
	lines.append(str(info.continent))
	if str(info.capital) != "":
		lines.append("Capital  %s" % info.capital)
	lines.append("População  %s" % _pop(float(info.pop)))
	if float(info.areaKm) > 0.0:
		lines.append("Área  %s km²" % _int(int(info.areaKm)))
	_meta.text = "\n".join(lines)

func set_hover(info: Dictionary) -> void:
	_hover.text = "" if info.is_empty() else str(info.name)

func set_geo(lon: float, lat: float) -> void:
	if is_nan(lat) or is_nan(lon):
		_geo.text = "Fora do mapa"
		return
	var ns := "N" if lat >= 0.0 else "S"
	var ew := "L" if lon >= 0.0 else "O"
	_geo.text = "%.1f° %s    %.1f° %s" % [absf(lat), ns, absf(lon), ew]

func _on_query(text: String) -> void:
	for child in _results.get_children():
		child.queue_free()
	var q := GeoMath.fold(text.strip_edges())
	if q.is_empty():
		return
	var shown := 0
	for row in _catalog:
		var blob: String = row.fold
		if not blob.contains(q) and not str(row.id).to_lower().contains(q):
			continue
		var button := Button.new()
		button.text = row.name
		button.alignment = HORIZONTAL_ALIGNMENT_LEFT
		button.custom_minimum_size = Vector2(0, 40)
		button.size_flags_horizontal = Control.SIZE_EXPAND_FILL
		var id := str(row.id)
		button.pressed.connect(func():
			search_chosen.emit(id)
			_query.text = ""
			_on_query("")
		)
		_results.add_child(button)
		shown += 1
		if shown == 6:
			break
	if shown == 0:
		var none := Label.new()
		none.text = "Nenhum país encontrado"
		none.add_theme_color_override("font_color", Color(0.604, 0.686, 0.651, 0.9))
		_results.add_child(none)

func _zoom_button(parent: Node, text: String, action: Callable) -> void:
	var button := Button.new()
	button.text = text
	button.custom_minimum_size = Vector2(48, 48)
	button.pressed.connect(action)
	parent.add_child(button)

func _panel() -> StyleBoxFlat:
	var style := StyleBoxFlat.new()
	style.bg_color = Color(0.055, 0.141, 0.188, 0.94)
	style.border_color = Color(0.173, 0.302, 0.361)
	style.set_border_width_all(1)
	style.set_corner_radius_all(16)
	style.content_margin_left = 14
	style.content_margin_right = 14
	style.content_margin_top = 10
	style.content_margin_bottom = 10
	return style

func _pop(n: float) -> String:
	if n <= 0.0:
		return "—"
	if n >= 1.0e9:
		return ("%.1f bi" % (n / 1.0e9)).replace(".", ",")
	if n >= 1.0e6:
		return ("%.1f mi" % (n / 1.0e6)).replace(".", ",")
	if n >= 1.0e3:
		return ("%.0f mil" % (n / 1.0e3)).replace(".", ",")
	return str(int(n))

func _int(n: int) -> String:
	var raw := str(n)
	var out := ""
	var count := 0
	for i in range(raw.length() - 1, -1, -1):
		if count > 0 and count % 3 == 0:
			out = "." + out
		out = raw.substr(i, 1) + out
		count += 1
	return out
