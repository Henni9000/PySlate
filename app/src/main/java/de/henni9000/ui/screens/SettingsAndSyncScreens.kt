package de.henni9000.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Colorize
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import de.henni9000.editor.PythonDocEntry
import de.henni9000.model.ACCENT_SWATCHES
import de.henni9000.model.CloudProject
import de.henni9000.model.ConflictResolutionChoice
import de.henni9000.model.DEFAULT_TOOLBAR_KEYS
import de.henni9000.model.IdeSettings
import de.henni9000.model.MissingImportPrompt
import de.henni9000.model.SYNTAX_PRESETS
import de.henni9000.model.SyncConflict
import de.henni9000.model.SyncState
import de.henni9000.model.SyntaxColorPalette
import de.henni9000.model.parseHexColorInt
import de.henni9000.ui.components.monochromeTextFieldColors
import de.henni9000.ui.theme.JetBrainsMonoFontFamily
import de.henni9000.ui.theme.SlateBg
import de.henni9000.ui.theme.SlateBorder
import de.henni9000.ui.theme.SlateBorderStrong
import de.henni9000.ui.theme.SlateDimGray
import de.henni9000.ui.theme.SlateLightGray
import de.henni9000.ui.theme.SlateMutedGray
import de.henni9000.ui.theme.SlateSurface
import de.henni9000.ui.theme.SlateSurfaceContainer
import de.henni9000.ui.theme.SlateSurfaceHigh
import de.henni9000.ui.theme.SlateWarning
import de.henni9000.ui.theme.SlateWhite
import de.henni9000.update.AppReleaseInfo
import de.henni9000.update.AppVersion
import de.henni9000.update.GitHubUpdateChecker
import de.henni9000.update.UpdateCheckResult
import kotlin.math.roundToInt

private enum class SettingsTab(val label: String) {
    APPEARANCE("Appearance"),
    EDITOR("Editor"),
    TOOLBAR("Toolbar"),
    RUNTIME_GIT("Runtime"),
    UPDATES("Updates")
}

private enum class ColorPickerTarget {
    NONE,
    ACCENT,
    TOKEN_KEYWORD,
    TOKEN_STRING,
    TOKEN_NUMBER,
    TOKEN_FUNCTION,
    TOKEN_BUILTIN,
    TOKEN_DECORATOR,
    TOKEN_SELF_VAR,
    TOKEN_OPERATOR,
    TOKEN_COMMENT,
    TOKEN_BACKGROUND
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: IdeSettings,
    gitToken: String,
    currentVersion: AppVersion,
    updateState: UpdateCheckResult,
    onUpdateSettings: ((IdeSettings) -> IdeSettings) -> Unit,
    onUpdateGitToken: (String) -> Unit,
    onResetToolbarKeys: () -> Unit,
    onCheckUpdates: () -> Unit,
    onOpenUpdateUrl: (String) -> Unit,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)

    var selectedTab by remember { mutableStateOf(SettingsTab.APPEARANCE) }
    var nameInput by remember(settings.gitUserName) { mutableStateOf(settings.gitUserName) }
    var emailInput by remember(settings.gitUserEmail) { mutableStateOf(settings.gitUserEmail) }
    var tokenInput by remember(gitToken) { mutableStateOf(gitToken) }
    var updateRepoInput by remember(settings.updateRepoSlug) { mutableStateOf(settings.updateRepoSlug) }
    var pickerTarget by remember { mutableStateOf(ColorPickerTarget.NONE) }

    val activePalette = remember(settings.syntaxThemeId, settings.customSyntaxSpec) {
        settings.resolveSyntaxPalette()
    }
    val accent = MaterialTheme.colorScheme.primary

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SlateBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Minimalist Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SlateSurface)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier.size(48.dp).testTag("settings_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Back to workspace",
                    tint = SlateWhite
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = "Settings",
                style = MaterialTheme.typography.titleMedium,
                color = SlateWhite,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .padding(end = 6.dp)
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { selectedTab = SettingsTab.UPDATES }
                    .testTag("settings_version_badge"),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(SlateSurfaceContainer)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (updateState is UpdateCheckResult.UpdateAvailable) {
                            "${currentVersion.formattedTag} · Update"
                        } else {
                            currentVersion.formattedTag
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = if (updateState is UpdateCheckResult.UpdateAvailable) accent else SlateMutedGray
                    )
                }
            }
        }

        // Clean Category Tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SlateSurface)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            SettingsTab.entries.forEach { tab ->
                val isSelected = selectedTab == tab
                Column(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                        .clickable { selectedTab = tab }
                        .padding(horizontal = 9.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isSelected) SlateWhite else SlateMutedGray,
                        maxLines = 1,
                        softWrap = false
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .width(28.dp)
                            .height(2.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(if (isSelected) accent else Color.Transparent)
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                when (selectedTab) {
                    SettingsTab.APPEARANCE -> {
                        item {
                            LivePythonPreviewCard(
                                palette = activePalette,
                                boldKeywords = settings.boldKeywords,
                                italicComments = settings.italicComments,
                                fontSizeSp = settings.fontSizeSp.coerceIn(11, 18)
                            )
                        }

                        item {
                            SettingsGroup(title = "UI Accent Color") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ACCENT_SWATCHES.forEach { swatch ->
                                        val selected = settings.accentColorHex.equals(swatch.hex, ignoreCase = true)
                                        val swatchColor = Color(parseHexColorInt(swatch.hex))
                                        Box(
                                            modifier = Modifier
                                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                                .clip(RoundedCornerShape(20.dp))
                                                .clickable {
                                                    onUpdateSettings { it.copy(accentColorHex = swatch.hex) }
                                                }
                                                .testTag("accent_swatch_${swatch.name.lowercase()}"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(20.dp))
                                                    .background(if (selected) swatchColor.copy(alpha = 0.18f) else SlateSurfaceContainer)
                                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(12.dp)
                                                        .clip(CircleShape)
                                                        .background(swatchColor)
                                                )
                                                Text(
                                                    swatch.name,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (selected) SlateWhite else SlateLightGray
                                                )
                                            }
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                            .clip(RoundedCornerShape(20.dp))
                                            .clickable { pickerTarget = ColorPickerTarget.ACCENT }
                                            .testTag("custom_accent_picker_button"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(20.dp))
                                                .background(accent.copy(alpha = 0.14f))
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(Icons.Outlined.Colorize, contentDescription = "Custom accent color", tint = accent, modifier = Modifier.size(15.dp))
                                            Text(settings.accentColorHex.uppercase(), style = MaterialTheme.typography.labelSmall, color = SlateWhite)
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            SettingsGroup(title = "Syntax Color Theme") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    SYNTAX_PRESETS.forEach { preset ->
                                        val selected = settings.syntaxThemeId == preset.id
                                        Column(
                                            modifier = Modifier
                                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(if (selected) accent.copy(alpha = 0.16f) else SlateSurfaceContainer)
                                                .clickable {
                                                    onUpdateSettings {
                                                        it.copy(
                                                            syntaxThemeId = preset.id,
                                                            customSyntaxSpec = preset.toCustomSpec()
                                                        )
                                                    }
                                                }
                                                .padding(horizontal = 12.dp, vertical = 9.dp)
                                                .testTag("syntax_preset_${preset.id}"),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                preset.displayName,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = if (selected) SlateWhite else SlateLightGray
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                listOf(
                                                    preset.keywordHex,
                                                    preset.functionHex,
                                                    preset.stringHex,
                                                    preset.numberHex,
                                                    preset.decoratorHex
                                                ).forEach { hex ->
                                                    Box(
                                                        modifier = Modifier
                                                            .size(9.dp)
                                                            .clip(CircleShape)
                                                            .background(Color(parseHexColorInt(hex)))
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            SettingsGroup(title = "Fine-Tune Token Colors") {
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    TokenColorPill("Keywords", activePalette.keywordHex) { pickerTarget = ColorPickerTarget.TOKEN_KEYWORD }
                                    TokenColorPill("Strings", activePalette.stringHex) { pickerTarget = ColorPickerTarget.TOKEN_STRING }
                                    TokenColorPill("Numbers", activePalette.numberHex) { pickerTarget = ColorPickerTarget.TOKEN_NUMBER }
                                    TokenColorPill("Functions", activePalette.functionHex) { pickerTarget = ColorPickerTarget.TOKEN_FUNCTION }
                                    TokenColorPill("Builtins", activePalette.builtinHex) { pickerTarget = ColorPickerTarget.TOKEN_BUILTIN }
                                    TokenColorPill("Decorators", activePalette.decoratorHex) { pickerTarget = ColorPickerTarget.TOKEN_DECORATOR }
                                    TokenColorPill("self / Bool", activePalette.selfVarHex) { pickerTarget = ColorPickerTarget.TOKEN_SELF_VAR }
                                    TokenColorPill("Operators", activePalette.operatorHex) { pickerTarget = ColorPickerTarget.TOKEN_OPERATOR }
                                    TokenColorPill("Comments", activePalette.commentHex) { pickerTarget = ColorPickerTarget.TOKEN_COMMENT }
                                    TokenColorPill("Editor BG", activePalette.backgroundHex) { pickerTarget = ColorPickerTarget.TOKEN_BACKGROUND }
                                }
                            }
                        }
                    }

                    SettingsTab.EDITOR -> {
                        item {
                            SettingsGroup(title = "Typography & Layout") {
                                SliderRow(
                                    label = "Font Size",
                                    valueLabel = "${settings.fontSizeSp} sp",
                                    value = settings.fontSizeSp.toFloat(),
                                    range = 10f..24f,
                                    steps = 13,
                                    onValueChange = { next ->
                                        onUpdateSettings { it.copy(fontSizeSp = next.roundToInt()) }
                                    }
                                )
                                SliderRow(
                                    label = "Tab Width",
                                    valueLabel = "${settings.tabWidth} spaces",
                                    value = settings.tabWidth.toFloat(),
                                    range = 2f..8f,
                                    steps = 5,
                                    onValueChange = { next ->
                                        onUpdateSettings { it.copy(tabWidth = next.roundToInt()) }
                                    }
                                )
                                SliderRow(
                                    label = "Line Spacing",
                                    valueLabel = String.format(java.util.Locale.US, "%.2fx", settings.lineHeightScale),
                                    value = settings.lineHeightScale,
                                    range = 1.0f..1.8f,
                                    steps = 7,
                                    onValueChange = { next ->
                                        onUpdateSettings { it.copy(lineHeightScale = (next * 20).roundToInt() / 20f) }
                                    }
                                )
                            }
                        }

                        item {
                            SettingsGroup(title = "Editing Behavior") {
                                ToggleSettingRow(
                                    title = "Hashtag (#) at Line Start",
                                    subtitle = "Toolbar '#' toggles '# ' at column 0 instead of cursor",
                                    checked = settings.commentShortcutAtLineStart,
                                    testTag = "toggle_comment_line_start"
                                ) { v ->
                                    onUpdateSettings { it.copy(commentShortcutAtLineStart = v) }
                                }
                                HairlineSep()
                                ToggleSettingRow("Auto-Indent", "Indent automatically after ':' blocks", settings.autoIndent) { v ->
                                    onUpdateSettings { it.copy(autoIndent = v) }
                                }
                                HairlineSep()
                                ToggleSettingRow("Auto-Close Brackets & Quotes", "Pair (), [], {}, \"\", '' on input", settings.autoCloseBrackets) { v ->
                                    onUpdateSettings { it.copy(autoCloseBrackets = v) }
                                }
                                HairlineSep()
                                ToggleSettingRow("Soft Word Wrap", "Wrap long lines inside the viewport", settings.softWrap) { v ->
                                    onUpdateSettings { it.copy(softWrap = v) }
                                }
                                HairlineSep()
                                ToggleSettingRow("Zen Mode by Default", "Launch into distraction-free editor", settings.zenModeByDefault) { v ->
                                    onUpdateSettings { it.copy(zenModeByDefault = v) }
                                }
                            }
                        }

                        item {
                            SettingsGroup(title = "Visual Guides") {
                                ToggleSettingRow("Bold Keywords", "Render def, class, if, return in bold", settings.boldKeywords) { v ->
                                    onUpdateSettings { it.copy(boldKeywords = v) }
                                }
                                HairlineSep()
                                ToggleSettingRow("Italic Comments", "Render # comments in italic style", settings.italicComments) { v ->
                                    onUpdateSettings { it.copy(italicComments = v) }
                                }
                                HairlineSep()
                                ToggleSettingRow("Highlight Active Line", "Subtle highlight on cursor line", settings.highlightCurrentLine) { v ->
                                    onUpdateSettings { it.copy(highlightCurrentLine = v) }
                                }
                                HairlineSep()
                                ToggleSettingRow("Indent Guides", "Draw vertical block guide lines", settings.showIndentGuides) { v ->
                                    onUpdateSettings { it.copy(showIndentGuides = v) }
                                }
                                HairlineSep()
                                ToggleSettingRow("Line Numbers", "Pin line gutter on the left edge", settings.showLineNumbers) { v ->
                                    onUpdateSettings { it.copy(showLineNumbers = v) }
                                }
                                HairlineSep()
                                ToggleSettingRow("JetBrains Mono Ligatures", "Render ->, ==, != ligatures", settings.ligaturesEnabled) { v ->
                                    onUpdateSettings { it.copy(ligaturesEnabled = v) }
                                }
                                HairlineSep()
                                ToggleSettingRow("Whitespace Dots", "Reveal spaces and tabs visually", settings.showWhitespace) { v ->
                                    onUpdateSettings { it.copy(showWhitespace = v) }
                                }
                            }
                        }
                    }

                    SettingsTab.TOOLBAR -> {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (settings.toolbarKeyIds.size <= 1) {
                                        "Customize keys above your keyboard (at least 1 must stay active)"
                                    } else {
                                        "Customize keys shown above your keyboard"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SlateMutedGray,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = onResetToolbarKeys,
                                    modifier = Modifier.testTag("reset_toolbar_keys_button")
                                ) {
                                    Icon(Icons.Outlined.RestartAlt, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Reset", color = accent)
                                }
                            }
                        }

                        item {
                            val activeIds = settings.toolbarKeyIds
                            val allOrdered = remember(activeIds) {
                                val activeSet = activeIds.toSet()
                                val activeKeys = activeIds.mapNotNull { id -> DEFAULT_TOOLBAR_KEYS.firstOrNull { it.id == id } }
                                val inactiveKeys = DEFAULT_TOOLBAR_KEYS.filterNot { it.id in activeSet }
                                activeKeys + inactiveKeys
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(SlateSurface)
                            ) {
                                allOrdered.forEachIndexed { idxInAll, key ->
                                    val enabled = key.id in activeIds
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = key.label,
                                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                                            color = if (enabled) SlateWhite else SlateDimGray,
                                            modifier = Modifier.width(64.dp)
                                        )
                                        Text(
                                            text = key.actionType.name.lowercase().replace('_', ' '),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SlateMutedGray,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (enabled) {
                                            val idx = activeIds.indexOf(key.id)
                                            IconButton(
                                                onClick = {
                                                    if (idx > 0) {
                                                        val mutable = activeIds.toMutableList()
                                                        val moved = mutable.removeAt(idx)
                                                        mutable.add(idx - 1, moved)
                                                        onUpdateSettings { it.copy(toolbarKeyIds = mutable) }
                                                    }
                                                },
                                                enabled = idx > 0,
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Icon(
                                                    Icons.Outlined.ArrowUpward,
                                                    contentDescription = "Move ${key.label} up",
                                                    tint = if (idx > 0) SlateWhite else SlateDimGray,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    if (idx < activeIds.lastIndex) {
                                                        val mutable = activeIds.toMutableList()
                                                        val moved = mutable.removeAt(idx)
                                                        mutable.add(idx + 1, moved)
                                                        onUpdateSettings { it.copy(toolbarKeyIds = mutable) }
                                                    }
                                                },
                                                enabled = idx < activeIds.lastIndex,
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Icon(
                                                    Icons.Outlined.ArrowDownward,
                                                    contentDescription = "Move ${key.label} down",
                                                    tint = if (idx < activeIds.lastIndex) SlateWhite else SlateDimGray,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                        val isLastActive = enabled && activeIds.size <= 1
                                        Switch(
                                            checked = enabled,
                                            enabled = !isLastActive,
                                            onCheckedChange = { checked ->
                                                val nextIds = if (checked) {
                                                    (activeIds + key.id).distinct()
                                                } else {
                                                    activeIds.filterNot { it == key.id }.ifEmpty { listOf(key.id) }
                                                }
                                                onUpdateSettings { it.copy(toolbarKeyIds = nextIds) }
                                            },
                                            colors = accentSwitchColors()
                                        )
                                    }
                                    if (idxInAll < allOrdered.lastIndex) {
                                        HairlineSep()
                                    }
                                }
                            }
                        }
                    }

                    SettingsTab.RUNTIME_GIT -> {
                        item {
                            SettingsGroup(title = "Python Runtime & Diagnostics") {
                                ToggleSettingRow("Auto-Save on Edit", "Write changes cleanly after pause", settings.autoSaveEnabled) { v ->
                                    onUpdateSettings { it.copy(autoSaveEnabled = v) }
                                }
                                HairlineSep()
                                ToggleSettingRow("Real-Time Diagnostics", "PEP 8 & syntax checks as you type", settings.realTimeLinting) { v ->
                                    onUpdateSettings { it.copy(realTimeLinting = v) }
                                }
                                HairlineSep()
                                ToggleSettingRow("Format on Save", "Normalize indentation on explicit save", settings.formatOnSave) { v ->
                                    onUpdateSettings { it.copy(formatOnSave = v) }
                                }
                                HairlineSep()
                                ToggleSettingRow("Auto-Install Missing Imports", "Install detected PyPI packages automatically", settings.autoInstallMissingImports) { v ->
                                    onUpdateSettings { it.copy(autoInstallMissingImports = v) }
                                }
                                HairlineSep()
                                SliderRow(
                                    label = "Background Output Rate Limit",
                                    valueLabel = "${settings.watchdogMaxOutputLinesPerSec} lines/s",
                                    value = settings.watchdogMaxOutputLinesPerSec.toFloat(),
                                    range = 100f..2000f,
                                    steps = 18,
                                    onValueChange = { next ->
                                        onUpdateSettings { it.copy(watchdogMaxOutputLinesPerSec = next.roundToInt()) }
                                    }
                                )
                            }
                        }

                        item {
                            SettingsGroup(title = "Version History & Code Checkpoints") {
                                ToggleSettingRow(
                                    "Automatic Code Checkpoints",
                                    "Save file snapshots on save & run for quick rollback",
                                    settings.enableCodeCheckpoints
                                ) { v ->
                                    onUpdateSettings { it.copy(enableCodeCheckpoints = v) }
                                }
                                if (settings.enableCodeCheckpoints) {
                                    HairlineSep()
                                    SliderRow(
                                        label = "Max Auto Checkpoints per File",
                                        valueLabel = "${settings.maxCheckpointsPerFile} snapshots",
                                        value = settings.maxCheckpointsPerFile.toFloat(),
                                        range = 5f..50f,
                                        steps = 8,
                                        onValueChange = { next ->
                                            onUpdateSettings { it.copy(maxCheckpointsPerFile = next.roundToInt()) }
                                        }
                                    )
                                }
                            }
                        }

                        item {
                            SettingsGroup(title = "Git Identity & HTTPS Token") {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = nameInput,
                                        onValueChange = {
                                            nameInput = it
                                            onUpdateSettings { cur -> cur.copy(gitUserName = it) }
                                        },
                                        label = { Text("Author Name", color = SlateMutedGray) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = monochromeTextFieldColors()
                                    )
                                    OutlinedTextField(
                                        value = emailInput,
                                        onValueChange = {
                                            emailInput = it
                                            onUpdateSettings { cur -> cur.copy(gitUserEmail = it) }
                                        },
                                        label = { Text("Author Email", color = SlateMutedGray) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = monochromeTextFieldColors()
                                    )
                                    OutlinedTextField(
                                        value = tokenInput,
                                        onValueChange = {
                                            tokenInput = it
                                            onUpdateGitToken(it)
                                        },
                                        label = { Text("Git Personal Access Token (HTTPS)", color = SlateMutedGray) },
                                        visualTransformation = PasswordVisualTransformation(),
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = monochromeTextFieldColors()
                                    )
                                }
                            }
                        }
                    }

                    SettingsTab.UPDATES -> {
                        item {
                            SettingsGroup(title = "Installed Version") {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(
                                                text = "PySlate ${currentVersion.formattedTag}",
                                                style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                                color = SlateWhite
                                            )
                                            val stageLabel = if (currentVersion.isPreOneZero) {
                                                "Pre-1.0.0 development build"
                                            } else {
                                                "Stable release"
                                            }
                                            Text(
                                                text = "$stageLabel · Build ${currentVersion.versionCode ?: 1}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = SlateMutedGray
                                            )
                                        }
                                        val isChecking = updateState is UpdateCheckResult.Checking
                                        Button(
                                            onClick = onCheckUpdates,
                                            enabled = !isChecking,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = accent,
                                                contentColor = MaterialTheme.colorScheme.onPrimary
                                            ),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("check_updates_button")
                                        ) {
                                            if (isChecking) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(16.dp),
                                                    strokeWidth = 2.dp,
                                                    color = MaterialTheme.colorScheme.onPrimary
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text("Checking")
                                            } else {
                                                Icon(Icons.Outlined.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("Check Updates")
                                            }
                                        }
                                    }

                                    when (updateState) {
                                        is UpdateCheckResult.UpdateAvailable -> {
                                            val rel = updateState.release
                                            val requiresManualReinstall = rel.version.requiresManualReinstallFrom(currentVersion)
                                            val cardAccent = if (requiresManualReinstall) SlateWarning else accent
                                            val noticeText = rel.updateNotice?.takeIf { it.isNotBlank() } ?: if (requiresManualReinstall) {
                                                "Epoch _${rel.version.normalizedEpoch ?: "new"} requires saving the APK to Downloads, uninstalling the older app, and installing manually."
                                            } else null

                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(cardAccent.copy(alpha = 0.14f))
                                                    .padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = "Update available: ${rel.version.formattedTag}",
                                                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                                                        color = cardAccent
                                                    )
                                                    if (requiresManualReinstall) {
                                                        Text(
                                                            text = "epoch _${rel.version.normalizedEpoch}",
                                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                                            color = SlateWarning
                                                        )
                                                    } else if (rel.isPreRelease) {
                                                        Text(
                                                            text = "pre-release",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = SlateLightGray
                                                        )
                                                    }
                                                }
                                                if (noticeText != null) {
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .background(SlateBg.copy(alpha = 0.72f))
                                                            .border(1.dp, cardAccent.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                                                            .padding(9.dp),
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                        verticalAlignment = Alignment.Top
                                                    ) {
                                                        Icon(
                                                            imageVector = if (requiresManualReinstall) Icons.Outlined.WarningAmber else Icons.Outlined.Info,
                                                            contentDescription = null,
                                                            tint = cardAccent,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                        Text(
                                                            text = noticeText,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = SlateLightGray
                                                        )
                                                    }
                                                }
                                                if (rel.changelog.isNotBlank()) {
                                                    Text(
                                                        text = if (rel.changelog.length > 260) {
                                                            rel.changelog.take(260).trimEnd() + "…"
                                                        } else {
                                                            rel.changelog
                                                        },
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = SlateLightGray
                                                    )
                                                }
                                                Button(
                                                    onClick = { onOpenUpdateUrl(rel.apkDownloadUrl ?: rel.htmlUrl) },
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = cardAccent,
                                                        contentColor = if (requiresManualReinstall) SlateBg else MaterialTheme.colorScheme.onPrimary
                                                    ),
                                                    shape = RoundedCornerShape(8.dp),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .heightIn(min = 48.dp)
                                                        .testTag("open_update_download_button")
                                                ) {
                                                    Icon(
                                                        imageVector = when {
                                                            rel.apkDownloadUrl == null -> Icons.AutoMirrored.Outlined.OpenInNew
                                                            requiresManualReinstall -> Icons.Outlined.CloudDownload
                                                            else -> Icons.Outlined.SystemUpdateAlt
                                                        },
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(
                                                        when {
                                                            rel.apkDownloadUrl == null -> "Open Release Page"
                                                            requiresManualReinstall -> "Save APK to Downloads (${rel.version.formattedTag})"
                                                            else -> "Download & Install (${rel.version.formattedTag})"
                                                        }
                                                    )
                                                }
                                                if (rel.apkDownloadUrl != null) {
                                                    OutlinedButton(
                                                        onClick = { onOpenUpdateUrl(rel.htmlUrl) },
                                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = SlateLightGray),
                                                        border = androidx.compose.foundation.BorderStroke(1.dp, SlateBorder),
                                                        shape = RoundedCornerShape(8.dp),
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .heightIn(min = 48.dp)
                                                    ) {
                                                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                                                        Spacer(Modifier.width(6.dp))
                                                        Text("View Release Notes on GitHub", style = MaterialTheme.typography.labelMedium)
                                                    }
                                                }
                                            }
                                        }
                                        is UpdateCheckResult.UpToDate -> {
                                            Text(
                                                text = if (updateState.latestSeen != null) {
                                                    "Up to date (latest release seen: ${updateState.latestSeen.version.formattedTag})."
                                                } else {
                                                    "You are on ${updateState.currentVersion.formattedTag}."
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = SlateLightGray
                                            )
                                        }
                                        is UpdateCheckResult.Failed -> {
                                            Text(
                                                text = updateState.message,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = SlateMutedGray
                                            )
                                        }
                                        else -> {
                                            Text(
                                                text = "Compares your installed semantic version (${currentVersion.formatted}) against published GitHub Releases.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = SlateMutedGray
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            val officialRepo = "Henni9000/PySlate"
                            val isCustomSource = !updateRepoInput.trim().equals(officialRepo, ignoreCase = true)
                            SettingsGroup(title = "Release Source & Behavior") {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = updateRepoInput,
                                        onValueChange = { next ->
                                            updateRepoInput = next
                                            onUpdateSettings { cur -> cur.copy(updateRepoSlug = next.trim()) }
                                        },
                                        label = { Text("GitHub Repository (owner/repo)", color = SlateMutedGray) },
                                        supportingText = {
                                            val valid = GitHubUpdateChecker.isValidRepoSlug(updateRepoInput)
                                            Text(
                                                text = if (valid) "Checks https://api.github.com/repos/${updateRepoInput.trim()}/releases"
                                                else "Enter repository as owner/repo (e.g. Henni9000/PySlate)",
                                                color = if (valid) SlateDimGray else accent
                                            )
                                        },
                                        singleLine = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("update_repo_input"),
                                        colors = monochromeTextFieldColors()
                                    )
                                    if (isCustomSource) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(SlateWarning.copy(alpha = 0.12f))
                                                .border(1.dp, SlateWarning.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                                .padding(12.dp)
                                                .testTag("custom_update_repo_warning"),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.Top,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.WarningAmber,
                                                    contentDescription = "Custom update source warning",
                                                    tint = SlateWarning,
                                                    modifier = Modifier.size(18.dp).padding(top = 1.dp)
                                                )
                                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Text(
                                                        text = "Custom update source",
                                                        style = MaterialTheme.typography.labelLarge,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = SlateWarning
                                                    )
                                                    Text(
                                                        text = "This repository is not Henni9000/PySlate. Android blocks APKs signed with another key, but an unverified repository can still display untrusted release notes and links.",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = SlateLightGray
                                                    )
                                                }
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    updateRepoInput = officialRepo
                                                    onUpdateSettings { cur -> cur.copy(updateRepoSlug = officialRepo) }
                                                },
                                                shape = RoundedCornerShape(8.dp),
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("reset_update_repo_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.RestartAlt,
                                                    contentDescription = null,
                                                    tint = accent,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text("Reset to default", color = SlateWhite, style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    }
                                    HairlineSep()
                                    ToggleSettingRow(
                                        title = "Include Pre-Releases (0.x.y)",
                                        subtitle = "Notify on development alpha/beta tags before 1.0.0",
                                        checked = settings.includePreReleaseUpdates,
                                        testTag = "toggle_include_prereleases"
                                    ) { v ->
                                        onUpdateSettings { it.copy(includePreReleaseUpdates = v) }
                                    }
                                    HairlineSep()
                                    ToggleSettingRow(
                                        title = "Auto-Check on Startup",
                                        subtitle = "Quietly look for newer releases after launch",
                                        checked = settings.autoCheckUpdates,
                                        testTag = "toggle_auto_check_updates"
                                    ) { v ->
                                        onUpdateSettings { it.copy(autoCheckUpdates = v) }
                                    }
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }

    if (pickerTarget != ColorPickerTarget.NONE) {
        val (dialogTitle, initialHex) = when (pickerTarget) {
            ColorPickerTarget.ACCENT -> "Custom UI Accent Color" to settings.accentColorHex
            ColorPickerTarget.TOKEN_KEYWORD -> "Keywords Color" to activePalette.keywordHex
            ColorPickerTarget.TOKEN_STRING -> "Strings Color" to activePalette.stringHex
            ColorPickerTarget.TOKEN_NUMBER -> "Numbers Color" to activePalette.numberHex
            ColorPickerTarget.TOKEN_FUNCTION -> "Functions Color" to activePalette.functionHex
            ColorPickerTarget.TOKEN_BUILTIN -> "Builtins & Classes Color" to activePalette.builtinHex
            ColorPickerTarget.TOKEN_DECORATOR -> "Decorators Color" to activePalette.decoratorHex
            ColorPickerTarget.TOKEN_SELF_VAR -> "self / Booleans Color" to activePalette.selfVarHex
            ColorPickerTarget.TOKEN_OPERATOR -> "Operators Color" to activePalette.operatorHex
            ColorPickerTarget.TOKEN_COMMENT -> "Comments Color" to activePalette.commentHex
            ColorPickerTarget.TOKEN_BACKGROUND -> "Editor Background Color" to activePalette.backgroundHex
            ColorPickerTarget.NONE -> "" to "#FFFFFF"
        }

        HexColorPickerDialog(
            title = dialogTitle,
            initialHex = initialHex,
            onConfirmHex = { hex ->
                if (pickerTarget == ColorPickerTarget.ACCENT) {
                    onUpdateSettings { it.copy(accentColorHex = hex) }
                } else {
                    val updatedPalette = when (pickerTarget) {
                        ColorPickerTarget.TOKEN_KEYWORD -> activePalette.copy(keywordHex = hex)
                        ColorPickerTarget.TOKEN_STRING -> activePalette.copy(stringHex = hex)
                        ColorPickerTarget.TOKEN_NUMBER -> activePalette.copy(numberHex = hex)
                        ColorPickerTarget.TOKEN_FUNCTION -> activePalette.copy(functionHex = hex)
                        ColorPickerTarget.TOKEN_BUILTIN -> activePalette.copy(builtinHex = hex)
                        ColorPickerTarget.TOKEN_DECORATOR -> activePalette.copy(decoratorHex = hex)
                        ColorPickerTarget.TOKEN_SELF_VAR -> activePalette.copy(selfVarHex = hex)
                        ColorPickerTarget.TOKEN_OPERATOR -> activePalette.copy(operatorHex = hex)
                        ColorPickerTarget.TOKEN_COMMENT -> activePalette.copy(commentHex = hex)
                        ColorPickerTarget.TOKEN_BACKGROUND -> activePalette.copy(backgroundHex = hex)
                        else -> activePalette
                    }
                    onUpdateSettings {
                        it.copy(
                            syntaxThemeId = "custom",
                            customSyntaxSpec = updatedPalette.toCustomSpec()
                        )
                    }
                }
                pickerTarget = ColorPickerTarget.NONE
            },
            onDismiss = { pickerTarget = ColorPickerTarget.NONE }
        )
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = SlateMutedGray,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(SlateSurface)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun HairlineSep() {
    HorizontalDivider(thickness = 0.5.dp, color = SlateBorder.copy(alpha = 0.7f))
}

@Composable
private fun LivePythonPreviewCard(
    palette: SyntaxColorPalette,
    boldKeywords: Boolean,
    italicComments: Boolean,
    fontSizeSp: Int
) {
    val bgColor = Color(parseHexColorInt(palette.backgroundHex))
    val kwColor = Color(parseHexColorInt(palette.keywordHex))
    val strColor = Color(parseHexColorInt(palette.stringHex))
    val numColor = Color(parseHexColorInt(palette.numberHex))
    val fnColor = Color(parseHexColorInt(palette.functionHex))
    val biColor = Color(parseHexColorInt(palette.builtinHex))
    val decColor = Color(parseHexColorInt(palette.decoratorHex))
    val selfColor = Color(parseHexColorInt(palette.selfVarHex))
    val idColor = Color(parseHexColorInt(palette.identifierHex))
    val opColor = Color(parseHexColorInt(palette.operatorHex))
    val cmtColor = Color(parseHexColorInt(palette.commentHex))

    val kwWeight = if (boldKeywords) FontWeight.Bold else FontWeight.Normal
    val cmtStyle = if (italicComments) FontStyle.Italic else FontStyle.Normal

    val snippet = buildAnnotatedString {
        withStyle(SpanStyle(color = decColor)) { append("@dataclass\n") }
        withStyle(SpanStyle(color = kwColor, fontWeight = kwWeight)) { append("def ") }
        withStyle(SpanStyle(color = fnColor, fontWeight = FontWeight.Bold)) { append("greet") }
        withStyle(SpanStyle(color = opColor)) { append("(") }
        withStyle(SpanStyle(color = selfColor, fontStyle = FontStyle.Italic)) { append("self") }
        withStyle(SpanStyle(color = opColor)) { append(", ") }
        withStyle(SpanStyle(color = idColor)) { append("count") }
        withStyle(SpanStyle(color = opColor)) { append(": ") }
        withStyle(SpanStyle(color = biColor)) { append("int") }
        withStyle(SpanStyle(color = opColor)) { append(" = ") }
        withStyle(SpanStyle(color = numColor)) { append("42") }
        withStyle(SpanStyle(color = opColor)) { append("):\n") }

        withStyle(SpanStyle(color = cmtColor, fontStyle = cmtStyle)) { append("    # Live syntax preview\n") }
        append("    ")
        withStyle(SpanStyle(color = biColor)) { append("print") }
        withStyle(SpanStyle(color = opColor)) { append("(") }
        withStyle(SpanStyle(color = strColor)) { append("f\"PySlate x{count}\"") }
        withStyle(SpanStyle(color = opColor)) { append(")\n") }
        append("    ")
        withStyle(SpanStyle(color = kwColor, fontWeight = kwWeight)) { append("return ") }
        withStyle(SpanStyle(color = selfColor, fontWeight = kwWeight)) { append("True") }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .padding(14.dp)
            .testTag("live_syntax_preview")
    ) {
        Text(
            text = snippet,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = fontSizeSp.sp,
            lineHeight = (fontSizeSp * 1.45f).sp
        )
    }
}

@Composable
private fun TokenColorPill(
    label: String,
    hex: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(SlateSurfaceContainer)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(Color(parseHexColorInt(hex)))
                    .border(1.dp, SlateBorderStrong, CircleShape)
            )
            Text(label, style = MaterialTheme.typography.labelSmall, color = SlateWhite)
        }
    }
}

@Composable
private fun HexColorPickerDialog(
    title: String,
    initialHex: String,
    onConfirmHex: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val startInt = remember(initialHex) { parseHexColorInt(initialHex) }
    var red by remember(initialHex) { mutableIntStateOf((startInt shr 16) and 0xFF) }
    var green by remember(initialHex) { mutableIntStateOf((startInt shr 8) and 0xFF) }
    var blue by remember(initialHex) { mutableIntStateOf(startInt and 0xFF) }
    var hexInput by remember(initialHex) {
        mutableStateOf(String.format("#%02X%02X%02X", (startInt shr 16) and 0xFF, (startInt shr 8) and 0xFF, startInt and 0xFF))
    }

    val currentHex = String.format("#%02X%02X%02X", red, green, blue)
    val previewColor = Color(red, green, blue)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SlateSurface,
        titleContentColor = SlateWhite,
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(previewColor)
                            .border(1.dp, SlateBorderStrong, RoundedCornerShape(10.dp))
                    )
                    OutlinedTextField(
                        value = hexInput,
                        onValueChange = { raw ->
                            hexInput = raw.uppercase()
                            val clean = raw.trim().removePrefix("#")
                            if (clean.length == 6 && clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                                val parsed = clean.toInt(16)
                                red = (parsed shr 16) and 0xFF
                                green = (parsed shr 8) and 0xFF
                                blue = parsed and 0xFF
                            }
                        },
                        label = { Text("Hex (#RRGGBB)", color = SlateMutedGray) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        colors = monochromeTextFieldColors()
                    )
                }

                RgbChannelSlider("Red", red, Color(0xFFFB7185)) { r ->
                    red = r
                    hexInput = String.format("#%02X%02X%02X", r, green, blue)
                }
                RgbChannelSlider("Green", green, Color(0xFF34D399)) { g ->
                    green = g
                    hexInput = String.format("#%02X%02X%02X", red, g, blue)
                }
                RgbChannelSlider("Blue", blue, Color(0xFF38BDF8)) { b ->
                    blue = b
                    hexInput = String.format("#%02X%02X%02X", red, green, b)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmHex(currentHex) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = previewColor,
                    contentColor = if ((red * 0.299 + green * 0.587 + blue * 0.114) > 140) SlateBg else SlateWhite
                )
            ) {
                Text("Apply $currentHex")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = SlateLightGray)
            }
        }
    )
}

@Composable
private fun RgbChannelSlider(
    name: String,
    value: Int,
    trackColor: Color,
    onValueChange: (Int) -> Unit
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(name, style = MaterialTheme.typography.labelSmall, color = SlateLightGray)
            Text(value.toString(), style = MaterialTheme.typography.labelSmall, color = SlateWhite)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.roundToInt().coerceIn(0, 255)) },
            valueRange = 0f..255f,
            colors = SliderDefaults.colors(
                thumbColor = trackColor,
                activeTrackColor = trackColor,
                inactiveTrackColor = SlateSurfaceHigh
            )
        )
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = SlateWhite)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = SlateMutedGray)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = accentSwitchColors(),
            modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier
        )
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = SlateWhite)
            Text(valueLabel, style = MaterialTheme.typography.labelLarge, color = accent)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = SlateSurfaceHigh
            )
        )
    }
}

@Composable
private fun accentSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
    checkedTrackColor = MaterialTheme.colorScheme.primary,
    uncheckedThumbColor = SlateMutedGray,
    uncheckedTrackColor = SlateSurfaceHigh,
    uncheckedBorderColor = SlateBorderStrong
)

@Composable
fun SyncCenterDialog(
    userEmail: String?,
    syncState: SyncState,
    cloudProjects: List<CloudProject>,
    isSigningIn: Boolean = false,
    authErrorMessage: String? = null,
    onSignInClicked: () -> Unit,
    onSignOutClicked: () -> Unit,
    onSyncNow: () -> Unit,
    onRestoreSettings: () -> Unit,
    onResolveConflict: (SyncConflict, ConflictResolutionChoice) -> Unit,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary

    Dialog(onDismissRequest = onClose) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .heightIn(max = 620.dp),
            shape = RoundedCornerShape(16.dp),
            color = SlateSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.CloudSync, contentDescription = null, tint = accent)
                        Text("Cloud Sync", style = MaterialTheme.typography.titleMedium, color = SlateWhite)
                    }
                    IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close sync dialog", tint = SlateMutedGray)
                    }
                }

                // Auth block
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(SlateBg)
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (userEmail != null) "Connected" else "Offline Mode",
                            style = MaterialTheme.typography.labelLarge,
                            color = SlateWhite
                        )
                        Text(
                            text = userEmail ?: "Sign in with Google to sync code & settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateMutedGray
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    if (userEmail == null) {
                        Button(
                            onClick = onSignInClicked,
                            enabled = !isSigningIn,
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("sync_google_signin_button")
                        ) {
                            if (isSigningIn) {
                                CircularProgressIndicator(
                                    color = onAccent,
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(Icons.AutoMirrored.Outlined.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Sign In")
                            }
                        }
                    } else {
                        OutlinedButton(
                            onClick = onSignOutClicked,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("sync_signout_button")
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, tint = SlateWhite, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Sign Out", color = SlateWhite)
                        }
                    }
                }

                if (userEmail == null && !authErrorMessage.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.errorContainer)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = authErrorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.testTag("sync_auth_error_text")
                        )
                    }
                }

                // Smart Sync Scope
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(SlateSurfaceContainer)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text("Sync Scope", style = MaterialTheme.typography.labelMedium, color = SlateLightGray)
                    Text(
                        "Includes source, manifests & settings. Excludes venv/, caches, .git/ & binaries.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateMutedGray
                    )
                }

                if (userEmail != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onSyncNow,
                            enabled = !syncState.isSyncing,
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("sync_now_button")
                        ) {
                            if (syncState.isSyncing) {
                                CircularProgressIndicator(color = onAccent, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Outlined.CloudDone, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Sync")
                            }
                        }
                        OutlinedButton(
                            onClick = onRestoreSettings,
                            enabled = !syncState.isSyncing,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("restore_settings_button")
                        ) {
                            Icon(Icons.Outlined.CloudDownload, contentDescription = null, tint = SlateWhite, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Pull Config", color = SlateWhite)
                        }
                    }

                    Text(
                        text = syncState.statusMessage ?: syncState.lastSyncedLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateLightGray
                    )
                    syncState.errorMessage?.let { err ->
                        Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                    }

                    if (syncState.conflicts.isNotEmpty()) {
                        HairlineSep()
                        Text("Conflicts (${syncState.conflicts.size})", style = MaterialTheme.typography.titleSmall, color = SlateWhite)
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 180.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(syncState.conflicts, key = { it.relativePath }) { conflict ->
                                ConflictCard(conflict = conflict, onResolve = onResolveConflict)
                            }
                        }
                    }

                    if (cloudProjects.isNotEmpty()) {
                        HairlineSep()
                        Text("Cloud Workspaces (${cloudProjects.size})", style = MaterialTheme.typography.labelLarge, color = SlateLightGray)
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 120.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(cloudProjects, key = { it.id }) { proj ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(SlateBg)
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        proj.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SlateWhite,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp)
                                    )
                                    Text("${proj.fileCount} files · py${proj.pythonVersion}", style = MaterialTheme.typography.labelSmall, color = SlateMutedGray)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConflictCard(
    conflict: SyncConflict,
    onResolve: (SyncConflict, ConflictResolutionChoice) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(SlateBg)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(conflict.relativePath, style = MaterialTheme.typography.labelLarge, color = SlateWhite)
        Text(
            "Local (${conflict.localHash.take(8)}) vs Cloud (${conflict.cloudHash.take(8)})",
            style = MaterialTheme.typography.labelSmall,
            color = SlateMutedGray
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(
                onClick = { onResolve(conflict, ConflictResolutionChoice.KEEP_LOCAL) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = RoundedCornerShape(6.dp)
            ) {
                Text("Local", style = MaterialTheme.typography.labelSmall, color = SlateWhite, maxLines = 1)
            }
            OutlinedButton(
                onClick = { onResolve(conflict, ConflictResolutionChoice.KEEP_CLOUD) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = RoundedCornerShape(6.dp)
            ) {
                Text("Cloud", style = MaterialTheme.typography.labelSmall, color = SlateWhite, maxLines = 1)
            }
            OutlinedButton(
                onClick = { onResolve(conflict, ConflictResolutionChoice.KEEP_BOTH) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = RoundedCornerShape(6.dp)
            ) {
                Text("Both", style = MaterialTheme.typography.labelSmall, color = SlateWhite, maxLines = 1)
            }
        }
    }
}

@Composable
fun MissingImportDialog(
    prompt: MissingImportPrompt,
    onInstallAndRun: () -> Unit,
    onSkipAndRun: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SlateSurface,
        titleContentColor = SlateWhite,
        textContentColor = SlateLightGray,
        title = { Text("Missing Packages") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${prompt.scriptPath} requires packages not installed in this environment:",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateLightGray
                )
                prompt.missingImports.forEach { imp ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(SlateBg)
                            .padding(10.dp)
                    ) {
                        Text(
                            text = "${imp.importName}  →  ${imp.pypiPackage}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = SlateWhite
                        )
                        Text(
                            text = imp.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateMutedGray
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onInstallAndRun,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier.testTag("confirm_install_imports_button")
            ) {
                Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Install & Run")
            }
        },
        dismissButton = {
            TextButton(onClick = onSkipAndRun) {
                Text("Run Anyway", color = SlateLightGray)
            }
        }
    )
}

@Composable
fun QuickDocDialog(
    doc: PythonDocEntry,
    onInsertExample: ((String) -> Unit)? = null,
    onOpenDocsHub: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SlateSurface,
        titleContentColor = SlateWhite,
        textContentColor = SlateLightGray,
        title = { Text(doc.symbol, style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(SlateBg)
                        .horizontalScroll(rememberScrollState())
                        .padding(10.dp)
                ) {
                    Text(
                        doc.signature,
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Text(doc.summary, style = MaterialTheme.typography.bodyMedium, color = SlateLightGray)
                if (doc.example.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(SlateBg)
                            .horizontalScroll(rememberScrollState())
                            .padding(10.dp)
                    ) {
                        Text(
                            doc.example,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = SlateWhite
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (onInsertExample != null && doc.example.isNotBlank()) {
                    Button(
                        onClick = {
                            onInsertExample(doc.example)
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.testTag("quick_doc_insert_button")
                    ) {
                        Text("Insert Example")
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Close", color = SlateLightGray)
                }
            }
        },
        dismissButton = if (onOpenDocsHub != null) {
            {
                TextButton(
                    onClick = {
                        onDismiss()
                        onOpenDocsHub()
                    },
                    modifier = Modifier.testTag("quick_doc_open_hub_button")
                ) {
                    Text("All Docs & Snippets", color = MaterialTheme.colorScheme.primary)
                }
            }
        } else null
    )
}

data class PaletteCommand(
    val id: String,
    val title: String,
    val shortcut: String,
    val action: () -> Unit
)

@Composable
fun CommandPaletteModal(
    commands: List<PaletteCommand>,
    onJumpToLine: (Int) -> Unit = {},
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    var query by remember { mutableStateOf("") }
    val gotoLine = remember(query) {
        val t = query.trim()
        if (t.startsWith(":")) t.drop(1).toIntOrNull()?.takeIf { it > 0 } else null
    }
    val filtered = remember(query, commands) {
        if (query.isBlank() || query.trim().startsWith(":")) commands
        else commands.filter { it.title.contains(query, ignoreCase = true) }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 500.dp)
                .heightIn(max = 460.dp),
            shape = RoundedCornerShape(16.dp),
            color = SlateSurface
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Command or :line number...", style = MaterialTheme.typography.bodyMedium) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("command_palette_input"),
                    colors = monochromeTextFieldColors()
                )
                Spacer(Modifier.height(10.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (gotoLine != null) {
                        item(key = "goto_line") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                                    .clickable {
                                        onDismiss()
                                        onJumpToLine(gotoLine)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Go to line $gotoLine", style = MaterialTheme.typography.bodyMedium, color = SlateWhite, modifier = Modifier.weight(1f).padding(end = 8.dp))
                                Text(":$gotoLine", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    items(filtered, key = { it.id }) { cmd ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(SlateBg)
                                .clickable {
                                    onDismiss()
                                    cmd.action()
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(cmd.title, style = MaterialTheme.typography.bodyMedium, color = SlateWhite, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                            if (cmd.shortcut.isNotBlank()) {
                                Text(cmd.shortcut, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TextInputDialog(
    title: String,
    placeholder: String,
    initialValue: String = "",
    confirmLabel: String = "Confirm",
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember(initialValue) { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SlateSurface,
        titleContentColor = SlateWhite,
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(placeholder) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = monochromeTextFieldColors()
            )
        },
        confirmButton = {
            Button(
                onClick = { if (text.isNotBlank()) onConfirm(text.trim()) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = SlateLightGray)
            }
        }
    )
}
