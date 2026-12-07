shader_type canvas_item;

// Mar em camadas, tudo na GPU:
//  1. Cor base por variante climática (tropical, temperada, polar), com variação regional.
//  2. Águas rasas x profundas (banco raso perto da costa).
//  3. Ondas de swell: fase deformada por domínio, com semente por sessão.
//  4. Micro-ondas capilares (normal de alta frequência).
//  5. Reflexo do céu (Fresnel), brilho do sol e cintilação.
//  6. Cáusticas (Worley) nas áreas rasas.
//  7. Espuma nas cristas e na arrebentação da costa.
uniform vec4 tropic_deep : source_color = vec4(0.00, 0.20, 0.32, 1.0);
uniform vec4 tropic_shallow : source_color = vec4(0.10, 0.66, 0.68, 1.0);
uniform vec4 temper_deep : source_color = vec4(0.01, 0.10, 0.20, 1.0);
uniform vec4 temper_shallow : source_color = vec4(0.06, 0.32, 0.40, 1.0);
uniform vec4 polar_deep : source_color = vec4(0.10, 0.20, 0.26, 1.0);
uniform vec4 polar_shallow : source_color = vec4(0.32, 0.46, 0.49, 1.0);
uniform vec4 sky_color : source_color = vec4(0.60, 0.72, 0.80, 1.0);
uniform vec3 sun_dir = vec3(-0.35, -0.55, 0.76);
uniform float equator_y = 2500.0;
uniform float pole_span = 2500.0;      // distância do equador ao polo, em unidades do mapa
uniform float wave_scale = 0.0022;
uniform float wave_speed = 0.6;
uniform float wave_height = 1.0;
uniform vec2 seed_off = vec2(0.0);
uniform int quality = 1;               // 0 = Performance, 1 = High, 2 = Ultra

varying vec2 wpos;

float hash21(vec2 p) {
	return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

vec2 hash22(vec2 p) {
	p = vec2(dot(p, vec2(127.1, 311.7)), dot(p, vec2(269.5, 183.3)));
	return fract(sin(p) * 43758.5453);
}

float vnoise2(vec2 p) {
	vec2 i = floor(p);
	vec2 f = fract(p);
	vec2 u = f * f * (3.0 - 2.0 * f);
	return mix(mix(hash21(i), hash21(i + vec2(1.0, 0.0)), u.x),
	           mix(hash21(i + vec2(0.0, 1.0)), hash21(i + vec2(1.0, 1.0)), u.x), u.y);
}

float fbm2(vec2 p, int oct) {
	float v = 0.0;
	float a = 0.5;
	for (int i = 0; i < 5; i++) {
		if (i >= oct) break;
		v += a * vnoise2(p);
		p = p * 2.03 + vec2(1.7, 9.2);
		a *= 0.5;
	}
	return v;
}

// Worley: F1 (distância à semente mais próxima) e id aleatório da célula.
vec2 worley(vec2 p) {
	vec2 n = floor(p);
	vec2 f = fract(p);
	float d1 = 8.0;
	float id = 0.0;
	for (int j = -1; j <= 1; j++) {
		for (int i = -1; i <= 1; i++) {
			vec2 g = vec2(float(i), float(j));
			vec2 o = hash22(n + g);
			vec2 r = g + o - f;
			float d = dot(r, r);
			if (d < d1) {
				d1 = d;
				id = hash21(n + g + 3.0);
			}
		}
	}
	return vec2(sqrt(d1), id);
}

// Altura da superfície: swell com fase deformada por domínio + ruído de cristas.
float wave_h(vec2 p, float t, int oct) {
	vec2 w = p + (vec2(fbm2(p * 0.6 + t * 0.10, oct), fbm2(p * 0.6 - t * 0.10 + 4.1, oct)) - 0.5) * 1.2;
	float h = 0.0;
	h += sin(dot(w, vec2(0.80, 0.60)) + t * 1.30) * 0.42;
	h += sin(dot(w, vec2(-0.50, 0.90)) * 1.60 + t * 1.70) * 0.26;
	h += sin(dot(w, vec2(0.30, -1.00)) * 2.40 + t * 2.20) * 0.15;
	h += sin(dot(w, vec2(0.95, -0.20)) * 3.30 + t * 2.90) * 0.08;
	h += (fbm2(w * 1.8 + vec2(t * 0.4, -t * 0.3), oct) - 0.5) * 0.9;
	return h;
}

void vertex() {
	wpos = VERTEX;
}

void fragment() {
	vec2 wq = wpos + seed_off * 4000.0;   // semente: cada sessão tem mar diferente
	vec2 p = wq * wave_scale;
	float t = TIME * wave_speed;
	int oct = quality == 0 ? 2 : (quality == 1 ? 3 : 4);

	// 1) variante climática: latitude + variação regional
	float lat = clamp(abs(wpos.y - equator_y) / pole_span, 0.0, 1.0);
	float reg = fbm2(wq * 0.0008, 3);
	float climate = clamp(lat + (reg - 0.5) * 0.35, 0.0, 1.0);
	vec3 deep = mix(tropic_deep.rgb, temper_deep.rgb, smoothstep(0.25, 0.50, climate));
	deep = mix(deep, polar_deep.rgb, smoothstep(0.60, 0.85, climate));
	vec3 shallow = mix(tropic_shallow.rgb, temper_shallow.rgb, smoothstep(0.25, 0.50, climate));
	shallow = mix(shallow, polar_shallow.rgb, smoothstep(0.60, 0.85, climate));

	// 2) águas rasas x profundas
	float depth_n = fbm2(p * 0.3 + vec2(3.7), 3);
	float shelf = smoothstep(0.45, 0.62, depth_n);
	vec3 water = mix(deep, shallow, shelf);

	// 3) swell: normal pelo gradiente da altura
	float e = 0.02;
	float h0 = wave_h(p, t, oct);
	float hx = wave_h(p + vec2(e, 0.0), t, oct);
	float hy = wave_h(p + vec2(0.0, e), t, oct);
	float k = wave_height * 0.12;
	vec3 n = normalize(vec3(-(hx - h0) / e * k, -(hy - h0) / e * k, 1.0));

	// 4) micro-ondas capilares
	if (quality > 0) {
		vec2 cp = wq * 0.06 + vec2(t * 1.5, -t);
		float c0 = vnoise2(cp);
		float cx = vnoise2(cp + vec2(0.05, 0.0));
		float cy = vnoise2(cp + vec2(0.0, 0.05));
		n = normalize(n + vec3((cx - c0) * 1.6, (cy - c0) * 1.6, 0.0));
	}

	vec3 v = vec3(0.0, 0.0, 1.0);
	vec3 L = normalize(sun_dir);
	vec3 H = normalize(L + v);

	// 5) reflexo do céu (Fresnel de Schlick) e brilho do sol
	float cosT = clamp(n.z, 0.0, 1.0);
	float F = 0.02 + 0.98 * pow(1.0 - cosT, 5.0);
	vec3 col = mix(water, sky_color.rgb, clamp(F * 2.0 + 0.04, 0.0, 0.6));
	col += water * 0.22 * smoothstep(0.2, 0.9, h0);           // espalhamento nas cristas
	float spec = pow(max(dot(n, H), 0.0), 220.0);
	col += vec3(1.0, 0.96, 0.85) * spec * 1.8;
	if (quality > 0) {
		float sparkle = step(0.994, hash21(floor(wq * 0.35) + floor(t * 6.0)));
		col += vec3(1.0) * sparkle * pow(max(dot(n, H), 0.0), 40.0) * 0.6;
	}

	// 6) cáusticas nas áreas rasas
	vec2 q = wq * 0.02;
	vec2 wcell = worley(q * 2.0 + vec2(t * 0.3, -t * 0.2));
	float caus = pow(clamp(1.0 - wcell.x * 2.2, 0.0, 1.0), 3.0);
	col += vec3(0.40, 0.70, 0.70) * caus * 0.25 * shelf;

	// 7) espuma: cristas + arrebentação rasa
	float crest = smoothstep(0.5, 1.1, h0 * 0.9 + 0.2);
	float foam_n = fbm2(p * 6.0 + vec2(t, -t * 0.7), quality == 0 ? 2 : 3);
	float foam = crest * smoothstep(0.55, 0.80, foam_n) + shelf * smoothstep(0.62, 0.80, foam_n) * 0.35;
	col = mix(col, vec3(0.92, 0.96, 0.97), clamp(foam, 0.0, 1.0) * 0.6);

	COLOR = vec4(col, 1.0);
}
