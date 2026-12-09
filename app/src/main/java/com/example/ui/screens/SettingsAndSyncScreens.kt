package com.example.ui.screens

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
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Search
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
import com.example.editor.PythonDocEntry
import com.example.model.ACCENT_SWATCHES
import com.example.model.CloudProject
import com.example.model.ConflictResolutionChoice
import com.example.model.DEFAULT_TOOLBAR_KEYS
import com.example.model.IdeSettings
import com.example.model.MissingImportPrompt
import com.example.model.SYNTAX_PRESETS
import com.example.model.SyncConflict
import com.example.model.SyncState
import com.example.model.SyntaxColorPalette
import com.example.model.parseHexColorInt
import com.example.ui.components.monochromeTextFieldColors
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SlateBg
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateBorderStrong
import com.example.ui.theme.SlateDimGray
import com.example.ui.theme.SlateLightGray
import com.example.ui.theme.SlateMutedGray
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceContainer
import com.example.ui.theme.SlateSurfaceHigh
import com.example.ui.theme.SlateWhite
import kotlin.math.roundToInt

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
    onUpdateSettings: ((IdeSettings) -> IdeSettings) -> Unit,
    onUpdateGitToken: (String) -> Unit,
    onResetToolbarKeys: () -> Unit,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)

    var nameInput by remember(settings.gitUserName) { mutableStateOf(settings.gitUserName) }
    var emailInput by remember(settings.gitUserEmail) { mutableStateOf(settings.gitUserEmail) }
    var tokenInput by remember(gitToken) { mutableStateOf(gitToken) }
    var pickerTarget by remember { mutableStateOf(ColorPickerTarget.NONE) }

    val activePalette = remember(settings.syntaxThemeId, settings.customSyntaxSpec) {
        settings.resolveSyntaxPalette()
    }
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SlateBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SlateSurface)
                .border(1.dp, SlateBorder)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier.testTag("settings_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Back to workspace",
                    tint = SlateWhite
                )
            }
            Spacer(Modifier.width(8.dp))
            Text("IDE Settings", style = MaterialTheme.typography.titleLarge, color = SlateWhite)
        }

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Appearance, Colorful Syntax Themes & Custom UI Accent
                item {
                    SettingsSectionCard(title = "Appearance, Syntax Colors & Accent") {
                        LivePythonPreviewCard(
                            palette = activePalette,
                            boldKeywords = settings.boldKeywords,
                            italicComments = settings.italicComments,
                            fontSizeSp = settings.fontSizeSp.coerceIn(11, 18)
                        )

                        Spacer(Modifier.height(14.dp))
                        Text("UI Accent Color", style = MaterialTheme.typography.titleSmall, color = SlateWhite)
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ACCENT_SWATCHES.forEach { swatch ->
                                val selected = settings.accentColorHex.equals(swatch.hex, ignoreCase = true)
                                val swatchColor = Color(parseHexColorInt(swatch.hex))
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(if (selected) swatchColor.copy(alpha = 0.22f) else SlateBg)
                                        .border(1.5.dp, if (selected) swatchColor else SlateBorder, RoundedCornerShape(20.dp))
                                        .clickable {
                                            onUpdateSettings { it.copy(accentColorHex = swatch.hex) }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 7.dp)
                                        .testTag("accent_swatch_${swatch.name.lowercase()}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(swatchColor)
                                    )
                                    Text(swatch.name, style = MaterialTheme.typography.labelSmall, color = SlateWhite)
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(SlateSurfaceContainer)
                                    .border(1.5.dp, accent, RoundedCornerShape(20.dp))
                                    .clickable { pickerTarget = ColorPickerTarget.ACCENT }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                                    .testTag("custom_accent_picker_button"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Outlined.Colorize, contentDescription = "Custom accent color", tint = accent, modifier = Modifier.size(15.dp))
                                Text("Custom ${settings.accentColorHex.uppercase()}", style = MaterialTheme.typography.labelSmall, color = SlateWhite)
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        HorizontalDivider(color = SlateBorder)
                        Spacer(Modifier.height(12.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Outlined.Palette, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                            Text("Syntax Color Theme", style = MaterialTheme.typography.titleSmall, color = SlateWhite)
                        }
                        Spacer(Modifier.height(8.dp))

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
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) accent.copy(alpha = 0.16f) else SlateBg)
                                        .border(1.5.dp, if (selected) accent else SlateBorder, RoundedCornerShape(10.dp))
                                        .clickable {
                                            onUpdateSettings {
                                                it.copy(
                                                    syntaxThemeId = preset.id,
                                                    customSyntaxSpec = preset.toCustomSpec()
                                                )
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                        .testTag("syntax_preset_${preset.id}"),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(preset.displayName, style = MaterialTheme.typography.labelLarge, color = if (selected) SlateWhite else SlateLightGray)
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        listOf(preset.keywordHex, preset.functionHex, preset.stringHex, preset.numberHex, preset.decoratorHex).forEach { hex ->
                                            Box(
                                                modifier = Modifier
                                                    .size(10.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(parseHexColorInt(hex)))
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        Text("Customize Individual Syntax Tokens", style = MaterialTheme.typography.labelLarge, color = SlateLightGray)
                        Spacer(Modifier.height(6.dp))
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
                            TokenColorPill("self/Bool", activePalette.selfVarHex) { pickerTarget = ColorPickerTarget.TOKEN_SELF_VAR }
                            TokenColorPill("Operators", activePalette.operatorHex) { pickerTarget = ColorPickerTarget.TOKEN_OPERATOR }
                            TokenColorPill("Comments", activePalette.commentHex) { pickerTarget = ColorPickerTarget.TOKEN_COMMENT }
                            TokenColorPill("Editor BG", activePalette.backgroundHex) { pickerTarget = ColorPickerTarget.TOKEN_BACKGROUND }
                        }
                    }
                }

                item {
                    SettingsSectionCard(title = "Editor Typography & Visual Guides") {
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
                        ToggleSettingRow("Bold Keywords", "Render def, class, if, return in bold weight", settings.boldKeywords) { v ->
                            onUpdateSettings { it.copy(boldKeywords = v) }
                        }
                        ToggleSettingRow("Italic Comments", "Render # comments in italic style", settings.italicComments) { v ->
                            onUpdateSettings { it.copy(italicComments = v) }
                        }
                        ToggleSettingRow("Highlight Active Line", "Subtle background highlight on cursor line", settings.highlightCurrentLine) { v ->
                            onUpdateSettings { it.copy(highlightCurrentLine = v) }
                        }
                        ToggleSettingRow("Show Indent Guides", "Draw vertical block structure guides", settings.showIndentGuides) { v ->
                            onUpdateSettings { it.copy(showIndentGuides = v) }
                        }
                        ToggleSettingRow("Show Whitespace Dots", "Reveal spaces and tabs visually", settings.showWhitespace) { v ->
                            onUpdateSettings { it.copy(showWhitespace = v) }
                        }
                        ToggleSettingRow("Soft Word Wrap", "Wrap long lines inside the viewport", settings.softWrap) { v ->
                            onUpdateSettings { it.copy(softWrap = v) }
                        }
                        ToggleSettingRow("Show Line Numbers", "Pin line gutter on the left edge", settings.showLineNumbers) { v ->
                            onUpdateSettings { it.copy(showLineNumbers = v) }
                        }
                        ToggleSettingRow("JetBrains Mono Ligatures", "Render ->, ==, != ligatures", settings.ligaturesEnabled) { v ->
                            onUpdateSettings { it.copy(ligaturesEnabled = v) }
                        }
                        ToggleSettingRow("Auto-Indent", "Indent automatically after ':' blocks", settings.autoIndent) { v ->
                            onUpdateSettings { it.copy(autoIndent = v) }
                        }
                        ToggleSettingRow("Auto-Close Brackets & Quotes", "Pair (), [], {}, \"\", '' on input", settings.autoCloseBrackets) { v ->
                            onUpdateSettings { it.copy(autoCloseBrackets = v) }
                        }
                        ToggleSettingRow("Zen Mode by Default", "Launch into distraction-free editor", settings.zenModeByDefault) { v ->
                            onUpdateSettings { it.copy(zenModeByDefault = v) }
                        }
                    }
                }

                item {
                    SettingsSectionCard(title = "Saving, Linting & Runtime") {
                        ToggleSettingRow("Auto-Save on Edit", "Automatically write changes after brief pause", settings.autoSaveEnabled) { v ->
                            onUpdateSettings { it.copy(autoSaveEnabled = v) }
                        }
                        ToggleSettingRow("Real-Time Diagnostics", "Run PEP 8 & AST lint checks as you type", settings.realTimeLinting) { v ->
                            onUpdateSettings { it.copy(realTimeLinting = v) }
                        }
                        ToggleSettingRow("Format on Save", "Normalize indentation & trailing whitespace", settings.formatOnSave) { v ->
                            onUpdateSettings { it.copy(formatOnSave = v) }
                        }
                        ToggleSettingRow("Auto-Install Missing Imports", "Install detected PyPI modules automatically", settings.autoInstallMissingImports) { v ->
                            onUpdateSettings { it.copy(autoInstallMissingImports = v) }
                        }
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
                    SettingsSectionCard(title = "Customizable Coding Toolbar") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Enable, disable, or reorder quick keys shown above your keyboard.",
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
                        Spacer(Modifier.height(8.dp))

                        val activeIds = settings.toolbarKeyIds
                        val allOrdered = remember(activeIds) {
                            val activeSet = activeIds.toSet()
                            val activeKeys = activeIds.mapNotNull { id -> DEFAULT_TOOLBAR_KEYS.firstOrNull { it.id == id } }
                            val inactiveKeys = DEFAULT_TOOLBAR_KEYS.filterNot { it.id in activeSet }
                            activeKeys + inactiveKeys
                        }

                        allOrdered.forEach { key ->
                            val enabled = key.id in activeIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(SlateBg)
                                    .border(1.dp, SlateBorder, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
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
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(Icons.Outlined.ArrowUpward, contentDescription = "Move ${key.label} up", tint = if (idx > 0) SlateWhite else SlateDimGray, modifier = Modifier.size(16.dp))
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
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(Icons.Outlined.ArrowDownward, contentDescription = "Move ${key.label} down", tint = if (idx < activeIds.lastIndex) SlateWhite else SlateDimGray, modifier = Modifier.size(16.dp))
                                    }
                                }
                                Switch(
                                    checked = enabled,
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
                        }
                    }
                }

                item {
                    SettingsSectionCard(title = "Git Identity & HTTPS Token") {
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
                        Spacer(Modifier.height(8.dp))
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
                        Spacer(Modifier.height(8.dp))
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
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .border(1.dp, SlateBorderStrong, RoundedCornerShape(10.dp))
            .padding(12.dp)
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
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(SlateBg)
            .border(1.dp, SlateBorder, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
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
        title = { Text(title) },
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
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(SlateSurface)
            .border(1.dp, SlateBorder, RoundedCornerShape(12.dp))
            .padding(14.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = SlateWhite)
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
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
            colors = accentSwitchColors()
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
                .widthIn(max = 540.dp)
                .heightIn(max = 640.dp),
            shape = RoundedCornerShape(16.dp),
            color = SlateSurface,
            border = androidx.compose.foundation.BorderStroke(1.dp, SlateBorderStrong)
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
                        Text("PySlate Cloud Sync", style = MaterialTheme.typography.titleMedium, color = SlateWhite)
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close sync dialog", tint = SlateMutedGray)
                    }
                }

                // Auth block
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(SlateBg)
                        .border(1.dp, SlateBorder, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (userEmail != null) "Signed in with Google" else "Local Offline Mode",
                            style = MaterialTheme.typography.labelLarge,
                            color = SlateWhite
                        )
                        Text(
                            text = userEmail ?: "Sign in with Google to sync source files, requirements.txt, and preferences.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateMutedGray
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    if (userEmail == null) {
                        Button(
                            onClick = onSignInClicked,
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("sync_google_signin_button")
                        ) {
                            Icon(Icons.Outlined.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Sign In")
                        }
                    } else {
                        OutlinedButton(
                            onClick = onSignOutClicked,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("sync_signout_button")
                        ) {
                            Icon(Icons.Outlined.Logout, contentDescription = null, tint = SlateWhite, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Sign Out", color = SlateWhite)
                        }
                    }
                }

                // Smart Sync Scope Pill
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(SlateSurfaceContainer)
                        .border(1.dp, SlateBorder, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("Smart Sync Scope", style = MaterialTheme.typography.labelLarge, color = SlateWhite)
                    Text(
                        "Synced: .py, .txt, .md, .json, .toml, requirements.txt, pyproject.toml, and IDE settings.\nExcluded: venv/, .venv/, __pycache__/, .git/, *.so, *.whl, binaries.",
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
                                Text("Sync Workspace")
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
                            Text("Pull Settings", color = SlateWhite)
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
                        HorizontalDivider(color = SlateBorder)
                        Text(
                            "Sync Conflicts (${syncState.conflicts.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = SlateWhite
                        )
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
                        HorizontalDivider(color = SlateBorder)
                        Text("Cloud Projects (${cloudProjects.size})", style = MaterialTheme.typography.labelLarge, color = SlateLightGray)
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
                                    Text(proj.name, style = MaterialTheme.typography.bodySmall, color = SlateWhite)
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
            .border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp))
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
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(6.dp)
            ) {
                Text("Keep Local", style = MaterialTheme.typography.labelSmall, color = SlateWhite)
            }
            OutlinedButton(
                onClick = { onResolve(conflict, ConflictResolutionChoice.KEEP_CLOUD) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(6.dp)
            ) {
                Text("Keep Cloud", style = MaterialTheme.typography.labelSmall, color = SlateWhite)
            }
            OutlinedButton(
                onClick = { onResolve(conflict, ConflictResolutionChoice.KEEP_BOTH) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(6.dp)
            ) {
                Text("Both", style = MaterialTheme.typography.labelSmall, color = SlateWhite)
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
        title = { Text("Missing Python Packages") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${prompt.scriptPath} imports modules not present in your active environment:",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateLightGray
                )
                prompt.missingImports.forEach { imp ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(SlateBg)
                            .border(1.dp, SlateBorder, RoundedCornerShape(8.dp))
                            .padding(8.dp)
                    ) {
                        Text(
                            text = "import ${imp.importName}  ->  pip install ${imp.pypiPackage}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = SlateWhite
                        )
                        Text(
                            text = "${imp.note} · ${if (imp.arm64Ready) "ARM64 ready" else "Requires wheel check"}",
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
                Text(
                    doc.signature,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(SlateBg)
                        .padding(8.dp)
                )
                Text(doc.summary, style = MaterialTheme.typography.bodyMedium, color = SlateLightGray)
                if (doc.example.isNotBlank()) {
                    Text(
                        doc.example,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = SlateMutedGray,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(SlateBg)
                            .padding(8.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = MaterialTheme.colorScheme.primary)
            }
        }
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
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, commands) {
        if (query.isBlank()) commands
        else commands.filter { it.title.contains(query, ignoreCase = true) }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .heightIn(max = 460.dp),
            shape = RoundedCornerShape(14.dp),
            color = SlateSurface,
            border = androidx.compose.foundation.BorderStroke(1.dp, SlateBorderStrong)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Type a command...", style = MaterialTheme.typography.bodyMedium) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("command_palette_input"),
                    colors = monochromeTextFieldColors()
                )
                Spacer(Modifier.height(10.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(filtered, key = { it.id }) { cmd ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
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
                            Text(cmd.title, style = MaterialTheme.typography.bodyMedium, color = SlateWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
        title = { Text(title) },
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
