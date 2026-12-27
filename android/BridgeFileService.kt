package com.phlox.tvwebbrowser.activity.main

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.json.JSONObject

/** Main-thread process owner. The service never retains a paused Activity. */
internal object BridgeRuntime {
    private data class Front(val owner: Activity, val foreground: () -> Boolean, val canNavigate: () -> Boolean,
        val mediaOnly: () -> Boolean, val navigate: (String) -> Unit,
        val execute: suspend (JSONObject) -> JSONObject, val afterAck: () -> Unit)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: BridgeSession? = null
    private var front: Front? = null
    private var localOwner: Activity? = null
    private var protectedDialog: android.app.Dialog? = null
    private var protectedDialogOwner: Activity? = null

    private fun localVisible(): Boolean = localOwner != null || protectedDialog != null
    fun readerAllowed(owner: Activity): Boolean = !localVisible() && !owner.isFinishing && !owner.isDestroyed
    private fun normalMode(): Boolean = !localVisible() && front?.foreground?.invoke() == true
    fun showProtected(owner: Activity, dialog: android.app.Dialog, dismissed: () -> Unit = {}) {
        check(protectedDialog == null)
        protectedDialog = dialog
        protectedDialogOwner = owner
        session(owner).cancelUi()
        dialog.setOnDismissListener {
            if (protectedDialog === dialog) {
                protectedDialog = null
                protectedDialogOwner = null
                reconcile(owner)
            }
            dismissed()
        }
        try { dialog.show(); reconcile(owner) }
        catch (e: Exception) {
            protectedDialog = null
            protectedDialogOwner = null
            reconcile(owner)
            throw e
        }
    }
    private fun canNavigate(): Boolean = !localVisible() && front?.canNavigate?.invoke() == true
    private fun mediaOnly(): Boolean = !localVisible() && front?.mediaOnly?.invoke() == true
    private var service: BridgeFileService? = null
    private var config: BridgeConfig? = null
    fun browserAiControlEnabled(): Boolean = config?.browserAiControl == true

    fun session(context: Context): BridgeSession =
        session ?: BridgeSession(context.applicationContext).also { session = it }

    private fun filesOnly(): Boolean = service != null &&
        config?.enabled == true && config?.backgroundFiles == true &&
        !com.phlox.tvwebbrowser.AppContext.kidsProfile

    private fun reconcile(context: Context) {
        val transport = session(context)
        val fresh = BridgeConfig.read(context)
        if (config != fresh) {
            transport.stop()
            config = fresh
        }
        if (fresh?.enabled != true || front == null && !localVisible() && !filesOnly()) {
            transport.stop()
            return
        }
        if (transport.running()) {
            transport.signalModeChanged()
            return
        }
        transport.start(scope,
            canNavigate = { canNavigate() },
            navigate = { url -> front?.takeIf { canNavigate() }?.navigate?.invoke(url)
                ?: error("browser_unavailable") },
            execute = { command ->
                val current = front
                if (current == null || (!normalMode() && !mediaOnly()))
                    JSONObject().put("error", "browser_unavailable")
                else current.execute(command)
            },
            afterAck = { front?.takeIf { canNavigate() }?.afterAck?.invoke() },
            mediaOnly = { mediaOnly() },
            filesOnly = { !localVisible() && front == null && filesOnly() },
            normalMode = { normalMode() },
            localBlocked = { localVisible() || (front != null && !normalMode() && !mediaOnly()) },
            showInstaller = { uri -> front?.takeIf { canNavigate() }?.let {
                BridgeFiles(it.owner).showInstaller(uri)
            } })
    }

    fun attach(owner: Activity, foreground: () -> Boolean, canNavigate: () -> Boolean, navigate: (String) -> Unit,
               execute: suspend (JSONObject) -> JSONObject, afterAck: () -> Unit,
               mediaOnly: () -> Boolean) {
        if (front?.owner !== owner) session(owner).cancelUi()
        // A resumed main Activity cannot share foreground ownership with a finishing local Activity.
        if (owner.hasWindowFocus() || localOwner?.let { it.isFinishing || it.isDestroyed } == true) localOwner = null
        front = Front(owner, foreground, canNavigate, mediaOnly, navigate, execute, afterAck)
        configurationChanged(owner)
    }

    fun mainFocused(owner: Activity) {
        if (front?.owner !== owner || !owner.hasWindowFocus()) return
        // The actual focused main window is proof a separate local Activity no longer owns the screen.
        if (localOwner != null) {
            localOwner = null
            reconcile(owner)
        } else session(owner).signalModeChanged()
    }

    fun detach(owner: Activity) {
        if (front?.owner !== owner) return
        front = null
        if (protectedDialogOwner === owner) {
            val dialog = protectedDialog
            protectedDialog = null
            protectedDialogOwner = null
            dialog?.dismiss()
        }
        session(owner).cancelUi()
        reconcile(owner)
    }

    // Explicit ownership only while a protected local Activity is resumed.
    fun localResumed(owner: Activity) {
        if (owner.isFinishing || com.phlox.tvwebbrowser.AppContext.kidsProfile) return
        localOwner = owner
        session(owner).cancelUi()
        reconcile(owner)
    }

    fun localPaused(owner: Activity) {
        if (localOwner !== owner) return
        localOwner = null
        reconcile(owner)
    }

    fun configurationChanged(context: Context) {
        reconcile(context)
        val cfg = config
        val intent = Intent(context, BridgeFileService::class.java)
        if (cfg?.enabled == true && cfg.backgroundFiles &&
            !com.phlox.tvwebbrowser.AppContext.kidsProfile) {
            if (service == null) {
                // Called from a visible Activity, never from a receiver or remote command.
                runCatching { context.startForegroundService(intent) }
                    .onFailure { android.util.Log.w("TVBridge", "Background service start refused") }
            }
        } else context.stopService(intent)
    }

    fun serviceStarted(owner: BridgeFileService): Boolean {
        val cfg = BridgeConfig.read(owner)
        if (cfg?.enabled != true || !cfg.backgroundFiles ||
            com.phlox.tvwebbrowser.AppContext.kidsProfile) return false
        service = owner
        reconcile(owner)
        return true
    }
    fun serviceStopped(owner: BridgeFileService) {
        if (service !== owner) return
        service = null
        reconcile(owner)
    }
    fun disableBackground(context: Context) {
        BridgeConfig.read(context)?.let { BridgeConfig.save(context, it.copy(backgroundFiles = false)) }
        reconcile(context)
    }
}

/** Shared lifecycle for protected local Bridge screens; no remote actions while resumed. */
open class BridgeLocalActivity : Activity() {
    override fun onResume() {
        super.onResume()
        BridgeRuntime.localResumed(this)
    }
    override fun onPause() {
        BridgeRuntime.localPaused(this)
        super.onPause()
    }
    override fun onDestroy() {
        BridgeRuntime.localPaused(this)
        super.onDestroy()
    }
}

/** Opt-in, non-exported file receiver. Never starts UI or restarts after process death. */
class BridgeFileService : Service() {
    companion object {
        private const val CHANNEL = "tv_bridge_file_delivery"
        private const val NOTIFICATION = 8701
        private const val STOP = "tvbridge.stop_background"
    }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            BridgeRuntime.disableBackground(this)
            stopSelf()
            return START_NOT_STICKY
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL,
            "TV Bridge – odbiór plików", NotificationManager.IMPORTANCE_LOW))
        val stopIntent = PendingIntent.getService(this, 0,
            Intent(this, BridgeFileService::class.java).setAction(STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("TV Bridge: odbieranie plików")
            .setContentText("Połączenie w tle; nie steruje ekranem")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "Wyłącz", stopIntent).build())
            .build()
        try { startForeground(NOTIFICATION, notification) }
        catch (_: Exception) { stopSelf(); return START_NOT_STICKY }
        if (!BridgeRuntime.serviceStarted(this)) stopSelf()
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        BridgeRuntime.serviceStopped(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
    // Android 15+ may limit dataSync duration; no automatic restart.
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }
}
