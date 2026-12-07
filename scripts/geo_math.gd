extends RefCounted
class_name GeoMath

## Matemática das fronteiras.
##
## O mapa não desenha países "no olho". Cada anel vem do Natural Earth 1:10 000 000,
## já projetado (naturalEarth1) por godot/tools/build_map_data.mjs.
##
## Regras que não podem quebrar:
## 1. O primeiro anel de um polígono é o contorno. Os seguintes são furos
##    (o buraco da África do Sul é o Lesoto; a Itália tem furo em San Marino).
## 2. Ponto no país = regra par-ímpar em todos os anéis daquele pedaço.
##    Um furo cancela o contorno, então o clique no Lesoto não marca a África do Sul.
## 3. Se dois pedaços contêm o ponto (Ceuta está no polígono da Espanha e, sem furo,
##    também cairia em Marrocos), vence o pedaço de menor área — o enclave, não o país maior.
## 4. Não se simplifica cada país sozinho: a borda compartilhada ficaria com uma fresta.

const CELL := 180.0

const _DESERT := {
	"DZA": true, "LBY": true, "EGY": true, "SAU": true, "NER": true, "MLI": true,
	"MRT": true, "TCD": true, "SDN": true, "SAH": true, "OMN": true, "YEM": true,
	"JOR": true, "IRQ": true, "KWT": true, "QAT": true, "ARE": true, "BHR": true,
	"DJI": true, "ERI": true, "TKM": true, "UZB": true, "NAM": true, "SOM": true,
	"SOL": true, "AFG": true, "IRN": true, "SYR": true,
}

static func point_in_ring(x: float, y: float, ring: PackedVector2Array) -> bool:
	var inside := false
	var count := ring.size()
	if count < 3:
		return false
	var j := count - 1
	for i in count:
		var yi: float = ring[i].y
		var yj: float = ring[j].y
		if (yi > y) != (yj > y):
			var xi: float = ring[i].x
			var xj: float = ring[j].x
			if x < (xj - xi) * (y - yi) / (yj - yi) + xi:
				inside = not inside
		j = i
	return inside


static func point_in_part(x: float, y: float, rings: Array, indexes: Array) -> bool:
	var inside := false
	for idx in indexes:
		if point_in_ring(x, y, rings[int(idx)]):
			inside = not inside
	return inside


static func shade(id: String) -> int:
	var h := 0
	for i in id.length():
		h = (h * 33 + id.unicode_at(i)) % 997
	return (h % 17) - 8


static func _base_rgb(id: String, lat: float) -> Vector3:
	if id == "ATA":
		return Vector3(214, 222, 220)
	if id == "GRL":
		return Vector3(176, 196, 190)
	if id == "AUS":
		return Vector3(176, 156, 96)
	if _DESERT.has(id):
		return Vector3(196, 164, 104)
	var pole := absf(lat)
	if pole >= 62.0:
		return Vector3(168, 184, 168)
	if pole <= 12.0:
		return Vector3(74, 122, 64)
	if pole <= 28.0:
		return Vector3(108, 142, 72)
	return Vector3(122, 150, 84)


static func _shift_color(id: String, lat: float) -> Color:
	var base := _base_rgb(id, lat)
	var delta := float(shade(id))
	return Color(
		clampf(base.x + delta, 0.0, 255.0) / 255.0,
		clampf(base.y + delta, 0.0, 255.0) / 255.0,
		clampf(base.z + delta, 0.0, 255.0) / 255.0
	)


static func land_color(id: String, lat: float, hot: bool, selected: bool) -> Color:
	var color := _shift_color(id, lat)
	if selected:
		return color.lerp(Color(0.878, 0.694, 0.353), 0.28)
	if hot:
		return color.lightened(0.12)
	return color


static func fold(value: String) -> String:
	var lower := value.to_lower()
	var out := ""
	const FROM := "áàâãäåéèêëíìîïóòôõöúùûüçñýÿ"
	const TO := "aaaaaaeeeeiiiiooooouuuucnyy"
	for i in lower.length():
		var ch := lower.substr(i, 1)
		var at := FROM.find(ch)
		out += TO.substr(at, 1) if at >= 0 else ch
	return out


## Inverso de d3-geo naturalEarth1. px/py estão no mesmo plano do desenho.
static func invert(k: float, dx: float, dy: float, px: float, py: float) -> Vector2:
	var x := (px - dx) / k
	var y := (dy - py) / k
	var phi := y
	for _i in 25:
		var phi2 := phi * phi
		var phi4 := phi2 * phi2
		var num := phi * (1.007226 + phi2 * (0.015085 + phi4 * (-0.044475 + 0.028874 * phi2 - 0.005916 * phi4))) - y
		var den := 1.007226 + phi2 * (0.015085 * 3.0 + phi4 * (-0.044475 * 7.0 + 0.028874 * 9.0 * phi2 - 0.005916 * 11.0 * phi4))
		var delta := num / den
		phi -= delta
		if absf(delta) < 1e-12:
			break
	var phi2 := phi * phi
	var lambda := x / (0.8707 + phi2 * (-0.131979 + phi2 * (-0.013791 + phi2 * phi2 * phi2 * (0.003971 - 0.001529 * phi2))))
	return Vector2(rad_to_deg(lambda), rad_to_deg(phi))


static func cell_key(x: float, y: float) -> Vector2i:
	return Vector2i(int(floor(x / CELL)), int(floor(y / CELL)))
