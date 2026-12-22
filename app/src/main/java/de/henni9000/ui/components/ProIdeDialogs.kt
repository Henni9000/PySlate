package de.henni9000.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.henni9000.checkpoint.DiffLine
import de.henni9000.checkpoint.DiffType
import de.henni9000.model.CodeCheckpoint
import de.henni9000.model.DocumentSymbol
import de.henni9000.model.PackageCompatibilityWarning
import de.henni9000.model.PackageReleaseItem
import de.henni9000.model.SymbolKind
import de.henni9000.ui.theme.JetBrainsMonoFontFamily
import de.henni9000.ui.theme.SlateBg
import de.henni9000.ui.theme.SlateBorder
import de.henni9000.ui.theme.SlateDimGray
import de.henni9000.ui.theme.SlateLightGray
import de.henni9000.ui.theme.SlateMutedGray
import de.henni9000.ui.theme.SlateSurface
import de.henni9000.ui.theme.SlateSurfaceContainer
import de.henni9000.ui.theme.SlateSurfaceHigh
import de.henni9000.ui.theme.SlateWhite

@Composable
fun CheckpointDiffDialog(
    checkpoint: CodeCheckpoint,
    diffLines: List<DiffLine>,
    onRestore: () -> Unit,
    onDismiss: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 640.dp)
                .testTag("checkpoint_diff_dialog"),
            shape = RoundedCornerShape(14.dp),
            color = SlateSurface
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                        Icon(Icons.Outlined.History, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                        Column {
                            Text(checkpoint.label, style = MaterialTheme.typography.titleSmall, color = SlateWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(
                                    checkpoint.targetFileRelativePath?.takeIf { it.isNotBlank() },
                                    checkpoint.timestampLabel
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMutedGray,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close diff", tint = SlateWhite, modifier = Modifier.size(18.dp))
                    }
                }

                Spacer(Modifier.height(10.dp))
                HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)
                Spacer(Modifier.height(8.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(SlateBg)
                        .horizontalScroll(rememberScrollState())
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(diffLines) { dl ->
                        val bg = when (dl.type) {
                            DiffType.ADDED -> accent.copy(alpha = 0.14f)
                            DiffType.DELETED -> MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                            DiffType.SAME -> Color.Transparent
                        }
                        val fg = when (dl.type) {
                            DiffType.ADDED -> accent
                            DiffType.DELETED -> MaterialTheme.colorScheme.error
                            DiffType.SAME -> SlateMutedGray
                        }
                        Text(
                            text = dl.text,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = fg,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(bg)
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(onClick = onDismiss, shape = RoundedCornerShape(7.dp), modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Close", style = MaterialTheme.typography.labelMedium, color = SlateLightGray)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = onRestore,
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = MaterialTheme.colorScheme.onPrimary),
                        shape = RoundedCornerShape(7.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Restore Snapshot", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
fun PackageVersionPickerDialog(
    packageName: String,
    isLoading: Boolean,
    releases: List<PackageReleaseItem>,
    warnings: List<PackageCompatibilityWarning>,
    onInstallVersion: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 540.dp)
                .testTag("package_version_dialog"),
            shape = RoundedCornerShape(14.dp),
            color = SlateSurface
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    ) {
                        Icon(Icons.Outlined.Inventory2, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                        Text(
                            "Select $packageName Version",
                            style = MaterialTheme.typography.titleSmall,
                            color = SlateWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close version picker", tint = SlateWhite, modifier = Modifier.size(18.dp))
                    }
                }

                if (warnings.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    warnings.forEach { w ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(MaterialTheme.colorScheme.error.copy(alpha = 0.14f))
                                .padding(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                            Column {
                                Text(w.title, style = MaterialTheme.typography.labelMedium, color = SlateWhite, fontWeight = FontWeight.SemiBold)
                                Text(w.detail, style = MaterialTheme.typography.labelSmall, color = SlateLightGray)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)
                Spacer(Modifier.height(8.dp))

                if (isLoading) {
                    Box(modifier = Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.dp, color = accent)
                    }
                } else if (releases.isEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                        Text("No PyPI releases found for '$packageName'.", style = MaterialTheme.typography.bodySmall, color = SlateMutedGray)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().height(260.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(releases, key = { it.version }) { rel ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(SlateSurfaceContainer)
                                    .clickable { onInstallVersion(rel.version) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = "v${rel.version}",
                                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                                            color = SlateWhite
                                        )
                                        Text(
                                            text = if (rel.isPurePython) "pure-py" else if (rel.hasWheel) "native/wheel" else "sdist",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = if (rel.isPurePython) accent else SlateLightGray,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(if (rel.isPurePython) accent.copy(alpha = 0.14f) else SlateSurfaceHigh)
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                        if (rel.yanked) {
                                            Text(
                                                "yanked",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                    if (!rel.requiresPython.isNullOrBlank() || rel.uploadDate.isNotBlank()) {
                                        Text(
                                            text = listOfNotNull(
                                                rel.requiresPython?.takeIf { it.isNotBlank() }?.let { "Py $it" },
                                                rel.uploadDate.takeIf { it.isNotBlank() }
                                            ).joinToString(" · "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SlateMutedGray
                                        )
                                    }
                                }
                                Text(
                                    "Install",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accent,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SymbolOutlineDialog(
    fileName: String,
    symbols: List<DocumentSymbol>,
    onSelectSymbol: (DocumentSymbol) -> Unit,
    onDismiss: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.90f)
                .widthIn(max = 460.dp)
                .testTag("symbol_outline_dialog"),
            shape = RoundedCornerShape(14.dp),
            color = SlateSurface
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    ) {
                        Icon(Icons.Outlined.AccountTree, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                        Text("Outline · $fileName", style = MaterialTheme.typography.titleSmall, color = SlateWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close outline", tint = SlateWhite, modifier = Modifier.size(18.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)
                Spacer(Modifier.height(8.dp))

                if (symbols.isEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                        Text("No classes or functions found in $fileName", style = MaterialTheme.typography.bodySmall, color = SlateMutedGray)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().height(280.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        items(symbols) { sym ->
                            val indent = if (sym.kind == SymbolKind.METHOD) 16.dp else 0.dp
                            val tag = when (sym.kind) {
                                SymbolKind.CLASS -> "C"
                                SymbolKind.METHOD -> "M"
                                SymbolKind.FUNCTION -> "f"
                                SymbolKind.VARIABLE -> "v"
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .padding(start = indent)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(SlateSurfaceContainer)
                                    .clickable { onSelectSymbol(sym) }
                                    .padding(horizontal = 9.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tag,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold),
                                        color = accent,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(accent.copy(alpha = 0.15f))
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                    Text(
                                        text = sym.name,
                                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = SlateWhite,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "Ln ${sym.startLine}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = SlateDimGray
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RunConfigurationDialog(
    initialArgs: String,
    initialEnv: String,
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var argsInput by remember { mutableStateOf(initialArgs) }
    var envInput by remember { mutableStateOf(initialEnv) }
    val accent = MaterialTheme.colorScheme.primary

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 500.dp)
                .testTag("run_config_dialog"),
            shape = RoundedCornerShape(14.dp),
            color = SlateSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.Tune, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                        Text("Run Configuration", style = MaterialTheme.typography.titleSmall, color = SlateWhite)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close run configuration", tint = SlateWhite, modifier = Modifier.size(18.dp))
                    }
                }

                OutlinedTextField(
                    value = argsInput,
                    onValueChange = { argsInput = it },
                    label = { Text("CLI Arguments (sys.argv[1:])", color = SlateMutedGray) },
                    placeholder = { Text("e.g. --port 8080 --verbose", color = SlateDimGray) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = monochromeTextFieldColors()
                )

                OutlinedTextField(
                    value = envInput,
                    onValueChange = { envInput = it },
                    label = { Text("Environment Variables (KEY=VALUE per line)", color = SlateMutedGray) },
                    placeholder = { Text("DEBUG=1\nAPI_MODE=local", color = SlateDimGray) },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                    colors = monochromeTextFieldColors()
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    OutlinedButton(onClick = onDismiss, shape = RoundedCornerShape(7.dp), modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Cancel", style = MaterialTheme.typography.labelMedium, color = SlateLightGray)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { onSave(argsInput, envInput) },
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = MaterialTheme.colorScheme.onPrimary),
                        shape = RoundedCornerShape(7.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Save Config", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}
