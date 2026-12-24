package com.example.ui.screens

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ShinaSettings
import com.example.ui.theme.ShinaCardSurface
import com.example.ui.theme.ShinaCyan
import com.example.ui.theme.ShinaIndigo
import com.example.ui.theme.ShinaObsidian
import java.util.Locale

private data class SampleVoiceCommand(
    val icon: ImageVector,
    val title: String,
    val phrase: String
)

@Composable
fun CommandsSettingsScreen(
    settings: ShinaSettings,
    onWakeWordToggle: (Boolean) -> Unit,
    onVoiceReplyToggle: (Boolean) -> Unit,
    onAlarmSoundToggle: (Boolean) -> Unit,
    onSensitivityChange: (Float) -> Unit,
    onRunSampleCommand: (String) -> Unit,
    onInstallVoiceData: () -> Unit,
    onRecognitionSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sampleCommands = listOf(
        SampleVoiceCommand(Icons.Default.GraphicEq, "بیدار کردن شینا", "شینا"),
        SampleVoiceCommand(Icons.Default.MusicNote, "پخش موزیک", "شینا یک موزیک پخش کن"),
        SampleVoiceCommand(Icons.Default.Call, "تماس با مخاطب", "شینا به علی زنگ بزن"),
        SampleVoiceCommand(Icons.Outlined.Forum, "نوشتن پیامک", "شینا به شایان پیام بده"),
        SampleVoiceCommand(Icons.Outlined.Forum, "باز کردن تلگرام", "شینا تلگرام باز کن"),
        SampleVoiceCommand(Icons.Outlined.Forum, "باز کردن اینستاگرام", "شینا اینستاگرام باز کن"),
        SampleVoiceCommand(Icons.Default.FlashlightOn, "چراغ قوه گوشی", "شینا چراغ گوشی روشن کن"),
        SampleVoiceCommand(Icons.Default.DirectionsCar, "فعال‌سازی نگهبان رانندگی", "شینا حالت رانندگی رو فعال کن")
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(ShinaObsidian, MaterialTheme.colorScheme.surface)
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .align(Alignment.Center)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stringResource(R.string.tab_commands),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )

            Card(
                colors = CardDefaults.cardColors(containerColor = ShinaCardSurface),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("موتور گفتار فارسی", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        "برای نصب صدای فارسی روی گوشی، موتور گفتار پیش‌فرض اندروید را باز کن. وجود صدای فارسی به موتور نصب‌شده بستگی دارد؛ اگر روی گوشی نباشد، شینا هنگام اتصال به سرور از صدای عصبی زن یا مرد استفاده می‌کند.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    androidx.compose.material3.Button(
                        onClick = onInstallVoiceData,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.RecordVoiceOver, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("بررسی و نصب دادهٔ صدای فارسی")
                    }
                    Text(
                        "شنیدن فارسی (تبدیل گفتار به متن)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "این بخش موتور تشخیص گفتار گوشی را تنظیم می‌کند. اگر ارائه‌دهندهٔ گفتار، مدل فارسی آفلاین داشته باشد می‌توان آن را از تنظیمات همان سرویس دریافت کرد؛ پشتیبانی فارسی و آفلاین روی همهٔ گوشی‌ها یکسان نیست.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    androidx.compose.material3.OutlinedButton(
                        onClick = onRecognitionSettings,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.GraphicEq, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("تنظیم موتور شنیدن و زبان فارسی")
                    }
                    val manufacturer = Build.MANUFACTURER.orEmpty().lowercase(Locale.ROOT)
                    val backgroundHint = when {
                        manufacturer.contains("samsung") ->
                            "در گوشی‌های سامسونگ، اگر شنود پس‌زمینه متوقف شد، شینا را از Sleeping apps و Deep sleeping apps خارج و در Never sleeping apps قرار بده."
                        manufacturer.contains("xiaomi") || manufacturer.contains("redmi") || manufacturer.contains("poco") ->
                            "در گوشی‌های شیائومی، اجرای پس‌زمینه و شروع خودکار را برای شینا مجاز کن و محدودیت Battery saver را بردار."
                        manufacturer.contains("huawei") || manufacturer.contains("honor") ->
                            "در گوشی‌های هواوی و آنر، شینا را در App launch به حالت مدیریت دستی ببر و اجرای پس‌زمینه را مجاز کن."
                        manufacturer.contains("oppo") || manufacturer.contains("realme") || manufacturer.contains("vivo") ->
                            "در این گوشی، محدودیت مصرف باتری و اجرای پس‌زمینه شینا را در تنظیمات باتری بررسی و مجاز کن."
                        else ->
                            "اگر شنود پس‌زمینه متوقف شد، محدودیت باتری و اجرای پس‌زمینه شینا را در تنظیمات سیستم مجاز کن."
                    }
                    Text(
                        "بیدارباش فقط پس از روشن‌کردن دستی این گزینه فعال می‌شود. با خاموش‌کردن آن، شنود متوقف می‌شود. تشخیص فعلی به سرویس گفتار نصب‌شده روی گوشی وابسته است و آفلاین‌بودن آن تضمین‌شده نیست. اندروید ممکن است به‌دلیل محدودیت‌های امنیتی یا باتری، اجرای پس‌زمینه را متوقف کند.\n\n$backgroundHint",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            // Settings Card
            Card(
                colors = CardDefaults.cardColors(containerColor = ShinaCardSurface),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    SettingsSwitchRow(
                        icon = Icons.Default.GraphicEq,
                        title = stringResource(R.string.settings_wake_word),
                        subtitle = "فقط با انتخاب خودت؛ شنود تا زمان خاموش‌کردن گزینه ادامه دارد",
                        checked = settings.wakeWordEnabled,
                        testTag = "switch_wake_word",
                        onCheckedChange = onWakeWordToggle
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                        modifier = Modifier.padding(vertical = 8.dp)
                    )

                    SettingsSwitchRow(
                        icon = Icons.Default.RecordVoiceOver,
                        title = stringResource(R.string.settings_voice_reply),
                        subtitle = stringResource(R.string.settings_voice_reply_desc),
                        checked = settings.voiceReplyEnabled,
                        testTag = "switch_voice_reply",
                        onCheckedChange = onVoiceReplyToggle
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                        modifier = Modifier.padding(vertical = 8.dp)
                    )

                    SettingsSwitchRow(
                        icon = Icons.Default.NotificationsActive,
                        title = stringResource(R.string.settings_alarm_sound),
                        subtitle = stringResource(R.string.settings_alarm_sound_desc),
                        checked = settings.alarmSoundEnabled,
                        testTag = "switch_alarm_sound",
                        onCheckedChange = onAlarmSoundToggle
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                        modifier = Modifier.padding(vertical = 10.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.settings_sensitivity),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = String.format(Locale.US, "%.1f ثانیه", settings.drowsinessThresholdSeconds),
                            style = MaterialTheme.typography.labelLarge,
                            color = ShinaCyan
                        )
                    }
                    Slider(
                        value = settings.drowsinessThresholdSeconds,
                        onValueChange = onSensitivityChange,
                        valueRange = 0.8f..2.5f,
                        colors = SliderDefaults.colors(
                            thumbColor = ShinaCyan,
                            activeTrackColor = ShinaCyan
                        ),
                        modifier = Modifier.testTag("drowsiness_sensitivity_slider")
                    )
                }
            }

            // Interactive Sample Voice Commands Card
            Text(
                text = stringResource(R.string.commands_guide_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )

            Card(
                colors = CardDefaults.cardColors(containerColor = ShinaCardSurface),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(vertical = 6.dp)) {
                    sampleCommands.forEachIndexed { index, cmd ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onRunSampleCommand(cmd.phrase) }
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                .testTag("sample_command_$index"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = cmd.icon,
                                contentDescription = null,
                                tint = ShinaCyan,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = cmd.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "«${cmd.phrase}»",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ShinaIndigo
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (index < sampleCommands.lastIndex) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                    }
                }
            }

            // Developer and support contact card
            val uriHandler = LocalUriHandler.current
            Card(
                colors = CardDefaults.cardColors(containerColor = ShinaCardSurface),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Text(
                        "درباره شینا و تماس با ما",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "برنامه‌نویس: یحیی طاهری",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "تلفن پشتیبانی: 09901556094",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ShinaCyan,
                        modifier = Modifier.clickable {
                            uriHandler.openUri("tel:09901556094")
                        }
                    )
                    Text(
                        "ایمیل: yahyataheri1365@gmail.com",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ShinaCyan,
                        modifier = Modifier.clickable {
                            uriHandler.openUri("mailto:yahyataheri1365@gmail.com")
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = ShinaCyan,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ShinaObsidian,
                checkedTrackColor = ShinaCyan
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}
