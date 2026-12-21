package com.example.ui.screens

import android.app.Activity
import android.content.Context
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
import androidx.compose.runtime.LaunchedEffect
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
import com.example.ai.ShinaServerClient
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

@Suppress("UNUSED_PARAMETER")
@Composable
fun ActivationGate(
    activity: Activity,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val preferences = remember(context) {
        context.getSharedPreferences("shina_activation", Context.MODE_PRIVATE)
    }
    val serverClient = remember(context) { ShinaServerClient(context) }
    val scope = rememberCoroutineScope()

    var consentAccepted by remember {
        mutableStateOf(preferences.getBoolean("terms_accepted_v1", false))
    }
    var authenticated by remember { mutableStateOf(false) }
    var checkingSession by remember { mutableStateOf(true) }
    var phoneNumber by remember { mutableStateOf("+98") }
    var smsCode by remember { mutableStateOf("") }
    var codeSent by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(serverClient) {
        authenticated = runCatching { serverClient.hasValidOrCachedSession() }
            .getOrDefault(false)
        checkingSession = false
    }

    if (consentAccepted && authenticated) {
        content()
        return
    }

    fun requestSms() {
        if (loading) return
        loading = true
        errorMessage = null
        infoMessage = null
        scope.launch {
            try {
                val message = serverClient.requestLoginOtp(phoneNumber)
                codeSent = true
                smsCode = ""
                infoMessage = message.ifBlank { "کد تأیید از سرور شینا درخواست شد؛ پیامک را بررسی کنید." }
            } catch (e: Exception) {
                errorMessage = e.localizedMessage ?: "ارسال کد از سرور شینا ناموفق بود."
            } finally {
                loading = false
            }
        }
    }

    fun verifySms() {
        if (loading) return
        loading = true
        errorMessage = null
        infoMessage = null
        scope.launch {
            try {
                serverClient.verifyLoginOtp(phoneNumber, smsCode)
                authenticated = true
                infoMessage = "ورود به سرور شینا موفق بود."
            } catch (e: Exception) {
                errorMessage = e.localizedMessage ?: "تأیید کد در سرور شینا ناموفق بود."
            } finally {
                loading = false
            }
        }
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
                            "برای ورود، شماره موبایل و کد یک‌بارمصرف فقط به سرور مرکزی شینا ارسال می‌شود. درخواست پیامک از مسیر امن سرور شینا انجام می‌شود و کد در همان سرور تأیید خواهد شد. در این مرحله از Firebase Phone Authentication برای ارسال یا تأیید پیامک استفاده نمی‌شود. مجوزهای میکروفون، مخاطبین و مکان فقط هنگام استفاده از قابلیت مربوطه جداگانه درخواست می‌شوند.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            "با انتخاب «بله، موافقم»، با ارسال شماره برای احراز هویت از طریق سرور شینا موافقت می‌کنید.",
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
                    } else if (checkingSession) {
                        CircularProgressIndicator()
                        Text("در حال بررسی نشست امن شینا…")
                    } else if (!codeSent) {
                        Text("ورود به سرور شینا", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("شماره موبایل را وارد کنید تا سرور شینا کد ورود را برایتان پیامک کند.")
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
                            enabled = !loading && phoneNumber.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (loading) CircularProgressIndicator()
                            else Text("ارسال کد از سرور شینا")
                        }
                    } else {
                        Text("تأیید کد ورود شینا", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("کد پیامک‌شده به $phoneNumber را وارد کنید.")
                        OutlinedTextField(
                            value = smsCode,
                            onValueChange = { smsCode = it.filter { ch ->
                                ch.isDigit() || ch in '۰'..'۹' || ch in '٠'..'٩'
                            }.take(8) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("کد تأیید پیامکی") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            visualTransformation = PasswordVisualTransformation(),
                            enabled = !loading
                        )
                        Button(
                            onClick = { verifySms() },
                            enabled = !loading && smsCode.length in 4..8,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (loading) CircularProgressIndicator()
                            else Text("تأیید کد و ورود به شینا")
                        }
                        TextButton(
                            onClick = { requestSms() },
                            enabled = !loading,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("ارسال دوباره کد از سرور شینا") }
                        TextButton(
                            onClick = {
                                codeSent = false
                                smsCode = ""
                                errorMessage = null
                                infoMessage = null
                            },
                            enabled = !loading,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("تغییر شماره موبایل") }
                    }
                    if (!infoMessage.isNullOrBlank()) {
                        Text(
                            text = infoMessage.orEmpty(),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (!errorMessage.isNullOrBlank()) {
                        Text(
                            text = errorMessage.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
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
