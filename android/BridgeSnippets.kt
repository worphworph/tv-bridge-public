package com.phlox.tvwebbrowser.activity.main

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.util.AtomicFile
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Explicit non-secret text library; never watches the system clipboard. */
internal class BridgeSnippets(context: Context) {
    companion object {
        private val lock = Any()
        const val MAX_TEXT = 6000
        private const val MAX_ITEMS = 50
        private const val MAX_BYTES = 262144
    }
    private val file = AtomicFile(File(context.noBackupFilesDir, "tv-bridge-snippets-v1.json"))
    private fun load(): JSONObject {
        val bytes = try { file.readFully() } catch (e: java.io.FileNotFoundException) {
            if (file.baseFile.exists()) throw e
            return JSONObject()
        }
        require(bytes.size <= MAX_BYTES)
        return JSONObject(String(bytes, Charsets.UTF_8))
    }
    private fun store(data: JSONObject) {
        val bytes = data.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_BYTES) { "snippet_storage_limit" }
        val stream = file.startWrite()
        try { stream.write(bytes); file.finishWrite(stream) }
        catch (e: Exception) { file.failWrite(stream); throw e }
    }
    private fun metadata(id: String, row: JSONObject) = JSONObject()
        .put("id", id).put("name", row.getString("name")).put("revision", row.getInt("revision"))
        .put("chars", row.getString("text").length)
    private fun validId(id: String) = id.matches(Regex("[a-f0-9]{32}"))
    private fun existing(data: JSONObject, id: String, revision: Int? = null): JSONObject {
        require(validId(id))
        val row = data.optJSONObject(id) ?: error("snippet_not_found")
        require(revision == null || row.getInt("revision") == revision) { "snippet_changed" }
        return row
    }
    suspend fun list(query: String, offset: Int, limit: Int): JSONObject = withContext(Dispatchers.IO) {
        require(query.length <= 80 && offset >= 0 && limit in 1..10)
        synchronized(lock) {
            val data = load()
            val rows = data.keys().asSequence().map { metadata(it, data.getJSONObject(it)) }
                .filter { it.getString("name").contains(query.trim(), ignoreCase = true) }
                .sortedBy { it.getString("name").lowercase() }.toList()
            JSONObject().put("items", JSONArray(rows.drop(offset).take(limit))).put("total", rows.size)
        }
    }
    suspend fun read(id: String, revision: Int? = null): JSONObject = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val row = existing(load(), id, revision)
            metadata(id, row).put("text", row.getString("text"))
        }
    }
    suspend fun save(name: String, text: String, id: String? = null, revision: Int? = null): JSONObject = withContext(Dispatchers.IO) {
        require(name.isNotBlank() && name == name.trim() && name.length <= 80 && name.none { it.code < 32 || it.code == 127 })
        require(text.isNotEmpty() && text.length <= MAX_TEXT && !text.contains('\u0000')) { "snippet_text_limit" }
        require((id == null) == (revision == null))
        synchronized(lock) {
            val data = load()
            val old = id?.let { existing(data, it, revision) }
            require(old != null || data.length() < MAX_ITEMS) { "snippet_count_limit" }
            require(data.keys().asSequence().none { it != id && data.getJSONObject(it).getString("name").equals(name, ignoreCase = true) }) { "snippet_name_exists" }
            val key = id ?: UUID.randomUUID().toString().replace("-", "")
            val next = (old?.getInt("revision") ?: 0) + 1
            require(next > 0)
            val row = JSONObject().put("name", name).put("text", text).put("revision", next)
            data.put(key, row); store(data)
            metadata(key, row)
        }
    }
    suspend fun delete(id: String, revision: Int): Unit = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val data = load()
            existing(data, id, revision)
            data.remove(id); store(data)
        }
    }
}

/** Local management for ordinary text only; credential storage is separate. */
class BridgeSnippetsActivity : BridgeLocalActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var library: BridgeSnippets
    private lateinit var panel: LinearLayout
    private lateinit var results: LinearLayout
    private lateinit var search: EditText
    private var offset = 0
    private var generation = 0
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (com.phlox.tvwebbrowser.AppContext.kidsProfile) { finish(); return }
        library = BridgeSnippets(this)
        panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48,32,48,32) }
        val scroll = ScrollView(this).apply { addView(panel, ViewGroup.LayoutParams(-1,-2)) }
        panel.addView(TextView(this).apply { text = "TV Bridge — Schowek"; textSize = 24f })
        panel.addView(TextView(this).apply { text = "Zapisuj zwykłe teksty, nie hasła ani klucze API." })
        search = EditText(this).apply { hint = "Szukaj po nazwie"; setSingleLine(true); isSaveEnabled = false }
        panel.addView(search)
        panel.addView(Button(this).apply { text = "Szukaj"; setOnClickListener { offset = 0; refresh() } })
        panel.addView(Button(this).apply { text = "Dodaj tekst"; setOnClickListener { edit(null) } })
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(results)
        setContentView(scroll)
        refresh()
    }
    private fun message(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun refresh() {
        val current = ++generation
        val query = search.text.toString().take(80)
        scope.launch {
            try {
                val page = library.list(query, offset, 10)
                if (current != generation || isFinishing) return@launch
                results.removeAllViews()
                val rows = page.getJSONArray("items")
                if (rows.length() == 0) results.addView(TextView(this@BridgeSnippetsActivity).apply { text = "Brak tekstów" })
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    results.addView(Button(this@BridgeSnippetsActivity).apply {
                        text = row.getString("name") + " (" + row.getInt("chars") + " znaków)"
                        setOnClickListener {
                            scope.launch {
                                try { edit(library.read(row.getString("id"), row.getInt("revision"))) }
                                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (_: Exception) { message("Tekst zmienił się lub jest niedostępny"); refresh() }
                            }
                        }
                    })
                }
                if (offset > 0) results.addView(Button(this@BridgeSnippetsActivity).apply { text = "Poprzednia strona"; setOnClickListener { offset = (offset-10).coerceAtLeast(0); refresh() } })
                if (offset + 10 < page.getInt("total")) results.addView(Button(this@BridgeSnippetsActivity).apply { text = "Następna strona"; setOnClickListener { offset += 10; refresh() } })
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { message("Nie udało się odczytać schowka") }
        }
    }
    private fun edit(row: JSONObject?) {
        val id = row?.getString("id")
        val revision = row?.getInt("revision")
        lateinit var dialog: AlertDialog
        val fields = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24,8,24,8) }
        val name = EditText(this).apply { hint = "Nazwa"; setSingleLine(true); setText(row?.getString("name").orEmpty()); isSaveEnabled = false }
        val body = EditText(this).apply { hint = "Tekst"; minLines = 3; maxLines = 8; setText(row?.getString("text").orEmpty()); isSaveEnabled = false; inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE }
        fields.addView(name); fields.addView(body)
        if (row != null) {
            fields.addView(Button(this).apply {
                text = "Kopiuj zapisany tekst"
                setOnClickListener {
                    (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(row.getString("name"), row.getString("text")))
                    message("Skopiowano")
                }
            })
            fields.addView(Button(this).apply {
                text = "Usuń zapisany tekst"
                setOnClickListener {
                    AlertDialog.Builder(this@BridgeSnippetsActivity).setMessage("Usunąć ten tekst?")
                        .setNegativeButton("Anuluj", null).setPositiveButton("Usuń") { _, _ ->
                            scope.launch {
                                try { library.delete(requireNotNull(id), requireNotNull(revision)); dialog.dismiss(); message("Usunięto"); offset = 0; refresh() }
                                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (_: Exception) { message("Nie udało się usunąć"); refresh() }
                            }
                        }.show()
                }
            })
        }
        dialog = AlertDialog.Builder(this).setTitle(if (row == null) "Dodaj tekst" else "Edytuj tekst")
            .setView(ScrollView(this).apply { addView(fields) }).setNegativeButton("Anuluj", null)
            .setPositiveButton("Zapisz", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val n = name.text.toString().trim(); val t = body.text.toString()
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                scope.launch {
                    try { library.save(n, t, id, revision); dialog.dismiss(); offset = 0; refresh() }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { message("Nie zapisano: sprawdź nazwę, limit tekstu lub odśwież listę"); dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true }
                }
            }
        }
        dialog.show()
    }
}
