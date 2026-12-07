package com.example.graphics

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * Texture-sampled, dot-free AGSL ocean shader for ORBE.
 *
 * Replaces procedural Worley cells, white sparkles, and mid-ocean cyan blobs with:
 * - Real Natural Earth coastal bathymetry (bathy_tex)
 * - Dual-scale seamless organic ocean surface texture (ocean_tex)
 * - Broad, subtle marine current & swell modulation at 60-120 FPS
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

            // 1) Real geographic bathymetry (hugging actual coastlines & islands)
            float2 normWorld = clamp(wpos / world_size, float2(0.0), float2(1.0));
            float3 bathy = bathy_tex.eval(normWorld * bathy_size).rgb;

            // Subtle abyssal darkening outside projected map bounds
            float outX = max(0.0, max(-wpos.x, wpos.x - world_size.x));
            float outY = max(0.0, max(-wpos.y, wpos.y - world_size.y));
            float outDist = clamp((outX + outY) * 0.0012, 0.0, 0.45);
            bathy *= (1.0 - outDist);

            // 2) Seamless organic water surface sampling (zero dots, zero grid)
            float t = quality == 0 ? 0.0 : u_time;
            float2 uv1 = wpos * 0.42 + float2(t * 7.5, t * 2.8);
            float3 s1 = ocean_tex.eval(uv1).rgb;

            float3 surf = s1;
            if (quality >= 2) {
                // Ultra: counter-drifting second scale for completely non-repeating ocean flow
                float2 uv2 = float2(
                    wpos.x * 0.21 - wpos.y * 0.09,
                    wpos.y * 0.21 + wpos.x * 0.09
                ) + float2(-t * 4.2, t * 3.4);
                float3 s2 = ocean_tex.eval(uv2).rgb;
                surf = mix(s1, s2, 0.46);
            }

            // Convert sampled water texture luminance into smooth wave/current modulation
            float surfLuma = dot(surf, float3(0.26, 0.48, 0.26));
            float waveMod = (surfLuma - 0.17) * (quality >= 2 ? 1.45 : 1.10);

            // 3) Very gentle directional swell sheen (low amplitude, never bright blobs)
            float broadCurrent = sin(wpos.x * 0.0016 + wpos.y * 0.0009 + t * 0.16) * 0.025
                               + cos(wpos.x * 0.0009 - wpos.y * 0.0021 - t * 0.12) * 0.020;

            float3 col = bathy * (1.0 + waveMod + broadCurrent);

            // Subtle marine specular depth lift on broad swells (soft slate-blue, never white dots)
            float crestSheen = smoothstep(0.04, 0.16, waveMod + broadCurrent) * (quality >= 1 ? 0.055 : 0.025);
            col += float3(0.18, 0.34, 0.48) * crestSheen;

            return half4(half3(clamp(col, 0.0, 1.0)), 1.0);
        }
    """

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun createOceanShader(): RuntimeShader? = runCatching { RuntimeShader(OCEAN_AGSL) }.getOrNull()
}
