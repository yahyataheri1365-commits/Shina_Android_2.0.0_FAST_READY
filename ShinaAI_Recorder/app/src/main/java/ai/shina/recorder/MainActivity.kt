package ai.shina.recorder

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var recorder: MediaRecorder? = null
    private var speech: SpeechRecognizer? = null
    private var activeFile: File? = null
    private val stamp get() = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ShinaRecorderScreen() }
    }

    private fun startRecording(): String {
        val dir = File(filesDir, "recordings").apply { mkdirs() }
        val file = File(dir, "ShinaAI_$stamp.m4a")
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioEncodingBitRate(128000)
        r.setAudioSamplingRate(44100)
        r.setOutputFile(file.absolutePath)
        r.prepare()
        r.start()
        recorder = r
        activeFile = file
        return file.name
    }

    private fun stopRecording(): String {
        val r = recorder ?: return "ضبط فعالی وجود ندارد."
        return try {
            r.stop()
            activeFile?.name ?: "فایل ضبط شد"
        } catch (_: Exception) {
            activeFile?.delete()
            "ضبط کامل نشد؛ دوباره تلاش کنید."
        } finally {
            r.release()
            recorder = null
            activeFile = null
        }
    }

    private fun startPersianSpeech(onResult: (String) -> Unit, onError: (String) -> Unit) {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            onError("سرویس تشخیص گفتار روی این دستگاه در دسترس نیست.")
            return
        }
        speech?.destroy()
        speech = SpeechRecognizer.createSpeechRecognizer(this).also { recognizer ->
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    onResult(text.ifBlank { "متنی تشخیص داده نشد." })
                    recognizer.destroy()
                    speech = null
                }
                override fun onError(error: Int) { onError("تشخیص گفتار ناموفق بود (کد $error)."); recognizer.destroy(); speech = null }
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "صحبت کنید")
            }
            recognizer.startListening(intent)
        }
    }

    private fun writePdf(uri: android.net.Uri, text: String) {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        val paint = Paint().apply { textSize = 16f; isAntiAlias = true }
        val lines = text.lines().flatMap { line ->
            if (line.length <= 52) listOf(line) else line.chunked(52)
        }
        var y = 55f
        for (line in lines) {
            if (y > 800f) break
            page.canvas.drawText(line, 550f - paint.measureText(line), y, paint)
            y += 26f
        }
        doc.finishPage(page)
        try { contentResolver.openOutputStream(uri)?.use { doc.writeTo(it) } }
        finally { doc.close() }
    }

    @Composable
    private fun ShinaRecorderScreen() {
        var recording by remember { mutableStateOf(false) }
        var status by remember { mutableStateOf("آماده") }
        var transcript by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                try { status = "در حال ضبط: ${startRecording()}"; recording = true }
                catch (e: Exception) { status = "شروع ضبط ناموفق بود: ${e.localizedMessage}" }
            } else status = "اجازه دسترسی به میکروفون داده نشد."
        }
        val speechPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                busy = true
                startPersianSpeech({ transcript = if (transcript.isBlank()) it else "$transcript\\n$it"; busy = false; status = "تبدیل گفتار انجام شد." },
                    { status = it; busy = false })
            } else status = "اجازه دسترسی به میکروفون داده نشد."
        }
        val pdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
            if (uri != null) try { writePdf(uri, transcript); status = "PDF ذخیره شد." }
            catch (e: Exception) { status = "ذخیره PDF ناموفق بود: ${e.localizedMessage}" }
        }
        MaterialTheme(colorScheme = darkColorScheme(
            primary = Color(0xFF55D6C2),
            onPrimary = Color(0xFF06201E),
            secondary = Color(0xFF8DAAFF),
            background = Color(0xFF071426),
            surface = Color(0xFF12243A),
            onSurface = Color(0xFFEAF3FF),
            onBackground = Color(0xFFEAF3FF)
        )) {
            Surface(Modifier.fillMaxSize(), color = Color(0xFF071426)) {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(listOf(Color(0xFF102B46), Color(0xFF071426), Color(0xFF101A35)))
                    )
                ) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Surface(shape = RoundedCornerShape(18.dp), color = Color(0xFF174B5B)) {
                            Icon(Icons.Default.GraphicEq, contentDescription = "Shina AI audio", tint = Color(0xFF65E6D0), modifier = Modifier.padding(12.dp).size(34.dp))
                        }
                        Column {
                            Text("Shina AI", style = MaterialTheme.typography.headlineLarge, color = Color(0xFFF2F7FF))
                            Text("ضبط صدا و تبدیل گفتار فارسی", style = MaterialTheme.typography.bodyMedium, color = Color(0xFFB7C9DD))
                        }
                    }
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(if (recording) "ضبط در حال انجام است" else "ضبط صدا", style = MaterialTheme.typography.titleLarge)
                            Button(onClick = {
                                if (!recording) {
                                    if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                        try { status = "در حال ضبط: ${startRecording()}"; recording = true }
                                        catch (e: Exception) { status = "خطا در شروع ضبط: ${e.localizedMessage}" }
                                    } else permission.launch(Manifest.permission.RECORD_AUDIO)
                                } else { status = "ذخیره شد: ${stopRecording()}"; recording = false }
                            }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                                Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                                Text(if (recording) "پایان ضبط و ذخیره" else "شروع ضبط")
                            }
                        }
                    }
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("تبدیل گفتار به متن فارسی", style = MaterialTheme.typography.titleLarge)
                            Button(enabled = !busy, onClick = {
                                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                    speechPermission.launch(Manifest.permission.RECORD_AUDIO)
                                } else {
                                    busy = true
                                    startPersianSpeech({ transcript = if (transcript.isBlank()) it else "$transcript\n$it"; busy = false; status = "تبدیل گفتار انجام شد." },
                                        { status = it; busy = false })
                                }
                            }, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "در حال گوش دادن…" else "شروع تبدیل گفتار") }
                            OutlinedTextField(value = transcript, onValueChange = { transcript = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 150.dp), label = { Text("متن فارسی") })
                            Button(enabled = transcript.isNotBlank(), onClick = { pdfLauncher.launch("ShinaAI_Transcript.pdf") }, modifier = Modifier.fillMaxWidth()) { Text("ذخیره متن به صورت PDF") }
                        }
                    }
                    Text("وضعیت: $status", style = MaterialTheme.typography.bodyMedium)
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("درباره برنامه", style = MaterialTheme.typography.titleLarge)
                            Text("برنامه‌نویس: یحیی طاهری")
                            Text("وب‌سایت رسمی: shinaai.github.io/ShinaAI")
                            TextButton(onClick = {
                                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://shinaai.github.io/ShinaAI/")))
                            }, modifier = Modifier.fillMaxWidth()) {
                                Text("مشاهده وب‌سایت رسمی شینا")
                            }
                        }
                    }
                    Text("نام برنامه: Shina AI  |  نسخه 0.2.2", style = MaterialTheme.typography.labelMedium, color = Color(0xFF9FB4CC))
                }
                }
            }
        }
    }

    override fun onDestroy() {
        try { recorder?.stop() } catch (_: Exception) {}
        recorder?.release()
        recorder = null
        speech?.destroy()
        speech = null
        super.onDestroy()
    }
}
