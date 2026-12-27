package com.phlox.tvwebbrowser.activity.main

import android.app.Activity
import android.content.Context
import android.os.Bundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import android.text.InputType
import android.util.AtomicFile
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.net.URI

internal data class BridgeConfig(val endpoint: String, val token: String, val enabled: Boolean, val backgroundFiles: Boolean = false, val browserAiControl: Boolean = false) {
    companion object {
        private fun file(c: Context) = AtomicFile(File(c.noBackupFilesDir, "tv-bridge.json"))
        fun read(c: Context): BridgeConfig? = runCatching {
            val j = JSONObject(String(file(c).readFully(), Charsets.UTF_8))
            val saved = BridgeConfig(j.getString("endpoint"), j.getString("token"), j.getBoolean("enabled"), j.optBoolean("background_files", false), j.optBoolean("browser_ai_control", false)).also { require(valid(it.endpoint, it.token)) }
            // Only a signed build explicitly configured for the verified new relay may migrate
            // the matching factory credential. Preserve custom endpoints/tokens and disabled state.
            if (BridgeDefaults.endpoint != BridgeDefaults.legacyEndpoint &&
                saved.endpoint.trimEnd('/') == BridgeDefaults.legacyEndpoint &&
                j.optString("migration_target") != BridgeDefaults.endpoint &&
                BridgeDefaults.token.isNotEmpty() && saved.token == BridgeDefaults.token) {
                saved.copy(endpoint = BridgeDefaults.endpoint).also { save(c, it) }
            } else saved
        }.getOrNull()
        fun valid(endpoint: String, token: String): Boolean = runCatching {
            val u = URI(endpoint)
            u.scheme == "https" && !u.host.isNullOrBlank() && u.userInfo == null && u.query == null && u.fragment == null && (u.path.isNullOrEmpty() || u.path == "/") && token.matches(Regex("[A-Za-z0-9_-]{32,128}"))
        }.getOrDefault(false)
        fun save(c: Context, value: BridgeConfig) {
            require(valid(value.endpoint, value.token))
            val f = file(c)
            val out = f.startWrite()
            try {
                out.write(JSONObject().put("endpoint", value.endpoint.trimEnd('/')).put("token", value.token).put("enabled", value.enabled).put("background_files", value.backgroundFiles).put("browser_ai_control", value.browserAiControl).put("migration_target", BridgeDefaults.endpoint).toString().toByteArray(Charsets.UTF_8))
                f.finishWrite(out)
            } catch (e: Exception) { f.failWrite(out); throw e }
        }
        fun clear(c: Context) { file(c).delete() }
    }
}

/** Local-only setup screen. No intent extras or deep links can set credentials. */
class BridgeSetupActivity : BridgeLocalActivity() {
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    override fun onDestroy() { uiScope.cancel(); super.onDestroy() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val old = BridgeConfig.read(this)
        val preset = BridgeDefaults.token.isNotEmpty()
        val initialEndpoint = old?.endpoint ?: BridgeDefaults.endpoint
        val initialToken = old?.token ?: BridgeDefaults.token
        val scroll = ScrollView(this)
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48,32,48,32) }
        scroll.addView(panel, ViewGroup.LayoutParams(-1,-2))
        panel.addView(TextView(this).apply { text = "TV Bridge — konfiguracja"; textSize = 24f })
        panel.addView(TextView(this).apply { text = "Zdalne otwieranie stron działa tylko w aktywnej przeglądarce, w głównym profilu. Użyj własnego serwera HTTPS."; textSize = 16f })
        val endpoint = EditText(this).apply { hint = "https://twoj-serwer.example"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI; setSingleLine(true); setText(initialEndpoint) }
        val token = EditText(this).apply { hint = "Token urządzenia"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; setSingleLine(true); setText(initialToken); isSaveEnabled = false }
        val enabled = CheckBox(this).apply { text = "Włącz zdalne otwieranie stron"; isChecked = old?.enabled ?: preset }
        val aiControl = CheckBox(this).apply { text = "Browser AI Control (eksperymentalne)"; isChecked = old?.browserAiControl ?: false }
        val background = CheckBox(this).apply { text = "Odbieraj pliki również w tle"; isChecked = old?.backgroundFiles ?: false }
        panel.addView(endpoint); panel.addView(token); panel.addView(enabled); panel.addView(aiControl); panel.addView(background)
        panel.addView(TextView(this).apply { text = "Tryb w tle odbiera pliki bez otwierania przeglądarki. Sterowanie stronami wymaga aktywnego okna. System może zakończyć usługę." })
        fun currentConfig() = BridgeConfig(endpoint.text.toString().trim().trimEnd('/'), token.text.toString().trim(), enabled.isChecked, background.isChecked && enabled.isChecked, aiControl.isChecked && enabled.isChecked)
        val live = TextView(this).apply { text = BridgeSession.liveStatus(); textSize = 16f }
        panel.addView(live)
        uiScope.launch {
            while (true) {
                live.text = BridgeSession.liveStatus()
                kotlinx.coroutines.delay(1000)
            }
        }
        val status = TextView(this).apply { text = "Test dostępności serwera: jeszcze niewykonany"; textSize = 16f }
        panel.addView(status)
        panel.addView(Button(this).apply {
            text = "Test połączenia"
            setOnClickListener {
                val cfg = currentConfig()
                if (!BridgeConfig.valid(cfg.endpoint, cfg.token)) {
                    status.text = "Niepoprawny adres HTTPS lub token"; return@setOnClickListener
                }
                isEnabled = false
                status.text = "Sprawdzanie połączenia..."
                uiScope.launch {
                    status.text = BridgeSession(this@BridgeSetupActivity).test(cfg)
                    isEnabled = true
                }
            }
        })
        panel.addView(Button(this).apply { text = "Zapisz"; setOnClickListener {
            val cfg = currentConfig()
            if (!BridgeConfig.valid(cfg.endpoint,cfg.token)) Toast.makeText(this@BridgeSetupActivity,"Niepoprawny adres HTTPS lub token",Toast.LENGTH_LONG).show()
            else runCatching { BridgeConfig.save(this@BridgeSetupActivity,cfg) }.onSuccess { BridgeRuntime.configurationChanged(this@BridgeSetupActivity); finish() }.onFailure { Toast.makeText(this@BridgeSetupActivity,"Nie udało się zapisać",Toast.LENGTH_LONG).show() }
        } })
        panel.addView(Button(this).apply { text = "Rozłącz i usuń token"; setOnClickListener { BridgeConfig.clear(this@BridgeSetupActivity); BridgeRuntime.configurationChanged(this@BridgeSetupActivity); finish() } })
        panel.addView(Button(this).apply {
            text = "Schowek — zapisane teksty"
            setOnClickListener {
                if (!com.phlox.tvwebbrowser.AppContext.kidsProfile)
                    startActivity(android.content.Intent(this@BridgeSetupActivity, BridgeSnippetsActivity::class.java))
            }
        })
        panel.addView(Button(this).apply {
            text = "Lektor — testuj głosy"
            setOnClickListener {
                if (!com.phlox.tvwebbrowser.AppContext.kidsProfile)
                    startActivity(android.content.Intent(this@BridgeSetupActivity, BridgeTtsActivity::class.java))
            }
        })
        panel.addView(Button(this).apply {
            text = "Sejf — hasła i klucze API (lokalny)"
            setOnClickListener {
                if (!com.phlox.tvwebbrowser.AppContext.kidsProfile)
                    startActivity(android.content.Intent(this@BridgeSetupActivity, BridgeVaultActivity::class.java))
            }
        })
        setContentView(scroll)
    }
}
