package com.example.ai

import android.content.Context
import android.util.Log
import com.example.system.DeviceActionExecutor
import com.example.data.VoiceGender
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

enum class ShinaIntentAction {
    WAKE_GREETING,
    PLAY_MUSIC,
    STOP_MUSIC,
    VOLUME_UP,
    VOLUME_DOWN,
    NEXT_TRACK,
    PREVIOUS_TRACK,
    CALL_CONTACT,
    SEND_MESSAGE,
    OPEN_APP,
    TORCH_ON,
    TORCH_OFF,
    START_DRIVING_MODE,
    STOP_DRIVING_MODE,
    CHAT
}

data class ShinaParsedResponse(
    val action: ShinaIntentAction,
    val target: String?,
    val replyFa: String,
    val content: String? = null,
    val providerName: String? = null,
    val model: String? = null
)

class ShinaAiRepository(context: Context) {
    private val serverClient = ShinaServerClient(context)

    suspend fun hasServerSession(): Boolean = serverClient.hasValidOrCachedSession()
    suspend fun hasCachedSession(): Boolean = serverClient.hasCachedToken()

    suspend fun checkServerHealth(): Boolean = serverClient.checkServerHealth()

    suspend fun fetchProviders(): ShinaProviderCatalog = serverClient.fetchProviders()


    suspend fun requestLoginOtp(phone: String): String =
        serverClient.requestLoginOtp(phone)

    suspend fun verifyLoginOtp(phone: String, code: String): String =
        serverClient.verifyLoginOtp(phone, code)

    suspend fun loginToServer(username: String, password: String): String =
        serverClient.login(username, password)

    suspend fun logoutFromServer() = serverClient.logout()

    suspend fun synthesizePersianSpeech(text: String, gender: VoiceGender): ByteArray =
        serverClient.synthesizePersianSpeech(text, gender)

    private val responseSchema = Schema.obj(
        properties = mapOf(
            "action" to Schema.enumeration(
                values = ShinaIntentAction.entries.map { it.name },
                description = "The exact device or assistant action requested by the user"
            ),
            "target" to Schema.string(
                description = "Contact name for CALL_CONTACT or SEND_MESSAGE, app name for OPEN_APP, or music query for PLAY_MUSIC",
                nullable = true
            ),
            "content" to Schema.string(
                description = "Message body when the user asks Shina to send a message; do not invent missing message text",
                nullable = true
            ),
            "replyFa" to Schema.string(
                description = "Short, warm, natural Persian spoken reply for Shina to tell the user"
            )
        ),
        optionalProperties = listOf("target", "content")
    )

    private val systemPrompt = content {
        text(
            """
            تو «شینا» (Shina) هستی؛ یک دستیار هوش مصنوعی صوتی کاملاً فارسی، مودب، صمیمی، سریع و همیار هوشمند رانندگی روی گوشی اندروید.
            وظیفه تو تحلیل جمله فارسی کاربر و انتخاب دقیق‌ترین action و تولید یک پاسخ فارسی کوتاه و طبیعی (حداکثر ۲ جمله برای خوانده شدن با صوت) در فیلد replyFa است.

            قوانین تشخیص action:
            - اگر کاربر فقط تو را صدا زد (مثلاً «شینا»، «سلام شینا») -> WAKE_GREETING با پاسخ «جانم بفرمایید در خدمتم»
            - اگر خواست آهنگ یا موزیک پخش شود («یک موزیک پخش کن»، «آهنگ بذار»، «موزیک بزن») -> PLAY_MUSIC (اگر نام آهنگ یا خواننده گفت در target بگذار)
            - اگر خواست موزیک قطع یا متوقف شود -> STOP_MUSIC
            - اگر خواست با مخاطبی تماس بگیرد («از داخل مخاطب با مامان تماس بگیر»، «به علی زنگ بزن») -> CALL_CONTACT و نام مخاطب را در target بگذار. تماس همیشه برای تأیید کاربر آماده می‌شود.
            - اگر خواست پیام بفرستد («به شایان پیام بده») -> SEND_MESSAGE و نام مخاطب را در target بگذار؛ متن پیام را فقط اگر کاربر گفته در content قرار بده. اگر متن نگفته، خالی بگذار تا شینا سؤال کند. ارسال همیشه نیازمند تأیید کاربر است.
            - اگر خواست برنامه‌ای باز شود («تلگرام باز کن»، «اینستاگرام رو بیار»، «اسنپ باز کن»، «نشان رو باز کن») -> OPEN_APP و نام برنامه را در target بگذار
            - اگر خواست چراغ قوه / فلش گوشی روشن شود («چراغ گوشی روشن کن»، «فلش رو روشن کن») -> TORCH_ON
            - اگر خواست چراغ قوه / فلش خاموش شود -> TORCH_OFF
            - اگر خواست حالت رانندگی یا نگهبان خواب‌آلودگی روشن شود («حالت رانندگی رو فعال کن»، «حواست به رانندگیم باشه») -> START_DRIVING_MODE
            - اگر خواست حالت رانندگی بسته شود -> STOP_DRIVING_MODE
            - در سایر موارد (سوال عمومی، گفتگو، وضعیت جاده، نکته رانندگی، محاسبه، لطیفه و...) -> CHAT و در replyFa یک پاسخ فارسی دقیق، مفید و خوش‌لحن بده.

            همیشه replyFa را به فارسی روان و محترمانه بنویس.
            """.trimIndent()
        )
    }

    private fun buildGenerationConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = this@ShinaAiRepository.responseSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildGenerationConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildGenerationConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun processCommand(
        userText: String,
        recentHistory: List<Pair<String, String>>,
        providerId: String = "auto"
    ): ShinaParsedResponse {
        // Device actions that are safe and explicitly supported run locally, without network.
        parseLocalDeviceCommand(userText)?.let { return it }

        // General questions use the authenticated private Shina server (Hibana/provider routing).
        // If that server is temporarily unavailable, Firebase Gemini remains a cloud fallback.
        if (!serverClient.hasCachedToken()) {
            throw ShinaAuthenticationException(
                "برای گفت‌وگوی آنلاین، ابتدا وارد حساب شینا شوید. فرمان‌های محلی بدون ورود هم کار می‌کنند."
            )
        }
        try {
            val serverReply = serverClient.sendMessage(userText, providerId)
            return ShinaParsedResponse(
                action = ShinaIntentAction.CHAT,
                target = null,
                replyFa = serverReply.text,
                providerName = serverReply.providerName,
                model = serverReply.model
            )
        } catch (e: ShinaAuthenticationException) {
            throw e
        } catch (e: Exception) {
            if (providerId != "auto") {
                Log.w(TAG, "Explicitly selected provider failed; refusing to silently switch models", e)
                throw e
            }
            Log.w(TAG, "Automatic Shina server routing unavailable; trying Firebase fallback", e)
        }

        // Online backup path. This is not an offline model and requires internet/App Check.
        val historyContent = recentHistory.takeLast(4).flatMap { (userMsg, assistantMsg) ->
            listOf(
                content("user") { text(userMsg) },
                content("model") { text("""{"action":"CHAT","replyFa":${JSONObject.quote(assistantMsg)}}""") }
            )
        }

        val jsonString = runWithFallback { model ->
            val chat = model.startChat(history = historyContent)
            val buffer = StringBuilder()
            chat.sendMessageStream(userText).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) buffer.append(delta)
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) throw IllegalStateException("مدل هوش مصنوعی پاسخی برنگرداند.")
        val json = JSONObject(jsonString)
        val actionStr = json.optString("action", ShinaIntentAction.CHAT.name)
        val action = runCatching { ShinaIntentAction.valueOf(actionStr) }
            .getOrDefault(ShinaIntentAction.CHAT)
        val target = json.optString("target", "").takeIf { it.isNotBlank() && it != "null" }
        val replyFa = json.optString("replyFa", "").ifBlank { "در خدمتم!" }
        val content = json.optString("content", "").takeIf { it.isNotBlank() && it != "null" }
        return ShinaParsedResponse(action = action, target = target, replyFa = replyFa, content = content)
    }

    /**
     * True only for commands that can be executed deterministically on-device.
     * User-taught shortcuts are intentionally blocked from arbitrary chat or risky actions.
     */
    fun supportsOfflineShortcutCommand(rawText: String): Boolean {
        return when (parseLocalDeviceCommand(rawText)?.action) {
            ShinaIntentAction.PLAY_MUSIC,
            ShinaIntentAction.STOP_MUSIC,
            ShinaIntentAction.VOLUME_UP,
            ShinaIntentAction.VOLUME_DOWN,
            ShinaIntentAction.NEXT_TRACK,
            ShinaIntentAction.PREVIOUS_TRACK,
            ShinaIntentAction.OPEN_APP,
            ShinaIntentAction.TORCH_ON,
            ShinaIntentAction.TORCH_OFF,
            ShinaIntentAction.START_DRIVING_MODE,
            ShinaIntentAction.STOP_DRIVING_MODE -> true
            else -> false
        }
    }

    private fun parseLocalDeviceCommand(rawText: String): ShinaParsedResponse? {
        val text = DeviceActionExecutor.normalizePersian(rawText).lowercase()
            .replace("‌", " ").replace(Regex("\\s+"), " ").trim()
        fun result(action: ShinaIntentAction, target: String? = null, reply: String) =
            ShinaParsedResponse(action, target, reply)
        val hasAny: (List<String>) -> Boolean = { phrases -> phrases.any { text.contains(it) } }

        if (hasAny(listOf("چراغ قوه", "چراغ گوشی", "فلش گوشی", "فلش را", "فلش رو")) &&
            hasAny(listOf("روشن", "فعال", "بزن", "روشنش کن"))) {
            return result(ShinaIntentAction.TORCH_ON, reply = "چراغ‌قوه را روشن می‌کنم.")
        }
        if (hasAny(listOf("چراغ قوه", "چراغ گوشی", "فلش گوشی", "فلش را", "فلش رو")) &&
            hasAny(listOf("خاموش", "غیرفعال", "قطع"))) {
            return result(ShinaIntentAction.TORCH_OFF, reply = "چراغ‌قوه را خاموش می‌کنم.")
        }
        if (hasAny(listOf("پایان حالت رانندگی", "توقف حالت رانندگی", "حالت رانندگی را خاموش", "حالت رانندگی رو خاموش", "نگهبان رانندگی را خاموش", "نگهبان رانندگی رو خاموش"))) {
            return result(ShinaIntentAction.STOP_DRIVING_MODE, reply = "پایش رانندگی را متوقف می‌کنم.")
        }
        if (hasAny(listOf("حالت رانندگی", "نگهبان رانندگی", "پایش رانندگی")) &&
            hasAny(listOf("روشن", "فعال", "شروع", "راه بنداز"))) {
            return result(ShinaIntentAction.START_DRIVING_MODE, reply = "حالت پایش رانندگی را فعال می‌کنم.")
        }
        if (hasAny(listOf("موزیک", "موسیقی", "آهنگ")) &&
            hasAny(listOf("قطع", "متوقف", "بس کن", "خاموش", "دیگه پخش نکن"))) {
            return result(ShinaIntentAction.STOP_MUSIC, reply = "پخش موسیقی را متوقف می‌کنم.")
        }

        val mentionsMusicVolume = hasAny(listOf("صدای موسیقی", "صدای موزیک", "صدای آهنگ", "صدای پخش"))
        if (mentionsMusicVolume && hasAny(listOf("زیاد", "بیشتر", "بالا", "بلندتر"))) {
            return result(ShinaIntentAction.VOLUME_UP, reply = "صدای موسیقی را بیشتر می‌کنم.")
        }
        if (mentionsMusicVolume && hasAny(listOf("کم", "کمتر", "پایین", "آهسته‌تر"))) {
            return result(ShinaIntentAction.VOLUME_DOWN, reply = "صدای موسیقی را کمتر می‌کنم.")
        }

        if (hasAny(listOf("آهنگ بعدی", "موزیک بعدی", "موسیقی بعدی", "بعدی رو بذار", "بعدی رو بزار"))) {
            return result(ShinaIntentAction.NEXT_TRACK, reply = "به آهنگ بعدی می‌روم.")
        }
        if (hasAny(listOf("آهنگ قبلی", "موزیک قبلی", "موسیقی قبلی", "قبلی رو بذار", "قبلی رو بزار"))) {
            return result(ShinaIntentAction.PREVIOUS_TRACK, reply = "به آهنگ قبلی برمی‌گردم.")
        }
        if (hasAny(listOf("موزیک", "موسیقی", "آهنگ")) &&
            hasAny(listOf("پخش", "بذار", "بگذار", "اجرا کن", "میخوام", "می خوام", "می خواهم", "می‌خوام", "می‌خواهم", "بزن", "پخش کن"))) {
            var queryText = text
            listOf("شینا", "لطفا", "لطفاً", "یک", "یه", "برام", "برای من", "آهنگ", "موزیک", "موسیقی", "پخش", "بذار", "بگذار", "اجرا کن", "کن", "میخوام", "می خوام", "می خواهم", "می‌خوام", "می‌خواهم").forEach { noise ->
                queryText = queryText.replace(Regex("(?:^|\\s)${Regex.escape(noise)}(?=\\s|$)"), " ")
            }
            val query = queryText.replace(Regex("\\s+"), " ").trim().takeIf { it.length >= 2 }
            return result(ShinaIntentAction.PLAY_MUSIC, query, if (query == null) "چه خواننده یا آهنگی دوست داری؟" else "درخواست پخش موسیقی را آماده می‌کنم.")
        }

        val smsRegex = Regex("(?:به|برای)\\s+(.+?)\\s+(?:پیام بده|پیام بفرست|پیامک بفرست|پیامک ارسال کن)(?:\\s+(?:و بگو|بگو|با متن)?\\s*(.+))?$" )
        smsRegex.find(text)?.let { match ->
            val contact = match.groupValues.getOrNull(1)?.trim().orEmpty()
            val body = match.groupValues.getOrNull(2)?.trim()?.takeIf { it.isNotBlank() }
            if (contact.isNotBlank()) {
                return ShinaParsedResponse(
                    action = ShinaIntentAction.SEND_MESSAGE,
                    target = contact,
                    replyFa = if (body == null) "چه متنی برای $contact بنویسم؟" else "متن پیام برای $contact آماده می‌شود.",
                    content = body
                )
            }
        }

        val callRegex = Regex("(?:با|به)\\s+(.+?)\\s+(?:تماس بگیر|تماس بزن|زنگ بزن)")
        callRegex.find(text)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }?.let { contact ->
            return result(ShinaIntentAction.CALL_CONTACT, contact, "برای تماس با $contact آماده می‌شوم.")
        }

        if (hasAny(listOf("باز کن", "بازش کن", "اجرا کن", "بیار"))) {
            val appTargets = listOf(
                "تلگرام" to "تلگرام", "اینستاگرام" to "اینستاگرام", "اینستا" to "اینستاگرام",
                "واتساپ" to "واتساپ", "ایتا" to "ایتا", "بله" to "بله", "روبیکا" to "روبیکا",
                "سروش" to "سروش", "اسنپ" to "اسنپ", "تپسی" to "تپسی", "نشان" to "نشان", "بلد" to "بلد",
                "یوتیوب" to "یوتیوب", "دوربین" to "دوربین", "تنظیمات" to "تنظیمات", "کروم" to "کروم"
            )
            val target = appTargets.firstOrNull { (phrase, _) -> text.contains(phrase) }?.second
            if (target != null) return result(ShinaIntentAction.OPEN_APP, target, "برنامهٔ $target را باز می‌کنم.")
        }
        return null
    }

    companion object {
        private const val TAG = "ShinaAiRepository"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L

        private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
        private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
            "unavailable",
            "overloaded",
            "high demand",
            "resource exhausted",
            "resource_exhausted",
            "quota",
            "rate limit",
            "too many requests",
            "deadline exceeded"
        )
    }
}
