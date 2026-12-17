package com.example.ai

import android.content.Context
import com.example.data.VoiceGender
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class ShinaAuthenticationException(message: String) : IOException(message)

data class ServerChatMessage(
    val id: Long,
    val role: String,
    val content: String,
    val createdAt: Long
)

data class ServerConversation(
    val chatId: Long,
    val title: String,
    val messages: List<ServerChatMessage>
)

/**
 * Connects the Android app to the user's private Shina Next server.
 * Hibana credentials remain on the Windows server; only a short-lived-ish
 * Shina bearer token is stored locally, encrypted with Android Keystore.
 */
class ShinaServerClient(context: Context) {
    private val appContext = context.applicationContext
    private val tokenStore = EncryptedTokenStore(appContext)

    @Volatile private var currentChatId: Long? = tokenStore.readChatId()

    suspend fun hasCachedToken(): Boolean = withContext(Dispatchers.IO) { tokenStore.read() != null }

    suspend fun hasValidOrCachedSession(): Boolean = withContext(Dispatchers.IO) {
        val token = tokenStore.read() ?: return@withContext false
        try {
            requestJson("GET", "/api/me", null, token)
            true
        } catch (e: ApiException) {
            if (e.statusCode == 401 || e.statusCode == 403) {
                tokenStore.clear()
                false
            } else {
                // Preserve the cached session while the private server is temporarily unreachable.
                true
            }
        } catch (_: Exception) {
            true
        }
    }

    suspend fun requestLoginOtp(phone: String): String = withContext(Dispatchers.IO) {
        val normalizedPhone = normalizePhone(phone)
        require(normalizedPhone.matches(Regex("^\\+?[0-9]{8,20}$"))) {
            "شماره موبایل را با کد کشور و بدون فاصله به‌درستی وارد کنید."
        }
        val body = JSONObject().put("phone", normalizedPhone)
        val result = requestJson("POST", "/api/auth/otp/send", body, null)
        result.optString("message").ifBlank { "کد تأیید پیامکی درخواست شد." }
    }

    suspend fun verifyLoginOtp(phone: String, code: String): String = withContext(Dispatchers.IO) {
        val normalizedPhone = normalizePhone(phone)
        val normalizedCode = normalizeDigits(code).filter { it.isDigit() }
        require(normalizedPhone.matches(Regex("^\\+?[0-9]{8,20}$"))) {
            "شماره موبایل معتبر نیست."
        }
        require(normalizedCode.length in 4..8) { "کد پیامکی باید بین ۴ تا ۸ رقم باشد." }

        val body = JSONObject()
            .put("phone", normalizedPhone)
            .put("code", normalizedCode)
        val result = requestJson("POST", "/api/auth/otp/verify", body, null)
        val tokenContainer = result.optJSONObject("data")
            ?: result.optJSONObject("result")
            ?: result
        val token = tokenContainer.optString("access_token")
            .ifBlank { tokenContainer.optString("token") }
        if (token.isBlank()) {
            throw IOException("کد تأیید پاسخ داده شد، اما توکن ورود از سرور دریافت نشد. پاسخ API سرور باید بررسی شود.")
        }

        // OTP must authenticate the already-linked account; the app never calls register here.
        tokenStore.save(token)
        currentChatId = null
        tokenStore.saveChatId(null)

        val user = tokenContainer.optJSONObject("user")
        user?.optString("username")?.takeIf { it.isNotBlank() }
            ?: tokenContainer.optString("username").ifBlank { normalizedPhone }
    }

    private fun normalizeDigits(value: String): String = buildString(value.length) {
        value.forEach { ch ->
            append(
                when (ch) {
                    in '۰'..'۹' -> ('0'.code + (ch - '۰')).toChar()
                    in '٠'..'٩' -> ('0'.code + (ch - '٠')).toChar()
                    else -> ch
                }
            )
        }
    }

    private fun normalizePhone(value: String): String =
        normalizeDigits(value).trim().replace(Regex("[\\s()\\-]"), "")

    suspend fun login(username: String, password: String): String = withContext(Dispatchers.IO) {
        val cleanUsername = username.trim()
        require(cleanUsername.length in 3..32) { "نام کاربری باید بین ۳ تا ۳۲ نویسه باشد." }
        require(password.length >= 10) { "رمز عبور حساب شینا باید حداقل ۱۰ نویسه باشد." }
        val body = JSONObject()
            .put("username", cleanUsername)
            .put("password", password)
        val result = requestJson("POST", "/api/auth/login", body, null)
        val token = result.optString("access_token")
        if (token.isBlank()) throw IOException("سرور شینا توکن ورود برنگرداند.")
        tokenStore.save(token)
        currentChatId = null
        tokenStore.saveChatId(null)
        result.optString("username", cleanUsername)
    }

    suspend fun restoreMostRecentConversation(): ServerConversation? = withContext(Dispatchers.IO) {
        val token = tokenStore.read()
            ?: throw ShinaAuthenticationException("برای بازیابی گفتگوها ابتدا وارد حساب شینا شوید.")

        // The API returns chats ordered by updated_at DESC and messages ordered by id.
        val chats = requestJsonArray("/api/chats", token)
        if (chats.length() == 0) {
            currentChatId = null
            tokenStore.saveChatId(null)
            return@withContext null
        }

        val latest = chats.optJSONObject(0)
            ?: throw IOException("پاسخ فهرست گفتگوهای شینا معتبر نیست.")
        val chatId = latest.optLong("id")
        if (chatId <= 0L) throw IOException("شناسهٔ گفتگوی سرور معتبر نیست.")

        val messageRows = requestJsonArray("/api/chats/$chatId/messages", token)
        val restoredMessages = buildList {
            for (index in 0 until messageRows.length()) {
                val row = messageRows.optJSONObject(index) ?: continue
                val role = row.optString("role")
                val content = row.optString("content").trim()
                if ((role == "user" || role == "assistant") && content.isNotBlank()) {
                    add(
                        ServerChatMessage(
                            id = row.optLong("id"),
                            role = role,
                            content = content,
                            createdAt = row.optLong("created_at")
                        )
                    )
                }
            }
        }

        currentChatId = chatId
        tokenStore.saveChatId(chatId)
        ServerConversation(
            chatId = chatId,
            title = latest.optString("title", "گفت‌وگوی شینا"),
            messages = restoredMessages
        )
    }

    private fun requestJsonArray(path: String, bearerToken: String): JSONArray {
        val connection = (URL(BASE_URL.trimEnd('/') + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Bearer $bearerToken")
        }

        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val error = runCatching { JSONObject(responseText) }.getOrElse { JSONObject() }
                val detail = error.optString("detail").ifBlank { "خطای دریافت تاریخچهٔ شینا (HTTP $status)." }
                if (status == 401 || status == 403) {
                    tokenStore.clear()
                    throw ShinaAuthenticationException("نشست شینا منقضی شده است؛ دوباره وارد شوید.")
                }
                throw ApiException(status, detail)
            }
            return try {
                JSONArray(responseText)
            } catch (e: Exception) {
                throw IOException("ساختار تاریخچهٔ برگشتی از سرور شینا معتبر نیست.", e)
            }
        } finally {
            connection.disconnect()
        }
    }

    suspend fun synthesizePersianSpeech(text: String, gender: VoiceGender): ByteArray = withContext(Dispatchers.IO) {
        val token = tokenStore.read()
            ?: throw ShinaAuthenticationException("برای صدای آنلاین فارسی، ابتدا وارد حساب شینا شوید.")
        val voice = if (gender == VoiceGender.MALE) "fa-IR-FaridNeural" else "fa-IR-DilaraNeural"
        val body = JSONObject().put("text", text.take(1200)).put("voice", voice)
        val connection = (URL(BASE_URL.trimEnd('/') + "/api/tts").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = TTS_READ_TIMEOUT_MS
            doOutput = true
            useCaches = false
            setRequestProperty("Accept", "audio/mpeg")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Authorization", "Bearer $token")
        }
        try {
            connection.outputStream.use { output ->
                output.write(body.toString().toByteArray(StandardCharsets.UTF_8))
            }
            val status = connection.responseCode
            if (status !in 200..299) {
                val errorText = connection.errorStream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
                val detail = runCatching { JSONObject(errorText).optString("detail") }.getOrNull().orEmpty()
                throw IOException(detail.ifBlank { "ساخت صدای فارسی ناموفق بود (HTTP $status)." })
            }
            val audio = connection.inputStream.use { it.readBytes() }
            if (audio.isEmpty()) throw IOException("سرور فایل صوتی فارسی خالی برگرداند.")
            audio
        } finally {
            connection.disconnect()
        }
    }

    suspend fun logout() = withContext(Dispatchers.IO) {
        tokenStore.clear()
        currentChatId = null
    }

    suspend fun sendMessage(message: String): ServerChatReply = withContext(Dispatchers.IO) {
        val token = tokenStore.read()
            ?: throw ShinaAuthenticationException("برای گفت‌وگوی آنلاین، ابتدا وارد حساب شینا شوید.")
        val body = JSONObject()
            .put("message", message)
            .put("provider_id", "auto")
        currentChatId?.let { body.put("chat_id", it) }

        val result = try {
            requestJson("POST", "/api/chat", body, token)
        } catch (e: ApiException) {
            if (e.statusCode == 401 || e.statusCode == 403) {
                tokenStore.clear()
                throw ShinaAuthenticationException("نشست شینا منقضی شده است؛ دوباره وارد حساب شوید.")
            }
            throw e
        }
        val reply = result.optString("reply").trim()
        if (reply.isBlank()) throw IOException("سرور شینا پاسخ متنی معتبری برنگرداند.")
        currentChatId = result.optLong("chat_id").takeIf { it > 0L }
        tokenStore.saveChatId(currentChatId)
        ServerChatReply(
            text = reply,
            providerName = result.optString("provider_name", "هوش مصنوعی شینا"),
            model = result.optString("model", "")
        )
    }

    private fun requestJson(
        method: String,
        path: String,
        body: JSONObject?,
        bearerToken: String?
    ): JSONObject {
        val url = URL(BASE_URL.trimEnd('/') + path)
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            useCaches = false
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            if (!bearerToken.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
        }

        try {
            if (body != null) {
                connection.outputStream.use { output ->
                    output.write(body.toString().toByteArray(StandardCharsets.UTF_8))
                }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
            val responseJson = runCatching { JSONObject(responseText) }.getOrElse { JSONObject() }
            if (status !in 200..299) {
                val detail = responseJson.optString("detail").ifBlank {
                    responseJson.optJSONObject("error")?.optString("message").orEmpty()
                }.ifBlank { "خطای ارتباط با سرور شینا (HTTP $status)." }
                throw ApiException(status, detail)
            }
            return responseJson
        } finally {
            connection.disconnect()
        }
    }

    data class ServerChatReply(
        val text: String,
        val providerName: String,
        val model: String
    )

    private class ApiException(val statusCode: Int, message: String) : IOException(message)

    companion object {
        // Private Tailscale Serve address. The phone must be connected to the same tailnet.
        const val BASE_URL = "https://shina.tail968d27.ts.net"
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 55_000
        private const val TTS_READ_TIMEOUT_MS = 55_000
    }
}

/** Stores only the Shina session token; the Hibana API key never reaches this device. */
private class EncryptedTokenStore(context: Context) {
    private val prefs = context.getSharedPreferences("shina_private_server", Context.MODE_PRIVATE)

    fun save(token: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(token.toByteArray(StandardCharsets.UTF_8))
        val combined = cipher.iv + encrypted
        prefs.edit().putString(TOKEN_KEY, Base64.encodeToString(combined, Base64.NO_WRAP)).apply()
    }

    fun read(): String? {
        val saved = prefs.getString(TOKEN_KEY, null) ?: return null
        return try {
            val combined = Base64.decode(saved, Base64.NO_WRAP)
            if (combined.size <= IV_LENGTH) throw IOException("توکن ذخیره‌شده معتبر نیست.")
            val iv = combined.copyOfRange(0, IV_LENGTH)
            val encrypted = combined.copyOfRange(IV_LENGTH, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), StandardCharsets.UTF_8)
        } catch (_: Exception) {
            clear()
            null
        }
    }

    fun readChatId(): Long? = prefs.getLong(CHAT_ID_KEY, 0L).takeIf { it > 0L }

    fun saveChatId(chatId: Long?) {
        prefs.edit().apply {
            if (chatId == null || chatId <= 0L) remove(CHAT_ID_KEY)
            else putLong(CHAT_ID_KEY, chatId)
        }.apply()
    }

    fun clear() {
        prefs.edit().remove(TOKEN_KEY).remove(CHAT_ID_KEY).apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEY_STORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "shina.private.server.token.v1"
        private const val TOKEN_KEY = "encrypted_access_token"
        private const val CHAT_ID_KEY = "last_server_chat_id"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_LENGTH = 12
    }
}
