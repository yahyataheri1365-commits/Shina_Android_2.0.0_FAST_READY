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
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfDocument
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Cream = Color(0xFFFFF8EC)
private val Ink = Color(0xFF263B38)
private val MutedInk = Color(0xFF71827A)
private val Teal = Color(0xFF168F83)
private val Mint = Color(0xFFDDF2E8)
private val Coral = Color(0xFFE88B68)
private val Gold = Color(0xFFE9B94F)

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
                override fun onError(error: Int) {
                    onError("تشخیص گفتار ناموفق بود (کد $error).")
                    recognizer.destroy()
                    speech = null
                }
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
        val lines = text.lines().flatMap { line -> if (line.length <= 52) listOf(line) else line.chunked(52) }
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
        var posterBitmap by remember { mutableStateOf<Bitmap?>(null) }
        LaunchedEffect(Unit) {
            posterBitmap = withContext(Dispatchers.IO) {
                try {
                    URL("https://uploadkon.ir/uploads/a97925_26%D9%BE%D9%88%D8%B3%D8%AA%D8%B1-%D8%AA%D8%A8%D9%84%DB%8C%D8%BA%D8%A7%D8%AA%DB%8C-%D8%A7%D9%BE%D9%84%DB%8C%DA%A9%DB%8C%D8%B4%D9%86-%D8%B4%DB%8C%D9%86%D8%A7-AI.png")
                        .openConnection().apply { connectTimeout = 12000; readTimeout = 12000 }
                        .getInputStream().use { BitmapFactory.decodeStream(it) }
                } catch (_: Exception) { null }
            }
        }
        var recording by remember { mutableStateOf(false) }
        var status by remember { mutableStateOf("شینا آماده است؛ شروع کنید.") }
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
                startPersianSpeech(
                    { transcript = if (transcript.isBlank()) it else "$transcript\\n$it"; busy = false; status = "تبدیل گفتار انجام شد." },
                    { status = it; busy = false }
                )
            } else status = "اجازه دسترسی به میکروفون داده نشد."
        }
        val pdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
            if (uri != null) try { writePdf(uri, transcript); status = "PDF ذخیره شد." }
            catch (e: Exception) { status = "ذخیره PDF ناموفق بود: ${e.localizedMessage}" }
        }

        MaterialTheme(colorScheme = lightColorScheme(
            primary = Teal,
            onPrimary = Color.White,
            secondary = Coral,
            background = Cream,
            surface = Color.White,
            onSurface = Ink,
            onBackground = Ink
        )) {
            Surface(Modifier.fillMaxSize(), color = Cream) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Surface(shape = CircleShape, color = Mint) {
                            Icon(Icons.Default.GraphicEq, contentDescription = "نشان شینا", tint = Teal, modifier = Modifier.padding(9.dp).size(27.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Text("شینا AI", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Ink)
                    }

                    Text(
                        "ضبط صدا و تبدیل گفتار به متن",
                        style = MaterialTheme.typography.titleMedium,
                        color = MutedInk,
                        textAlign = TextAlign.Center
                    )

                    if (posterBitmap != null) {
                        Image(
                            bitmap = posterBitmap!!.asImageBitmap(),
                            contentDescription = "پوستر رسمی شینا AI؛ کتاب، میکروفن و قابلیت‌های برنامه",
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)),
                            contentScale = ContentScale.Fit
                        )
                    } else {
                        Box(
                            Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(30.dp))
                                .background(Brush.verticalGradient(listOf(Color(0xFFFFF0D8), Color(0xFFE7F4E9)))),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Icon(Icons.Default.AutoStories, contentDescription = "کتاب‌ها", tint = Color(0xFFB97848), modifier = Modifier.size(76.dp))
                                Box(contentAlignment = Alignment.Center) {
                                    Surface(shape = CircleShape, color = Color(0xFFCBE9DE), modifier = Modifier.size(116.dp)) {}
                                    Icon(Icons.Default.Mic, contentDescription = "میکروفون", tint = Teal, modifier = Modifier.size(72.dp))
                                }
                                Icon(Icons.Default.GraphicEq, contentDescription = "موج صدا", tint = Coral, modifier = Modifier.size(62.dp))
                            }
                        }
                    }

                    Text(
                        "صدایت را ضبط کن، متن فارسی را بساز و فایل PDF بگیر.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedInk,
                        textAlign = TextAlign.Center
                    )

                    ActionButton(
                        text = if (recording) "پایان ضبط و ذخیره" else "ضبط صدا",
                        subtitle = if (recording) "برای پایان، لمس کن" else "ذخیره صدا با کیفیت مناسب",
                        color = if (recording) Coral else Teal,
                        icon = Icons.Default.Mic,
                        onClick = {
                            if (!recording) {
                                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                    try { status = "در حال ضبط: ${startRecording()}"; recording = true }
                                    catch (e: Exception) { status = "خطا در شروع ضبط: ${e.localizedMessage}" }
                                } else permission.launch(Manifest.permission.RECORD_AUDIO)
                            } else {
                                status = "ذخیره شد: ${stopRecording()}"
                                recording = false
                            }
                        }
                    )

                    ActionButton(
                        text = if (busy) "در حال تبدیل..." else "تبدیل گفتار به متن",
                        subtitle = "تشخیص گفتار فارسی",
                        color = Color(0xFF4F9B8C),
                        icon = Icons.Default.GraphicEq,
                        enabled = !busy,
                        onClick = {
                            if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                speechPermission.launch(Manifest.permission.RECORD_AUDIO)
                            } else {
                                busy = true
                                startPersianSpeech(
                                    { transcript = if (transcript.isBlank()) it else "$transcript\\n$it"; busy = false; status = "تبدیل گفتار انجام شد." },
                                    { status = it; busy = false }
                                )
                            }
                        }
                    )

                    if (transcript.isNotBlank() || busy) {
                        OutlinedTextField(
                            value = transcript,
                            onValueChange = { transcript = it },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                            label = { Text("متن تشخیص‌داده‌شده") },
                            shape = RoundedCornerShape(18.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Teal,
                                unfocusedBorderColor = Color(0xFFD7DED5)
                            )
                        )
                    }

                    ActionButton(
                        text = "خروجی PDF",
                        subtitle = "ذخیره متن به صورت فایل PDF",
                        color = Gold,
                        icon = Icons.Default.PictureAsPdf,
                        enabled = transcript.isNotBlank(),
                        onClick = { pdfLauncher.launch("ShinaAI_Transcript.pdf") }
                    )

                    Text("قابلیت‌های اصلی", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Ink)
                    Text("• ضبط و ذخیره فایل صوتی M4A\\n• تبدیل گفتار فارسی به متن\\n• ویرایش متن تشخیص‌داده‌شده\\n• خروجی PDF با کیفیت مناسب\\n• نگهداری فایل‌ها در فضای خصوصی برنامه", style = MaterialTheme.typography.bodyMedium, color = MutedInk, textAlign = TextAlign.Start, modifier = Modifier.fillMaxWidth())

                    Text(
                        "فایل‌های ضبط‌شده در فضای خصوصی برنامه نگهداری می‌شوند.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedInk,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        "وضعیت: $status",
                        style = MaterialTheme.typography.labelMedium,
                        color = Teal,
                        textAlign = TextAlign.Center
                    )
                    Text("Shina AI  •  نسخه 0.2.2", style = MaterialTheme.typography.labelSmall, color = MutedInk)
                }
            }
        }
    }

    @Composable
    private fun ActionButton(
        text: String,
        subtitle: String,
        color: Color,
        icon: androidx.compose.ui.graphics.vector.ImageVector,
        enabled: Boolean = true,
        onClick: () -> Unit
    ) {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 66.dp),
            shape = RoundedCornerShape(19.dp),
            colors = ButtonDefaults.buttonColors(containerColor = color, disabledContainerColor = Color(0xFFD8DDD7)),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 11.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(27.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                Text(text, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.88f))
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
