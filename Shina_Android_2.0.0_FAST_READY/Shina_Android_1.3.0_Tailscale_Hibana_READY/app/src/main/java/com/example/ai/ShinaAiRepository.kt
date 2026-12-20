package com.example.ai

import android.content.Context
import android.util.Log
import com.example.data.VoiceGender
import com.example.system.DeviceActionExecutor
import java.io.IOException

enum class ShinaIntentAction {
    WAKE_GREETING,
    PLAY_MUSIC,
    STOP_MUSIC,
    CALL_CONTACT,
    SEND_MESSAGE,
    READ_MESSAGES,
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
    val content: String? = null
)

/**
 * The Android client uses one remote AI authority: Shina Next.
 * Provider selection (OpenAI-compatible/Hibana/Claude/Gemini) stays on the server.
 * Device-local actions continue to work without a network connection.
 */
class ShinaAiRepository(context: Context) {
    private val serverClient = ShinaServerClient(context)

    suspend fun hasServerSession(): Boolean = serverClient.hasValidOrCachedSession()

    suspend fun loginToServer(username: String, password: String): String =
        serverClient.login(username, password)

    suspend fun requestLoginOtp(phone: String): String =
        serverClient.requestLoginOtp(phone)

    suspend fun verifyLoginOtp(phone: String, code: String): String =
        serverClient.verifyLoginOtp(phone, code)

    suspend fun restoreMostRecentConversation(): ServerConversation? =
        serverClient.restoreMostRecentConversation()

    suspend fun logoutFromServer() = serverClient.logout()

    suspend fun synthesizePersianSpeech(text: String, gender: VoiceGender): ByteArray =
        serverClient.synthesizePersianSpeech(text, gender)

    suspend fun processCommand(
        userText: String,
        @Suppress("UNUSED_PARAMETER") recentHistory: List<Pair<String, String>>
    ): ShinaParsedResponse {
        // Supported phone actions are executed locally and do not need a cloud model.
        parseLocalDeviceCommand(userText)?.let { return it }

        if (!serverClient.hasCachedToken()) {
            throw ShinaAuthenticationException(
                "برای گفت‌وگوی آنلاین، ابتدا با همان حساب نسخهٔ وب وارد شینا شوید. فرمان‌های محلی بدون ورود هم کار می‌کنند."
            )
        }

        return try {
            val serverReply = serverClient.sendMessage(userText)
            ShinaParsedResponse(
                action = ShinaIntentAction.CHAT,
                target = null,
                replyFa = serverReply.text
            )
        } catch (e: ShinaAuthenticationException) {
            throw e
        } catch (e: IOException) {
            Log.e(TAG, "Central Shina server request failed", e)
            throw IOException(
                "ارتباط با سرور مرکزی شینا برقرار نشد. اتصال Tailscale و روشن بودن سرور ویندوز را بررسی کنید. فرمان‌های محلی گوشی همچنان قابل استفاده‌اند.",
                e
            )
        }
    }

    private fun parseLocalDeviceCommand(rawText: String): ShinaParsedResponse? {
        val text = DeviceActionExecutor.normalizePersian(rawText).lowercase()
            .replace("‌", " ").replace(Regex("[،,؛;.!؟?]+"), " ").replace(Regex("\\s+"), " ").trim()
        fun result(action: ShinaIntentAction, target: String? = null, reply: String) =
            ShinaParsedResponse(action, target, reply)
        val hasAny: (List<String>) -> Boolean = { phrases -> phrases.any { text.contains(it) } }

        if (hasAny(listOf("چراغ قوه", "چراغ گوشی", "نور گوشی", "فلش", "چراغ")) &&
            hasAny(listOf("روشن", "فعال", "بزن", "روشنش کن"))) {
            return result(ShinaIntentAction.TORCH_ON, reply = "چراغ‌قوه را روشن می‌کنم.")
        }
        if (hasAny(listOf("چراغ قوه", "چراغ گوشی", "نور گوشی", "فلش", "چراغ")) &&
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
        if (hasAny(listOf("موزیک", "موسیقی", "آهنگ")) &&
            hasAny(listOf("پخش", "بذار", "بگذار", "اجرا کن", "میخوام", "می خوام", "می خواهم", "می‌خوام", "می‌خواهم", "بزن", "پخش کن"))) {
            var queryText = text
            listOf("شینا", "لطفا", "لطفاً", "یک", "یه", "برام", "برای من", "آهنگ", "موزیک", "موسیقی", "پخش", "بذار", "بگذار", "اجرا کن", "کن", "میخوام", "می خوام", "می خواهم", "می‌خوام", "می‌خواهم").forEach { noise ->
                queryText = queryText.replace(Regex("(?:^|\\s)${Regex.escape(noise)}(?=\\s|$)"), " ")
            }
            val query = queryText.replace(Regex("\\s+"), " ").trim().takeIf { it.length >= 2 }
            return result(ShinaIntentAction.PLAY_MUSIC, query, if (query == null) "چه خواننده یا آهنگی دوست داری؟" else "درخواست پخش موسیقی را آماده می‌کنم.")
        }

        if (hasAny(listOf(
                "پیام ها را بخوان", "پیام ها رو بخون", "پیامها را بخوان", "پیامها رو بخون",
                "پیامک ها را بخوان", "پیامک ها رو بخون", "پیام های جدید را بخوان",
                "پیام های جدید رو بخون", "پیام های دریافتی را بخوان", "پیام های دریافتی رو بخون",
                "پیام هامو بخون", "پیامک هامو بخون", "پیام های منو بخون", "اس ام اس ها رو بخون",
                "اس ام اس ها را بخوان", "پیامک های من را بخوان"
            ))) {
            return result(ShinaIntentAction.READ_MESSAGES, reply = "پیام‌های دریافتی را بررسی می‌کنم.")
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

        val callRegex = Regex("(?:با|به)\\s+(.+?)\\s+(?:تماس بگیر|تماس بزن|زنگ بزن|تلفن کن)")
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
    }
}
