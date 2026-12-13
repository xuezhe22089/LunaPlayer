// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import btm.m.auraplayer.AuraApplication
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.data.FloatingLyricsBackgroundMaterial
import btm.m.auraplayer.data.FloatingLyricsBlurParams
import btm.m.auraplayer.data.FloatingLyricsConfig
import btm.m.auraplayer.data.FloatingLyricsSolidParams
import btm.m.auraplayer.data.FloatingLyricsSurfaceTone
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
internal fun FloatingLyricsMaterialPage(
    model: AuraViewModel,
    padding: PaddingValues,
    material: FloatingLyricsBackgroundMaterial,
) {
    val context = LocalContext.current
    val app = context.applicationContext as AuraApplication
    val store = app.floatingLyrics
    val controller = app.floatingLyricsController
    val config by store.state.collectAsState()
    val previewSurfaceColor by store.previewSurfaceColor.collectAsState()
    val backdrop = LocalToolbarBackdrop.current
    var confirmReset by remember { mutableStateOf(false) }

    val previewBitmap = rememberFloatingLyricsPreviewBitmap(model)

    DisposableEffect(Unit) {
        controller.setSettingsPreview(true)
        onDispose {
            store.setPreviewSurfaceColor(null)
            controller.setSettingsPreview(false)
        }
    }

    val toneLabels = listOf(
        tr("floating_lyrics_tone_follow_system", "跟随系统"),
        tr("floating_lyrics_tone_dark", "深色"),
        tr("floating_lyrics_tone_light", "浅色"),
        tr("cutout_ring_color_custom", "自定义颜色"),
    )

    LazyColumn(
        pageContentModifier(),
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "material_preview") {
            FloatingLyricsMaterialPreviewCard(
                bitmap = previewBitmap,
                config = config,
                material = material,
                previewSurfaceColor = previewSurfaceColor,
            )
        }

        item(key = "material_params_${material.name}") {
            Group(tr("nav_material_parameters", "参数调整")) {
                when (material) {
                    FloatingLyricsBackgroundMaterial.SOLID -> {
                        val p = config.solidParams
                        val defaults = FloatingLyricsSolidParams()

                        GlassDropdownPreference(
                            title = tr("floating_lyrics_surface_tone", "背景色调"),
                            items = toneLabels,
                            selectedIndex = p.tone.ordinal,
                            backdrop = backdrop,
                        ) { index ->
                            store.setPreviewSurfaceColor(null)
                            store.update { it.copy(solidParams = it.solidParams.copy(tone = FloatingLyricsSurfaceTone.entries[index])) }
                        }

                        BlurAnimatedVisibility(
                            visible = p.tone == FloatingLyricsSurfaceTone.CUSTOM,
                            label = "floating-lyrics-solid-custom-color",
                        ) {
                            ThemeSeedColorPreference(
                                title = tr("floating_lyrics_surface_custom_color", "自定义背景颜色"),
                                color = previewSurfaceColor ?: p.customColor,
                                onPreviewColor = { store.setPreviewSurfaceColor(it) },
                                onDismissPreview = { store.setPreviewSurfaceColor(null) },
                                onColorChange = { color ->
                                    store.update {
                                        it.copy(
                                            solidParams = it.solidParams.copy(
                                                tone = FloatingLyricsSurfaceTone.CUSTOM,
                                                customColor = color,
                                            ),
                                        )
                                    }
                                },
                            )
                        }

                        MaterialIntSlider(
                            title = tr("nav_material_opacity", "背景不透明度"),
                            value = p.opacityPercent,
                            valueText = "${p.opacityPercent}%",
                            range = 15..100,
                            defaultValue = defaults.opacityPercent,
                        ) { value ->
                            store.update { it.copy(solidParams = it.solidParams.copy(opacityPercent = value)) }
                        }

                        MaterialIntSlider(
                            title = tr("floating_lyrics_corner_radius", "圆角半径"),
                            value = p.cornerRadiusDp,
                            valueText = "${p.cornerRadiusDp} dp",
                            range = 6..32,
                            defaultValue = defaults.cornerRadiusDp,
                        ) { value ->
                            store.update { it.copy(solidParams = it.solidParams.copy(cornerRadiusDp = value)) }
                        }

                        MaterialIntSlider(
                            title = tr("floating_lyrics_border_opacity", "边框不透明度"),
                            value = p.borderOpacityPercent,
                            valueText = "${p.borderOpacityPercent}%",
                            range = 0..60,
                            defaultValue = defaults.borderOpacityPercent,
                        ) { value ->
                            store.update { it.copy(solidParams = it.solidParams.copy(borderOpacityPercent = value)) }
                        }
                    }

                    FloatingLyricsBackgroundMaterial.BLUR -> {
                        val p = config.blurParams
                        val defaults = FloatingLyricsBlurParams()

                        MaterialIntSlider(
                            title = tr("floating_lyrics_blur_radius", "模糊半径"),
                            value = p.blurRadiusDp,
                            valueText = "${p.blurRadiusDp} dp",
                            range = 0..48,
                            defaultValue = defaults.blurRadiusDp,
                        ) { value ->
                            store.update { it.copy(blurParams = it.blurParams.copy(blurRadiusDp = value)) }
                        }

                        MaterialIntSlider(
                            title = tr("nav_material_opacity", "背景不透明度"),
                            value = p.tintOpacityPercent,
                            valueText = "${p.tintOpacityPercent}%",
                            range = 0..85,
                            defaultValue = defaults.tintOpacityPercent,
                        ) { value ->
                            store.update { it.copy(blurParams = it.blurParams.copy(tintOpacityPercent = value)) }
                        }

                        MaterialIntSlider(
                            title = tr("nav_material_highlight", "高光强度"),
                            value = p.highlightPercent,
                            valueText = "${p.highlightPercent}%",
                            range = 0..200,
                            defaultValue = defaults.highlightPercent,
                        ) { value ->
                            store.update { it.copy(blurParams = it.blurParams.copy(highlightPercent = value)) }
                        }

                        GlassDropdownPreference(
                            title = tr("floating_lyrics_surface_tone", "背景色调"),
                            items = toneLabels,
                            selectedIndex = p.tone.ordinal,
                            backdrop = backdrop,
                        ) { index ->
                            store.setPreviewSurfaceColor(null)
                            store.update { it.copy(blurParams = it.blurParams.copy(tone = FloatingLyricsSurfaceTone.entries[index])) }
                        }

                        BlurAnimatedVisibility(
                            visible = p.tone == FloatingLyricsSurfaceTone.CUSTOM,
                            label = "floating-lyrics-blur-custom-color",
                        ) {
                            ThemeSeedColorPreference(
                                title = tr("floating_lyrics_surface_custom_color", "自定义背景颜色"),
                                color = previewSurfaceColor ?: p.customColor,
                                onPreviewColor = { store.setPreviewSurfaceColor(it) },
                                onDismissPreview = { store.setPreviewSurfaceColor(null) },
                                onColorChange = { color ->
                                    store.update {
                                        it.copy(
                                            blurParams = it.blurParams.copy(
                                                tone = FloatingLyricsSurfaceTone.CUSTOM,
                                                customColor = color,
                                            ),
                                        )
                                    }
                                },
                            )
                        }

                        MaterialIntSlider(
                            title = tr("floating_lyrics_corner_radius", "圆角半径"),
                            value = p.cornerRadiusDp,
                            valueText = "${p.cornerRadiusDp} dp",
                            range = 6..32,
                            defaultValue = defaults.cornerRadiusDp,
                        ) { value ->
                            store.update { it.copy(blurParams = it.blurParams.copy(cornerRadiusDp = value)) }
                        }

                        MaterialIntSlider(
                            title = tr("floating_lyrics_border_opacity", "边框不透明度"),
                            value = p.borderOpacityPercent,
                            valueText = "${p.borderOpacityPercent}%",
                            range = 0..60,
                            defaultValue = defaults.borderOpacityPercent,
                        ) { value ->
                            store.update { it.copy(blurParams = it.blurParams.copy(borderOpacityPercent = value)) }
                        }
                    }
                }

                if (config.backgroundMaterial != material) {
                    Preference(
                        title = tr("floating_lyrics_apply_material", "应用为当前背景材质"),
                        summary = tr("floating_lyrics_apply_material_summary", "立即将悬浮歌词背景切换为当前标签页所选材质"),
                    ) {
                        store.update { it.copy(backgroundMaterial = material) }
                    }
                }

                Preference(tr("nav_material_reset", "恢复默认参数")) {
                    confirmReset = true
                }
            }
        }
    }

    WindowDialog(
        show = confirmReset,
        title = tr("nav_material_reset", "恢复默认参数"),
        summary = tr("nav_material_reset_confirm", "确定恢复当前样式的默认材质参数吗？"),
        onDismissRequest = { confirmReset = false },
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassDialogButton(
                onClick = { confirmReset = false },
                modifier = Modifier.weight(1f),
            ) { Text(tr("cancel", "取消")) }
            GlassDialogButton(
                onClick = {
                    store.setPreviewSurfaceColor(null)
                    store.update { it.resetMaterial(material) }
                    confirmReset = false
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) { Text(tr("nav_material_reset", "恢复默认参数")) }
        }
    }
}

@Composable
private fun MaterialIntSlider(
    title: String,
    value: Int,
    valueText: String,
    range: IntRange,
    defaultValue: Int,
    onChange: (Int) -> Unit,
) {
    EditableSliderPreference(
        title = title,
        value = value.toFloat(),
        valueText = valueText,
        valueRange = range.first.toFloat()..range.last.toFloat(),
        steps = (range.last - range.first - 1).coerceAtLeast(0),
        defaultValue = defaultValue.toFloat(),
        onValueChange = { onChange(it.roundToInt().coerceIn(range)) },
        onValueChangeFinished = {},
    )
}

@Composable
private fun rememberFloatingLyricsPreviewBitmap(model: AuraViewModel): Bitmap? {
    val context = LocalContext.current
    val candidates = remember(model.current?.artwork, model.songs) {
        buildList {
            model.current?.artwork?.takeIf { it.isNotBlank() }?.let(::add)
            model.songs.asSequence()
                .filter { !it.cloud && it.artwork.isNotBlank() }
                .map { it.artwork }
                .distinct()
                .take(16)
                .forEach(::add)
        }.distinct()
    }
    val bitmap by produceState<Bitmap?>(null, candidates, context) {
        if (value != null) return@produceState
        value = withContext(Dispatchers.IO) {
            val loader = SingletonImageLoader.get(context)
            for (art in candidates) {
                currentCoroutineContext().ensureActive()
                val res = runCatching {
                    loader.execute(
                        ImageRequest.Builder(context)
                            .data(art)
                            .size(720)
                            .allowHardware(false)
                            .build(),
                    )
                }.getOrNull()
                if (res is SuccessResult) {
                    return@withContext res.image.toBitmap()
                }
            }
            null
        }
    }
    return bitmap
}

@Composable
private fun FloatingLyricsMaterialPreviewCard(
    bitmap: Bitmap?,
    config: FloatingLyricsConfig,
    material: FloatingLyricsBackgroundMaterial,
    previewSurfaceColor: Int?,
) {
    val line1 = tr("floating_lyrics_preview_line1", "Aura Player 悬浮歌词效果预览")
    val line2 = tr("floating_lyrics_preview_line2", "轻触可展开控制条，上下拖动调整显示位置")
    SeamlessCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 26.dp,
        insideMargin = PaddingValues(0.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(196.dp)
                .clip(RoundedCornerShape(26.dp)),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx -> FloatingLyricsMaterialPreviewView(ctx) },
                update = { view ->
                    view.updatePreview(
                        bitmap = bitmap,
                        config = config,
                        material = material,
                        previewSurfaceColor = previewSurfaceColor,
                        primaryLine = line1,
                        secondaryLine = line2,
                    )
                },
                onRelease = { view -> view.release() },
            )
        }
    }
}

private class FloatingLyricsMaterialPreviewView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val fontScale = resources.configuration.fontScale.coerceIn(0.85f, 1.3f)
    private val renderer = FloatingLyricsPreviewBlurRenderer()
    private val edgeHighlightRenderer = FloatingLyricsEdgeHighlightRenderer()

    private var backdropBitmap: Bitmap? = null
    private var config = FloatingLyricsConfig()
    private var material = FloatingLyricsBackgroundMaterial.BLUR
    private var previewSurfaceColor: Int? = null
    private var primaryLine = ""
    private var secondaryLine = ""
    private var offsetX = 0f
    private var offsetY = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bitmapMatrix = Matrix()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val cardRect = RectF()
    private val primaryPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, 700, false)
        textAlign = Paint.Align.CENTER
    }
    private val secondaryPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, 500, false)
        textAlign = Paint.Align.CENTER
    }

    init {
        setWillNotDraw(false)
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    fun updatePreview(
        bitmap: Bitmap?,
        config: FloatingLyricsConfig,
        material: FloatingLyricsBackgroundMaterial,
        previewSurfaceColor: Int?,
        primaryLine: String,
        secondaryLine: String,
    ) {
        this.backdropBitmap = bitmap
        this.config = config
        this.material = material
        this.previewSurfaceColor = previewSurfaceColor
        this.primaryLine = primaryLine
        this.secondaryLine = secondaryLine
        invalidate()
    }

    fun release() {
        renderer.release()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastTouchX
                val dy = event.y - lastTouchY
                lastTouchX = event.x
                lastTouchY = event.y
                val maxDx = (width * 0.16f).coerceAtLeast(1f)
                val maxDy = ((height - 88f * density) * 0.44f).coerceAtLeast(1f)
                offsetX = (offsetX + dx).coerceIn(-maxDx, maxDx)
                offsetY = (offsetY + dy).coerceIn(-maxDy, maxDy)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        // 1. Draw the preview scene backdrop (album cover or crisp geometric sample tiles)
        drawPreviewBackdrop(canvas)

        // 2. Interactive draggable floating lyrics capsule showing the active tab's exact material
        val padH = 22f * density
        val cardW = (width - padH * 2f).coerceAtLeast(120f * density)
        val cardH = 88f * density
        val left = ((width - cardW) * 0.5f + offsetX).coerceIn(6f * density, (width - cardW - 6f * density).coerceAtLeast(6f * density))
        val top = ((height - cardH) * 0.5f + offsetY).coerceIn(6f * density, (height - cardH - 6f * density).coerceAtLeast(6f * density))
        cardRect.set(left, top, left + cardW, top + cardH)

        val darkSystem = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val cornerPx = min(config.activeCornerRadiusDp(material) * density, min(cardW, cardH) * 0.5f)
        var lightSurface = false

        when (material) {
            FloatingLyricsBackgroundMaterial.SOLID -> {
                val p = config.solidParams
                val rgb = resolveSurfaceRgb(p.tone, p.customColor, darkSystem)
                lightSurface = p.opacityPercent >= 45 && isColorLight(rgb)
                fillPaint.color = withAlphaInt(rgb, p.opacityPercent / 100f)
                canvas.drawRoundRect(cardRect, cornerPx, cornerPx, fillPaint)
                if (p.borderOpacityPercent > 0) {
                    borderPaint.strokeWidth = 0.9f * density
                    borderPaint.color = withAlphaInt(
                        if (isColorLight(rgb)) AndroidColor.BLACK else AndroidColor.WHITE,
                        p.borderOpacityPercent / 100f,
                    )
                    canvas.drawRoundRect(cardRect, cornerPx, cornerPx, borderPaint)
                }
            }

            FloatingLyricsBackgroundMaterial.BLUR -> {
                val p = config.blurParams
                val rgb = resolveSurfaceRgb(p.tone, p.customColor, darkSystem)
                lightSurface = p.tintOpacityPercent >= 40 && isColorLight(rgb)
                renderer.drawBlurBackdrop(
                    canvas = canvas,
                    sceneWidth = width,
                    sceneHeight = height,
                    cardRect = cardRect,
                    cornerRadiusPx = cornerPx,
                    blurRadiusPx = p.blurRadiusDp * density,
                    recordBackdrop = ::drawPreviewBackdrop,
                )
                if (p.tintOpacityPercent > 0) {
                    fillPaint.color = withAlphaInt(rgb, p.tintOpacityPercent / 100f)
                    canvas.drawRoundRect(cardRect, cornerPx, cornerPx, fillPaint)
                }
                if (p.borderOpacityPercent > 0) {
                    borderPaint.strokeWidth = 0.9f * density
                    borderPaint.color = withAlphaInt(
                        if (isColorLight(rgb)) AndroidColor.BLACK else AndroidColor.WHITE,
                        p.borderOpacityPercent / 100f,
                    )
                    canvas.drawRoundRect(cardRect, cornerPx, cornerPx, borderPaint)
                }
                if (p.highlightPercent > 0) {
                    edgeHighlightRenderer.draw(
                        canvas = canvas,
                        rect = cardRect,
                        cornerRadiusPx = cornerPx,
                        density = density,
                        highlightPercent = p.highlightPercent,
                        masterAlpha = 1f,
                    )
                }
            }
        }

        // 3. Draw sample lyric text obeying the textShadow toggle
        val fgColor = if (lightSurface) 0xFF141820.toInt() else AndroidColor.WHITE
        primaryPaint.textSize = (config.fontSizeSp.coerceIn(14f, 20f)) * density * fontScale
        secondaryPaint.textSize = primaryPaint.textSize * 0.76f
        primaryPaint.color = fgColor
        secondaryPaint.color = withAlphaInt(fgColor, 0.78f)

        if (config.textShadow) {
            primaryPaint.setShadowLayer(4f * density, 0f, 1.2f * density, AndroidColor.argb(140, 0, 0, 0))
            secondaryPaint.setShadowLayer(3f * density, 0f, 1f * density, AndroidColor.argb(120, 0, 0, 0))
        } else {
            primaryPaint.clearShadowLayer()
            secondaryPaint.clearShadowLayer()
        }

        val cx = cardRect.centerX()
        val cy = cardRect.centerY()
        canvas.drawText(primaryLine, cx, cy - 4f * density, primaryPaint)
        canvas.drawText(secondaryLine, cx, cy + 19f * density, secondaryPaint)
        primaryPaint.clearShadowLayer()
        secondaryPaint.clearShadowLayer()
    }

    private fun drawPreviewBackdrop(canvas: Canvas) {
        val bmp = backdropBitmap
        if (bmp != null && !bmp.isRecycled && bmp.width > 0 && bmp.height > 0) {
            val scale = max(width.toFloat() / bmp.width.toFloat(), height.toFloat() / bmp.height.toFloat())
            val dx = (width - bmp.width * scale) * 0.5f
            val dy = (height - bmp.height * scale) * 0.5f
            bitmapMatrix.reset()
            bitmapMatrix.postScale(scale, scale)
            bitmapMatrix.postTranslate(dx, dy)
            canvas.drawBitmap(bmp, bitmapMatrix, bitmapPaint)
            return
        }
        // Crisp high-contrast geometric sample pattern so blur & lens refraction are clearly visible without covers
        fillPaint.color = 0xFF1C2333.toInt()
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fillPaint)
        val palette = intArrayOf(0xFF4F7CFF.toInt(), 0xFFFF6B8B.toInt(), 0xFF39C6B8.toInt(), 0xFFF5B74C.toInt())
        val radius = min(width, height) * 0.36f
        val centers = arrayOf(
            width * 0.22f to height * 0.30f,
            width * 0.78f to height * 0.28f,
            width * 0.34f to height * 0.78f,
            width * 0.72f to height * 0.76f,
        )
        for (i in palette.indices) {
            fillPaint.color = palette[i]
            canvas.drawCircle(centers[i].first, centers[i].second, radius, fillPaint)
        }
    }

    private fun resolveSurfaceRgb(
        tone: FloatingLyricsSurfaceTone,
        customColor: Int,
        darkSystem: Boolean,
    ): Int {
        previewSurfaceColor?.let { return it }
        return when (tone) {
            FloatingLyricsSurfaceTone.FOLLOW_SYSTEM -> if (darkSystem) 0xFF141720.toInt() else 0xFFF5F7FB.toInt()
            FloatingLyricsSurfaceTone.DARK -> 0xFF141720.toInt()
            FloatingLyricsSurfaceTone.LIGHT -> 0xFFF5F7FB.toInt()
            FloatingLyricsSurfaceTone.CUSTOM -> customColor
        }
    }

    private fun isColorLight(argb: Int): Boolean {
        val r = AndroidColor.red(argb) / 255f
        val g = AndroidColor.green(argb) / 255f
        val b = AndroidColor.blue(argb) / 255f
        return (0.2126f * r + 0.7152f * g + 0.0722f * b) > 0.62f
    }

    private fun withAlphaInt(argb: Int, alpha: Float): Int {
        val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        return (a shl 24) or (argb and 0x00FFFFFF)
    }
}
