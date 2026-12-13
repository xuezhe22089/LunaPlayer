package btm.m.auraplayer.ui

import android.os.PersistableBundle
import android.content.ClipDescription
import ui.feice.mochi.basic.MochiSheetScaffold
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.theme.LocalContentColor
import ui.feice.mochi.theme.MochiTheme
import top.yukonga.miuix.kmp.icon.symbol.Copy
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.foundation.Image
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.symbol.toImageVector
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text as MochiText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.data.MultiAccountStateCodec
import btm.m.auraplayer.data.StoredCloudAccount
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SwitchUserPage(model: AuraViewModel, padding: PaddingValues, isQq: Boolean = false) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val active = if (isQq) model.qqAccount else model.account
    val saved = if (isQq) model.savedQqAccounts else model.savedAccounts
    val activeCookie = if (isQq) model.app.qqCookie else model.app.cookie
    val currentUserId = active?.userId ?: if (isQq) model.app.activeStoredQqAccount()?.userId else model.app.activeStoredAccount()?.userId
    val accounts = remember(saved, active, activeCookie) {
        if (saved.isNotEmpty()) {
            saved
        } else {
            val cookie = activeCookie
            if (active != null && cookie.isNotBlank()) {
                listOf(StoredCloudAccount(active.userId, active.nickname, active.avatar, cookie))
            } else {
                emptyList()
            }
        }
    }

    var showingAddPhone by rememberSaveable { mutableStateOf(false) }
    var country by rememberSaveable { mutableStateOf("86") }
    var phone by rememberSaveable { mutableStateOf("") }
    var captcha by rememberSaveable { mutableStateOf("") }
    val officialLoginLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val sessionCookie = result.data?.getStringExtra(OfficialLoginActivity.EXTRA_COOKIE).orEmpty()
            if (sessionCookie.isNotBlank()) {
                if (isQq) model.completeQqOfficialLogin(sessionCookie) else model.completeOfficialLogin(sessionCookie)
            }
        }
    }

    var selectedAccount by remember { mutableStateOf<StoredCloudAccount?>(null) }
    var dialogAccount by remember { mutableStateOf<StoredCloudAccount?>(null) }
    selectedAccount?.let { dialogAccount = it }

    var confirmDeleteAccount by remember { mutableStateOf<StoredCloudAccount?>(null) }
    var deleteDialogAccount by remember { mutableStateOf<StoredCloudAccount?>(null) }
    confirmDeleteAccount?.let { deleteDialogAccount = it }

    var cookiesAccount by remember { mutableStateOf<StoredCloudAccount?>(null) }
    var cookiesDialogAccount by remember { mutableStateOf<StoredCloudAccount?>(null) }
    cookiesAccount?.let { cookiesDialogAccount = it }

    LazyColumn(pageContentModifier(), contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (accounts.isNotEmpty()) {
            item {
                SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(0.dp)) {
                    accounts.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedAccount = item }
                                .padding(20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Artwork(
                                if (isQq) resolveQqAvatar(item.userId, item.avatar) else item.avatar,
                                Modifier.size(60.dp),
                                circular = true,
                            )
                            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                                Text(item.nickname)
                                Text("${if (isQq) "QQ" else "UID"} ${item.userId}", style = MiuixTheme.textStyles.body2)
                            }
                            if (item.userId == currentUserId) {
                                Text(
                                    text = tr("current_account", "当前"),
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(0.dp)) {
                Preference(tr("add_account", "添加账号")) {
                    if (isQq) {
                        officialLoginLauncher.launch(OfficialLoginActivity.createIntent(context, clearCookies = true, provider = "qq"))
                    } else if (model.app.endpoint.isBlank()) {
                        officialLoginLauncher.launch(OfficialLoginActivity.createIntent(context, clearCookies = true))
                    } else {
                        showingAddPhone = true
                    }
                }
            }
        }
        val message = if (isQq) model.qqMessage else model.loginMessage
        if (message.isNotBlank()) item {
            Text(message, color = MiuixTheme.colorScheme.primary, modifier = Modifier.padding(16.dp))
        }
    }

    WindowDialog(
        show = selectedAccount != null,
        onDismissRequest = { selectedAccount = null },
    ) {
        val target = dialogAccount ?: return@WindowDialog
        val isCurrent = target.userId == currentUserId
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Artwork(
                if (isQq) resolveQqAvatar(target.userId, target.avatar) else target.avatar,
                Modifier.size(56.dp),
                circular = true,
            )
            Text(
                text = "${target.nickname} · ${target.userId}",
                style = MiuixTheme.textStyles.title4,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Start,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassDialogButton(
                    onClick = {
                        if (isQq) model.switchQqCloudAccount(target.userId) else model.switchCloudAccount(target.userId)
                        selectedAccount = null
                    },
                    modifier = Modifier.weight(1f),
                    enabled = !isCurrent && !(if (isQq) model.qqBusy else model.cloudBusy),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(tr("switch_action", "切换"))
                }
                GlassDialogButton(
                    onClick = {
                        confirmDeleteAccount = target
                        selectedAccount = null
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(tr("delete", "删除"), color = Color(0xFFE53935))
                }
            }
            GlassDialogButton(
                onClick = {
                    cookiesAccount = target
                    selectedAccount = null
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(tr("view_cookies", "查看Cookies"))
            }
            GlassDialogButton(
                onClick = { selectedAccount = null },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(tr("cancel", "取消"))
            }
        }
    }

    WindowDialog(
        show = confirmDeleteAccount != null,
        title = tr("delete_account_confirm", "删除该账号？"),
        summary = deleteDialogAccount?.let { "${it.nickname} · ${it.userId}" },
        onDismissRequest = { confirmDeleteAccount = null },
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassDialogButton({ confirmDeleteAccount = null }, Modifier.weight(1f)) {
                Text(tr("cancel", "取消"))
            }
            GlassDialogButton(
                onClick = {
                    deleteDialogAccount?.let { if (isQq) model.deleteQqCloudAccount(it.userId) else model.deleteCloudAccount(it.userId) }
                    confirmDeleteAccount = null
                },
                modifier = Modifier.weight(1f),
            ) {
                Text(tr("delete", "删除"), color = Color(0xFFE53935))
            }
        }
    }

    val rawCookie = cookiesDialogAccount?.cookie.orEmpty()
    val cookieLines = remember(rawCookie) { MultiAccountStateCodec.splitCookieLines(rawCookie) }
    AuraMochiSheet(
        show = cookiesAccount != null,
        onDismissRequest = { cookiesAccount = null },
        initiallyExpanded = true,
    ) {
        AuraMochiSheetScaffold(
            modifier = Modifier.fillMaxSize(),
            header = {
                val copyLabel = tr("copy_all", "全部复制")
                AuraMochiSheetHeader(
                    title = tr("cookies_title", "Cookies"),
                    onClose = { cookiesAccount = null },
                    onConfirm = null,
                    trailingActions = {
                        MochiBarIconButton(
                            enabled = rawCookie.isNotBlank(),
                            modifier = Modifier.semantics { contentDescription = copyLabel },
                            onClick = {
                                copyCookieText(context, "cookies", rawCookie)
                                Toast.makeText(context, tr("copied_all_cookies", "已复制全部 Cookies"), Toast.LENGTH_SHORT).show()
                            },
                        ) {
                            Image(
                                MiuixIcons.Symbol.Copy.toImageVector(), null, Modifier.size(22.dp),
                                colorFilter = ColorFilter.tint(LocalContentColor.current),
                            )
                        }
                    },
                )
            },
        ) {
            cookiesDialogAccount?.let { target ->
                MochiText(
                    "${target.nickname} · ${target.userId}",
                    style = MochiTheme.textStyles.titleMedium,
                )
            }
            if (cookieLines.isEmpty()) {
                MochiText(tr("no_cookies", "暂无 Cookies"), color = MochiTheme.colorScheme.onSurfaceVariant)
            } else {
                MochiText(
                    tr("long_press_copy_line", "长按任意一行可复制该条 Cookie"),
                    style = MochiTheme.textStyles.bodyMedium,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                )
                AuraSheetListCard(animateHeight = false) {
                    cookieLines.forEach { line ->
                        MochiText(
                            line,
                            modifier = Modifier.fillMaxWidth()
                                .combinedClickable(
                                    onClick = {},
                                    onLongClickLabel = tr("copy", "复制"),
                                    onLongClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        copyCookieText(context, "cookie", line)
                                        Toast.makeText(context, tr("copied_cookie_line", "已复制该行 Cookie"), Toast.LENGTH_SHORT).show()
                                    },
                                ).padding(horizontal = 16.dp, vertical = 12.dp),
                            style = MochiTheme.textStyles.bodyMedium,
                        )
                    }
                }
            }
        }
    }

    AuraInputSheet(
        show = showingAddPhone,
        title = tr("add_account", "添加账号"),
        onDismissRequest = { showingAddPhone = false },
        onConfirm = {
            model.login(phone, country, captcha) { showingAddPhone = false }
            captcha = ""
        },
        confirmEnabled = !model.cloudBusy && phone.length >= 5 && captcha.length >= 4 &&
            country.isNotBlank() && model.app.endpoint.isNotBlank(),
        confirmLabel = tr("login", "登录"),
    ) {
            MochiFormField(
                country,
                { country = it.filter(Char::isDigit).take(4) },
                label = tr("country_code", "国际区号"),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth(),
            )
            MochiFormField(
                phone,
                { phone = it.filter(Char::isDigit).take(20) },
                label = tr("phone", "手机号"),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth(),
            )
            MochiButton(
                onClick = { model.sendCaptcha(phone, country) },
                modifier = Modifier.fillMaxWidth(),
                enabled = model.smsRemaining == 0 && !model.cloudBusy && phone.length >= 5 && country.isNotBlank() && model.app.endpoint.isNotBlank(),
                style = MochiButtonStyle.Tonal,
            ) {
                MochiText(if (model.smsRemaining > 0) "${model.smsRemaining}s" else tr("send_captcha", "获取验证码"))
            }
            MochiFormField(
                captcha,
                { captcha = it.filter(Char::isDigit).take(8) },
                label = tr("captcha", "验证码"),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(),
            )
            if (model.cloudBusy) {
                MochiText(tr("connecting", "正在连接…"))
            }
    }
}

private fun copyCookieText(context: Context, label: String, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val clip = ClipData.newPlainText(label, text)
    clip.description.extras = PersistableBundle().apply {
        putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
    }
    manager.setPrimaryClip(clip)
}
