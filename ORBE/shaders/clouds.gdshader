shader_type canvas_item;

// Nuvens volumétricas com variação aleatória:
//  - aglomerados (cumulus) de tamanho aleatório por célula (Worley);
//  - deformação de domínio + manchas de cobertura em grande escala, para quebrar repetição;
//  - semente por sessão (seed_off), então cada execução gera nuvens diferentes;
//  - somem ao aproximar (zoom_rel), e o shader sai cedo quando estão invisíveis.
uniform vec2 cam_pos = vec2(4800.0, 2500.0);
uniform float cam_zoom = 0.12;
uniform vec2 view_size = vec2(1280.0, 720.0);
uniform float zoom_rel = 1.0;          // zoom atual / zoom de ajuste inicial
uniform float fade_start = 2.0;        // começa a sumir acima deste zoom relativo
uniform float fade_end = 4.0;          // totalmente invisível acima deste
uniform float coverage : hint_range(0.0, 1.0) = 0.45;
uniform float cloud_scale = 0.0035;
uniform vec2 wind = vec2(18.0, 4.0);   // unidades do mapa por segundo
uniform float opacity : hint_range(0.0, 1.0) = 0.6;
uniform vec3 sun_dir = vec3(-0.35, -0.55, 0.76);
uniform vec2 seed_off = vec2(0.0);
uniform int quality = 1;               // 0 = Performance, 1 = High, 2 = Ultra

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
	for (int i = 0; i < 4; i++) {
		if (i >= oct) break;
		v += a * vnoise2(p);
		p = p * 2.03 + vec2(1.7, 9.2);
		a *= 0.5;
	}
	return v;
}

// Worley: distância à célula de semente mais próxima e id aleatório da célula.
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
				id = hash21(n + g + 17.0);
			}
		}
	}
	return vec2(sqrt(d1), id);
}

// Máscara de aglomerado: cada célula tem tamanho aleatório.
float cluster(vec2 p) {
	vec2 w = worley(p);
	float r = 0.20 + 0.55 * w.y;
	return 1.0 - smoothstep(r * 0.45, r, w.x);
}

float vnoise3(vec3 p) {
	vec3 i = floor(p);
	vec3 f = fract(p);
	vec3 u = f * f * (3.0 - 2.0 * f);
	float n000 = hash21(i.xy + i.z * 37.0);
	float n100 = hash21(i.xy + vec2(1.0, 0.0) + i.z * 37.0);
	float n010 = hash21(i.xy + vec2(0.0, 1.0) + i.z * 37.0);
	float n110 = hash21(i.xy + vec2(1.0, 1.0) + i.z * 37.0);
	float n001 = hash21(i.xy + (i.z + 1.0) * 37.0);
	float n101 = hash21(i.xy + vec2(1.0, 0.0) + (i.z + 1.0) * 37.0);
	float n011 = hash21(i.xy + vec2(0.0, 1.0) + (i.z + 1.0) * 37.0);
	float n111 = hash21(i.xy + vec2(1.0, 1.0) + (i.z + 1.0) * 37.0);
	float x0 = mix(mix(n000, n100, u.x), mix(n010, n110, u.x), u.y);
	float x1 = mix(mix(n001, n101, u.x), mix(n011, n111, u.x), u.y);
	return mix(x0, x1, u.z);
}

float fbm3(vec3 p, int oct) {
	float v = 0.0;
	float a = 0.5;
	for (int i = 0; i < 5; i++) {
		if (i >= oct) break;
		v += a * vnoise3(p);
		p = p * 2.02 + vec3(3.1, 1.7, 0.9);
		a *= 0.5;
	}
	return v;
}

float density(vec3 p, float cov, float mask) {
	float d = fbm3(p, quality == 0 ? 3 : (quality == 1 ? 4 : 5));
	return clamp((d - (1.0 - cov)) * 2.2 * mask, 0.0, 1.0);
}

void fragment() {
	float fade = 1.0 - smoothstep(fade_start, fade_end, zoom_rel);
	if (fade <= 0.001) {
		COLOR = vec4(0.0);
		return;
	}

	vec2 world = cam_pos + (FRAGCOORD.xy - view_size * 0.5) / cam_zoom;
	vec2 p2 = (world + wind * TIME + seed_off * 3000.0) * cloud_scale;

	// deformação de domínio: quebra a regularidade do ruído
	vec2 warp = vec2(fbm2(p2 * 0.55, 3), fbm2(p2 * 0.55 + 7.3, 3)) - 0.5;
	vec2 pw = p2 + warp * 1.6;

	// manchas de cobertura em grande escala: nuvens não se espalham igual pelo mapa
	float patch = fbm2(p2 * 0.12 + seed_off, 2);
	float cov = clamp(coverage * (0.55 + 0.9 * patch), 0.0, 1.0);

	float mask = cluster(pw * 0.9);
	if (mask < 0.001 && cov < 0.3) {
		COLOR = vec4(0.0);
		return;
	}

	vec3 sun = normalize(sun_dir);
	int steps = quality == 0 ? 4 : (quality == 1 ? 6 : 8);
	float T = 1.0;
	vec3 col = vec3(0.0);
	for (int i = 0; i < 8; i++) {
		if (i >= steps) break;
		float t = (float(i) + 0.5) / float(steps);
		vec3 p = vec3(pw, t * 2.5 + TIME * 0.02);
		float d = density(p, cov, mask);
		if (d > 0.003) {
			float shadow = 1.0;
			if (quality > 0) {
				float ds = density(p + sun * 0.35, cov, mask);
				shadow = exp(-ds * 2.2);
			}
			vec3 lit = mix(vec3(0.42, 0.46, 0.55), vec3(1.0, 0.98, 0.93), shadow);
			float a = 1.0 - exp(-d * 0.35);
			col += T * a * lit;
			T *= 1.0 - a;
			if (T < 0.03) break;
		}
	}
	float alpha = (1.0 - T) * opacity * fade;
	COLOR = vec4(col / max(1.0 - T, 0.001), alpha);
}
