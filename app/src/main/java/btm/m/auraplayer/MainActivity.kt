package btm.m.auraplayer

import android.os.Bundle
import android.content.Intent
import android.view.KeyEvent
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import btm.m.auraplayer.ui.AuraRoot
import btm.m.auraplayer.ui.ProvideAuraHaptics
import btm.m.auraplayer.ui.ProvideHdrHighlights

class MainActivity : ComponentActivity() {
    companion object {
        const val ACTION_MEDIA_PLAYER = "btm.m.auraplayer.OPEN_PLAYER"
        const val ACTION_FLOATING_LYRICS_SETTINGS = "btm.m.auraplayer.OPEN_FLOATING_LYRICS_SETTINGS"
        const val ACTION_DOWNLOAD_MANAGER = "btm.m.auraplayer.OPEN_DOWNLOAD_MANAGER"
    }
    var mediaPlayerRequest by mutableIntStateOf(0); private set
    var floatingLyricsSettingsRequest by mutableIntStateOf(0); private set
    var downloadManagerRequest by mutableIntStateOf(0); private set
    private val model by viewModels<AuraViewModel>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.isStatusBarContrastEnforced = false
        window.isNavigationBarContrastEnforced = false
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        mediaPlayerRequest = savedInstanceState?.getInt("mediaPlayerRequest", 0) ?: 0
        floatingLyricsSettingsRequest = savedInstanceState?.getInt("floatingLyricsSettingsRequest", 0) ?: 0
        downloadManagerRequest = savedInstanceState?.getInt("downloadManagerRequest", 0) ?: 0
        if (savedInstanceState == null) acceptMediaIntent(intent)
        maybeRunLxSelfTest(intent)
        setContent {
            val settings = model.settings.value
            ProvideHdrHighlights(
                window,
                requested = settings.hdrHighlights,
                coverArt = settings.hdrCoverArt,
                controlPeakGain = settings.hdrControlPeakGain,
            ) {
                ProvideAuraHaptics { AuraRoot(model) }
            }
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        acceptMediaIntent(intent)
        maybeRunLxSelfTest(intent)
    }

    /**
     * 仅调试包可用的自检入口，用于在没有界面的情况下验证落雪解析链路：
     * `adb shell am start -n btm.m.auraplayer/.MainActivity --es lx_selftest kw --es lx_selftest_id 7149583`
     */
    private fun maybeRunLxSelfTest(intent: Intent?) {
        if (!BuildConfig.DEBUG) return
        val platform = intent?.getStringExtra("lx_selftest") ?: return
        val id = intent.getStringExtra("lx_selftest_id").orEmpty()
        val quality = intent.getStringExtra("lx_selftest_quality").orEmpty().ifBlank { "exhigh" }
        if (id.isBlank()) return
        Thread({
            val started = System.currentTimeMillis()
            try {
                val info = org.json.JSONObject()
                    .put("id", id.toLongOrNull() ?: 0L)
                    .put("songmid", id).put("rid", id).put("songId", id.toLongOrNull() ?: 0L)
                    .put("hash", id).put("strMediaMid", id)
                    .put("name", "告白气球").put("songname", "告白气球")
                    .put("singer", "周杰伦").put("album", "周杰伦的床边故事")
                    .put("albumName", "周杰伦的床边故事").put("duration", 215000)
                val resolution = (application as AuraApplication).lxSources
                    .resolveDetailedBlocking(platform, info, quality)
                android.util.Log.d(
                    "AuraLxSelfTest",
                    "OK ${System.currentTimeMillis() - started}ms level=${resolution.actualLevel} url=${resolution.url.take(140)}",
                )
                // 再验证一次直链能否真的拉到音频（播不出来的常见原因是 CDN 按 Referer 拒绝）。
                val referer = when (platform) {
                    "kw" -> "https://www.kuwo.cn/"
                    "tx" -> "https://y.qq.com/"
                    "wy" -> "https://music.163.com/"
                    "kg" -> "https://www.kugou.com/"
                    "mg" -> "https://music.migu.cn/"
                    else -> "https://www.kuwo.cn/"
                }
                val probe = okhttp3.Request.Builder()
                    .url(resolution.url)
                    .header("Range", "bytes=0-1")
                    .header("Referer", referer)
                    .header(
                        "User-Agent",
                        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                            "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36",
                    )
                    .build()
                val code = okhttp3.OkHttpClient().newCall(probe).execute().use { it.code }
                android.util.Log.d("AuraLxSelfTest", "audio fetch → HTTP $code")
            } catch (t: Throwable) {
                android.util.Log.e(
                    "AuraLxSelfTest",
                    "FAIL ${System.currentTimeMillis() - started}ms: ${t.message}",
                    t,
                )
            }
        }, "lx-selftest").start()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("mediaPlayerRequest", mediaPlayerRequest)
        outState.putInt("floatingLyricsSettingsRequest", floatingLyricsSettingsRequest)
        outState.putInt("downloadManagerRequest", downloadManagerRequest)
        super.onSaveInstanceState(outState)
    }
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val effects = (application as? AuraApplication)?.effects
        if (effects != null && effects.isUsbExclusiveActive) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    effects.stepUsbVolume(increase = true, showHud = true)
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    effects.stepUsbVolume(increase = false, showHud = true)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }
    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        val effects = (application as? AuraApplication)?.effects
        if (effects != null && effects.isUsbExclusiveActive &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
        ) {
            return true
        }
        return super.onKeyUp(keyCode, event)
    }
    private fun acceptMediaIntent(intent: Intent?) {
        when (intent?.action) {
            ACTION_MEDIA_PLAYER -> mediaPlayerRequest++
            ACTION_FLOATING_LYRICS_SETTINGS -> floatingLyricsSettingsRequest++
            ACTION_DOWNLOAD_MANAGER -> downloadManagerRequest++
        }
    }
}
