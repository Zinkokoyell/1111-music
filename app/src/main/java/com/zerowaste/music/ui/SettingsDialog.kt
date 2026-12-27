package com.zerowaste.music.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.zerowaste.music.player.PlaybackTransitionSettings
import com.zerowaste.music.ui.theme.LocalLiquidGlassColors
import com.zerowaste.music.ui.theme.ThemeMode
import com.zerowaste.music.voice.VoiceSettingsStore

@Composable
fun SettingsScreen(
    onDismissRequest: () -> Unit,
    apiKeyInput: String,
    onApiKeyChange: (String) -> Unit,
    onSaveApiKey: () -> Unit,
    keyStatus: String,
    keyStatusColor: Color,
    voiceLanguage: String,
    onLanguageChange: (String) -> Unit,
    ttsEnabled: Boolean,
    onTtsToggle: (Boolean) -> Unit,
    showAliasResetConfirmation: Boolean,
    onShowAliasResetConfirmation: () -> Unit,
    onAliasResetConfirm: () -> Unit,
    onAliasResetCancel: () -> Unit,
    blurEnabled: Boolean,
    onBlurToggle: (Boolean) -> Unit,
    themeMode: ThemeMode = ThemeMode.DARK,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    onOpenEqualizer: () -> Unit = {},
    backdrop: LayerBackdrop? = null
) {
    val colors = LocalLiquidGlassColors.current
    val context = LocalContext.current
    remember { PlaybackTransitionSettings.bind(context) }
    val gaplessEnabled by PlaybackTransitionSettings.gaplessEnabled.collectAsState()
    val crossfadeSeconds by PlaybackTransitionSettings.crossfadeSeconds.collectAsState()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val dismissKeyboard = {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        Unit
    }
    val cloudStatus = when {
        keyStatus.contains("proxy", ignoreCase = true) -> "Cloud Proxy Ready"
        apiKeyInput.isNotBlank() -> "Personal Key Ready"
        else -> "Offline Only"
    }
    val segmentedShape = RoundedCornerShape(18.dp)
    val segmentedFill = if (colors.isLight) colors.textPrimary.copy(alpha = 0.05f) else colors.textPrimary.copy(alpha = 0.04f)

    BackHandler(onBack = onDismissRequest)

    val groupedBackground = if (colors.isLight) Color(0xFFF2F2F7) else Color.Black

    Box(
        Modifier
            .fillMaxSize()
            .background(groupedBackground)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onDismissRequest,
                    modifier = Modifier
                        .size(44.dp)
                        .settingsCard(CircleShape)
                ) {
                    Icon(
                        LiquidGlassIcons.ArrowBack,
                        contentDescription = "Back",
                        tint = colors.textPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    "Settings",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f)
                )
            }
            Box(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(top = 28.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                val themeIcon = when (themeMode) {
                    ThemeMode.DARK -> SettingsIcons.DarkMode
                    ThemeMode.LIGHT -> SettingsIcons.LightMode
                    ThemeMode.SYSTEM -> SettingsIcons.Computer
                }
                SettingsSection("Appearance", SettingsIcons.Palette) {
                    SettingLabel(themeIcon, "Theme", "Choose light, dark, or system appearance")
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(segmentedShape)
                            .background(segmentedFill)
                            .border(0.5.dp, settingsHairline(colors.isLight), segmentedShape)
                            .padding(4.dp)
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            val selected = themeMode == mode
                            val label = when (mode) {
                                ThemeMode.DARK -> "Dark"
                                ThemeMode.LIGHT -> "Light"
                                ThemeMode.SYSTEM -> "System"
                            }
                            val icon = when (mode) {
                                ThemeMode.DARK -> SettingsIcons.DarkMode
                                ThemeMode.LIGHT -> SettingsIcons.LightMode
                                ThemeMode.SYSTEM -> SettingsIcons.Computer
                            }
                            Row(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) colors.pillActiveBg else Color.Transparent)
                                    .clickable { onThemeModeChange(mode) }
                                    .padding(vertical = 9.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    icon,
                                    contentDescription = null,
                                    tint = if (selected) colors.pillActiveText else colors.pillInactiveText,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    label,
                                    color = if (selected) colors.pillActiveText else colors.pillInactiveText,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }

                SettingsSection("Voice & Audio", SettingsIcons.Mic) {
                    SettingLabel(SettingsIcons.Translate, "Language", "Voice command language")
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(segmentedShape)
                            .background(segmentedFill)
                            .border(0.5.dp, settingsHairline(colors.isLight), segmentedShape)
                            .padding(4.dp)
                    ) {
                        listOf(VoiceSettingsStore.BURMESE_LANGUAGE_TAG, VoiceSettingsStore.ENGLISH_LANGUAGE_TAG).forEach { language ->
                            val selected = voiceLanguage == language
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) colors.pillActiveBg else Color.Transparent)
                                    .clickable { onLanguageChange(language) }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    language,
                                    color = if (selected) colors.pillActiveText else colors.pillInactiveText,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                    SettingsSwitchRow(
                        SettingsIcons.VolumeUp,
                        "Voice Reply (TTS)",
                        "Speak assistant replies aloud",
                        ttsEnabled,
                        onTtsToggle
                    )
                    SettingsSwitchRow(
                        SettingsIcons.Gapless,
                        "Gapless Playback",
                        "Seamless handoff between queued tracks",
                        gaplessEnabled,
                        PlaybackTransitionSettings::setGaplessEnabled
                    )
                    SettingLabel(SettingsIcons.Opacity, "Crossfade", "Fade out and in at track boundaries")
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(segmentedShape)
                            .background(segmentedFill)
                            .border(0.5.dp, settingsHairline(colors.isLight), segmentedShape)
                            .padding(4.dp)
                    ) {
                        listOf(0 to "Off", 3 to "3s", 5 to "5s").forEach { (seconds, label) ->
                            val selected = crossfadeSeconds == seconds
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) colors.pillActiveBg else Color.Transparent)
                                    .clickable { PlaybackTransitionSettings.setCrossfadeSeconds(seconds) }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    label,
                                    color = if (selected) colors.pillActiveText else colors.pillInactiveText,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                    SettingsActionRow(
                        SettingsIcons.GraphicEq,
                        "Equalizer (16-Band)",
                        "Shape bass, mids, and treble",
                        onOpenEqualizer
                    )
                }

                SettingsSection("AI & Cloud", SettingsIcons.Cloud) {
                    SettingLabel(SettingsIcons.VpnKey, "Gemini API Key", cloudStatus)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val fieldShape = RoundedCornerShape(14.dp)
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(fieldShape)
                                .background(segmentedFill)
                                .border(1.dp, colors.rimColor, fieldShape)
                                .padding(horizontal = 12.dp, vertical = 11.dp)
                        ) {
                            BasicTextField(
                                value = apiKeyInput,
                                onValueChange = onApiKeyChange,
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.textPrimary),
                                cursorBrush = SolidColor(colors.textPrimary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { dismissKeyboard() }),
                                decorationBox = { inner ->
                                    if (apiKeyInput.isEmpty()) {
                                        Text("Paste key", color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
                                    }
                                    inner()
                                }
                            )
                        }
                        GlassAction("Save", onClick = { dismissKeyboard(); onSaveApiKey() })
                    }
                    Text(
                        keyStatus,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (colors.isLight) colors.textSecondary else keyStatusColor
                    )
                }

                SettingsSection("Advanced & Cache", SettingsIcons.Tune) {
                    SettingsActionRow(
                        SettingsIcons.Refresh,
                        "Reset Learned Aliases",
                        "Clear saved voice-to-track matches",
                        onShowAliasResetConfirmation
                    )
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .background(Brush.verticalGradient(listOf(groupedBackground, Color.Transparent)))
            )
            }
        }
    }

    if (showAliasResetConfirmation) {
        Dialog(
            onDismissRequest = onAliasResetCancel,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.48f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onAliasResetCancel
                    ),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    Modifier
                        .fillMaxWidth(0.86f)
                        .clip(SettingsAlertShape)
                        .background(if (colors.isLight) Color(0xFFF8F8FA).copy(alpha = 0.96f) else Color(0xFF1C1C1E).copy(alpha = 0.96f))
                        .border(0.5.dp, settingsHairline(colors.isLight), SettingsAlertShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                        .padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Reset learned aliases?",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary
                    )
                    Text(
                        "This removes all learned aliases from the music library.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onAliasResetCancel) {
                            Text("Cancel", color = colors.textSecondary)
                        }
                        TextButton(onClick = onAliasResetConfirm) {
                            Text("Reset", color = Color(0xFFFF3B30), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

private val SettingsAlertShape = RoundedCornerShape(24.dp)

private fun settingsHairline(isLight: Boolean): Color =
    if (isLight) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.12f)

@Composable
private fun Modifier.settingsCard(shape: Shape): Modifier {
    val colors = LocalLiquidGlassColors.current
    val fill = if (colors.isLight) Color.White else Color(0xFF1C1C1E)
    return this
        .clip(shape)
        .background(fill, shape)
        .border(0.5.dp, settingsHairline(colors.isLight), shape)
}

@Composable
private fun SettingsSection(
    title: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LocalLiquidGlassColors.current
    val cardShape = remember { RoundedCornerShape(20.dp) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(icon, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(18.dp))
            Text(title, color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
        }
        Column(
            Modifier
                .fillMaxWidth()
                .settingsCard(cardShape)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content
        )
    }
}

@Composable
private fun IconBadge(icon: ImageVector) {
    val colors = LocalLiquidGlassColors.current
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (colors.isLight) colors.textPrimary.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.06f))
            .border(0.8.dp, colors.rimColor, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun SettingLabel(icon: ImageVector, title: String, subtitle: String?) {
    val colors = LocalLiquidGlassColors.current
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        IconBadge(icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = colors.textPrimary, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            if (subtitle != null) {
                Text(subtitle, color = colors.textSecondary, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = LocalLiquidGlassColors.current
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        IconBadge(icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = colors.textPrimary, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, color = colors.textSecondary, style = MaterialTheme.typography.labelSmall)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, colors = settingsSwitchColors())
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val colors = LocalLiquidGlassColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        IconBadge(icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = colors.textPrimary, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, color = colors.textSecondary, style = MaterialTheme.typography.labelSmall)
        }
        Icon(SettingsIcons.ChevronRight, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun settingsSwitchColors(): SwitchColors {
    val colors = LocalLiquidGlassColors.current
    return SwitchDefaults.colors(
        checkedThumbColor = Color.White,
        checkedTrackColor = if (colors.isLight) colors.pillActiveBg else Color(0xFF94A3B8),
        checkedBorderColor = if (colors.isLight) colors.pillActiveBg else Color(0xFFCBD5E1),
        uncheckedThumbColor = if (colors.isLight) Color.White else Color(0xFF94A3B8),
        uncheckedTrackColor = if (colors.isLight) Color(0xFFE5E5EA) else Color(0xFF1E293B),
        uncheckedBorderColor = if (colors.isLight) Color(0xFFC7C7CC) else Color(0xFF64748B)
    )
}

@Composable
private fun GlassAction(label: String, onClick: () -> Unit, outlined: Boolean = false) {
    val colors = LocalLiquidGlassColors.current
    val shape = RoundedCornerShape(18.dp)
    val fill = if (outlined) Color.Transparent else if (colors.isLight) Color(0x14000000) else Color.White.copy(alpha = .10f)
    val rim = if (colors.isLight) Color(0x26000000) else Color.White.copy(alpha = .24f)
    Text(
        label,
        Modifier
            .clip(shape)
            .background(fill)
            .then(if (outlined) Modifier.border(1.dp, rim, shape) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        color = colors.textPrimary,
        style = MaterialTheme.typography.labelLarge
    )
}

private object SettingsIcons {
    val Palette = icon("Palette", "M12 2C6.49 2 2 6.49 2 12s4.49 10 10 10c1.38 0 2.5-1.12 2.5-2.5 0-.61-.23-1.2-.64-1.67-.08-.1-.13-.21-.13-.33 0-.28.22-.5.5-.5H16c3.31 0 6-2.69 6-6 0-4.96-4.49-9-10-9zm-5.5 9c-.83 0-1.5-.67-1.5-1.5S5.67 8 6.5 8 8 8.67 8 9.5 7.33 11 6.5 11zm3-4C8.67 7 8 6.33 8 5.5S8.67 4 9.5 4s1.5.67 1.5 1.5S10.33 7 9.5 7zm5 0c-.83 0-1.5-.67-1.5-1.5S13.67 4 14.5 4s1.5.67 1.5 1.5S15.33 7 14.5 7zm3 4c-.83 0-1.5-.67-1.5-1.5S16.67 8 17.5 8s1.5.67 1.5 1.5-.67 1.5-1.5 1.5z")
    val DarkMode = icon("DarkMode", "M12 3c-4.97 0-9 4.03-9 9s4.03 9 9 9 9-4.03 9-9c0-.46-.04-.92-.1-1.36-.98 1.37-2.58 2.26-4.4 2.26-2.98 0-5.4-2.42-5.4-5.4 0-1.81.89-3.42 2.26-4.4-.44-.06-.9-.1-1.36-.1z")
    val LightMode = icon("LightMode", "M12 7c-2.76 0-5 2.24-5 5s2.24 5 5 5 5-2.24 5-5-2.24-5-5-5zM2 13h2c.55 0 1-.45 1-1s-.45-1-1-1H2c-.55 0-1 .45-1 1s.45 1 1 1zm18 0h2c.55 0 1-.45 1-1s-.45-1-1-1h-2c-.55 0-1 .45-1 1s.45 1 1 1zM11 2v2c0 .55.45 1 1 1s1-.45 1-1V2c0-.55-.45-1-1-1s-1 .45-1 1zm0 18v2c0 .55.45 1 1 1s1-.45 1-1v-2c0-.55-.45-1-1-1s-1 .45-1 1zM5.99 4.58c-.39-.39-1.03-.39-1.41 0-.39.39-.39 1.03 0 1.41l1.06 1.06c.39.39 1.03.39 1.41 0s.39-1.03 0-1.41L5.99 4.58zm12.37 12.37c-.39-.39-1.03-.39-1.41 0-.39.39-.39 1.03 0 1.41l1.06 1.06c.39.39 1.03.39 1.41 0 .39-.39.39-1.03 0-1.41l-1.06-1.06zm1.06-10.96c.39-.39.39-1.03 0-1.41-.39-.39-1.03-.39-1.41 0l-1.06 1.06c-.39.39-.39 1.03 0 1.41s1.03.39 1.41 0l1.06-1.06zM7.05 18.36c.39-.39.39-1.03 0-1.41-.39-.39-1.03-.39-1.41 0l-1.06 1.06c-.39.39-.39 1.03 0 1.41s1.03.39 1.41 0l1.06-1.06z")
    val Computer = icon("Computer", "M20 18c1.1 0 1.99-.9 1.99-2L22 6c0-1.1-.9-2-2-2H4c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2H0v2h24v-2h-4zM4 6h16v10H4V6z")
    val Mic = icon("Mic", "M12 14c1.66 0 2.99-1.34 2.99-3L15 5c0-1.66-1.34-3-3-3S9 3.34 9 5v6c0 1.66 1.34 3 3 3zm5.3-3c0 3-2.54 5.1-5.3 5.1S6.7 14 6.7 11H5c0 3.41 2.72 6.23 6 6.72V21h2v-3.28c3.28-.48 6-3.3 6-6.72h-1.7z")
    val Translate = icon("Translate", "M12.87 15.07l-2.54-2.51.03-.03c1.74-1.94 2.98-4.17 3.71-6.53H17V4h-7V2H8v2H1v1.99h11.17C11.5 7.92 10.44 9.75 9 11.35 8.07 10.32 7.3 9.19 6.69 8h-2c.73 1.63 1.73 3.17 2.98 4.56l-5.09 5.02L4 19l5-5 3.11 3.11.76-2.04zM18.5 10h-2L12 22h2l1.12-3h4.75L21 22h2l-4.5-12zm-2.62 7l1.62-4.33L19.12 17h-3.24z")
    val Gapless = icon("Gapless", "M4 7h12v10H4V7zm14 0h2v10h-2V7zM7.5 9.5v5l4.5-2.5-4.5-2.5z")
    val VolumeUp = icon("VolumeUp", "M3 9v6h4l5 5V4L7 9H3zm13.5 3c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-.73 2.5-2.25 2.5-4.02zM14 3.23v2.06c2.89.86 5 3.54 5 6.71s-2.11 5.85-5 6.71v2.06c4.01-.91 7-4.49 7-8.77s-2.99-7.86-7-8.77z")
    val GraphicEq = icon("GraphicEq", "M7 18h2V6H7v12zm4 0h2V4h-2v14zm-8 0h2v-8H3v8zm12-5h2V9h-2v4zm4 5h2V7h-2v11z")
    val Cloud = icon("Cloud", "M19.35 10.04C18.67 6.59 15.64 4 12 4 9.11 4 6.6 5.64 5.35 8.04 2.34 8.36 0 10.91 0 14c0 3.31 2.69 6 6 6h13c2.76 0 5-2.24 5-5 0-2.64-2.05-4.78-4.65-4.96z")
    val VpnKey = icon("VpnKey", "M12.65 10C11.83 7.67 9.61 6 7 6c-3.31 0-6 2.69-6 6s2.69 6 6 6c2.61 0 4.83-1.67 5.65-4H17v4h4v-4h2v-4H12.65zM7 14c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2z")
    val Tune = icon("Tune", "M3 17v2h6v-2H3zM3 5v2h10V5H3zm10 16v-2h8v-2h-8v-2h-2v6h2zM7 9v2H3v2h4v2h2V9H7zm14 4v-2H11v2h10zm-6-4h2V7h4V5h-4V3h-2v6z")
    val Opacity = icon("Opacity", "M17.66 8L12 2.35 6.34 8C4.78 9.56 4 11.64 4 13.64s.78 4.11 2.34 5.67 3.61 2.35 5.66 2.35 4.1-.79 5.66-2.35 2.34-3.61 2.34-5.67S19.22 9.56 17.66 8zM6 14c.01-2 .62-3.45 1.62-4.47L12 5.13l4.41 4.36C17.39 10.52 18 11.98 18 14c0 3.31-2.69 6-6 6s-6-2.69-6-6z")
    val Refresh = icon("Refresh", "M17.65 6.35C16.2 4.9 14.21 4 12 4c-4.42 0-7.99 3.58-7.99 8s3.57 8 7.99 8c3.73 0 6.84-2.55 7.73-6h-2.08c-.82 2.33-3.04 4-5.65 4-3.31 0-6-2.69-6-6s2.69-6 6-6c1.66 0 3.14.69 4.22 1.78L13 11h7V4l-2.35 2.35z")
    val ChevronRight = icon("ChevronRight", "M10 6L8.59 7.41 13.17 12l-4.58 4.59L10 18l6-6z")

    private fun icon(name: String, data: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(pathData = PathParser().parsePathString(data).toNodes(), fill = SolidColor(Color.White))
            .build()
}
