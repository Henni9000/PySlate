package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.MergeType
import androidx.compose.material.icons.outlined.Refresh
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
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.GitRepoState
import com.example.model.IdeExtension
import com.example.model.PythonEnvironment
import com.example.model.SidebarSection
import com.example.model.WorkspaceFileNode
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SlateBg
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateDimGray
import com.example.ui.theme.SlateLightGray
import com.example.ui.theme.SlateMutedGray
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceContainer
import com.example.ui.theme.SlateSurfaceHigh
import com.example.ui.theme.SlateWhite
import com.example.viewmodel.IdeUiState

@Composable
fun SidebarDrawerContent(
    state: IdeUiState,
    onSelectSection: (SidebarSection) -> Unit,
    onOpenFile: (WorkspaceFileNode) -> Unit,
    onRequestNewFile: () -> Unit,
    onRequestNewFolder: () -> Unit,
    onRequestNewProject: () -> Unit,
    onRefreshFiles: () -> Unit,
    onCreateTemplate: (String) -> Unit,
    onSwitchProject: (String) -> Unit,
    onOpenSafFolder: () -> Unit,
    onRequestRenameNode: (WorkspaceFileNode) -> Unit,
    onDeleteNode: (WorkspaceFileNode) -> Unit,
    onSwitchEnvironment: (String) -> Unit,
    onCreateVenv: (String) -> Unit,
    onInstallPackage: (String) -> Unit,
    onUninstallPackage: (String) -> Unit,
    onExportRequirements: () -> Unit,
    onInitGit: () -> Unit,
    onCloneGit: (String, String) -> Unit,
    onRefreshGit: () -> Unit,
    onCommitGit: (String) -> Unit,
    onPullGit: () -> Unit,
    onPushGit: (String) -> Unit,
    onSelectGitDiff: (String) -> Unit,
    onToggleExtension: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxHeight()
            .background(SlateSurface)
    ) {
        // Slim monochrome activity rail
        Column(
            modifier = Modifier
                .width(54.dp)
                .fillMaxHeight()
                .background(SlateBg)
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SidebarRailIcon(
                icon = Icons.Outlined.Folder,
                label = "Files",
                selected = state.sidebarSection == SidebarSection.FILES,
                testTag = "sidebar_tab_files",
                onClick = { onSelectSection(SidebarSection.FILES) }
            )
            SidebarRailIcon(
                icon = Icons.Outlined.Inventory2,
                label = "Envs",
                selected = state.sidebarSection == SidebarSection.ENVIRONMENTS,
                testTag = "sidebar_tab_envs",
                onClick = { onSelectSection(SidebarSection.ENVIRONMENTS) }
            )
            SidebarRailIcon(
                icon = Icons.Outlined.MergeType,
                label = "Git",
                selected = state.sidebarSection == SidebarSection.GIT,
                testTag = "sidebar_tab_git",
                onClick = { onSelectSection(SidebarSection.GIT) }
            )
            SidebarRailIcon(
                icon = Icons.Outlined.Extension,
                label = "Plugins",
                selected = state.sidebarSection == SidebarSection.EXTENSIONS,
                testTag = "sidebar_tab_extensions",
                onClick = { onSelectSection(SidebarSection.EXTENSIONS) }
            )
        }
        androidx.compose.material3.VerticalDivider(thickness = 0.5.dp, color = SlateBorder)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(12.dp)
        ) {
            Text(
                text = state.sidebarSection.label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = SlateMutedGray
            )
            Spacer(Modifier.height(8.dp))

            when (state.sidebarSection) {
                SidebarSection.FILES -> FilesPanel(
                    state = state,
                    onOpenFile = onOpenFile,
                    onRequestNewFile = onRequestNewFile,
                    onRequestNewFolder = onRequestNewFolder,
                    onRequestNewProject = onRequestNewProject,
                    onRefreshFiles = onRefreshFiles,
                    onCreateTemplate = onCreateTemplate,
                    onSwitchProject = onSwitchProject,
                    onOpenSafFolder = onOpenSafFolder,
                    onRequestRenameNode = onRequestRenameNode,
                    onDeleteNode = onDeleteNode
                )
                SidebarSection.ENVIRONMENTS -> EnvironmentsPanel(
                    environments = state.environments,
                    activeEnvId = state.activeEnvId,
                    onSwitchEnvironment = onSwitchEnvironment,
                    onCreateVenv = onCreateVenv,
                    onInstallPackage = onInstallPackage,
                    onUninstallPackage = onUninstallPackage,
                    onExportRequirements = onExportRequirements
                )
                SidebarSection.GIT -> GitPanel(
                    git = state.gitState,
                    isSafWorkspace = state.isSafWorkspace,
                    onInitGit = onInitGit,
                    onCloneGit = onCloneGit,
                    onRefreshGit = onRefreshGit,
                    onCommitGit = onCommitGit,
                    onPullGit = onPullGit,
                    onPushGit = onPushGit,
                    onSelectGitDiff = onSelectGitDiff
                )
                SidebarSection.EXTENSIONS -> ExtensionsPanel(
                    extensions = state.extensions,
                    onToggleExtension = onToggleExtension
                )
            }
        }
    }
}

@Composable
private fun SidebarRailIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accent.copy(alpha = 0.16f) else SlateBg)
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) accent else SlateMutedGray,
            modifier = Modifier.size(21.dp)
        )
    }
}

@Composable
private fun FilesPanel(
    state: IdeUiState,
    onOpenFile: (WorkspaceFileNode) -> Unit,
    onRequestNewFile: () -> Unit,
    onRequestNewFolder: () -> Unit,
    onRequestNewProject: () -> Unit,
    onRefreshFiles: () -> Unit,
    onCreateTemplate: (String) -> Unit,
    onSwitchProject: (String) -> Unit,
    onOpenSafFolder: () -> Unit,
    onRequestRenameNode: (WorkspaceFileNode) -> Unit,
    onDeleteNode: (WorkspaceFileNode) -> Unit
) {
    var templateMenuExpanded by remember { mutableStateOf(false) }
    val accent = MaterialTheme.colorScheme.primary

    Column(modifier = Modifier.fillMaxSize()) {
        // Project switcher pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            state.localProjects.forEach { proj ->
                val active = !state.isSafWorkspace && proj == state.activeProjectName
                Text(
                    text = proj,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) MaterialTheme.colorScheme.onPrimary else SlateLightGray,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (active) accent else SlateSurfaceContainer)
                        .clickable { onSwitchProject(proj) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CompactSidebarButton(
                icon = Icons.Outlined.Add,
                label = "File",
                testTag = "new_file_button",
                onClick = onRequestNewFile,
                modifier = Modifier.weight(1f)
            )
            CompactSidebarButton(
                icon = Icons.Outlined.CreateNewFolder,
                label = "Dir",
                testTag = "new_folder_button",
                onClick = onRequestNewFolder,
                modifier = Modifier.weight(1f)
            )
            CompactSidebarButton(
                icon = Icons.Outlined.FolderOpen,
                label = "SAF",
                testTag = "open_saf_button",
                onClick = onOpenSafFolder,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(SlateSurfaceContainer)
                    .clickable(onClick = onRequestNewProject)
                    .padding(horizontal = 10.dp)
                    .testTag("new_project_button"),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("+ Workspace", style = MaterialTheme.typography.labelLarge, color = SlateWhite)
            }

            Box {
                Row(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .clickable { templateMenuExpanded = true }
                        .padding(horizontal = 10.dp)
                        .testTag("template_menu_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = "New template",
                        tint = accent,
                        modifier = Modifier.size(14.dp)
                    )
                    Text("Templates", style = MaterialTheme.typography.labelMedium, color = accent)
                }

                DropdownMenu(
                    expanded = templateMenuExpanded,
                    onDismissRequest = { templateMenuExpanded = false },
                    containerColor = SlateSurfaceContainer
                ) {
                    DropdownMenuItem(
                        text = { Text("Pygame Bounce Game", color = SlateWhite) },
                        onClick = { templateMenuExpanded = false; onCreateTemplate("pygame_demo") }
                    )
                    DropdownMenuItem(
                        text = { Text("Pillow Image Art", color = SlateWhite) },
                        onClick = { templateMenuExpanded = false; onCreateTemplate("pillow_art") }
                    )
                    DropdownMenuItem(
                        text = { Text("CSV Report Export", color = SlateWhite) },
                        onClick = { templateMenuExpanded = false; onCreateTemplate("csv_export") }
                    )
                }
            }

            IconButton(
                onClick = onRefreshFiles,
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(SlateSurfaceContainer)
                    .testTag("refresh_files_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = "Refresh workspace files",
                    tint = SlateLightGray,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)
        Spacer(Modifier.height(8.dp))

        val flattened = remember(state.fileTree) { flattenTree(state.fileTree, 0) }
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            items(flattened, key = { it.first.relativePath }) { (node, depth) ->
                val isSelected = state.activeTab?.relativePath == node.relativePath
                val isImage = !node.isDirectory && listOf(".png", ".jpg", ".jpeg", ".webp", ".bmp").any {
                    node.name.lowercase().endsWith(it)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSelected) SlateSurfaceHigh else SlateSurface)
                        .clickable { if (!node.isDirectory) onOpenFile(node) }
                        .padding(start = (8 + depth * 14).dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = when {
                            node.isDirectory -> Icons.Outlined.Folder
                            isImage -> Icons.Outlined.Image
                            else -> Icons.AutoMirrored.Outlined.InsertDriveFile
                        },
                        contentDescription = null,
                        tint = when {
                            isImage -> accent
                            node.isDirectory -> SlateLightGray
                            else -> SlateMutedGray
                        },
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = node.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isSelected) SlateWhite else SlateLightGray,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (!node.isSafUri) {
                        IconButton(
                            onClick = { onRequestRenameNode(node) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                Icons.Outlined.DriveFileRenameOutline,
                                contentDescription = "Rename ${node.name}",
                                tint = SlateDimGray,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        IconButton(
                            onClick = { onDeleteNode(node) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                Icons.Outlined.DeleteOutline,
                                contentDescription = "Delete ${node.name}",
                                tint = SlateDimGray,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun flattenTree(nodes: List<WorkspaceFileNode>, depth: Int): List<Pair<WorkspaceFileNode, Int>> {
    val result = mutableListOf<Pair<WorkspaceFileNode, Int>>()
    for (node in nodes) {
        result.add(node to depth)
        if (node.isDirectory) {
            result.addAll(flattenTree(node.children, depth + 1))
        }
    }
    return result
}

@Composable
private fun CompactSidebarButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(SlateSurfaceContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = label, tint = SlateLightGray, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = SlateLightGray)
    }
}

@Composable
private fun EnvironmentsPanel(
    environments: List<PythonEnvironment>,
    activeEnvId: String,
    onSwitchEnvironment: (String) -> Unit,
    onCreateVenv: (String) -> Unit,
    onInstallPackage: (String) -> Unit,
    onUninstallPackage: (String) -> Unit,
    onExportRequirements: () -> Unit
) {
    var packageInput by remember { mutableStateOf("") }
    var venvInput by remember { mutableStateOf("") }
    val activeEnv = environments.firstOrNull { it.id == activeEnvId } ?: environments.firstOrNull()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Virtual Environments", style = MaterialTheme.typography.titleSmall, color = SlateWhite)
            Spacer(Modifier.height(6.dp))
            environments.forEach { env ->
                val isSelected = env.id == activeEnvId
                val accent = MaterialTheme.colorScheme.primary
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSelected) accent.copy(alpha = 0.14f) else SlateSurfaceContainer)
                        .clickable { onSwitchEnvironment(env.id) }
                        .padding(11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(env.name, style = MaterialTheme.typography.bodyMedium, color = SlateWhite)
                        Text(
                            "Python ${env.pythonVersion} · ${env.packages.size} packages",
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateMutedGray
                        )
                    }
                    if (isSelected) {
                        Text("ACTIVE", style = MaterialTheme.typography.labelSmall, color = accent)
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = venvInput,
                    onValueChange = { venvInput = it },
                    placeholder = { Text("New venv name", style = MaterialTheme.typography.bodySmall) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    colors = monochromeTextFieldColors()
                )
                Button(
                    onClick = {
                        if (venvInput.isNotBlank()) {
                            onCreateVenv(venvInput)
                            venvInput = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Create")
                }
            }
        }

        item {
            HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Install PyPI Package", style = MaterialTheme.typography.titleSmall, color = SlateWhite)
                Text(
                    text = "Export reqs",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateLightGray,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(SlateSurfaceContainer)
                        .clickable(onClick = onExportRequirements)
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = packageInput,
                    onValueChange = { packageInput = it },
                    placeholder = { Text("e.g. httpx, numpy, cv2", style = MaterialTheme.typography.bodySmall) },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pip_package_input"),
                    colors = monochromeTextFieldColors()
                )
                Button(
                    onClick = {
                        if (packageInput.isNotBlank()) {
                            onInstallPackage(packageInput)
                            packageInput = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("pip_install_button")
                ) {
                    Text("Pip")
                }
            }
        }

        items(activeEnv?.packages ?: emptyList(), key = { it.name }) { pkg ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(SlateSurfaceContainer)
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(pkg.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = SlateWhite)
                        Text(pkg.version, style = MaterialTheme.typography.labelSmall, color = SlateMutedGray)
                        Text(
                            if (pkg.isPurePython) "pure" else "arm64.so",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateLightGray,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(SlateSurfaceHigh)
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                    Text(pkg.summary, style = MaterialTheme.typography.bodySmall, color = SlateMutedGray, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (pkg.name != "pip" && pkg.name != "setuptools") {
                    IconButton(onClick = { onUninstallPackage(pkg.name) }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Uninstall ${pkg.name}", tint = SlateMutedGray, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun GitPanel(
    git: GitRepoState,
    isSafWorkspace: Boolean,
    onInitGit: () -> Unit,
    onCloneGit: (String, String) -> Unit,
    onRefreshGit: () -> Unit,
    onCommitGit: (String) -> Unit,
    onPullGit: () -> Unit,
    onPushGit: (String) -> Unit,
    onSelectGitDiff: (String) -> Unit
) {
    var commitMessage by remember { mutableStateOf("") }
    var cloneUrl by remember { mutableStateOf("") }
    var pushUrl by remember { mutableStateOf(git.remoteUrl) }

    if (isSafWorkspace) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                "Git operations require a local workspace folder (switch from SAF to a local project).",
                style = MaterialTheme.typography.bodyMedium,
                color = SlateMutedGray
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (!git.isInitialized) {
            item {
                Text("No Git repository in this workspace.", style = MaterialTheme.typography.bodyMedium, color = SlateLightGray)
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = onInitGit,
                    colors = ButtonDefaults.buttonColors(containerColor = SlateWhite, contentColor = SlateBg),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .testTag("git_init_button")
                ) {
                    Text("git init")
                }
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = SlateBorder)
                Spacer(Modifier.height(12.dp))
                Text("Clone HTTPS Repository", style = MaterialTheme.typography.titleSmall, color = SlateWhite)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = cloneUrl,
                    onValueChange = { cloneUrl = it },
                    placeholder = { Text("https://github.com/user/repo.git", style = MaterialTheme.typography.bodySmall) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = monochromeTextFieldColors()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { if (cloneUrl.isNotBlank()) onCloneGit(cloneUrl, "") },
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Clone into Workspace", color = SlateWhite)
                }
            }
        } else {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Branch: ${git.currentBranch}", style = MaterialTheme.typography.titleSmall, color = SlateWhite)
                        git.statusMessage?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = SlateMutedGray)
                        }
                    }
                    IconButton(onClick = onRefreshGit) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh Git status", tint = SlateWhite)
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = commitMessage,
                    onValueChange = { commitMessage = it },
                    placeholder = { Text("Commit message...", style = MaterialTheme.typography.bodySmall) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("git_commit_input"),
                    colors = monochromeTextFieldColors()
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = {
                            if (commitMessage.isNotBlank()) {
                                onCommitGit(commitMessage)
                                commitMessage = ""
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .testTag("git_commit_button")
                    ) {
                        Text("Stage & Commit")
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = pushUrl,
                    onValueChange = { pushUrl = it },
                    placeholder = { Text("origin HTTPS URL", style = MaterialTheme.typography.bodySmall) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = monochromeTextFieldColors()
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = onPullGit,
                        modifier = Modifier.weight(1f).height(40.dp),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Outlined.CloudDownload, contentDescription = null, tint = SlateWhite, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Pull", color = SlateWhite)
                    }
                    OutlinedButton(
                        onClick = { onPushGit(pushUrl) },
                        modifier = Modifier.weight(1f).height(40.dp),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Outlined.CloudUpload, contentDescription = null, tint = SlateWhite, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Push", color = SlateWhite)
                    }
                }
            }

            item {
                Text("Changes (${git.changes.size})", style = MaterialTheme.typography.labelLarge, color = SlateLightGray)
            }

            items(git.changes, key = { it.path }) { ch ->
                val selected = ch.path == git.selectedDiffPath
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) SlateSurfaceHigh else SlateSurfaceContainer)
                        .clickable { onSelectGitDiff(ch.path) }
                        .padding(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(ch.path, style = MaterialTheme.typography.bodySmall, color = SlateWhite, modifier = Modifier.weight(1f))
                        Text(ch.changeType.name.take(1), style = MaterialTheme.typography.labelSmall, color = SlateLightGray)
                    }
                    if (selected && ch.diffLines.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(SlateBg)
                                .padding(6.dp)
                        ) {
                            ch.diffLines.take(25).forEach { line ->
                                val isAdd = line.startsWith("+") && !line.startsWith("+++")
                                val isDel = line.startsWith("-") && !line.startsWith("---")
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = when {
                                        isAdd -> SlateWhite
                                        isDel -> SlateDimGray
                                        else -> SlateMutedGray
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            if (git.recentCommits.isNotEmpty()) {
                item {
                    HorizontalDivider(color = SlateBorder)
                    Spacer(Modifier.height(4.dp))
                    Text("Recent Commits", style = MaterialTheme.typography.labelLarge, color = SlateLightGray)
                }
                items(git.recentCommits, key = { it.shortHash }) { c ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(SlateSurfaceContainer)
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(c.message, style = MaterialTheme.typography.bodySmall, color = SlateWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${c.shortHash} · ${c.timestampLabel}", style = MaterialTheme.typography.labelSmall, color = SlateMutedGray)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExtensionsPanel(
    extensions: List<IdeExtension>,
    onToggleExtension: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(extensions, key = { it.id }) { ext ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SlateSurfaceContainer)
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(ext.name, style = MaterialTheme.typography.bodyMedium, color = SlateWhite)
                        Text("v${ext.version}", style = MaterialTheme.typography.labelSmall, color = SlateMutedGray)
                    }
                    Text(ext.description, style = MaterialTheme.typography.bodySmall, color = SlateMutedGray)
                }
                Switch(
                    checked = ext.enabled,
                    onCheckedChange = { onToggleExtension(ext.id) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                        uncheckedThumbColor = SlateMutedGray,
                        uncheckedTrackColor = SlateSurfaceHigh
                    )
                )
            }
        }
    }
}

@Composable
fun monochromeTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = SlateWhite,
    unfocusedTextColor = SlateLightGray,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = SlateBorder,
    cursorColor = MaterialTheme.colorScheme.primary,
    focusedPlaceholderColor = SlateDimGray,
    unfocusedPlaceholderColor = SlateDimGray
)
