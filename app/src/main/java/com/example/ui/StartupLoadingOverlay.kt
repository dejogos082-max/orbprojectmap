package com.example.ui

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.ui.theme.OrbeColors

/**
 * Cinematic AAA Tomb Raider-style startup loading screen (ORBE v1.15):
 * - Full-bleed edge-to-edge muted looping video background (`res/raw/intro_loading.mp4`)
 *   rendered with hardware-decoded MediaPlayer + TextureView center-crop scaling.
 * - Minimalist bottom-left loading indicator: softly blinking luminous dot right next to the
 *   live loading stage text over a subtle bottom vignette.
 * - Dismisses immediately on completion with zero artificial delay and immediately releases
 *   hardware video resources.
 */
@Composable
fun StartupLoadingOverlay(
    startupState: StartupState,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = startupState.showLoadingOverlay,
        enter = fadeIn(animationSpec = tween(140)),
        exit = fadeOut(animationSpec = tween(260)),
        modifier = modifier
    ) {
        val pulseTransition = rememberInfiniteTransition(label = "tomb_raider_dot_pulse")
        val dotPulse by pulseTransition.animateFloat(
            initialValue = 0.20f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 760, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "dot_alpha"
        )
        val haloScale by pulseTransition.animateFloat(
            initialValue = 0.72f,
            targetValue = 1.32f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 760, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "dot_halo_scale"
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF030811))
                .testTag("startup_loading_overlay")
        ) {
            // Fullscreen muted looping Intro_loading.mp4 video with center-crop transform
            IntroLoadingVideoBackground(
                modifier = Modifier.fillMaxSize()
            )

            // Subtle cinematic bottom vignette so bottom-left loading text stays crisp over bright frames
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(0.32f)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color(0x88020710),
                                Color(0xD602060E)
                            )
                        )
                    )
            )

            // Minimalist Tomb Raider-style bottom-left blinking dot + live loading stage text
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(start = 24.dp, end = 24.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (startupState.errorMessage != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = OrbeColors.IosGlassSurface,
                        border = BorderStroke(0.9.dp, iosLiquidGlassBorder(OrbeColors.IosCoral, 1.1f)),
                        modifier = Modifier.widthIn(max = 360.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = startupState.errorMessage,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                color = OrbeColors.IosCoral,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IosCapsuleButton(
                                onClick = onRetry,
                                containerColor = OrbeColors.AccentGold,
                                contentColor = Color(0xFF071625),
                                minHeight = 32.dp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("startup_retry_button")
                            ) {
                                Text(
                                    text = stringResource(R.string.action_retry),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Blinking luminous indicator dot (Tomb Raider style)
                    Canvas(
                        modifier = Modifier
                            .size(16.dp)
                            .testTag("startup_blinking_dot")
                    ) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val maxR = size.minDimension / 2f
                        // Soft breathing outer aura
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFFF6E2B3).copy(alpha = 0.52f * dotPulse),
                                    Color(0xFFE0B15A).copy(alpha = 0.18f * dotPulse),
                                    Color.Transparent
                                ),
                                center = center,
                                radius = maxR * haloScale
                            ),
                            radius = maxR * haloScale,
                            center = center
                        )
                        // Crisp bright center point
                        drawCircle(
                            color = Color(0xFFFFF8E8).copy(alpha = (0.30f + 0.70f * dotPulse).coerceIn(0f, 1f)),
                            radius = 3.2.dp.toPx(),
                            center = center
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = stringResource(startupState.stageResId),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                letterSpacing = 0.7.sp,
                                shadow = Shadow(
                                    color = Color(0xCC000000),
                                    offset = Offset(0f, 1.5f),
                                    blurRadius = 6f
                                )
                            ),
                            color = Color(0xFFF2F6FC),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("startup_stage_label")
                        )

                        if (startupState.detailNote.isNotEmpty()) {
                            Text(
                                text = startupState.detailNote,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    letterSpacing = 0.35.sp,
                                    shadow = Shadow(
                                        color = Color(0xCC000000),
                                        offset = Offset(0f, 1f),
                                        blurRadius = 4f
                                    )
                                ),
                                color = Color(0xFFB7C8DB),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Hardware-accelerated muted looping video surface using TextureView + MediaPlayer.
 * Applies exact center-crop Matrix scaling so `res/raw/intro_loading.mp4` fills any
 * landscape aspect ratio edge-to-edge without black bars or distortion, and guarantees
 * complete resource cleanup immediately on dismissal.
 */
@Composable
private fun IntroLoadingVideoBackground(
    modifier: Modifier = Modifier
) {
    var videoReady by remember { mutableStateOf(false) }
    val playerHolder = remember { VideoPlayerHolder() }

    DisposableEffect(Unit) {
        onDispose {
            playerHolder.releaseAll()
        }
    }

    AndroidView(
        factory = { context ->
            TextureView(context).apply {
                isOpaque = false
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(
                        surfaceTexture: SurfaceTexture,
                        width: Int,
                        height: Int
                    ) {
                        playerHolder.startVideo(
                            textureView = this@apply,
                            surfaceTexture = surfaceTexture,
                            viewWidth = width,
                            viewHeight = height,
                            rawResId = R.raw.intro_loading,
                            onFirstFrame = { videoReady = true }
                        )
                    }

                    override fun onSurfaceTextureSizeChanged(
                        surfaceTexture: SurfaceTexture,
                        width: Int,
                        height: Int
                    ) {
                        playerHolder.applyCenterCrop(this@apply, width, height)
                    }

                    override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                        playerHolder.releaseAll()
                        return true
                    }

                    override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit
                }
            }
        },
        modifier = modifier.graphicsLayer {
            alpha = if (videoReady) 1f else 0f
        }
    )
}

private class VideoPlayerHolder {
    private var mediaPlayer: MediaPlayer? = null
    private var surface: Surface? = null
    private var videoWidth: Int = 0
    private var videoHeight: Int = 0

    fun startVideo(
        textureView: TextureView,
        surfaceTexture: SurfaceTexture,
        viewWidth: Int,
        viewHeight: Int,
        rawResId: Int,
        onFirstFrame: () -> Unit
    ) {
        releaseAll()
        runCatching {
            val afd = textureView.resources.openRawResourceFd(rawResId) ?: return
            val s = Surface(surfaceTexture)
            val mp = MediaPlayer()
            surface = s
            mediaPlayer = mp
            mp.setSurface(s)
            mp.isLooping = true
            mp.setVolume(0f, 0f)
            mp.setOnVideoSizeChangedListener { _, w, h ->
                if (w > 0 && h > 0) {
                    videoWidth = w
                    videoHeight = h
                    applyCenterCrop(textureView, textureView.width.coerceAtLeast(viewWidth), textureView.height.coerceAtLeast(viewHeight))
                }
            }
            mp.setOnInfoListener { _, what, _ ->
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    onFirstFrame()
                }
                false
            }
            mp.setOnPreparedListener { player ->
                videoWidth = player.videoWidth
                videoHeight = player.videoHeight
                applyCenterCrop(textureView, textureView.width.coerceAtLeast(viewWidth), textureView.height.coerceAtLeast(viewHeight))
                player.setVolume(0f, 0f)
                player.isLooping = true
                player.start()
                onFirstFrame()
            }
            mp.setOnErrorListener { _, _, _ ->
                releaseAll()
                true
            }
            mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            afd.close()
            mp.prepareAsync()
        }.onFailure {
            releaseAll()
        }
    }

    fun applyCenterCrop(textureView: TextureView, viewWidth: Int, viewHeight: Int) {
        if (viewWidth <= 0 || viewHeight <= 0 || videoWidth <= 0 || videoHeight <= 0) return
        val viewRatio = viewWidth.toFloat() / viewHeight.toFloat()
        val videoRatio = videoWidth.toFloat() / videoHeight.toFloat()
        val scaleX: Float
        val scaleY: Float
        if (videoRatio > viewRatio) {
            scaleX = videoRatio / viewRatio
            scaleY = 1f
        } else {
            scaleX = 1f
            scaleY = viewRatio / videoRatio
        }
        val matrix = Matrix()
        matrix.setScale(scaleX, scaleY, viewWidth / 2f, viewHeight / 2f)
        textureView.setTransform(matrix)
    }

    fun releaseAll() {
        val mp = mediaPlayer
        mediaPlayer = null
        runCatching {
            if (mp != null) {
                mp.setOnPreparedListener(null)
                mp.setOnVideoSizeChangedListener(null)
                mp.setOnInfoListener(null)
                mp.setOnErrorListener(null)
                if (mp.isPlaying) mp.stop()
                mp.reset()
                mp.release()
            }
        }
        val s = surface
        surface = null
        runCatching { s?.release() }
    }
}
