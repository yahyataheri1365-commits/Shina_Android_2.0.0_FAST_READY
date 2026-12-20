package com.example.ui.screens

import android.app.Activity
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import java.util.concurrent.TimeUnit

@Composable
fun ActivationGate(
    activity: Activity,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val preferences = remember(context) {
        context.getSharedPreferences("shina_activation", android.content.Context.MODE_PRIVATE)
    }
    val auth = remember { FirebaseAuth.getInstance() }
    var consentAccepted by remember {
        mutableStateOf(preferences.getBoolean("terms_accepted_v1", false))
    }
    var authenticated by remember { mutableStateOf(auth.currentUser != null) }
    var phoneNumber by remember { mutableStateOf("+98") }
    var smsCode by remember { mutableStateOf("") }
    var verificationId by remember { mutableStateOf<String?>(null) }
    var resendToken by remember { mutableStateOf<PhoneAuthProvider.ForceResendingToken?>(null) }
    var loading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    if (consentAccepted && authenticated) {
        content()
        return
    }

    fun signInWithCredential(credential: PhoneAuthCredential) {
        loading = true
        errorMessage = null
        auth.signInWithCredential(credential).addOnCompleteListener(activity) { task ->
            loading = false
            if (task.isSuccessful) {
                authenticated = true
            } else {
                val cause = task.exception
                Log.e("ShinaPhoneAuth", "Firebase sign-in failed", cause)
                errorMessage = firebasePhoneAuthMessage(cause?.message.orEmpty())
            }
        }
    }

    fun requestSms(resend: Boolean = false) {
        val normalized = normalizeIranianPhoneNumber(phoneNumber)
        if (normalized == null) {
            errorMessage = "شماره معتبر نیست. شماره ایران را مانند ۰۹۳۷۴۶۰۱۴۷۰ یا ‎+989374601470 وارد کنید."
            return
        }
        loading = true
        errorMessage = null
        val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
            override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                signInWithCredential(credential)
            }

            override fun onVerificationFailed(exception: FirebaseException) {
                loading = false
                Log.e("ShinaPhoneAuth", "Firebase phone verification failed", exception)
                errorMessage = firebasePhoneAuthMessage(exception.message.orEmpty())
            }

            override fun onCodeSent(
                id: String,
                token: PhoneAuthProvider.ForceResendingToken
            ) {
                loading = false
                verificationId = id
                resendToken = token
                smsCode = ""
                errorMessage = "کد تأیید ارسال شد. پیامک را بررسی کنید."
            }

            override fun onCodeAutoRetrievalTimeOut(id: String) {
                verificationId = id
            }
        }
        val builder = PhoneAuthOptions.newBuilder(auth)
            .setPhoneNumber(normalized)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(callbacks)
        if (resend && resendToken != null) builder.setForceResendingToken(resendToken!!)
        PhoneAuthProvider.verifyPhoneNumber(builder.build())
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Column(
            modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "شینا",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "دستیار هوشمند فارسی",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(22.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!consentAccepted) {
                        Text("فعال‌سازی برنامه شینا", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "برای فعال‌سازی، شماره موبایل شما با سرویس احراز هویت Firebase بررسی می‌شود. شماره برای تأیید هویت و جلوگیری از سوءاستفاده در اختیار Google قرار می‌گیرد. مجوزهای میکروفون، مخاطبین و مکان فقط هنگام استفاده از قابلیت مربوطه جداگانه درخواست می‌شوند.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            "با انتخاب «بله، موافقم»، با این فرایند فعال‌سازی و پردازش شماره برای تأیید هویت موافقت می‌کنید.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = {
                                preferences.edit().putBoolean("terms_accepted_v1", true).apply()
                                consentAccepted = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("بله، موافقم و ادامه") }
                        TextButton(
                            onClick = { errorMessage = "برای استفاده از شینا ابتدا باید با شرایط فعال‌سازی موافقت کنید." },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("فعلاً موافق نیستم") }
                    } else if (verificationId == null) {
                        Text("ورود با شماره موبایل", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("شماره خود را وارد کنید تا کد فعال‌سازی برایتان پیامک شود.")
                        OutlinedTextField(
                            value = phoneNumber,
                            onValueChange = { phoneNumber = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("شماره تلفن همراه با کد کشور") },
                            placeholder = { Text("+989121234567") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            enabled = !loading
                        )
                        Button(
                            onClick = { requestSms() },
                            enabled = !loading,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (loading) CircularProgressIndicator()
                            else Text("ارسال کد پیامکی")
                        }
                    } else {
                        Text("تأیید شماره موبایل", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("کد شش‌رقمی ارسال‌شده به $phoneNumber را وارد کنید.")
                        OutlinedTextField(
                            value = smsCode,
                            onValueChange = { smsCode = it.filter(Char::isDigit).take(6) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("کد فعال‌سازی پیامک") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            visualTransformation = PasswordVisualTransformation(),
                            enabled = !loading
                        )
                        Button(
                            onClick = {
                                val id = verificationId
                                if (id.isNullOrBlank() || smsCode.length != 6) {
                                    errorMessage = "کد شش‌رقمی را کامل وارد کنید."
                                } else {
                                    signInWithCredential(PhoneAuthProvider.getCredential(id, smsCode))
                                }
                            },
                            enabled = !loading && smsCode.length == 6,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (loading) CircularProgressIndicator()
                            else Text("تأیید کد و فعال‌سازی شینا")
                        }
                        TextButton(
                            onClick = { requestSms(resend = true) },
                            enabled = !loading,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("ارسال دوباره کد") }
                        TextButton(
                            onClick = {
                                verificationId = null
                                smsCode = ""
                                errorMessage = null
                            },
                            enabled = !loading,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("تغییر شماره موبایل") }
                    }
                    if (!errorMessage.isNullOrBlank()) {
                        Text(
                            text = errorMessage.orEmpty(),
                            color = if (errorMessage == "کد تأیید ارسال شد. پیامک را بررسی کنید.")
                                MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                "پشتیبانی: 09901556094  •  yahyataheri1365@gmail.com",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

private fun String.toEnglishDigits(): String {
    val persian = "۰۱۲۳۴۵۶۷۸۹"
    val arabic = "٠١٢٣٤٥٦٧٨٩"
    return map { char ->
        when {
            char in persian -> ('0'.code + persian.indexOf(char)).toChar()
            char in arabic -> ('0'.code + arabic.indexOf(char)).toChar()
            else -> char
        }
    }.joinToString("")
}

/**
 * Converts common Iranian mobile formats to E.164.
 * Examples: 09374601470, 9374601470, +9809374601470, 00989374601470
 */
private fun normalizeIranianPhoneNumber(input: String): String? {
    val cleaned = input.toEnglishDigits()
        .filterNot { it.isWhitespace() || it == '-' || it == '(' || it == ')' }
    val digits = cleaned.filter(Char::isDigit)

    val normalized = when {
        cleaned.startsWith("+") && digits.startsWith("98") ->
            "+98" + digits.removePrefix("98").removePrefix("0")
        cleaned.startsWith("+") ->
            cleaned
        digits.startsWith("0098") ->
            "+98" + digits.removePrefix("0098").removePrefix("0")
        digits.startsWith("98") ->
            "+98" + digits.removePrefix("98").removePrefix("0")
        digits.startsWith("0") && digits.length == 11 ->
            "+98" + digits.drop(1)
        digits.length == 10 && digits.startsWith("9") ->
            "+98" + digits
        else -> return null
    }

    val normalizedDigits = normalized.filter(Char::isDigit)
    if (normalizedDigits.length !in 8..15) return null
    if (normalized.startsWith("+98") &&
        (normalizedDigits.length != 12 || !normalizedDigits.startsWith("989"))
    ) return null
    return normalized
}

/** Never render a raw HTML error page or an unhelpful SDK payload in the login screen. */
private fun firebasePhoneAuthMessage(rawMessage: String): String {
    val lower = rawMessage.trim().lowercase()
    return when {
        lower.contains("billing") ->
            "ارسال پیامک در Firebase نیازمند فعال‌بودن صورتحساب و تنظیمات پیامک است."
        lower.contains("403") || lower.contains("forbidden") ||
            lower.contains("<!doctype html") || lower.contains("<html") ||
            lower.contains("json conversion failed") ->
            "سرویس تأیید شماره از طرف Google درخواست را رد کرد (403). تنظیمات Firebase Phone Authentication، کلید API، SHA-1/SHA-256 و App Check/reCAPTCHA باید بررسی شوند."
        lower.contains("too many") || lower.contains("quota") ->
            "تعداد درخواست‌های پیامک بیش از حد مجاز است. کمی بعد دوباره تلاش کنید."
        lower.contains("invalid phone") ->
            "قالب شماره موبایل معتبر نیست. شماره را با کد کشور وارد کنید."
        else ->
            "احراز هویت انجام نشد. لطفاً اتصال اینترنت و تنظیمات Firebase را بررسی کنید."
    }
}
