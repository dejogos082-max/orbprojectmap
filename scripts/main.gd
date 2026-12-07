extends Node

## Sobe o mapa e liga os sinais do painel.
## Este é o ponto de entrada do projeto Godot 4 (veja project.godot).

func _ready() -> void:
	RenderingServer.set_default_clear_color(Color(0.027, 0.118, 0.173))
	var map := WorldMap.new()
	map.name = "Mapa"
	add_child(map)
	var hud := MapHud.new()
	hud.name = "Painel"
	add_child(hud)
	hud.search_chosen.connect(map.focus_id)
	hud.reset_view.connect(map.world_view)
	hud.card_closed.connect(map.clear_selection)
	hud.zoom_in.connect(func(): map.zoom_button(1.2))
	hud.zoom_out.connect(func(): map.zoom_button(1.0 / 1.2))
	map.country_picked.connect(hud.set_country)
	map.hover_changed.connect(hud.set_hover)
	map.geo_moved.connect(hud.set_geo)
	map.catalog_ready.connect(hud.set_catalog)
	map.boot()
