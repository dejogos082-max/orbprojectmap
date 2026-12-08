package com.example.graphics

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * AGSL ocean shader for ORBE (Fase 1 do plano de resolução).
 *
 * - Costa e plataforma continental vêm de um campo de distância com sinal (coast_sdf),
 *   amostrado com bilinear manual, então o contorno continua nítido em qualquer zoom.
 * - A paleta de profundidade é calculada a partir da distância até a terra (sem bitmap de batimetria).
 * - Ondas, correntes e brilho continuam vindo da textura animada ocean_tex, sem alteração.
 */
object MapShaders {

    private const val OCEAN_AGSL = """
        uniform shader ocean_tex;
        uniform shader coast_sdf;
        uniform float2 cam_pos;
        uniform float cam_zoom;
        uniform float2 view_size;
        uniform float2 world_size;
        uniform float2 sdf_size;
        uniform float u_time;
        uniform int quality;

        float hash21(float2 p) {
            return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453);
        }

        float valueNoise(float2 p) {
            float2 i = floor(p);
            float2 f = fract(p);
            float2 u = f * f * (3.0 - 2.0 * f);
            float a = hash21(i);
            float b = hash21(i + float2(1.0, 0.0));
            float c = hash21(i + float2(0.0, 1.0));
            float d = hash21(i + float2(1.0, 1.0));
            return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
        }

        float basinFbm(float2 p) {
            float v = 0.0;
            float a = 0.5;
            for (int k = 0; k < 3; k++) {
                v += a * valueNoise(p);
                p = p * 2.03 + float2(1.7, 9.2);
                a *= 0.5;
            }
            return v / 0.875;
        }

        // Decodificação do campo da costa (ver CoastSdf.kt):
        // R,G = distância com sinal em 16 bits (texels, faixa ±16); B = distância até a terra (faixa 0..400 unidades)
        float sdfNearTexels(float4 c) {
            return ((c.r * 65280.0 + c.g * 255.0) / 65535.0 - 0.5) * 32.0;
        }

        float sdfFarWorld(float4 c) {
            return c.b * 400.0;
        }

        half4 main(float2 fragCoord) {
            float invZoom = 1.0 / max(cam_zoom, 0.0001);
            float2 wpos = cam_pos + (fragCoord - view_size * 0.5) * invZoom;
            float2 normWorld = clamp(wpos / world_size, float2(0.0), float2(1.0));

            // 1) Campo da costa: 4 amostras nos centros dos texels + bilinear manual após decodificar
            float2 p = normWorld * sdf_size - 0.5;
            float2 base = floor(p);
            float2 fr = p - base;
            float2 lo = float2(0.5);
            float2 hi = sdf_size - 0.5;
            float4 c00 = coast_sdf.eval(clamp(base + float2(0.5, 0.5), lo, hi));
            float4 c10 = coast_sdf.eval(clamp(base + float2(1.5, 0.5), lo, hi));
            float4 c01 = coast_sdf.eval(clamp(base + float2(0.5, 1.5), lo, hi));
            float4 c11 = coast_sdf.eval(clamp(base + float2(1.5, 1.5), lo, hi));

            float nearT = mix(
                mix(sdfNearTexels(c00), sdfNearTexels(c10), fr.x),
                mix(sdfNearTexels(c01), sdfNearTexels(c11), fr.x),
                fr.y);
            float farW = mix(
                mix(sdfFarWorld(c00), sdfFarWorld(c10), fr.x),
                mix(sdfFarWorld(c01), sdfFarWorld(c11), fr.x),
                fr.y);

            float texelWorld = 0.5 * (world_size.x / sdf_size.x + world_size.y / sdf_size.y);
            float nearW = nearT * texelWorld;

            // 2) Paleta de profundidade + águas rasas turquesa e espuma costeira por bioma
            float poleLat = abs(normWorld.y - 0.5) * 2.0;
            float basin = basinFbm(normWorld * float2(5.5, 3.2) + float2(1.3, 2.7));
            float shelfClose = 1.0 - smoothstep(0.0, 45.0, farW);
            float shelfMid = 1.0 - smoothstep(0.0, 150.0, farW);
            float basinSlope = 1.0 - smoothstep(0.0, 320.0, farW);

            float3 bathy = float3(
                6.5 + basin * 4.5 + poleLat * 5.0 + basinSlope * 5.5 + shelfMid * 7.0 + shelfClose * 8.0,
                23.0 + basin * 8.5 + (1.0 - poleLat) * 5.0 + poleLat * 6.0 + basinSlope * 14.0 + shelfMid * 20.0 + shelfClose * 21.0,
                42.0 + basin * 13.0 + (1.0 - poleLat) * 6.0 + poleLat * 3.0 + basinSlope * 17.0 + shelfMid * 21.0 + shelfClose * 17.0
            ) / 255.0;

            // Escurecimento suave do abismo fora dos limites do mundo
            float outX = max(0.0, max(-wpos.x, wpos.x - world_size.x));
            float outY = max(0.0, max(-wpos.y, wpos.y - world_size.y));
            float outDist = clamp((outX + outY) * 0.0012, 0.0, 0.45);
            bathy *= (1.0 - outDist);

            // Latitude compensation prevents horizontal wave stretching near Antarctica/Arctic
            float polarXScale = mix(1.0, 0.56, poleLat * poleLat);
            float2 compPos = float2(wpos.x * polarXScale, wpos.y);

            // 2b) Águas rasas turquesa por bioma (intenso nos trópicos/subtrópicos, frio/glacial nos polos)
            float isOcean = step(0.0, nearW);
            float warmBiome = 1.0 - smoothstep(0.38, 0.78, poleLat);
            float coastNoise = valueNoise(compPos * 0.055 + float2(3.7, 1.9));
            float shallowWidth = mix(10.0, 24.0, warmBiome) * (0.72 + coastNoise * 0.52);
            float shallowBand = (1.0 - smoothstep(0.0, shallowWidth, nearW)) * isOcean;
            float reefBand = (1.0 - smoothstep(0.0, shallowWidth * 0.42, nearW)) * isOcean;

            float3 tropicalLagoon = float3(0.11, 0.46, 0.54);
            float3 coralSandbar = float3(0.20, 0.62, 0.64);
            float3 polarShallow = float3(0.14, 0.28, 0.38);
            float3 shallowTint = mix(polarShallow, tropicalLagoon, warmBiome);
            bathy = mix(bathy, shallowTint, shallowBand * mix(0.34, 0.72, warmBiome));
            bathy = mix(bathy, coralSandbar, reefBand * warmBiome * 0.52);

            // Contato sutil na linha d'água (preserva nitidez sem escurecer a praia)
            float rim = (1.0 - smoothstep(0.0, 1.8 * invZoom, nearW)) * isOcean;
            bathy *= (1.0 - 0.14 * rim);

            // 3) Animação de água (inalterada): correntes amplas + ondulações
            float t = u_time;
            float zoomMix = clamp((cam_zoom - 0.14) / 0.85, 0.0, 1.0);

            float2 uvBroad = compPos * 0.19 + float2(t * 21.0, t * 8.2);
            float3 sBroad = ocean_tex.eval(uvBroad).rgb;

            float3 surf = sBroad;
            if (quality >= 1) {
                float2 rotPos = float2(
                    compPos.x * 0.84 - compPos.y * 0.54,
                    compPos.y * 0.84 + compPos.x * 0.54
                );
                float detailScale = mix(0.32, 0.58, zoomMix);
                float2 uvSwell = rotPos * detailScale + float2(-t * 15.5, t * 10.4);
                float3 sSwell = ocean_tex.eval(uvSwell).rgb;
                surf = mix(sBroad, sSwell, mix(0.42, 0.56, zoomMix));
            }

            float surfLuma = dot(surf, float3(0.26, 0.48, 0.26));
            float waveGain = quality >= 3 ? 1.55 : (quality == 2 ? 1.38 : (quality == 1 ? 1.22 : 1.02));
            float waveMod = (surfLuma - 0.17) * waveGain;

            float phaseA = compPos.x * 0.0034 + compPos.y * 0.0018 + t * 0.85;
            float phaseB = compPos.x * 0.0021 - compPos.y * 0.0041 - t * 0.64;
            float swellWave = sin(phaseA) * 0.042 + cos(phaseB) * 0.034;

            if (quality >= 2) {
                float ripplePhase = compPos.x * 0.0115 - compPos.y * 0.0085 + t * 1.45;
                float rippleAmp = quality >= 3 ? (0.018 + 0.016 * zoomMix) : (0.012 + 0.012 * zoomMix);
                swellWave += sin(ripplePhase + surfLuma * 4.2) * rippleAmp;
            }

            float3 col = bathy * (1.0 + waveMod + swellWave);

            float crestSignal = waveMod * 0.65 + swellWave * 1.45;
            float sheenAmp = quality >= 3 ? 0.095 : (quality == 2 ? 0.076 : (quality == 1 ? 0.056 : 0.036));
            float crestSheen = smoothstep(0.035, 0.165, crestSignal) * sheenAmp;
            col += float3(0.19, 0.37, 0.54) * crestSheen;

            // 4) Espuma costeira animada quebrando suavemente junto às praias (por bioma + zoom)
            float surfReach = max(2.2, min(6.5, 5.2 * invZoom));
            float surfZone = (1.0 - smoothstep(0.0, surfReach, nearW)) * isOcean;
            if (surfZone > 0.005) {
                float foamNoise = valueNoise(compPos * 0.22 + float2(t * 0.35, -t * 0.25));
                float wavePulse = sin(nearW * (1.55 / max(0.65, surfReach * 0.35)) + t * 2.25 + foamNoise * 5.0);
                float primaryFoam = (1.0 - smoothstep(0.0, surfReach * 0.32, nearW)) * (0.65 + 0.35 * foamNoise);
                float breakerFoam = smoothstep(0.30, 0.92, wavePulse) * surfZone * (0.45 + 0.55 * zoomMix);
                float foamStrength = (primaryFoam * 0.52 + breakerFoam * 0.38) * mix(0.28, 0.92, warmBiome);
                float3 foamColor = mix(float3(0.76, 0.87, 0.93), float3(0.92, 0.96, 0.95), warmBiome);
                col = mix(col, foamColor, clamp(foamStrength, 0.0, 0.78));
            }

            return half4(half3(clamp(col, 0.0, 1.0)), 1.0);
        }
    """


    private const val TERRAIN_RELIEF_AGSL = """
        uniform shader color_tex;
        uniform shader height_tex;
        uniform shader detail_tex;
        uniform shader micro_tex;
        uniform float2 cam_pos;
        uniform float cam_zoom;
        uniform float2 view_size;
        uniform float2 world_size;
        uniform float2 tex_size;
        uniform float2 det_size;
        uniform float2 mic_size;
        uniform float shade_gain;
        uniform float slope_scale;
        uniform float crevice_gain;
        uniform float detail_weight;
        uniform float micro_weight;
        uniform float min_shade;
        uniform float max_shade;

        // Altura codificada em 16 bits (R,G); ver WorldTextureBaker.encodeHeight16
        float decodeHeight(float4 c) {
            return (c.r * 65280.0 + c.g * 255.0) / 65535.0;
        }

        // Espelhamento igual ao sampleMirrorBilinear do bake (textura tileável sem emendas)
        float mirrorIdx(float i, float size) {
            float period = size * 2.0;
            float m = mod(mod(i, period) + period, period);
            return m < size ? m : period - 1.0 - m;
        }

        // Bilinear manual sobre o canal verde da textura de detalhe, com espelhamento
        float detailGreen(float2 uv) {
            float2 b = floor(uv);
            float2 f = uv - b;
            float x0 = mirrorIdx(b.x, det_size.x);
            float x1 = mirrorIdx(b.x + 1.0, det_size.x);
            float y0 = mirrorIdx(b.y, det_size.y);
            float y1 = mirrorIdx(b.y + 1.0, det_size.y);
            float g00 = detail_tex.eval(float2(x0, y0) + 0.5).g;
            float g10 = detail_tex.eval(float2(x1, y0) + 0.5).g;
            float g01 = detail_tex.eval(float2(x0, y1) + 0.5).g;
            float g11 = detail_tex.eval(float2(x1, y1) + 0.5).g;
            return mix(mix(g00, g10, f.x), mix(g01, g11, f.x), f.y);
        }

        float microGreen(float2 uv) {
            float2 b = floor(uv);
            float2 f = uv - b;
            float x0 = mirrorIdx(b.x, mic_size.x);
            float x1 = mirrorIdx(b.x + 1.0, mic_size.x);
            float y0 = mirrorIdx(b.y, mic_size.y);
            float y1 = mirrorIdx(b.y + 1.0, mic_size.y);
            float g00 = micro_tex.eval(float2(x0, y0) + 0.5).g;
            float g10 = micro_tex.eval(float2(x1, y0) + 0.5).g;
            float g01 = micro_tex.eval(float2(x0, y1) + 0.5).g;
            float g11 = micro_tex.eval(float2(x1, y1) + 0.5).g;
            return mix(mix(g00, g10, f.x), mix(g01, g11, f.x), f.y);
        }

        // Bilinear manual de altura: 4 amostras nos centros dos texels
        float heightAt(float2 texel) {
            float2 lo = float2(0.5);
            float2 hi = tex_size - 0.5;
            float2 p = texel - 0.5;
            float2 b = floor(p);
            float2 f = p - b;
            float h00 = decodeHeight(height_tex.eval(clamp(b + float2(0.5, 0.5), lo, hi)));
            float h10 = decodeHeight(height_tex.eval(clamp(b + float2(1.5, 0.5), lo, hi)));
            float h01 = decodeHeight(height_tex.eval(clamp(b + float2(0.5, 1.5), lo, hi)));
            float h11 = decodeHeight(height_tex.eval(clamp(b + float2(1.5, 1.5), lo, hi)));
            return mix(mix(h00, h10, f.x), mix(h01, h11, f.x), f.y);
        }

        // Bilinear manual da cor (premultiplicada) do terreno sem sombra
        float4 colorAt(float2 texel) {
            float2 lo = float2(0.5);
            float2 hi = tex_size - 0.5;
            float2 p = texel - 0.5;
            float2 b = floor(p);
            float2 f = p - b;
            float4 c00 = color_tex.eval(clamp(b + float2(0.5, 0.5), lo, hi));
            float4 c10 = color_tex.eval(clamp(b + float2(1.5, 0.5), lo, hi));
            float4 c01 = color_tex.eval(clamp(b + float2(0.5, 1.5), lo, hi));
            float4 c11 = color_tex.eval(clamp(b + float2(1.5, 1.5), lo, hi));
            return mix(mix(c00, c10, f.x), mix(c01, c11, f.x), f.y);
        }

        half4 main(float2 fragCoord) {
            float invZoom = 1.0 / max(cam_zoom, 0.0001);
            float2 wpos = cam_pos + (fragCoord - view_size * 0.5) * invZoom;
            float2 texel = wpos / world_size * tex_size;
            if (texel.x < 0.0 || texel.y < 0.0 || texel.x > tex_size.x || texel.y > tex_size.y) {
                return half4(0.0);
            }

            float4 col = colorAt(texel);
            if (col.a < 0.002) {
                return half4(0.0);
            }

            // Gradiente com vizinhos de ±1 texel, igual ao pass 2 do bake
            float hC = heightAt(texel);
            float hL = heightAt(texel + float2(-1.0, 0.0));
            float hR = heightAt(texel + float2(1.0, 0.0));
            float hU = heightAt(texel + float2(0.0, -1.0));
            float hD = heightAt(texel + float2(0.0, 1.0));
            float dzdx = (hR - hL) * slope_scale;
            float dzdy = (hD - hU) * slope_scale;
            float3 n = float3(-dzdx, -dzdy, 1.0);
            float ndl = clamp(dot(n, float3(-0.52, -0.52, 0.68)) / length(n), 0.0, 1.0);

            float laplacian = clamp(hC - (hL + hR + hU + hD) * 0.25, -0.045, 0.045);
            float crevice = clamp(laplacian * crevice_gain, -0.055, 0.055);

            // Detalhe e micro-relevo com as mesmas texturas e fórmulas do bake (Ultra, passagem global)
            float s1 = detailGreen(float2(wpos.x * 0.72, wpos.y * 0.72));
            float s2 = detailGreen(float2(wpos.x * 2.15 + 137.0, wpos.y * 2.15 + 71.0));
            float detVal = s1 * 0.56 + s2 * 0.44;
            float micro = microGreen(float2(wpos.x * 1.45 + 43.0, wpos.y * 1.45 + 89.0));

            float shadeDelta = (ndl - 0.68) * shade_gain + crevice
                + (detVal - 0.5) * detail_weight + (micro - 0.5) * micro_weight;
            float shadeMul = clamp(1.0 + shadeDelta, min_shade, max_shade);

            float a = col.a;
            float3 rgb = col.rgb * shadeMul;
            if (shadeDelta < -0.04) {
                float cool = min(-shadeDelta * 10.0, 7.0) / 255.0 * a;
                rgb.b += cool;
                rgb.g += cool * 0.40;
            } else if (shadeDelta > 0.06) {
                float warm = min(shadeDelta * 8.0, 6.0) / 255.0 * a;
                rgb.r += warm;
                rgb.g += warm * 0.70;
            }
            rgb = clamp(rgb, float3(0.0), float3(a));
            return half4(rgb.r, rgb.g, rgb.b, a);
        }
    """

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun createReliefShader(): RuntimeShader? = runCatching { RuntimeShader(TERRAIN_RELIEF_AGSL) }.getOrNull()

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun createOceanShader(): RuntimeShader? = runCatching { RuntimeShader(OCEAN_AGSL) }.getOrNull()
}
