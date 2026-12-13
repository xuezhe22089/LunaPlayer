package btm.m.auraplayer.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.data.BodianException
import btm.m.auraplayer.data.BodianSession
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private sealed interface BodianLoginPhase {
    data object Loading : BodianLoginPhase
    data class Waiting(val key: String) : BodianLoginPhase
    data object Scanned : BodianLoginPhase
    data object Expired : BodianLoginPhase
    data class Failed(val message: String) : BodianLoginPhase
}

/** 二维码必须黑白高对比，不跟随主题色，否则相机识别率下降。 */
private fun bodianQrBitmap(content: String, sizePx: Int): Bitmap {
    val matrix = QRCodeWriter().encode(
        content,
        BarcodeFormat.QR_CODE,
        sizePx,
        sizePx,
        mapOf(
            EncodeHintType.MARGIN to 1,
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        ),
    )
    val pixels = IntArray(sizePx * sizePx)
    for (y in 0 until sizePx) {
        val row = y * sizePx
        for (x in 0 until sizePx) {
            pixels[row + x] = if (matrix[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
    }
    return Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888)
}

@Composable
private fun BodianQrStatusBox(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().height(240.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        content()
    }
}

/**
 * 波点音乐扫码登录。协议只提供桌面端二维码登录，没有网页入口，因此用 Compose 直接渲染二维码，
 * 不走 WebView。必须用另一台手机上的波点 App 扫描。
 */
@Composable
fun BodianLoginDialog(
    model: AuraViewModel,
    show: Boolean,
    onDismissRequest: () -> Unit,
) {
    var phase by remember { mutableStateOf<BodianLoginPhase>(BodianLoginPhase.Loading) }
    var attempt by remember { mutableIntStateOf(0) }
    val api = model.app.bodian

    LaunchedEffect(show, attempt) {
        if (!show) return@LaunchedEffect
        phase = BodianLoginPhase.Loading
        val key = try {
            api.qrKey()
        } catch (e: Exception) {
            phase = BodianLoginPhase.Failed(e.message ?: tr("bodian_login_failed", "波点登录失败"))
            return@LaunchedEffect
        }
        phase = BodianLoginPhase.Waiting(key)
        while (true) {
            delay(2000)
            val status = try {
                api.qrStatus(key)
            } catch (e: Exception) {
                phase = BodianLoginPhase.Failed(e.message ?: tr("bodian_login_failed", "波点登录失败"))
                return@LaunchedEffect
            }
            if (status == 2) {
                phase = BodianLoginPhase.Expired
                return@LaunchedEffect
            }
            if (status != 3) continue
            // 已扫码未确认时服务端返回 11027，继续轮询而不是报错。
            var session: BodianSession? = null
            try {
                session = api.exchangeQr(key)
            } catch (e: BodianException) {
                if (e.code != 11027) {
                    phase = BodianLoginPhase.Failed(e.message ?: tr("bodian_login_failed", "波点登录失败"))
                    return@LaunchedEffect
                }
            }
            if (session != null) {
                model.completeBodianLogin(session)
                onDismissRequest()
            } else {
                phase = BodianLoginPhase.Scanned
            }
        }
    }

    WindowDialog(
        show = show,
        title = tr("bodian_login", "波点音乐扫码登录"),
        onDismissRequest = onDismissRequest,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (val current = phase) {
                BodianLoginPhase.Loading -> BodianQrStatusBox {
                    Text(tr("bodian_qr_loading", "正在获取二维码…"), style = MiuixTheme.textStyles.body2)
                }

                is BodianLoginPhase.Waiting -> {
                    val landing = api.qrLandingUrl(current.key)
                    val bitmap = remember(landing) { bodianQrBitmap(landing, 720) }
                    Column(
                        modifier = Modifier.background(Color.White, RoundedCornerShape(12.dp)).padding(12.dp),
                    ) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = tr("bodian_qr", "波点登录二维码"),
                            modifier = Modifier.size(220.dp),
                        )
                    }
                    Text(
                        text = tr("bodian_qr_hint", "用手机波点 App 扫码，并在手机上确认登录"),
                        style = MiuixTheme.textStyles.body2,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                BodianLoginPhase.Scanned -> BodianQrStatusBox {
                    Text(tr("bodian_qr_scanned", "已扫码，请在手机上点击确认"), style = MiuixTheme.textStyles.body2)
                }

                BodianLoginPhase.Expired -> BodianQrStatusBox {
                    Text(tr("bodian_qr_expired", "二维码已过期"), style = MiuixTheme.textStyles.body2)
                    Spacer(Modifier.height(12.dp))
                    GlassDialogButton(onClick = { attempt++ }) {
                        Text(tr("bodian_qr_refresh", "重新获取"))
                    }
                }

                is BodianLoginPhase.Failed -> BodianQrStatusBox {
                    Text(
                        text = current.message,
                        style = MiuixTheme.textStyles.body2,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(12.dp))
                    GlassDialogButton(onClick = { attempt++ }) {
                        Text(tr("retry", "重试"))
                    }
                }
            }
            GlassDialogButton(onClick = onDismissRequest, modifier = Modifier.fillMaxWidth()) {
                Text(tr("cancel", "取消"))
            }
        }
    }
}
