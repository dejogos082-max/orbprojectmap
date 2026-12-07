package com.example.graphics

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * Direct AGSL (Android RuntimeShader) ports of ORBE's shaders/sea.gdshader and shaders/clouds.gdshader.
 * Falls back cleanly on API < 33 or if GPU shader compilation is unavailable.
 */
object MapShaders {

    // Port of shaders/sea.gdshader
    private const val SEA_AGSL = """
        uniform float2 cam_pos;
        uniform float cam_zoom;
        uniform float2 view_size;
        uniform float u_time;
        uniform float2 seed_off;
        uniform int quality;

        float hash21(float2 p) {
            return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453);
        }

        float2 hash22(float2 p) {
            float2 q = float2(dot(p, float2(127.1, 311.7)), dot(p, float2(269.5, 183.3)));
            return fract(sin(q) * 43758.5453);
        }

        float vnoise2(float2 p) {
            float2 i = floor(p);
            float2 f = fract(p);
            float2 u = f * f * (3.0 - 2.0 * f);
            return mix(
                mix(hash21(i), hash21(i + float2(1.0, 0.0)), u.x),
                mix(hash21(i + float2(0.0, 1.0)), hash21(i + float2(1.0, 1.0)), u.x),
                u.y
            );
        }

        float fbm2(float2 p, int oct) {
            float v = 0.0;
            float a = 0.5;
            for (int i = 0; i < 4; i++) {
                if (i >= oct) break;
                v += a * vnoise2(p);
                p = p * 2.03 + float2(1.7, 9.2);
                a *= 0.5;
            }
            return v;
        }

        float worleyDist(float2 p) {
            float2 n = floor(p);
            float2 f = fract(p);
            float d1 = 8.0;
            for (int j = -1; j <= 1; j++) {
                for (int i = -1; i <= 1; i++) {
                    float2 g = float2(float(i), float(j));
                    float2 o = hash22(n + g);
                    float2 r = g + o - f;
                    float d = dot(r, r);
                    if (d < d1) {
                        d1 = d;
                    }
                }
            }
            return sqrt(d1);
        }

        float wave_h(float2 p, float t, int oct) {
            float2 w = p + (float2(fbm2(p * 0.6 + t * 0.10, oct), fbm2(p * 0.6 - t * 0.10 + 4.1, oct)) - 0.5) * 1.2;
            float h = 0.0;
            h += sin(dot(w, float2(0.80, 0.60)) + t * 1.30) * 0.42;
            h += sin(dot(w, float2(-0.50, 0.90)) * 1.60 + t * 1.70) * 0.26;
            h += sin(dot(w, float2(0.30, -1.00)) * 2.40 + t * 2.20) * 0.15;
            h += sin(dot(w, float2(0.95, -0.20)) * 3.30 + t * 2.90) * 0.08;
            h += (fbm2(w * 1.8 + float2(t * 0.4, -t * 0.3), oct) - 0.5) * 0.9;
            return h;
        }

        half4 main(float2 fragCoord) {
            float2 wpos = cam_pos + (fragCoord - view_size * 0.5) / max(cam_zoom, 0.0001);
            float2 wq = wpos + seed_off * 4000.0;
            float2 p = wq * 0.0022;
            float t = u_time * 0.6;
            int oct = quality == 0 ? 2 : (quality == 1 ? 3 : 4);

            // 1) Climate bands (tropical, temperate, polar)
            float lat = clamp(abs(wpos.y - 2500.0) / 2500.0, 0.0, 1.0);
            float reg = fbm2(wq * 0.0008, 3);
            float climate = clamp(lat + (reg - 0.5) * 0.35, 0.0, 1.0);

            float3 tropic_deep = float3(0.00, 0.20, 0.32);
            float3 tropic_shallow = float3(0.10, 0.66, 0.68);
            float3 temper_deep = float3(0.01, 0.10, 0.20);
            float3 temper_shallow = float3(0.06, 0.32, 0.40);
            float3 polar_deep = float3(0.10, 0.20, 0.26);
            float3 polar_shallow = float3(0.32, 0.46, 0.49);
            float3 sky_color = float3(0.60, 0.72, 0.80);

            float3 deep = mix(tropic_deep, temper_deep, smoothstep(0.25, 0.50, climate));
            deep = mix(deep, polar_deep, smoothstep(0.60, 0.85, climate));
            float3 shallow = mix(tropic_shallow, temper_shallow, smoothstep(0.25, 0.50, climate));
            shallow = mix(shallow, polar_shallow, smoothstep(0.60, 0.85, climate));

            // 2) Shallow vs deep shelves
            float depth_n = fbm2(p * 0.3 + float2(3.7, 3.7), 3);
            float shelf = smoothstep(0.45, 0.62, depth_n);
            float3 water = mix(deep, shallow, shelf);

            // 3) Swell wave surface normal
            float e = 0.02;
            float h0 = wave_h(p, t, oct);
            float hx = wave_h(p + float2(e, 0.0), t, oct);
            float hy = wave_h(p + float2(0.0, e), t, oct);
            float k = 0.12;
            float3 n = normalize(float3(-(hx - h0) / e * k, -(hy - h0) / e * k, 1.0));

            // 4) Capillary ripples
            if (quality > 0) {
                float2 cp = wq * 0.06 + float2(t * 1.5, -t);
                float c0 = vnoise2(cp);
                float cx = vnoise2(cp + float2(0.05, 0.0));
                float cy = vnoise2(cp + float2(0.0, 0.05));
                n = normalize(n + float3((cx - c0) * 1.6, (cy - c0) * 1.6, 0.0));
            }

            float3 v = float3(0.0, 0.0, 1.0);
            float3 L = normalize(float3(-0.35, -0.55, 0.76));
            float3 H = normalize(L + v);

            // 5) Fresnel sky reflection & sun specular
            float cosT = clamp(n.z, 0.0, 1.0);
            float F = 0.02 + 0.98 * pow(1.0 - cosT, 5.0);
            float3 col = mix(water, sky_color, clamp(F * 2.0 + 0.04, 0.0, 0.6));
            col += water * 0.22 * smoothstep(0.2, 0.9, h0);
            float ndh = max(dot(n, H), 0.0);
            float spec = pow(ndh, 220.0);
            col += float3(1.0, 0.96, 0.85) * spec * 1.8;
            if (quality > 0) {
                float sparkle = step(0.994, hash21(floor(wq * 0.35) + floor(t * 6.0)));
                col += float3(1.0) * sparkle * pow(ndh, 40.0) * 0.6;
            }

            // 6) Worley caustics in shallow zones
            float2 q = wq * 0.02;
            float wcell = worleyDist(q * 2.0 + float2(t * 0.3, -t * 0.2));
            float caus = pow(clamp(1.0 - wcell * 2.2, 0.0, 1.0), 3.0);
            col += float3(0.40, 0.70, 0.70) * caus * 0.25 * shelf;

            // 7) Crest & shallow foam
            float crest = smoothstep(0.5, 1.1, h0 * 0.9 + 0.2);
            float foam_n = fbm2(p * 6.0 + float2(t, -t * 0.7), quality == 0 ? 2 : 3);
            float foam = crest * smoothstep(0.55, 0.80, foam_n) + shelf * smoothstep(0.62, 0.80, foam_n) * 0.35;
            col = mix(col, float3(0.92, 0.96, 0.97), clamp(foam, 0.0, 1.0) * 0.6);

            return half4(half3(col), 1.0);
        }
    """

    // Port of shaders/clouds.gdshader (returns premultiplied RGBA as required by AGSL)
    private const val CLOUDS_AGSL = """
        uniform float2 cam_pos;
        uniform float cam_zoom;
        uniform float2 view_size;
        uniform float zoom_rel;
        uniform float u_time;
        uniform float2 seed_off;
        uniform int quality;

        float hash21(float2 p) {
            return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453);
        }

        float2 hash22(float2 p) {
            float2 q = float2(dot(p, float2(127.1, 311.7)), dot(p, float2(269.5, 183.3)));
            return fract(sin(q) * 43758.5453);
        }

        float vnoise2(float2 p) {
            float2 i = floor(p);
            float2 f = fract(p);
            float2 u = f * f * (3.0 - 2.0 * f);
            return mix(
                mix(hash21(i), hash21(i + float2(1.0, 0.0)), u.x),
                mix(hash21(i + float2(0.0, 1.0)), hash21(i + float2(1.0, 1.0)), u.x),
                u.y
            );
        }

        float fbm2(float2 p, int oct) {
            float v = 0.0;
            float a = 0.5;
            for (int i = 0; i < 4; i++) {
                if (i >= oct) break;
                v += a * vnoise2(p);
                p = p * 2.03 + float2(1.7, 9.2);
                a *= 0.5;
            }
            return v;
        }

        float2 worley(float2 p) {
            float2 n = floor(p);
            float2 f = fract(p);
            float d1 = 8.0;
            float id = 0.0;
            for (int j = -1; j <= 1; j++) {
                for (int i = -1; i <= 1; i++) {
                    float2 g = float2(float(i), float(j));
                    float2 o = hash22(n + g);
                    float2 r = g + o - f;
                    float d = dot(r, r);
                    if (d < d1) {
                        d1 = d;
                        id = hash21(n + g + 17.0);
                    }
                }
            }
            return float2(sqrt(d1), id);
        }

        float clusterMask(float2 p) {
            float2 w = worley(p);
            float r = 0.20 + 0.55 * w.y;
            return 1.0 - smoothstep(r * 0.45, r, w.x);
        }

        float vnoise3(float3 p) {
            float3 i = floor(p);
            float3 f = fract(p);
            float3 u = f * f * (3.0 - 2.0 * f);
            float n000 = hash21(i.xy + i.z * 37.0);
            float n100 = hash21(i.xy + float2(1.0, 0.0) + i.z * 37.0);
            float n010 = hash21(i.xy + float2(0.0, 1.0) + i.z * 37.0);
            float n110 = hash21(i.xy + float2(1.0, 1.0) + i.z * 37.0);
            float n001 = hash21(i.xy + (i.z + 1.0) * 37.0);
            float n101 = hash21(i.xy + float2(1.0, 0.0) + (i.z + 1.0) * 37.0);
            float n011 = hash21(i.xy + float2(0.0, 1.0) + (i.z + 1.0) * 37.0);
            float n111 = hash21(i.xy + float2(1.0, 1.0) + (i.z + 1.0) * 37.0);
            float x0 = mix(mix(n000, n100, u.x), mix(n010, n110, u.x), u.y);
            float x1 = mix(mix(n001, n101, u.x), mix(n011, n111, u.x), u.y);
            return mix(x0, x1, u.z);
        }

        float fbm3(float3 p, int oct) {
            float v = 0.0;
            float a = 0.5;
            for (int i = 0; i < 4; i++) {
                if (i >= oct) break;
                v += a * vnoise3(p);
                p = p * 2.02 + float3(3.1, 1.7, 0.9);
                a *= 0.5;
            }
            return v;
        }

        float cloudDensity(float3 p, float cov, float mask) {
            float d = fbm3(p, quality == 0 ? 2 : (quality == 1 ? 3 : 4));
            return clamp((d - (1.0 - cov)) * 2.2 * mask, 0.0, 1.0);
        }

        half4 main(float2 fragCoord) {
            float fade = 1.0 - smoothstep(2.0, 4.0, zoom_rel);
            if (fade <= 0.001) {
                return half4(0.0);
            }

            float2 world = cam_pos + (fragCoord - view_size * 0.5) / max(cam_zoom, 0.0001);
            float2 p2 = (world + float2(18.0, 4.0) * u_time + seed_off * 3000.0) * 0.0035;

            float2 warp = float2(fbm2(p2 * 0.55, 3), fbm2(p2 * 0.55 + 7.3, 3)) - 0.5;
            float2 pw = p2 + warp * 1.6;

            float patchVal = fbm2(p2 * 0.12 + seed_off, 2);
            float cov = clamp(0.45 * (0.55 + 0.9 * patchVal), 0.0, 1.0);

            float mask = clusterMask(pw * 0.9);
            if (mask < 0.001 && cov < 0.3) {
                return half4(0.0);
            }

            float3 sun = normalize(float3(-0.35, -0.55, 0.76));
            int steps = quality == 0 ? 3 : (quality == 1 ? 5 : 6);
            float T = 1.0;
            float3 col = float3(0.0);

            for (int i = 0; i < 6; i++) {
                if (i >= steps) break;
                float t = (float(i) + 0.5) / float(steps);
                float3 p = float3(pw, t * 2.5 + u_time * 0.02);
                float d = cloudDensity(p, cov, mask);
                if (d > 0.003) {
                    float shadow = 1.0;
                    if (quality > 0) {
                        float ds = cloudDensity(p + sun * 0.35, cov, mask);
                        shadow = exp(-ds * 2.2);
                    }
                    float3 lit = mix(float3(0.42, 0.46, 0.55), float3(1.0, 0.98, 0.93), shadow);
                    float a = 1.0 - exp(-d * 0.35);
                    col += T * a * lit;
                    T *= 1.0 - a;
                    if (T < 0.03) break;
                }
            }

            float alpha = (1.0 - T) * 0.58 * fade;
            float3 rgb = col / max(1.0 - T, 0.001);
            return half4(half3(rgb * alpha), half(alpha));
        }
    """

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun createSeaShader(): RuntimeShader? = runCatching { RuntimeShader(SEA_AGSL) }.getOrNull()

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun createCloudShader(): RuntimeShader? = runCatching { RuntimeShader(CLOUDS_AGSL) }.getOrNull()
}
