// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.playback

import android.content.Context
import android.content.pm.PackageManager
import android.os.IBinder
import android.util.Log
import btm.m.auraplayer.AuraApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

/**
 * Optional Shizuku-based temporary XMSF network block to bypass HyperOS focus/island
 * whitelist checks without Root (adapted from Shizuku-NoRoot-HyperIsland).
 *
 * Never required to post Super Island notifications; gracefully no-ops when unavailable
 * and guarantees XMSF network access is restored after the short window.
 */
internal object HyperIslandXmsfBypass {
    private const val TAG = "HyperIslandBypass"
    private const val XMSF_PACKAGE = "com.xiaomi.xmsf"
    private const val OEM_DENY_3_CHAIN = 9
    private const val FIREWALL_RULE_DEFAULT = 0
    private const val FIREWALL_RULE_DENY = 2
    private const val SHIZUKU_PERMISSION_REQUEST_CODE = 1729

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var pendingRestore: Job? = null

    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    fun hasShizukuBinder(): Boolean = runCatching {
        Shizuku.pingBinder() && !Shizuku.isPreV11()
    }.getOrDefault(false)

    fun isShizukuReady(): Boolean = runCatching {
        hasShizukuBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun isBypassCapable(context: Context): Boolean {
        if (isShizukuReady()) return true
        val app = context.applicationContext as? AuraApplication ?: return false
        return app.rearPrivilege.state.value.isAuthorized
    }

    fun requestShizukuPermission(): Boolean = runCatching {
        if (!hasShizukuBinder()) return false
        if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) return true
        Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE)
        true
    }.getOrDefault(false)

    fun xmsfUid(context: Context): Int? = runCatching {
        context.packageManager.getPackageUid(XMSF_PACKAGE, 0)
    }.getOrNull()

    /**
     * Briefly blocks XMSF network access right before posting a Super Island notification,
     * then automatically restores it after [durationMs].
     */
    suspend fun executeWithBypassWindow(
        context: Context,
        durationMs: Long,
        postAction: () -> Boolean,
    ): Boolean {
        val appContext = context.applicationContext
        val safeDuration = durationMs.coerceIn(100L, 500L)
        if (!isBypassCapable(appContext)) {
            return postAction()
        }

        val blocked = mutex.withLock {
            pendingRestore?.cancel()
            pendingRestore = null
            val ok = applyXmsfBlock(appContext, blocked = true)
            if (ok) {
                _active.value = true
                _lastError.value = null
            }
            ok
        }

        val posted = try {
            postAction()
        } finally {
            if (blocked) {
                scheduleRestore(appContext, safeDuration)
            }
        }
        return posted
    }

    fun restoreNow(context: Context) {
        val appContext = context.applicationContext
        pendingRestore?.cancel()
        pendingRestore = null
        scope.launch {
            mutex.withLock {
                if (_active.value || isBypassCapable(appContext)) {
                    runCatching { applyXmsfBlock(appContext, blocked = false) }
                }
                _active.value = false
            }
        }
    }

    private fun scheduleRestore(appContext: Context, delayMs: Long) {
        pendingRestore?.cancel()
        pendingRestore = scope.launch {
            try {
                delay(delayMs)
            } catch (_: CancellationException) {
                return@launch
            } finally {
                mutex.withLock {
                    runCatching { applyXmsfBlock(appContext, blocked = false) }
                    _active.value = false
                }
            }
        }
    }

    private suspend fun applyXmsfBlock(context: Context, blocked: Boolean): Boolean {
        // Primary fast path: direct ShizukuBinderWrapper on IConnectivityManager (identical to NoRootIsland).
        if (isShizukuReady()) {
            val binderResult = runCatching { applyViaConnectivityBinder(context, blocked) }
            if (binderResult.isSuccess) return true
            Log.w(TAG, "Direct connectivity binder failed, falling back to shell privilege", binderResult.exceptionOrNull())
        }

        // Fallback path: Aura's existing RearScreenPrivilegeManager (Shizuku UserService or Root).
        val app = context.applicationContext as? AuraApplication
        if (app != null && app.rearPrivilege.state.value.isAuthorized) {
            val cmd = if (blocked) {
                "cmd connectivity set-chain3-enabled true && cmd connectivity set-package-networking-enabled false $XMSF_PACKAGE"
            } else {
                "cmd connectivity set-package-networking-enabled true $XMSF_PACKAGE"
            }
            val result = runCatching { app.rearPrivilege.executeCommand(cmd) }.getOrNull()
            if (result?.isSuccess == true) {
                Log.i(TAG, "XMSF network ${if (blocked) "blocked" else "restored"} via shell privilege")
                return true
            }
            _lastError.value = result?.output?.ifBlank { null } ?: "Shell connectivity command failed"
            return false
        }

        _lastError.value = "Shizuku not authorized"
        return false
    }

    private fun applyViaConnectivityBinder(context: Context, blocked: Boolean) {
        val uid = xmsfUid(context) ?: error("Package not found: $XMSF_PACKAGE")
        val originalBinder = SystemServiceHelper.getSystemService(Context.CONNECTIVITY_SERVICE)
            ?: error("Connectivity service unavailable")
        val wrappedBinder: IBinder = ShizukuBinderWrapper(originalBinder)
        val stubClass = Class.forName("android.net.IConnectivityManager\$Stub")
        val asInterface = stubClass.getMethod("asInterface", IBinder::class.java)
        val service = asInterface.invoke(null, wrappedBinder)
            ?: error("IConnectivityManager.Stub.asInterface returned null")

        val ifaceClass = service.javaClass
        val setChainEnabled = ifaceClass.getMethod(
            "setFirewallChainEnabled",
            Int::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType,
        )
        val setUidRule = ifaceClass.getMethod(
            "setUidFirewallRule",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
        )

        if (blocked) {
            setChainEnabled.invoke(service, OEM_DENY_3_CHAIN, true)
            setUidRule.invoke(service, OEM_DENY_3_CHAIN, uid, FIREWALL_RULE_DENY)
            Log.i(TAG, "XMSF network blocked via Shizuku binder, uid=$uid")
        } else {
            setUidRule.invoke(service, OEM_DENY_3_CHAIN, uid, FIREWALL_RULE_DEFAULT)
            Log.i(TAG, "XMSF network restored via Shizuku binder, uid=$uid")
        }
    }
}
