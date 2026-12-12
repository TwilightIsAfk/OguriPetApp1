package com.oguripet
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.*
import java.io.File

class MainActivity : Activity() {
  private lateinit var box: LinearLayout
  private lateinit var status: TextView

  override fun onCreate(b: Bundle?) { super.onCreate(b); build() }

  private fun label(s: String) = TextView(this).apply { text = s; textSize = 15f; setPadding(0, 24, 0, 8) }.also { box.addView(it) }
  private fun button(s: String, f: () -> Unit) = box.addView(Button(this).apply { text = s; setOnClickListener { f() } })
  private fun toggle(s: String, key: String, def: Boolean, f: (Boolean) -> Unit = {}) = box.addView(Switch(this).apply {
    text = s; isChecked = prefs.getBoolean(key, def)
    setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean(key, v).apply(); f(v) }
  })
  private fun slider(s: String, key: String, def: Int, lo: Int, hi: Int) {
    label(s)
    box.addView(SeekBar(this).apply {
      min = lo; max = hi; progress = prefs.getInt(key, def)
      setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(x: SeekBar, v: Int, u: Boolean) { prefs.edit().putInt(key, v).apply() }
        override fun onStartTrackingTouch(x: SeekBar) {}
        override fun onStopTrackingTouch(x: SeekBar) {}
      })
    })
  }
  private fun build() {
    box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 24, 40, 40) }
    setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(box) })
    label("OguriPet · " + t("personalidade", "personality") + ": 自由")
    button(t("Mostrar Oguri flutuante", "Show floating Oguri")) {
      if (!Settings.canDrawOverlays(this)) startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
      else {
        requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 3)
        startForegroundService(Intent(this, OverlayService::class.java))
      }
    }
    button(t("Conversar / ver histórico", "Chat / view history")) { startActivity(Intent(this, ChatActivity::class.java)) }
    button("Idioma / Language: " + lang.uppercase()) { prefs.edit().putString("lang", if (lang == "pt") "en" else "pt").apply(); build() }
    button(t("Selecionar modelo GGUF", "Select GGUF model")) {
      startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE), 1)
    }
    status = label(t("Modelo: ", "Model: ") + (prefs.getString("name", null) ?: t("Qwen3-1.7B (incluído)", "Qwen3-1.7B (bundled)")))
    button(t("Carregar e ver informações do modelo", "Load and show model info")) {
      status.text = t("Carregando…", "Loading…")
      Llm.worker.execute {
        if (!Llm.loaded) Llm.loaded = ensureModel() && Llm.load(modelFile.path.toByteArray())
        val s = if (Llm.loaded) String(Llm.info()) + " | ${modelFile.length() / 1048576} MB" else t("Não foi possível carregar", "Could not load")
        runOnUiThread { status.text = s }
      }
    }
    slider(t("Volume da voz", "Voice volume"), "volume", 80, 0, 100)
    slider(t("Velocidade da voz", "Voice speed"), "rate", 100, 50, 200)
    toggle(t("Microfone", "Microphone"), "mic", false) { if (it) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 4) }
    toggle(t("Análise de tela (texto de um print que você escolher)", "Screen analysis (text from a screenshot you pick)"), "screen", false)
    toggle(t("Usar memória persistente", "Use persistent memory"), "memOn", true)
    val memory = EditText(this).apply { setText(prefs.getString("memory", "")); minLines = 3 }
    box.addView(memory)
    button(t("Salvar memória", "Save memory")) { prefs.edit().putString("memory", memory.text.toString()).apply() }
    button(t("Apagar histórico", "Clear history")) {
      android.app.AlertDialog.Builder(this).setMessage(t("Apagar todo o histórico?", "Delete all history?"))
        .setPositiveButton("OK") { _, _ -> History.clear(this) }.setNegativeButton(android.R.string.cancel, null).show()
    }
  }
  override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
    if (code == 4 && r.firstOrNull() != PackageManager.PERMISSION_GRANTED) { prefs.edit().putBoolean("mic", false).apply(); build() }
  }
  override fun onActivityResult(code: Int, result: Int, data: Intent?) {
    val uri = data?.data ?: return
    if (code != 1 || result != RESULT_OK) return
    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    var name = "model.gguf"; var size = 0L
    contentResolver.query(uri, null, null, null, null)?.use {
      if (it.moveToFirst()) {
        name = it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
        size = it.getLong(it.getColumnIndexOrThrow(OpenableColumns.SIZE))
      }
    }
    if (size > filesDir.usableSpace) { status.text = t("Espaço insuficiente", "Not enough space"); return }
    status.text = t("Copiando o modelo, não feche o app…", "Copying the model, keep the app open…")
    val app = applicationContext
    Llm.worker.execute {
      val tmp = File(app.filesDir, "model.tmp")
      val ok = runCatching {
        app.contentResolver.openInputStream(uri)!!.use { i -> tmp.outputStream().use { i.copyTo(it, 1 shl 20) } }
        val magic = ByteArray(4); tmp.inputStream().use { it.read(magic) }
        check(String(magic) == "GGUF")
        check(tmp.renameTo(app.modelFile))
      }.isSuccess
      if (ok) { app.prefs.edit().putString("name", name).putString("uri", uri.toString()).apply(); Llm.loaded = false } else tmp.delete()
      runOnUiThread { status.text = if (ok) "OK: $name" else t("Arquivo inválido ou erro na cópia", "Invalid file or copy error") }
    }
  }
}
