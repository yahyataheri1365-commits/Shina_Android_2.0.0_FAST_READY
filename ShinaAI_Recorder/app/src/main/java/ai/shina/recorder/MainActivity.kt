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
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import java.io.IOException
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
    private var lastCompletedRecording: File? = null
    private val stamp get() = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ShinaRecorderScreen() }
    }

    private fun startRecording(): String {
        val dir = File(filesDir, "recordings").apply { mkdirs() }
        val file = File(dir, "ShinaAI_$stamp.m4a")
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
        try {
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
            lastCompletedRecording = null
            return file.name
        } catch (e: Exception) {
            try { r.release() } catch (_: Exception) {}
            file.delete()
            throw e
        }
    }

    private fun stopRecording(): String {
        val r = recorder ?: return "ضبط فعالی وجود ندارد."
        return try {
            r.stop()
            lastCompletedRecording = activeFile?.takeIf { it.exists() && it.length() > 0L }
            lastCompletedRecording?.name ?: "فایل ضبط شد"
        } catch (_: Exception) {
            activeFile?.delete()
            lastCompletedRecording = null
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
        val output = contentResolver.openOutputStream(uri)
            ?: throw IOException("امکان ایجاد فایل PDF وجود ندارد.")
        val doc = PdfDocument()
        try {
            val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 16f
                color = android.graphics.Color.BLACK
            }
            val contentWidth = 495
            val pageContentHeight = 742
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, textPaint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_OPPOSITE)
                .setTextDirection(TextDirectionHeuristics.RTL)
                .setIncludePad(true)
                .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
                .build()

            var pageTop = 0
            var pageNumber = 1
            do {
                val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNumber).create())
                val canvas = page.canvas
                canvas.save()
                canvas.translate(50f, 50f - pageTop)
                canvas.clipRect(0, pageTop, contentWidth, pageTop + pageContentHeight)
                layout.draw(canvas)
                canvas.restore()
                doc.finishPage(page)
                pageTop += pageContentHeight
                pageNumber++
            } while (pageTop < layout.height)
            doc.writeTo(output)
        } finally {
            try { output.close() } finally { doc.close() }
        }
    }

    private fun exportRecording(uri: android.net.Uri) {
        val source = lastCompletedRecording?.takeIf { it.exists() && it.length() > 0L }
            ?: throw IOException("فایل ضبط‌شده‌ای برای خروجی وجود ندارد.")
        val output = contentResolver.openOutputStream(uri)
            ?: throw IOException("امکان ذخیره فایل صوتی وجود ندارد.")
        output.use { destination -> source.inputStream().use { input -> input.copyTo(destination) } }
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
                startPersianSpeech({ transcript = if (transcript.isBlank()) it else "$transcript\n$it"; busy = false; status = "تبدیل گفتار انجام شد." },
                    { status = it; busy = false })
            } else status = "اجازه دسترسی به میکروفون داده نشد."
        }
        val pdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
            if (uri != null) try { writePdf(uri, transcript); status = "PDF ذخیره شد." }
            catch (e: Exception) { status = "ذخیره PDF ناموفق بود: ${e.localizedMessage}" }
        }
        val audioExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/mp4")) { uri ->
            if (uri != null) try { exportRecording(uri); status = "فایل صوتی در گوشی ذخیره شد." }
            catch (e: Exception) { status = "ذخیره فایل صوتی ناموفق بود: ${e.localizedMessage}" }
        }
        MaterialTheme(colorScheme = lightColorScheme(
            primary = Color(0xFF176B65),
            onPrimary = Color.White,
            secondary = Color(0xFF27877E),
            onSecondary = Color.White,
            background = Color(0xFFF4EBDD),
            surface = Color.White,
            onSurface = Color(0xFF174F4B),
            onBackground = Color(0xFF174F4B),
            surfaceVariant = Color(0xFFE9F0EA),
            onSurfaceVariant = Color(0xFF66847D)
        )) {
            Surface(Modifier.fillMaxSize(), color = Color(0xFFF4EBDD)) {
                Box(Modifier.fillMaxSize().background(Color(0xFFF4EBDD))) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Surface(shape = RoundedCornerShape(18.dp), color = Color(0xFF176B65)) {
                            Icon(Icons.Default.GraphicEq, contentDescription = "Shina AI audio", tint = Color.White, modifier = Modifier.padding(12.dp).size(34.dp))
                        }
                        Column {
                            Text("Shina AI", style = MaterialTheme.typography.headlineLarge, color = Color(0xFF174F4B))
                            Text("ضبط صدا و تبدیل گفتار فارسی", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF66847D))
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
                            if (!recording && lastCompletedRecording?.exists() == true) {
                                OutlinedButton(
                                    onClick = { audioExportLauncher.launch(lastCompletedRecording?.name ?: "ShinaAI_Recording.m4a") },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("ذخیره فایل ضبط‌شده در گوشی") }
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
                    Text("نام برنامه: Shina AI  |  نسخه 0.2.3", style = MaterialTheme.typography.labelMedium, color = Color(0xFF66847D))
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
