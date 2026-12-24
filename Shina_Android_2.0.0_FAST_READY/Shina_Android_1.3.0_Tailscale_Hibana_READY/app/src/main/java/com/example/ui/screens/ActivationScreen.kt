package com.example.ui.screens

import android.content.Context
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.ShinaCyan
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
fun ActivationGate(
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val preferences = remember(context) {
        context.getSharedPreferences("shina_activation", Context.MODE_PRIVATE)
    }
    var consentAccepted by remember {
        mutableStateOf(preferences.getBoolean("terms_accepted_v1", false))
    }

    if (consentAccepted) {
        content()
        return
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
                    Text(
                        "اطلاعات و حریم خصوصی",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "برای استفاده از امکانات آفلاین نیازی به ورود نیست. برای اتصال به حساب و سرویس آنلاین شینا، شماره موبایل و کد تأیید شما مستقیماً از طریق اتصال امن به سرور شینا بررسی می‌شود؛ فعال‌سازی پیامکی جداگانه از طرف Firebase انجام نمی‌شود.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "مجوزهای میکروفون، مخاطبین و مکان فقط هنگام استفاده از قابلیت مربوطه و جداگانه درخواست می‌شوند.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            preferences.edit().putBoolean("terms_accepted_v1", true).apply()
                            consentAccepted = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("متوجه شدم و ادامه")
                    }
                    Text(
                        "در صورت عدم موافقت، می‌توانید از برنامه خارج شوید.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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


private fun normalizePhoneDigits(value: String): String = buildString(value.length) {
    value.forEach { ch ->
        when (ch) {
            in '۰'..'۹' -> append(('0'.code + ch.code - '۰'.code).toChar())
            in '٠'..'٩' -> append(('0'.code + ch.code - '٠'.code).toChar())
            in '0'..'9' -> append(ch)
        }
    }
}.take(11)

/** Full-screen phone/OTP entry using the existing Shina server authentication flow. */
@Composable
fun PhoneLoginScreen(
    phone: String,
    otpCode: String,
    otpSent: Boolean,
    isLoading: Boolean,
    infoMessage: String?,
    errorMessage: String?,
    resendSeconds: Int,
    onPhoneChange: (String) -> Unit,
    onOtpChange: (String) -> Unit,
    onRequestOtp: () -> Unit,
    onVerifyOtp: () -> Unit,
    onResendOtp: () -> Unit,
    onChangePhone: () -> Unit,
    onContinueOffline: () -> Unit
) {
    val context = LocalContext.current
    val preferences = remember(context) {
        context.getSharedPreferences("shina_activation", Context.MODE_PRIVATE)
    }
    var termsAccepted by remember {
        mutableStateOf(preferences.getBoolean("terms_accepted_v1", false))
    }
    var showPolicy by remember { mutableStateOf(false) }
    val phoneValid = phone.length == 11 && phone.startsWith("09")
    val otpValid = normalizePhoneDigits(otpCode).length == 6

    val motion = rememberInfiniteTransition(label = "phone_login_mascot")
    val mascotFloat by motion.animateFloat(
        initialValue = -4f,
        targetValue = 4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200),
            repeatMode = RepeatMode.Reverse
        ),
        label = "phone_login_mascot_float"
    )
    val glowAlpha by motion.animateFloat(
        initialValue = 0.20f,
        targetValue = 0.38f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600),
            repeatMode = RepeatMode.Reverse
        ),
        label = "phone_login_glow"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF061426),
                        Color(0xFF0B1B35),
                        Color(0xFF171A3B),
                        Color(0xFF11182F)
                    )
                )
            )
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 100.dp, y = 110.dp)
                .size(260.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0xFF1C9FBF).copy(alpha = 0.18f), Color.Transparent)
                    ),
                    CircleShape
                )
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .offset(x = (-105).dp, y = (-70).dp)
                .size(290.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0xFF7169D9).copy(alpha = 0.18f), Color.Transparent)
                    ),
                    CircleShape
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(6.dp))
            Text(
                "SHINA ASSISTANT",
                style = MaterialTheme.typography.titleLarge.copy(letterSpacing = 1.1.sp),
                color = Color(0xFFF4F8FF),
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(Modifier.height(3.dp))
            Text(
                "دستیار هوشمند فارسی",
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFFB8C8DF)
            )

            Spacer(Modifier.height(12.dp))
            Box(modifier = Modifier.size(190.dp), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(178.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    ShinaCyan.copy(alpha = glowAlpha),
                                    Color(0xFF3656A0).copy(alpha = glowAlpha * 0.46f),
                                    Color.Transparent
                                )
                            )
                        )
                        .border(1.dp, ShinaCyan.copy(alpha = glowAlpha + 0.12f), CircleShape)
                )
                Image(
                    painter = painterResource(R.drawable.shina_robot_mascot),
                    contentDescription = "ربات شینا",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(170.dp)
                        .offset(y = mascotFloat.dp)
                        .graphicsLayer {
                            scaleX = 1f + glowAlpha * 0.035f
                            scaleY = 1f + glowAlpha * 0.035f
                        }
                )
            }

            Text(
                text = if (otpSent) "کد ورودت رو وارد کن" else "شماره‌ات رو وارد کن",
                style = MaterialTheme.typography.headlineMedium,
                color = Color(0xFFF7F9FF),
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (otpSent) "کد شش‌رقمی پیامک‌شده رو وارد کن تا وارد حساب شینا بشی."
                else "کد ورود رو برات پیامک می‌کنیم.",
                style = MaterialTheme.typography.bodyLarge,
                color = Color(0xFFB7C7DE),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))

            Surface(
                modifier = Modifier.fillMaxWidth().border(1.dp, Color(0x665A789E), RoundedCornerShape(28.dp)),
                shape = RoundedCornerShape(28.dp),
                color = Color(0xB9152944)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            if (otpSent) "کد تأیید پیامکی" else "شماره موبایل",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color(0xFFF0F5FF),
                            fontWeight = FontWeight.Bold
                        )
                        Text("🇮🇷  ایران", style = MaterialTheme.typography.bodyMedium, color = Color(0xFFB7C7DE))
                    }

                    if (!otpSent) {
                        OutlinedTextField(
                            value = phone,
                            onValueChange = { onPhoneChange(normalizePhoneDigits(it)) },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !isLoading,
                            singleLine = true,
                            placeholder = { Text("09xxxxxxxxx", color = Color(0xFF8095B4), letterSpacing = 2.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
                            shape = RoundedCornerShape(22.dp),
                            textStyle = MaterialTheme.typography.headlineSmall.copy(
                                textAlign = TextAlign.Center,
                                letterSpacing = 2.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                cursorColor = ShinaCyan,
                                focusedBorderColor = ShinaCyan,
                                unfocusedBorderColor = Color(0x665A789E),
                                focusedContainerColor = Color(0xB20C1D35),
                                unfocusedContainerColor = Color(0xB20C1D35),
                                disabledTextColor = Color(0xFF8095B4)
                            )
                        )
                        Text(
                            if (phone.isBlank()) "شماره را با ۰۹ شروع کن." else if (phoneValid) {
                                "شماره آمادهٔ دریافت کد ورود است."
                            } else {
                                "شماره باید ۱۱ رقم و با ۰۹ شروع شود."
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (phoneValid) ShinaCyan else Color(0xFF9EACC3)
                        )
                    } else {
                        OutlinedTextField(
                            value = otpCode,
                            onValueChange = { onOtpChange(normalizePhoneDigits(it).take(6)) },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !isLoading,
                            singleLine = true,
                            placeholder = { Text("------", color = Color(0xFF8095B4), letterSpacing = 8.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                            shape = RoundedCornerShape(22.dp),
                            textStyle = MaterialTheme.typography.headlineSmall.copy(
                                textAlign = TextAlign.Center,
                                letterSpacing = 9.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                cursorColor = ShinaCyan,
                                focusedBorderColor = ShinaCyan,
                                unfocusedBorderColor = Color(0x665A789E),
                                focusedContainerColor = Color(0xB20C1D35),
                                unfocusedContainerColor = Color(0xB20C1D35),
                                disabledTextColor = Color(0xFF8095B4)
                            )
                        )
                        Text("کد برای شمارهٔ $phone ارسال شده است.", style = MaterialTheme.typography.labelMedium, color = Color(0xFF9EACC3))
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Surface(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                    .clickable(enabled = !isLoading) { termsAccepted = !termsAccepted },
                color = Color.Transparent
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = termsAccepted,
                        onCheckedChange = { termsAccepted = it },
                        enabled = !isLoading,
                        colors = CheckboxDefaults.colors(
                            checkedColor = ShinaCyan,
                            uncheckedColor = Color(0xFF8DA2BE),
                            checkmarkColor = Color(0xFF062136)
                        )
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text("قوانین و حریم خصوصی شینا را می‌پذیرم", color = Color(0xFFDCE7F6), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { showPolicy = true }, contentPadding = PaddingValues(0.dp)) {
                            Text("مشاهدهٔ قوانین و حریم خصوصی", color = ShinaCyan)
                        }
                    }
                }
            }

            if (!infoMessage.isNullOrBlank()) {
                Text(infoMessage, color = ShinaCyan, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
            if (!errorMessage.isNullOrBlank()) {
                Text(errorMessage, color = Color(0xFFFF9EAE), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }

            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    preferences.edit().putBoolean("terms_accepted_v1", true).apply()
                    if (otpSent) onVerifyOtp() else onRequestOtp()
                },
                enabled = termsAccepted && !isLoading && (if (otpSent) otpValid else phoneValid),
                modifier = Modifier.fillMaxWidth().height(62.dp),
                shape = RoundedCornerShape(30.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ShinaCyan,
                    contentColor = Color(0xFF062136),
                    disabledContainerColor = Color(0xFF42536A),
                    disabledContentColor = Color(0xFF9BAAC0)
                )
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = Color(0xFF062136))
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    if (isLoading) "در حال بررسی..." else if (otpSent) "تأیید کد و ورود" else "دریافت کد ورود",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            if (otpSent) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(enabled = !isLoading && resendSeconds == 0, onClick = onResendOtp) {
                        Text(if (resendSeconds > 0) "ارسال دوباره کد (${resendSeconds} ثانیه)" else "ارسال دوباره کد", color = ShinaCyan)
                    }
                    Text("•", color = Color(0xFF7F92AC))
                    TextButton(enabled = !isLoading, onClick = onChangePhone) {
                        Text("تغییر شماره", color = Color(0xFFB8C8DF))
                    }
                }
            }

            TextButton(enabled = !isLoading && termsAccepted, onClick = onContinueOffline) {
                Text("فعلاً با امکانات آفلاین ادامه می‌دهم", color = Color(0xFFB8C8DF))
            }

            Spacer(Modifier.height(8.dp))
            Text(
                "ورود با شماره و کد یک‌بارمصرف انجام می‌شود. مجوزهای گوشی فقط هنگام نیاز درخواست می‌شوند.",
                color = Color(0xFF8195B1),
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center
            )
        }
    }

    if (showPolicy) {
        AlertDialog(
            onDismissRequest = { showPolicy = false },
            title = { Text("قوانین و حریم خصوصی شینا") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("برای ورود، شمارهٔ موبایل و کد یک‌بارمصرف به سرور شینا ارسال می‌شوند تا حساب شما شناسایی یا ایجاد شود.")
                    Text("مجوزهای میکروفون، مخاطبین، دوربین و موقعیت مکانی جداگانه و هنگام استفاده از قابلیت مربوطه درخواست می‌شوند.")
                    Text("فرمان‌ها و گفت‌وگوهایی که از سرویس آنلاین استفاده می‌کنند برای پردازش به سرور شینا ارسال می‌شوند. امکانات محلی به مجوزهای همان قابلیت وابسته‌اند.")
                    Text("با رد هر مجوز، قابلیت وابسته به آن مجوز در دسترس نخواهد بود.")
                }
            },
            confirmButton = { TextButton(onClick = { showPolicy = false }) { Text("متوجه شدم") } }
        )
    }
}
