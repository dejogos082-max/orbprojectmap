/**
 * Converte o Natural Earth 1:10m em um JSON compacto.
 * Não simplifica país por país: bordas compartilhadas precisam continuar coincidindo.
 * Cada polígono guarda o anel externo e os furos (GeoJSON). O clique usa a regra
 * par-ímpar e, se dois polígonos contêm o ponto, vence o pedaço de menor área
 * (Lesoto, Vaticano, Ceuta) — não a área total do país.
 */
import { readFileSync, writeFileSync, mkdirSync } from "node:fs";
import { geoNaturalEarth1 } from "d3-geo";
import earcut from "earcut";

const SRC = "/tmp/mapsrc/ne10.geojson";
const META = "/tmp/mapsrc/countries.json";
const W = 9600;
const H = 5000;

const PT_BR = {
  Arménia: "Armênia",
  Chéquia: "Tchéquia",
  Eslovénia: "Eslovênia",
  Estónia: "Estônia",
  Irão: "Irã",
  Iémen: "Iêmen",
  Letónia: "Letônia",
  Madagáscar: "Madagascar",
  "Macedónia do Norte": "Macedônia do Norte",
  Maurícia: "Maurício",
  Mónaco: "Mônaco",
  "Nova Caledónia": "Nova Caledônia",
  Polónia: "Polônia",
  Quénia: "Quênia",
  Roménia: "Romênia",
  "Sara Ocidental": "Saara Ocidental",
  Vietname: "Vietnã",
  "República da Irlanda": "Irlanda",
  Turquemenistão: "Turcomenistão",
  "República Turca do Chipre do Norte": "Chipre do Norte",
  Djibouti: "Djibuti",
  Myanmar: "Mianmar",
  Åland: "Alanda",
  Benim: "Benim",
};

const CONT = {
  Africa: "África",
  Asia: "Ásia",
  Europe: "Europa",
  "North America": "América do Norte",
  "South America": "América do Sul",
  Oceania: "Oceania",
  Antarctica: "Antártida",
  "Seven seas (open ocean)": "Oceano",
};

const ISO2_FIX = {
  FRA: "FR",
  NOR: "NO",
  KOS: "XK",
  SOL: "",
  CYN: "",
  KAS: "",
  IOA: "",
  ATC: "",
};

const CCA3_FIX = { KOS: "XKX", PSX: "PSE", SAH: "ESH", SOL: "", CYN: "", KAS: "" };

const CAP_PT = {
  Lisbon: "Lisboa",
  London: "Londres",
  Moscow: "Moscou",
  Beijing: "Pequim",
  Tokyo: "Tóquio",
  Vienna: "Viena",
  Rome: "Roma",
  Athens: "Atenas",
  Warsaw: "Varsóvia",
  Prague: "Praga",
  Brussels: "Bruxelas",
  Copenhagen: "Copenhague",
  Stockholm: "Estocolmo",
  Helsinki: "Helsinque",
  Berlin: "Berlim",
  Bern: "Berna",
  Budapest: "Budapeste",
  Bucharest: "Bucareste",
  Belgrade: "Belgrado",
  Sofia: "Sófia",
  Cairo: "Cairo",
  Algiers: "Argel",
  Tunis: "Túnis",
  Tripoli: "Trípoli",
  Khartoum: "Cartum",
  Nairobi: "Nairóbi",
  "Addis Ababa": "Adis Abeba",
  Kyiv: "Kiev",
  Kiev: "Kiev",
  Seoul: "Seul",
  Bangkok: "Banguecoque",
  Hanoi: "Hanói",
  "New Delhi": "Nova Délhi",
  "Mexico City": "Cidade do México",
  Tehran: "Teerã",
  Riyadh: "Riade",
  Ankara: "Ancara",
  Damascus: "Damasco",
  Beirut: "Beirute",
  Amman: "Amã",
  Jerusalem: "Jerusalém",
  Pretoria: "Pretória",
  "Washington, D.C.": "Washington",
  "Washington DC": "Washington",
  Amsterdam: "Amsterdã",
  Warsaw: "Varsóvia",
  Vienna: "Viena",
  "City of Brussels": "Bruxelas",
  "The Hague": "Haia",
  Bern: "Berna",
  Beijing: "Pequim",
  "Ulaanbaatar": "Ulã Bator",
  Pyongyang: "Pyongyang",
  "Cape Town": "Cidade do Cabo",
  Sucre: "Sucre",
  "La Paz": "La Paz",
  "Saint George's": "Saint George's",
  "Port Louis": "Port Louis",
  Dodoma: "Dodoma",
  "Sri Jayawardenepura Kotte": "Sri Jayawardenepura Kotte",
};

function r2(n) {
  return Math.round(n * 100) / 100;
}

function dedup(ring) {
  const out = [];
  for (const p of ring) {
    const q = [r2(p[0]), r2(p[1])];
    const prev = out[out.length - 1];
    if (prev && prev[0] === q[0] && prev[1] === q[1]) continue;
    out.push(q);
  }
  if (out.length > 2) {
    const a = out[0];
    const b = out[out.length - 1];
    if (a[0] === b[0] && a[1] === b[1]) out.pop();
  }
  return out;
}

function cleanLonLat(coords) {
  const out = [];
  for (const pt of coords) {
    const lon = pt[0];
    const lat = pt[1];
    if (!Number.isFinite(lon) || !Number.isFinite(lat)) continue;
    if (lat < -90 || lat > 90 || lon < -180 || lon > 180) continue;
    const prev = out[out.length - 1];
    if (prev && Math.abs(prev[0] - lon) < 1e-10 && Math.abs(prev[1] - lat) < 1e-10) continue;
    out.push([lon, lat]);
  }
  if (out.length > 1) {
    const a = out[0];
    const b = out[out.length - 1];
    if (Math.abs(a[0] - b[0]) < 1e-10 && Math.abs(a[1] - b[1]) < 1e-10) out.pop();
  }
  return out;
}

/** Fecha o anel na linha de data quando o GeoJSON salta mais de 180°. */
function splitDateline(ring) {
  let jump = false;
  for (let i = 1; i < ring.length; i++) {
    if (Math.abs(ring[i][0] - ring[i - 1][0]) > 180) jump = true;
  }
  if (!jump) return [ring];
  const parts = [];
  let cur = [ring[0]];
  for (let i = 1; i < ring.length; i++) {
    const a = ring[i - 1];
    const b = ring[i];
    const d = b[0] - a[0];
    if (d > 180 || d < -180) {
      const edgeA = a[0] > 0 ? 180 : -180;
      const edgeB = b[0] > 0 ? 180 : -180;
      const span = d > 0 ? d - 360 : d + 360;
      const t = span === 0 ? 0 : (edgeA - a[0]) / span;
      const lat = a[1] + (b[1] - a[1]) * Math.min(1, Math.max(0, t));
      cur.push([edgeA, lat]);
      if (cur.length >= 3) parts.push(cur);
      cur = [
        [edgeB, lat],
        [b[0], b[1]],
      ];
    } else cur.push(b);
  }
  if (cur.length >= 3) parts.push(cur);
  return parts.length ? parts : [ring];
}

function pointInRing(x, y, ring) {
  let inside = false;
  for (let i = 0, j = ring.length - 1; i < ring.length; j = i++) {
    const xi = ring[i][0];
    const yi = ring[i][1];
    const xj = ring[j][0];
    const yj = ring[j][1];
    if (yi > y !== yj > y && x < ((xj - xi) * (y - yi)) / (yj - yi) + xi) inside = !inside;
  }
  return inside;
}

function pointInPart(x, y, rings, indexes) {
  let inside = false;
  for (const idx of indexes) {
    if (pointInRing(x, y, rings[idx])) inside = !inside;
  }
  return inside;
}

function shoelace(ring) {
  let s = 0;
  for (let i = 0; i < ring.length; i++) {
    const a = ring[i];
    const b = ring[(i + 1) % ring.length];
    s += a[0] * b[1] - b[0] * a[1];
  }
  return Math.abs(s) / 2;
}

function bboxOf(rings, indexes) {
  let minX = Infinity;
  let minY = Infinity;
  let maxX = -Infinity;
  let maxY = -Infinity;
  for (const idx of indexes) {
    for (const p of rings[idx]) {
      if (p[0] < minX) minX = p[0];
      if (p[1] < minY) minY = p[1];
      if (p[0] > maxX) maxX = p[0];
      if (p[1] > maxY) maxY = p[1];
    }
  }
  return [minX, minY, maxX, maxY];
}

function interiorPoint(rings, indexes) {
  const [minX, minY, maxX, maxY] = bboxOf(rings, indexes);
  const sx = maxX - minX;
  const sy = maxY - minY;
  const n = sx < 8 && sy < 8 ? 24 : 36;
  const found = [];
  for (let iy = 1; iy < n; iy++) {
    for (let ix = 1; ix < n; ix++) {
      const x = minX + (sx * ix) / n;
      const y = minY + (sy * iy) / n;
      if (pointInPart(x, y, rings, indexes)) found.push([x, y]);
    }
  }
  if (found.length) return found[Math.floor(found.length / 2)];
  const ring = rings[indexes[0]];
  for (let i = 0; i < ring.length; i += Math.max(1, Math.floor(ring.length / 40))) {
    const a = ring[i];
    const b = ring[(i + 1) % ring.length];
    const c = ring[(i + 2) % ring.length];
    const x = (a[0] + b[0] + c[0]) / 3;
    const y = (a[1] + b[1] + c[1]) / 3;
    if (pointInPart(x, y, rings, indexes)) return [x, y];
  }
  return null;
}

function triangulate(rings, indexes) {
  const data = [];
  const holes = [];
  for (let k = 0; k < indexes.length; k++) {
    if (k > 0) holes.push(data.length / 2);
    for (const p of rings[indexes[k]]) data.push(p[0], p[1]);
  }
  if (data.length < 6) return [];
  try {
    return earcut(data, holes.length ? holes : null, 2);
  } catch {
    return [];
  }
}

const raw = JSON.parse(readFileSync(SRC, "utf8"));
const metaList = JSON.parse(readFileSync(META, "utf8"));
const byCca3 = new Map(metaList.map((c) => [c.cca3, c]));

const projection = geoNaturalEarth1().fitExtent(
  [
    [48, 36],
    [W - 48, H - 36],
  ],
  raw,
);
const k = projection.scale();
const [dx, dy] = projection.translate();

let nullPts = 0;
let jumps = 0;
const countries = [];

for (const feature of raw.features) {
  const pr = feature.properties;
  const geom = feature.geometry;
  if (!geom || (geom.type !== "Polygon" && geom.type !== "MultiPolygon")) continue;
  const id = pr.ADM0_A3 && pr.ADM0_A3 !== "-99" ? pr.ADM0_A3 : pr.ISO_A3;
  const iso2raw = pr.ISO_A2 && pr.ISO_A2 !== "-99" ? pr.ISO_A2 : ISO2_FIX[id] || "";
  const namePt = PT_BR[pr.NAME_PT] || pr.NAME_PT || pr.NAME || id;
  const cca3 = CCA3_FIX[id] === undefined ? id : CCA3_FIX[id];
  const meta = cca3 ? byCca3.get(cca3) : undefined;
  let capital = "";
  if (meta?.capital?.length) {
    capital = meta.capital.map((c) => CAP_PT[c] || c).join(" · ");
  }
  const pop = Math.max(0, Math.round(pr.POP_EST || 0));
  const areaKm = meta?.area ? Math.round(meta.area) : 0;
  const lat = Number.isFinite(pr.LABEL_Y) ? pr.LABEL_Y : 0;
  const polygons = geom.type === "Polygon" ? [geom.coordinates] : geom.coordinates;

  const rings = [];
  const holes = [];
  const parts = [];

  for (const poly of polygons) {
    const indexes = [];
    poly.forEach((coords, ringIndex) => {
      const cleaned = cleanLonLat(coords);
      if (cleaned.length < 3) return;
      for (let i = 1; i < cleaned.length; i++) {
        if (Math.abs(cleaned[i][0] - cleaned[i - 1][0]) > 180) jumps++;
      }
      const pieces = splitDateline(cleaned);
      for (const piece of pieces) {
        const projected = [];
        for (const [lon, latP] of piece) {
          const p = projection([lon, latP]);
          if (!p || !Number.isFinite(p[0]) || !Number.isFinite(p[1])) {
            nullPts++;
            continue;
          }
          projected.push(p);
        }
        const ring = dedup(projected);
        if (ring.length < 3) continue;
        const idx = rings.length;
        rings.push(ring);
        if (ringIndex > 0) holes.push(idx);
        indexes.push(idx);
      }
    });
    if (!indexes.length) continue;
    const area = shoelace(rings[indexes[0]]);
    if (area < 0.01) continue;
    const tris = triangulate(rings, indexes);
    parts.push({ rings: indexes, area: r2(area), tris });
  }

  if (!parts.length) continue;

  let minX = Infinity;
  let minY = Infinity;
  let maxX = -Infinity;
  let maxY = -Infinity;
  let area = 0;
  for (const part of parts) {
    area += part.area;
    const b = bboxOf(rings, part.rings);
    if (b[0] < minX) minX = b[0];
    if (b[1] < minY) minY = b[1];
    if (b[2] > maxX) maxX = b[2];
    if (b[3] > maxY) maxY = b[3];
  }

  let label = null;
  if (Number.isFinite(pr.LABEL_X) && Number.isFinite(pr.LABEL_Y)) {
    const p = projection([pr.LABEL_X, pr.LABEL_Y]);
    if (p) label = [r2(p[0]), r2(p[1])];
  }
  const probePart = parts.slice().sort((a, b) => b.area - a.area)[0];
  const probe = interiorPoint(rings, probePart.rings);

  countries.push({
    id,
    iso2: iso2raw,
    name: namePt,
    en: pr.NAME_EN || pr.ADMIN || namePt,
    continent: CONT[pr.CONTINENT] || pr.CONTINENT || "",
    pop,
    areaKm,
    capital,
    lat: r2(lat),
    rank: pr.LABELRANK || 6,
    area: r2(area),
    bbox: [r2(minX), r2(minY), r2(maxX), r2(maxY)],
    label: label || (probe ? [r2(probe[0]), r2(probe[1])] : [r2((minX + maxX) / 2), r2((minY + maxY) / 2)]),
    probe: probe ? [r2(probe[0]), r2(probe[1])] : null,
    rings,
    holes,
    parts: parts.map((p) => ({ rings: p.rings, area: p.area, tris: p.tris })),
  });
}

function candidatesAt(list, x, y) {
  const hits = [];
  for (const c of list) {
    const b = c.bbox;
    if (x < b[0] || x > b[2] || y < b[1] || y > b[3]) continue;
    let best = Infinity;
    let ok = false;
    for (const part of c.parts) {
      if (part.area >= best) continue;
      if (pointInPart(x, y, c.rings, part.rings)) {
        ok = true;
        best = part.area;
      }
    }
    if (ok) hits.push({ c, area: best });
  }
  hits.sort((a, b) => a.area - b.area || a.c.id.localeCompare(b.c.id));
  return hits;
}

function winner(list, x, y) {
  const hits = candidatesAt(list, x, y);
  return hits.length ? hits[0].c : null;
}

const failures = [];
for (const c of countries) {
  if (!c.probe) {
    failures.push(`${c.id} sem ponto interno`);
    continue;
  }
  const w = winner(countries, c.probe[0], c.probe[1]);
  if (!w || w.id !== c.id) failures.push(`${c.id} ${c.name} → ${w ? w.id : "oceano"}`);
}

const CITY = [
  [-47.9, -15.78, "BRA", "Brasília"],
  [-43.94, -19.92, "BRA", "Belo Horizonte"],
  [-8.41, 40.2, "PRT", "Coimbra"],
  [-7.16, 38.88, "PRT", "Elvas"],
  [-6.97, 38.88, "ESP", "Badajoz"],
  [2.35, 48.86, "FRA", "Paris"],
  [-52.33, 4.93, "FRA", "Caiena"],
  [27.48, -29.31, "LSO", "Maseru"],
  [28.19, -25.75, "ZAF", "Pretória"],
  [-70.66, -33.45, "CHL", "Santiago"],
  [-58.38, -34.6, "ARG", "Buenos Aires"],
  [37.62, 55.75, "RUS", "Moscou"],
  [131.89, 43.12, "RUS", "Vladivostok"],
  [20.51, 54.71, "RUS", "Kaliningrado"],
  [-149.9, 61.22, "USA", "Anchorage"],
  [-157.86, 21.31, "USA", "Honolulu"],
  [-74.0, 43.0, "USA", "interior de Nova York"],
  [139.69, 35.69, "JPN", "Tóquio"],
  [10.75, 59.91, "NOR", "Oslo"],
  [-0.12, 51.51, "GBR", "Londres"],
  [-6.26, 53.35, "IRL", "Dublin"],
  [-5.316, 35.889, "ESP", "Ceuta"],
  [-2.947, 35.292, "ESP", "Melilha"],
  [-46, 67, "GRL", "Groenlândia"],
  [9.5, 56.2, "DNK", "Dinamarca"],
  [15.2, 62.0, "SWE", "Suécia"],
  [12.48, 41.9, "ITA", "Roma"],
  [23.73, 37.98, "GRC", "Atenas"],
  [174.78, -41.29, "NZL", "Wellington"],
  [149.13, -35.28, "AUS", "Camberra"],
  [77.21, 28.61, "IND", "Délhi"],
  [116.4, 39.9, "CHN", "Pequim"],
  [4.35, 50.85, "BEL", "Bruxelas"],
  [1.52, 42.51, "AND", "Andorra"],
  [-15.3, 13.45, "GMB", "Gâmbia"],
  [-30, 20, null, "Atlântico"],
];

const checks = [];
for (const [lon, lat, id, label] of CITY) {
  const p = projection([lon, lat]);
  const w = winner(countries, p[0], p[1]);
  const got = w ? w.id : null;
  checks.push({ name: label, id, got, x: r2(p[0]), y: r2(p[1]) });
  if (got !== id) failures.push(`cidade ${label}: esperado ${id} obteve ${got}`);
}

if (failures.length) {
  console.error(failures.slice(0, 40).join("\n"));
  console.error(`falhas ${failures.length}`);
  process.exit(1);
}

const head = {
  w: W,
  h: H,
  k: r2(k),
  dx: r2(dx),
  dy: r2(dy),
  countries: countries.map((c) => ({
    id: c.id,
    iso2: c.iso2,
    name: c.name,
    en: c.en,
    continent: c.continent,
    pop: c.pop,
    areaKm: c.areaKm,
    capital: c.capital,
    lat: c.lat,
    rank: c.rank,
    area: c.area,
    bbox: c.bbox,
    label: c.label,
    probe: c.probe,
    rings: c.rings,
    holes: c.holes,
    parts: c.parts.map((p) => ({ rings: p.rings, area: p.area })),
  })),
};

const godotDoc = {
  ...head,
  countries: countries.map((c) => ({
    ...head.countries.find((x) => x.id === c.id),
    parts: c.parts,
  })),
};

mkdirSync("/workspace/public/data", { recursive: true });
mkdirSync("/workspace/godot/data", { recursive: true });
writeFileSync("/workspace/public/data/countries.json", JSON.stringify(head));
writeFileSync("/workspace/godot/data/countries.json", JSON.stringify(godotDoc));
writeFileSync(
  "/workspace/public/data/checks.json",
  JSON.stringify(checks.map(({ name, id, x, y }) => ({ name, id, x, y }))),
);

const webBytes = readFileSync("/workspace/public/data/countries.json").length;
const godotBytes = readFileSync("/workspace/godot/data/countries.json").length;
const emptyTris = countries.reduce((n, c) => n + c.parts.filter((p) => !p.tris.length).length, 0);
console.log(
  JSON.stringify(
    {
      countries: countries.length,
      jumps,
      nullPts,
      emptyTris,
      webMB: (webBytes / 1e6).toFixed(2),
      godotMB: (godotBytes / 1e6).toFixed(2),
      k,
      dx,
      dy,
    },
    null,
    2,
  ),
);
