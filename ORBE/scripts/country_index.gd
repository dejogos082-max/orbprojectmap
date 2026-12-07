extends RefCounted
class_name CountryIndex

## Índice espacial por pedaço de polígono, não pelo retângulo do país inteiro.
## França inclui a Guiana e a Polinésia: o retângulo dela cobre meio mundo.
## Se o clique em Brasília testasse esse retângulo, percorreria a costa francesa toda
## e ainda correria o risco de escolher o pedaço errado. Cada ilha e cada enclave
## entra na grade com o próprio bbox.

var countries: Array = []
var _refs: Array = []
var _grid: Dictionary = {}

func load_doc(doc: Dictionary) -> void:
	countries = doc.countries
	_refs.clear()
	_grid.clear()
	for ci in countries.size():
		var country: Dictionary = countries[ci]
		var packed: Array = []
		for ring in country.rings:
			var pts := PackedVector2Array()
			pts.resize(ring.size())
			for i in ring.size():
				pts[i] = Vector2(ring[i][0], ring[i][1])
			packed.append(pts)
		country["packed"] = packed
		var pi := 0
		for part in country.parts:
			var box := _bbox(packed, part.rings)
			part["bbox"] = box
			var ref := {"c": ci, "p": pi, "area": float(part.area), "bbox": box}
			var ref_i := _refs.size()
			_refs.append(ref)
			var x0 := int(floor(box.position.x / GeoMath.CELL))
			var y0 := int(floor(box.position.y / GeoMath.CELL))
			var x1 := int(floor(box.end.x / GeoMath.CELL))
			var y1 := int(floor(box.end.y / GeoMath.CELL))
			for x in range(x0, x1 + 1):
				for y in range(y0, y1 + 1):
					var key := Vector2i(x, y)
					if not _grid.has(key):
						_grid[key] = []
					_grid[key].append(ref_i)
			pi += 1


func pick(world: Vector2) -> int:
	var key := GeoMath.cell_key(world.x, world.y)
	if not _grid.has(key):
		return -1
	var best := -1
	var best_area := INF
	for ref_i in _grid[key]:
		var ref: Dictionary = _refs[ref_i]
		if float(ref.area) >= best_area:
			continue
		var box: Rect2 = ref.bbox
		if world.x < box.position.x or world.y < box.position.y or world.x > box.end.x or world.y > box.end.y:
			continue
		var country: Dictionary = countries[ref.c]
		if GeoMath.point_in_part(world.x, world.y, country.packed, country.parts[ref.p].rings):
			best = int(ref.c)
			best_area = float(ref.area)
	return best


func by_id(id: String) -> int:
	for i in countries.size():
		if countries[i].id == id:
			return i
	return -1


static func _bbox(rings: Array, indexes: Array) -> Rect2:
	var min_x := INF
	var min_y := INF
	var max_x := -INF
	var max_y := -INF
	for idx in indexes:
		var ring: PackedVector2Array = rings[int(idx)]
		for p in ring:
			min_x = minf(min_x, p.x)
			min_y = minf(min_y, p.y)
			max_x = maxf(max_x, p.x)
			max_y = maxf(max_y, p.y)
	return Rect2(min_x, min_y, max_x - min_x, max_y - min_y)
