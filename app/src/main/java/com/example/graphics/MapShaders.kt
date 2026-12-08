package com.example.graphics

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * Texture-sampled, dot-free animated AGSL ocean shader for ORBE.
 *
 * Preserves ORBE's deep navy marine palette, real coastal bathymetry (bathy_tex),
 * and organic ocean surface texture (ocean_tex) while restoring fluid, multi-scale
 * animated currents and gentle swells visible across both global and close zoom.
 */
object MapShaders {

    private const val OCEAN_AGSL = """
        uniform shader ocean_tex;
        uniform shader bathy_tex;
        uniform float2 cam_pos;
        uniform float cam_zoom;
        uniform float2 view_size;
        uniform float2 world_size;
        uniform float2 bathy_size;
        uniform float u_time;
        uniform int quality;

        half4 main(float2 fragCoord) {
            float invZoom = 1.0 / max(cam_zoom, 0.0001);
            float2 wpos = cam_pos + (fragCoord - view_size * 0.5) * invZoom;

            // 1) Real geographic bathymetry (exact current deep-navy + coastal shelf palette)
            float2 normWorld = clamp(wpos / world_size, float2(0.0), float2(1.0));
            float3 bathy = bathy_tex.eval(normWorld * bathy_size).rgb;

            // Subtle abyssal darkening outside projected world bounds
            float outX = max(0.0, max(-wpos.x, wpos.x - world_size.x));
            float outY = max(0.0, max(-wpos.y, wpos.y - world_size.y));
            float outDist = clamp((outX + outY) * 0.0012, 0.0, 0.45);
            bathy *= (1.0 - outDist);

            // Latitude compensation prevents horizontal wave stretching near Antarctica/Arctic
            float poleFactor = abs(normWorld.y - 0.5) * 2.0;
            float polarXScale = mix(1.0, 0.56, poleFactor * poleFactor);
            float2 compPos = float2(wpos.x * polarXScale, wpos.y);

            // 2) Restored multi-scale fluid water animation (global currents + close swells)
            float t = u_time;
            float zoomMix = clamp((cam_zoom - 0.14) / 0.85, 0.0, 1.0);

            // Layer A: Broad oceanic current drift (clearly alive at global zoom)
            float2 uvBroad = compPos * 0.19 + float2(t * 21.0, t * 8.2);
            float3 sBroad = ocean_tex.eval(uvBroad).rgb;

            float3 surf = sBroad;
            if (quality >= 1) {
                // Layer B: Counter-drifting rotated swell layer (prevents tiling & adds depth)
                float2 rotPos = float2(
                    compPos.x * 0.84 - compPos.y * 0.54,
                    compPos.y * 0.84 + compPos.x * 0.54
                );
                float detailScale = mix(0.32, 0.58, zoomMix);
                float2 uvSwell = rotPos * detailScale + float2(-t * 15.5, t * 10.4);
                float3 sSwell = ocean_tex.eval(uvSwell).rgb;
                surf = mix(sBroad, sSwell, mix(0.42, 0.56, zoomMix));
            }

            // Convert sampled organic surface into continuous wave height modulation
            float surfLuma = dot(surf, float3(0.26, 0.48, 0.26));
            float waveGain = quality >= 3 ? 1.55 : (quality == 2 ? 1.38 : (quality == 1 ? 1.22 : 1.02));
            float waveMod = (surfLuma - 0.17) * waveGain;

            // 3) Smooth traveling marine swell & current undulation (zero dots, zero bright blobs)
            float phaseA = compPos.x * 0.0034 + compPos.y * 0.0018 + t * 0.85;
            float phaseB = compPos.x * 0.0021 - compPos.y * 0.0041 - t * 0.64;
            float swellWave = sin(phaseA) * 0.042 + cos(phaseB) * 0.034;

            if (quality >= 2) {
                // High & Ultra add a gentle secondary ripple most noticeable when zoomed in
                float ripplePhase = compPos.x * 0.0115 - compPos.y * 0.0085 + t * 1.45;
                float rippleAmp = quality >= 3 ? (0.018 + 0.016 * zoomMix) : (0.012 + 0.012 * zoomMix);
                swellWave += sin(ripplePhase + surfLuma * 4.2) * rippleAmp;
            }

            float3 col = bathy * (1.0 + waveMod + swellWave);

            // Soft, continuous slate-blue ocean specular crest sheen (never white dots or glitter)
            float crestSignal = waveMod * 0.65 + swellWave * 1.45;
            float sheenAmp = quality >= 3 ? 0.095 : (quality == 2 ? 0.076 : (quality == 1 ? 0.056 : 0.036));
            float crestSheen = smoothstep(0.035, 0.165, crestSignal) * sheenAmp;
            col += float3(0.19, 0.37, 0.54) * crestSheen;

            return half4(half3(clamp(col, 0.0, 1.0)), 1.0);
        }
    """

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun createOceanShader(): RuntimeShader? = runCatching { RuntimeShader(OCEAN_AGSL) }.getOrNull()
}
