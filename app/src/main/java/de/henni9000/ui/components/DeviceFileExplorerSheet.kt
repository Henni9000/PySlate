package de.henni9000.ui.components

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DriveFolderUpload
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import de.henni9000.workspace.DeviceFileEntry
import de.henni9000.workspace.DeviceFileKind
import de.henni9000.workspace.DeviceFileRepository
import java.io.File
import java.text.DecimalFormat

@Composable
fun DeviceFileExplorerDialog(
    deviceFileRepo: DeviceFileRepository,
    workspacesRoot: File,
    onOpenDeviceFile: (File) -> Unit,
    onImportDeviceEntry: (File, Boolean) -> Unit,
    onOpenSafDocumentUri: (Uri) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val accent = MaterialTheme.colorScheme.primary
    val quickLocations = remember(workspacesRoot) { deviceFileRepo.quickLocations(workspacesRoot) }
    var currentPath by remember {
        mutableStateOf(
            quickLocations.firstOrNull { loc ->
                runCatching {
                    val f = File(loc.path)
                    f.exists() && f.isDirectory && f.canRead() && f.listFiles() != null
                }.getOrDefault(false)
            }?.path ?: workspacesRoot.apply { mkdirs() }.absolutePath
        )
    }
    var showHidden by remember { mutableStateOf(true) }
    var filterQuery by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<DeviceFileEntry>>(emptyList()) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    val hasAllFilesAccess = remember(reloadNonce) { deviceFileRepo.hasAllFilesAccess() }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                reloadNonce++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val safDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            onOpenSafDocumentUri(uri)
            onDismiss()
        }
    }

    fun launchSafDocumentPicker() {
        runCatching { safDocumentLauncher.launch(arrayOf("*/*")) }
            .onFailure { loadError = "System file picker is unavailable on this device." }
    }

    LaunchedEffect(currentPath, showHidden, filterQuery, reloadNonce) {
        val res = deviceFileRepo.listDirectory(
            dirPath = currentPath,
            showHidden = showHidden,
            filterQuery = filterQuery
        )
        res.onSuccess { list ->
            entries = list
            loadError = null
        }.onFailure { err ->
            entries = emptyList()
            loadError = err.message ?: "Unable to list directory"
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.88f)
                .widthIn(max = 820.dp)
                .testTag("device_file_explorer_dialog"),
            shape = RoundedCornerShape(16.dp),
            color = SlateSurface
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Device File Explorer",
                            style = MaterialTheme.typography.titleSmall,
                            color = SlateWhite
                        )
                        Text(
                            text = if (hasAllFilesAccess) "All Files Access active" else "Scoped storage · Tap Grant for system storage",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (hasAllFilesAccess) accent else SlateMutedGray
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        IconButton(
                            onClick = { showHidden = !showHidden },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = if (showHidden) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                                contentDescription = if (showHidden) "Hide dotfiles" else "Show dotfiles",
                                tint = if (showHidden) accent else SlateMutedGray,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = { reloadNonce++ },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Refresh directory",
                                tint = SlateLightGray,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("close_device_explorer_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Close device explorer",
                                tint = SlateWhite,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }

                // Quick locations bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickLocations.forEach { loc ->
                        val selected = currentPath == loc.path
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { currentPath = loc.path },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = loc.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else SlateLightGray,
                                maxLines = 1,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) accent else SlateSurfaceContainer)
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { launchSafDocumentPicker() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Pick via SAF",
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(accent.copy(alpha = 0.14f))
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                // Breadcrumbs & Up button
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val parent = File(currentPath).parentFile
                    IconButton(
                        onClick = { if (parent != null) currentPath = parent.absolutePath },
                        enabled = parent != null,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(SlateSurfaceContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Parent directory",
                                tint = if (parent != null) SlateWhite else SlateDimGray,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Text(
                        text = currentPath,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = SlateLightGray,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(SlateBg)
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                    val curDirFile = remember(currentPath) { File(currentPath) }
                    val canImportCurDir = remember(currentPath) {
                        runCatching {
                            curDirFile.exists() && curDirFile.isDirectory && curDirFile.canRead() &&
                                currentPath != "/" && curDirFile.parentFile != null
                        }.getOrDefault(false)
                    }
                    if (canImportCurDir) {
                        var dirImportMenu by remember { mutableStateOf(false) }
                        Box {
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { dirImportMenu = true }
                                    .testTag("device_import_current_dir_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    modifier = Modifier
                                        .height(34.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(accent.copy(alpha = 0.14f))
                                        .padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DriveFolderUpload,
                                        contentDescription = "Import current directory",
                                        tint = accent,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text("Import Dir", style = MaterialTheme.typography.labelSmall, color = accent, maxLines = 1)
                                }
                            }
                            DropdownMenu(
                                expanded = dirImportMenu,
                                onDismissRequest = { dirImportMenu = false },
                                containerColor = SlateSurfaceContainer
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Import Folder into Project", color = SlateWhite) },
                                    onClick = {
                                        dirImportMenu = false
                                        onImportDeviceEntry(curDirFile, false)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Import Folder as New Project", color = SlateWhite) },
                                    onClick = {
                                        dirImportMenu = false
                                        onImportDeviceEntry(curDirFile, true)
                                    }
                                )
                            }
                        }
                    }
                }

                // Filter input
                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    placeholder = { Text("Filter files in current folder...", style = MaterialTheme.typography.bodySmall) },
                    leadingIcon = {
                        Icon(Icons.Outlined.Search, contentDescription = null, tint = SlateMutedGray, modifier = Modifier.size(16.dp))
                    },
                    singleLine = true,
                    colors = monochromeTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .testTag("device_explorer_filter_input")
                )

                if (!hasAllFilesAccess && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(accent.copy(alpha = 0.12f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Need Downloads, Documents, or external dirs?",
                                style = MaterialTheme.typography.labelMedium,
                                color = SlateWhite
                            )
                            Text(
                                text = "Enable All Files Access in Android Settings.",
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMutedGray
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    val pkgUri = Uri.parse("package:${context.packageName}")
                                    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkgUri)
                                    val fallback = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                                    runCatching { context.startActivity(intent) }
                                        .onFailure { runCatching { context.startActivity(fallback) } }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(accent)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Outlined.LockOpen, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp))
                                Text("Grant", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary, maxLines = 1)
                            }
                        }
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)

                if (loadError != null) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = loadError ?: "Unable to read directory",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateLightGray
                            )
                            OutlinedButton(
                                onClick = { launchSafDocumentPicker() },
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("Open Document via System Picker", color = accent)
                            }
                        }
                    }
                } else if (entries.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Empty folder", style = MaterialTheme.typography.bodySmall, color = SlateMutedGray)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(entries, key = { "${it.path}|${it.isDirectory}" }) { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(SlateSurfaceContainer)
                                    .clickable {
                                        if (entry.isDirectory) {
                                            currentPath = entry.path
                                            filterQuery = ""
                                        } else {
                                            onOpenDeviceFile(File(entry.path))
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = when {
                                        entry.isDirectory -> Icons.Outlined.Folder
                                        entry.kind == DeviceFileKind.IMAGE -> Icons.Outlined.Image
                                        entry.kind == DeviceFileKind.BINARY -> Icons.Outlined.Memory
                                        entry.name.endsWith(".py", true) -> Icons.Outlined.Code
                                        else -> Icons.AutoMirrored.Outlined.InsertDriveFile
                                    },
                                    contentDescription = null,
                                    tint = when {
                                        entry.isDirectory -> accent
                                        entry.kind == DeviceFileKind.IMAGE -> accent
                                        entry.name.endsWith(".py", true) -> accent
                                        else -> SlateMutedGray
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (entry.isDirectory) FontWeight.Medium else FontWeight.Normal,
                                        color = SlateWhite,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val meta = buildString {
                                        if (entry.isDirectory) {
                                            append("Folder")
                                        } else {
                                            append(formatFileSize(entry.sizeBytes))
                                            append(" · ")
                                            append(if (entry.canWrite) "rw" else if (entry.canRead) "ro" else "locked")
                                        }
                                    }
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SlateMutedGray
                                    )
                                }
                                if (entry.canRead) {
                                    var entryImportMenu by remember { mutableStateOf(false) }
                                    Box {
                                        IconButton(
                                            onClick = {
                                                if (entry.isDirectory) {
                                                    entryImportMenu = true
                                                } else {
                                                    onImportDeviceEntry(File(entry.path), false)
                                                }
                                            },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (entry.isDirectory) Icons.Outlined.DriveFolderUpload else Icons.Outlined.Download,
                                                contentDescription = "Import ${entry.name} to project",
                                                tint = accent,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        if (entry.isDirectory) {
                                            DropdownMenu(
                                                expanded = entryImportMenu,
                                                onDismissRequest = { entryImportMenu = false },
                                                containerColor = SlateSurfaceContainer
                                            ) {
                                                DropdownMenuItem(
                                                    text = { Text("Import into Active Project", color = SlateWhite) },
                                                    onClick = {
                                                        entryImportMenu = false
                                                        onImportDeviceEntry(File(entry.path), false)
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Import as New Project", color = SlateWhite) },
                                                    onClick = {
                                                        entryImportMenu = false
                                                        onImportDeviceEntry(File(entry.path), true)
                                                    }
                                                )
                                            }
                                        }
                                    }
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
fun BinaryFileInspectDialog(
    file: File,
    deviceFileRepo: DeviceFileRepository,
    onForceOpenAsText: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val accent = MaterialTheme.colorScheme.primary
    var hexDump by remember(file.absolutePath) { mutableStateOf("Loading hex preview...") }
    var openError by remember(file.absolutePath) { mutableStateOf<String?>(null) }

    LaunchedEffect(file.absolutePath) {
        hexDump = deviceFileRepo.readHexDump(file)
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .testTag("binary_inspect_dialog"),
            shape = RoundedCornerShape(16.dp),
            color = SlateSurface
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(file.name, style = MaterialTheme.typography.titleSmall, color = SlateWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${formatFileSize(file.length())} · Binary / Raw File",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMutedGray
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close", tint = SlateWhite)
                    }
                }

                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp, max = 280.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(SlateBg)
                        .padding(10.dp)
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                ) {
                    Text(
                        text = hexDump,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = SlateLightGray
                    )
                }

                openError?.let { err ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onForceOpenAsText,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Text("View as Text", color = SlateLightGray, maxLines = 1)
                    }
                    Button(
                        onClick = {
                            openError = null
                            runCatching {
                                context.startActivity(deviceFileRepo.createExternalOpenIntent(file))
                            }.onFailure {
                                openError = "No external app found to open this file."
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accent,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open With", maxLines = 1)
                    }
                }
            }
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "${DecimalFormat("#.#").format(kb)} KB"
    val mb = kb / 1024.0
    if (mb < 1024) return "${DecimalFormat("#.##").format(mb)} MB"
    return "${DecimalFormat("#.##").format(mb / 1024.0)} GB"
}
