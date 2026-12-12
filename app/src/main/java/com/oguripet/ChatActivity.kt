package com.oguripet
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.*
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.Locale

class ChatActivity : Activity() {
  private lateinit var log: TextView
  private lateinit var input: EditText
  private lateinit var face: ImageView
  private lateinit var tts: TextToSpeech
  private var stt: SpeechRecognizer? = null
  private var voiceOk = false
  private var screen: String? = null
  private var busy = false

  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true; setPadding(32, 16, 32, 16) }
    face = ImageView(this).apply { chibi(false) }
    log = TextView(this).apply { textSize = 16f; setTextIsSelectable(true) }
    input = EditText(this).apply { hint = t("Mensagem (/lembrar para memorizar)", "Message (/remember to memorize)") }
    val bar = LinearLayout(this)
    fun button(label: String, f: () -> Unit) = bar.addView(Button(this).apply { text = label; setOnClickListener { f() } }, LinearLayout.LayoutParams(0, -2, 1f))
    button(t("Enviar", "Send")) { send() }
    button(t("Falar", "Speak")) { listen() }
    button(t("Ler print", "Read shot")) { pick() }
    button(t("Ajustes", "Settings")) { startActivity(Intent(this, MainActivity::class.java)) }
    root.addView(face, -1, 320)
    root.addView(ScrollView(this).apply { addView(log) }, LinearLayout.LayoutParams(-1, 0, 1f))
    root.addView(input); root.addView(bar); setContentView(root)
    tts = TextToSpeech(this) { s ->
      if (s != TextToSpeech.SUCCESS) return@TextToSpeech
      val offline = tts.voices?.firstOrNull { it.locale.language == "ja" && !it.isNetworkConnectionRequired }
      if (offline != null) { tts.voice = offline; voiceOk = true }
      tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
        override fun onStart(id: String?) = talking(true)
        override fun onDone(id: String?) = talking(false)
        @Deprecated("Deprecated in Java") override fun onError(id: String?) = talking(false)
        override fun onStop(id: String?, interrupted: Boolean) = talking(false)
      })
    }
    render()
  }
  override fun onResume() { super.onResume(); render() }
  private fun talking(on: Boolean) = runOnUiThread { face.chibi(on); OverlayService.pet?.chibi(on) }
  private fun render() {
    val h = History.all(this)
    log.text = (0 until h.length()).joinToString("\n\n") {
      val m = h.getJSONObject(it); (if (m.getString("r") == "user") t("Você: ", "You: ") else "Oguri: ") + m.getString("t")
    }
    (log.parent as? ScrollView)?.let { s -> s.post { s.fullScroll(ScrollView.FOCUS_DOWN) } }
  }
  private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
  private fun send() {
    val q = input.text.toString().trim()
    if (q.isEmpty() || busy) return
    if (q.startsWith("/lembrar ") || q.startsWith("/remember ")) {
      prefs.edit().putString("memory", prefs.getString("memory", "") + q.substringAfter(' ') + "\n").apply()
      input.setText(""); toast(t("Memorizado", "Remembered")); return
    }
    busy = true; input.setText(""); History.add(this, "user", q); render()
    log.append("\n\n" + t("Oguri está pensando…", "Oguri is thinking…"))
    val app = applicationContext; val shot = screen; screen = null
    Llm.worker.execute {
      val r = Llm.reply(app, shot)
      if (r != null) History.add(app, "assistant", r.first)
      runOnUiThread {
        busy = false
        if (isDestroyed) return@runOnUiThread
        render()
        if (r == null) toast(t("Falhou. Confira o modelo em Ajustes ou envie uma mensagem menor.", "Failed. Check the model in Settings or send a shorter message."))
        else speak(r.second)
      }
    }
  }
  private fun speak(ja: String) {
    if (ja.isEmpty()) return
    if (!voiceOk) return toast(t("Instale a voz japonesa offline no Android.", "Install the offline Japanese voice in Android."))
    tts.setSpeechRate(prefs.getInt("rate", 100) / 100f)
    val p = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, prefs.getInt("volume", 80) / 100f) }
    tts.speak(ja, TextToSpeech.QUEUE_FLUSH, p, "r")
  }
  private fun listen() {
    if (!prefs.getBoolean("mic", false) || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
      return toast(t("Ative o microfone em Ajustes.", "Enable the microphone in Settings."))
    if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(this))
      return toast(t("Este aparelho não tem reconhecimento de voz offline.", "No offline speech recognition on this device."))
    tts.stop(); stt?.destroy()
    stt = SpeechRecognizer.createOnDeviceSpeechRecognizer(this).apply {
      setRecognitionListener(object : RecognitionListener {
        override fun onResults(r: Bundle) { r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { input.setText(it); send() } }
        override fun onError(e: Int) = toast(t("Erro de voz $e (baixe o idioma offline)", "Voice error $e (download the offline language)"))
        override fun onReadyForSpeech(p: Bundle?) = toast(t("Ouvindo…", "Listening…"))
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(v: Float) {}
        override fun onBufferReceived(b: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onPartialResults(p: Bundle?) {}
        override fun onEvent(t: Int, p: Bundle?) {}
      })
      startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (lang == "pt") "pt-BR" else Locale.US.toLanguageTag()))
    }
  }
  private fun pick() {
    if (!prefs.getBoolean("screen", false)) return toast(t("Ative a análise de tela em Ajustes.", "Enable screen analysis in Settings."))
    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), 2)
  }
  override fun onActivityResult(code: Int, result: Int, data: Intent?) {
    val uri = data?.data ?: return
    if (code != 2 || result != RESULT_OK) return
    TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(InputImage.fromFilePath(this, uri))
      .addOnSuccessListener { screen = it.text; toast(t("Texto lido. Agora faça sua pergunta.", "Text read. Now ask your question.")) }
      .addOnFailureListener { toast("OCR: ${it.message}") }
  }
  override fun onDestroy() { stt?.destroy(); tts.shutdown(); talking(false); super.onDestroy() }
}
