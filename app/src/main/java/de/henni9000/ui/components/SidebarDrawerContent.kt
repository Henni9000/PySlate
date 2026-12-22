package de.henni9000.ui.components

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.DriveFolderUpload
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.henni9000.model.CodeCheckpoint
import de.henni9000.model.ExtensionSource
import de.henni9000.model.GitRepoState
import de.henni9000.model.IdeExtension
import de.henni9000.model.PythonEnvironment
import de.henni9000.model.SidebarSection
import de.henni9000.model.WorkspaceFileNode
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
import de.henni9000.viewmodel.IdeUiState

@Composable
fun SidebarDrawerContent(
    state: IdeUiState,
    onSelectSection: (SidebarSection) -> Unit,
    onOpenFile: (WorkspaceFileNode) -> Unit,
    onRunFileNode: (WorkspaceFileNode) -> Unit,
    onRequestNewFile: (String) -> Unit,
    onRequestNewFolder: (String) -> Unit,
    onRequestNewProject: () -> Unit,
    onRequestManageProjects: () -> Unit,
    onRequestImportFiles: (String) -> Unit,
    onRequestImportFolder: (String) -> Unit,
    onRequestImportZip: (Boolean) -> Unit,
    onRequestImportFolderAsProject: () -> Unit,
    onRefreshFiles: () -> Unit,
    onCreateTemplate: (String) -> Unit,
    onSwitchProject: (String) -> Unit,
    onOpenSafFolder: () -> Unit,
    onOpenDeviceExplorer: () -> Unit,
    onRequestRenameNode: (WorkspaceFileNode) -> Unit,
    onDeleteNode: (WorkspaceFileNode) -> Unit,
    onSwitchEnvironment: (String) -> Unit,
    onCreateVenv: (String) -> Unit,
    onInstallPackage: (String) -> Unit,
    onInspectPackageVersions: (String) -> Unit = {},
    onRefreshConnectivity: () -> Unit = {},
    onUninstallPackage: (String) -> Unit,
    onExportRequirements: () -> Unit,
    onInitGit: () -> Unit,
    onCloneGit: (String, String) -> Unit,
    onRefreshGit: () -> Unit,
    onCommitGit: (String) -> Unit,
    onPullGit: () -> Unit,
    onPushGit: (String) -> Unit,
    onSelectGitDiff: (String) -> Unit,
    onCreateCheckpoint: (String) -> Unit = {},
    onPreviewCheckpointDiff: (CodeCheckpoint) -> Unit = {},
    onRestoreCheckpoint: (CodeCheckpoint) -> Unit = {},
    onDeleteCheckpoint: (CodeCheckpoint) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onToggleExtension: (String) -> Unit,
    onSelectExtensionTab: (Int) -> Unit = {},
    onFetchCommunityExtensions: () -> Unit = {},
    onInstallCommunityExtension: (IdeExtension) -> Unit = {},
    onUninstallCustomExtension: (String) -> Unit = {},
    onSideloadExtensionZip: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxHeight()
            .background(SlateSurface)
    ) {
        // Minimalist vertical activity rail with active indicator strip
        Column(
            modifier = Modifier
                .width(48.dp)
                .fillMaxHeight()
                .background(SlateBg)
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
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
                icon = Icons.AutoMirrored.Outlined.MergeType,
                label = "Git",
                selected = state.sidebarSection == SidebarSection.GIT,
                testTag = "sidebar_tab_git",
                onClick = { onSelectSection(SidebarSection.GIT) }
            )
            SidebarRailIcon(
                icon = Icons.Outlined.History,
                label = "History",
                selected = state.sidebarSection == SidebarSection.HISTORY,
                testTag = "sidebar_tab_history",
                onClick = { onSelectSection(SidebarSection.HISTORY) }
            )
            SidebarRailIcon(
                icon = Icons.Outlined.Extension,
                label = "Plugins",
                selected = state.sidebarSection == SidebarSection.EXTENSIONS,
                testTag = "sidebar_tab_extensions",
                onClick = { onSelectSection(SidebarSection.EXTENSIONS) }
            )
        }
        VerticalDivider(thickness = 0.5.dp, color = SlateBorder)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = state.sidebarSection.label.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp),
                    color = SlateMutedGray
                )
                when (state.sidebarSection) {
                    SidebarSection.FILES -> Text(
                        text = "${state.fileTree.size} items",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateDimGray
                    )
                    SidebarSection.HISTORY -> Text(
                        text = "${state.codeCheckpoints.size} saved",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateDimGray
                    )
                    else -> Unit
                }
            }
            Spacer(Modifier.height(6.dp))

            when (state.sidebarSection) {
                SidebarSection.FILES -> FilesPanel(
                    state = state,
                    onOpenFile = onOpenFile,
                    onRunFileNode = onRunFileNode,
                    onRequestNewFile = onRequestNewFile,
                    onRequestNewFolder = onRequestNewFolder,
                    onRequestNewProject = onRequestNewProject,
                    onRequestManageProjects = onRequestManageProjects,
                    onRequestImportFiles = onRequestImportFiles,
                    onRequestImportFolder = onRequestImportFolder,
                    onRequestImportZip = onRequestImportZip,
                    onRequestImportFolderAsProject = onRequestImportFolderAsProject,
                    onRefreshFiles = onRefreshFiles,
                    onCreateTemplate = onCreateTemplate,
                    onSwitchProject = onSwitchProject,
                    onOpenSafFolder = onOpenSafFolder,
                    onOpenDeviceExplorer = onOpenDeviceExplorer,
                    onRequestRenameNode = onRequestRenameNode,
                    onDeleteNode = onDeleteNode
                )
                SidebarSection.ENVIRONMENTS -> EnvironmentsPanel(
                    environments = state.environments,
                    activeEnvId = state.activeEnvId,
                    isOnline = state.isOnline,
                    onSwitchEnvironment = onSwitchEnvironment,
                    onCreateVenv = onCreateVenv,
                    onInstallPackage = onInstallPackage,
                    onInspectPackageVersions = onInspectPackageVersions,
                    onRefreshConnectivity = onRefreshConnectivity,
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
                SidebarSection.HISTORY -> HistoryPanel(
                    enabled = state.settings.enableCodeCheckpoints,
                    checkpoints = state.codeCheckpoints,
                    activeTabName = state.activeTab?.name,
                    onCreateCheckpoint = onCreateCheckpoint,
                    onPreviewDiff = onPreviewCheckpointDiff,
                    onRestoreCheckpoint = onRestoreCheckpoint,
                    onDeleteCheckpoint = onDeleteCheckpoint,
                    onOpenSettings = onOpenSettings
                )
                SidebarSection.EXTENSIONS -> ExtensionsPanel(
                    extensions = state.extensions,
                    communityExtensions = state.communityExtensions,
                    selectedTab = state.selectedExtensionTab,
                    isFetching = state.isFetchingExtensions,
                    isOnline = state.isOnline,
                    onToggleExtension = onToggleExtension,
                    onSelectTab = onSelectExtensionTab,
                    onFetchCommunity = onFetchCommunityExtensions,
                    onInstallCommunity = onInstallCommunityExtension,
                    onUninstallCustom = onUninstallCustomExtension,
                    onSideloadZip = onSideloadExtensionZip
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clickable(onClick = onClick)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(22.dp)
                .clip(RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp))
                .background(if (selected) accent else SlateBg)
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(end = 3.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) accent.copy(alpha = 0.14f) else SlateBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (selected) accent else SlateMutedGray,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun FilesPanel(
    state: IdeUiState,
    onOpenFile: (WorkspaceFileNode) -> Unit,
    onRunFileNode: (WorkspaceFileNode) -> Unit,
    onRequestNewFile: (String) -> Unit,
    onRequestNewFolder: (String) -> Unit,
    onRequestNewProject: () -> Unit,
    onRequestManageProjects: () -> Unit,
    onRequestImportFiles: (String) -> Unit,
    onRequestImportFolder: (String) -> Unit,
    onRequestImportZip: (Boolean) -> Unit,
    onRequestImportFolderAsProject: () -> Unit,
    onRefreshFiles: () -> Unit,
    onCreateTemplate: (String) -> Unit,
    onSwitchProject: (String) -> Unit,
    onOpenSafFolder: () -> Unit,
    onOpenDeviceExplorer: () -> Unit,
    onRequestRenameNode: (WorkspaceFileNode) -> Unit,
    onDeleteNode: (WorkspaceFileNode) -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    var projectMenuExpanded by remember { mutableStateOf(false) }
    var templateMenuExpanded by remember { mutableStateOf(false) }
    var importMenuExpanded by remember { mutableStateOf(false) }
    val expandedFolders = remember(state.activeProjectName) { mutableStateMapOf<String, Boolean>() }
    val activeSummary = remember(state.projectSummaries, state.activeProjectName) {
        state.projectSummaries.firstOrNull { it.name == state.activeProjectName }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Clean Workspace Selector Card
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SlateSurfaceContainer)
                    .clickable { projectMenuExpanded = true }
                    .padding(horizontal = 10.dp, vertical = 9.dp)
                    .testTag("workspace_selector_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(accent)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.activeProjectName,
                            style = MaterialTheme.typography.titleSmall,
                            color = SlateWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitle = when {
                            state.isSafWorkspace -> "External SAF workspace"
                            activeSummary != null -> "${activeSummary.fileCount} files · ${activeSummary.folderCount} folders"
                            else -> "Local project"
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateDimGray,
                            maxLines = 1
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Outlined.ExpandMore,
                    contentDescription = "Switch workspace",
                    tint = SlateMutedGray,
                    modifier = Modifier.size(18.dp)
                )
            }

            DropdownMenu(
                expanded = projectMenuExpanded,
                onDismissRequest = { projectMenuExpanded = false },
                containerColor = SlateSurfaceContainer
            ) {
                state.localProjects.forEach { proj ->
                    val active = !state.isSafWorkspace && proj == state.activeProjectName
                    val info = state.projectSummaries.firstOrNull { it.name == proj }
                    DropdownMenuItem(
                        text = {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = proj,
                                    color = if (active) accent else SlateWhite,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.weight(1f)
                                )
                                if (info != null) {
                                    Text(
                                        text = "${info.fileCount}f",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SlateDimGray
                                    )
                                }
                            }
                        },
                        leadingIcon = {
                            Icon(
                                if (active) Icons.Outlined.Check else Icons.Outlined.Folder,
                                contentDescription = null,
                                tint = if (active) accent else SlateMutedGray,
                                modifier = Modifier.size(17.dp)
                            )
                        },
                        onClick = {
                            projectMenuExpanded = false
                            onSwitchProject(proj)
                        }
                    )
                }
                HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)
                DropdownMenuItem(
                    text = { Text("New Project...", color = SlateWhite) },
                    leadingIcon = { Icon(Icons.Outlined.Add, contentDescription = null, tint = accent, modifier = Modifier.size(17.dp)) },
                    onClick = { projectMenuExpanded = false; onRequestNewProject() },
                    modifier = Modifier.testTag("new_project_button")
                )
                DropdownMenuItem(
                    text = { Text("Manage Projects...", color = SlateWhite) },
                    leadingIcon = { Icon(Icons.Outlined.Tune, contentDescription = null, tint = SlateLightGray, modifier = Modifier.size(17.dp)) },
                    onClick = { projectMenuExpanded = false; onRequestManageProjects() },
                    modifier = Modifier.testTag("manage_projects_button")
                )
                DropdownMenuItem(
                    text = { Text("Import Folder as Project...", color = SlateWhite) },
                    leadingIcon = { Icon(Icons.Outlined.DriveFolderUpload, contentDescription = null, tint = accent, modifier = Modifier.size(17.dp)) },
                    onClick = { projectMenuExpanded = false; onRequestImportFolderAsProject() },
                    modifier = Modifier.testTag("import_folder_project_button")
                )
                DropdownMenuItem(
                    text = { Text("Import ZIP as Project...", color = SlateWhite) },
                    leadingIcon = { Icon(Icons.Outlined.Archive, contentDescription = null, tint = accent, modifier = Modifier.size(17.dp)) },
                    onClick = { projectMenuExpanded = false; onRequestImportZip(true) },
                    modifier = Modifier.testTag("import_zip_project_button")
                )
                DropdownMenuItem(
                    text = { Text("Open External SAF Folder", color = SlateWhite) },
                    leadingIcon = { Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = SlateLightGray, modifier = Modifier.size(17.dp)) },
                    onClick = { projectMenuExpanded = false; onOpenSafFolder() },
                    modifier = Modifier.testTag("open_saf_button")
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Compact Pro-IDE Action Strip (Single tidy icon/micro-label bar)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompactIconAction(
                icon = Icons.Outlined.Add,
                label = "File",
                testTag = "new_file_button",
                onClick = { onRequestNewFile("") },
                modifier = Modifier.weight(0.94f)
            )
            CompactIconAction(
                icon = Icons.Outlined.CreateNewFolder,
                label = "Dir",
                testTag = "new_folder_button",
                onClick = { onRequestNewFolder("") },
                modifier = Modifier.weight(0.84f)
            )
            Box(modifier = Modifier.weight(1.22f)) {
                CompactIconAction(
                    icon = Icons.Outlined.Download,
                    label = "Import",
                    testTag = "import_menu_button",
                    onClick = { importMenuExpanded = true },
                    modifier = Modifier.fillMaxWidth(),
                    accentHighlight = true
                )
                DropdownMenu(
                    expanded = importMenuExpanded,
                    onDismissRequest = { importMenuExpanded = false },
                    containerColor = SlateSurfaceContainer
                ) {
                    DropdownMenuItem(
                        text = { Text("Import Files...", color = SlateWhite) },
                        leadingIcon = { Icon(Icons.Outlined.UploadFile, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp)) },
                        onClick = { importMenuExpanded = false; onRequestImportFiles("") },
                        modifier = Modifier.testTag("import_files_action")
                    )
                    DropdownMenuItem(
                        text = { Text("Import Folder (e.g. textures/)...", color = SlateWhite) },
                        leadingIcon = { Icon(Icons.Outlined.DriveFolderUpload, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp)) },
                        onClick = { importMenuExpanded = false; onRequestImportFolder("") },
                        modifier = Modifier.testTag("import_folder_action")
                    )
                    DropdownMenuItem(
                        text = { Text("Import ZIP into Project...", color = SlateWhite) },
                        leadingIcon = { Icon(Icons.Outlined.Archive, contentDescription = null, tint = SlateLightGray, modifier = Modifier.size(16.dp)) },
                        onClick = { importMenuExpanded = false; onRequestImportZip(false) },
                        modifier = Modifier.testTag("import_zip_into_project_action")
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)
                    DropdownMenuItem(
                        text = { Text("Import Folder as New Project...", color = SlateWhite) },
                        leadingIcon = { Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp)) },
                        onClick = { importMenuExpanded = false; onRequestImportFolderAsProject() }
                    )
                    DropdownMenuItem(
                        text = { Text("Import ZIP as New Project...", color = SlateWhite) },
                        leadingIcon = { Icon(Icons.Outlined.Archive, contentDescription = null, tint = SlateLightGray, modifier = Modifier.size(16.dp)) },
                        onClick = { importMenuExpanded = false; onRequestImportZip(true) }
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompactIconAction(
                icon = Icons.Outlined.PhoneAndroid,
                label = "Device",
                testTag = "open_device_explorer_button",
                onClick = onOpenDeviceExplorer,
                modifier = Modifier.weight(1f)
            )
            Box(modifier = Modifier.weight(1f)) {
                CompactIconAction(
                    icon = Icons.Outlined.AutoAwesome,
                    label = "New+",
                    testTag = "template_menu_button",
                    onClick = { templateMenuExpanded = true },
                    modifier = Modifier.fillMaxWidth()
                )
                DropdownMenu(
                    expanded = templateMenuExpanded,
                    onDismissRequest = { templateMenuExpanded = false },
                    containerColor = SlateSurfaceContainer
                ) {
                    DropdownMenuItem(
                        text = { Text("Pygame Boids (Sprites + textures/)", color = SlateWhite) },
                        onClick = { templateMenuExpanded = false; onCreateTemplate("pygame_boids") }
                    )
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
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onRefreshFiles)
                    .testTag("refresh_files_button"),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 44.dp, height = 32.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(SlateSurfaceContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Refresh workspace files",
                        tint = SlateLightGray,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)
        Spacer(Modifier.height(6.dp))

        val flattened = remember(state.fileTree, expandedFolders.toMap()) {
            flattenVisibleTree(state.fileTree, 0, expandedFolders)
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            items(flattened, key = { it.first.relativePath }) { (node, depth) ->
                val isSelected = state.activeTab?.relativePath == node.relativePath
                val isImage = !node.isDirectory && listOf(".png", ".jpg", ".jpeg", ".webp", ".bmp").any {
                    node.name.lowercase().endsWith(it)
                }
                val isPy = !node.isDirectory && (node.name.endsWith(".py", true) || node.name.endsWith(".pyw", true))
                val isExpanded = expandedFolders[node.relativePath] ?: true
                var nodeMenuOpen by remember { mutableStateOf(false) }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (isSelected) SlateSurfaceHigh else SlateSurface)
                        .clickable {
                            if (node.isDirectory) {
                                expandedFolders[node.relativePath] = !isExpanded
                            } else {
                                onOpenFile(node)
                            }
                        }
                        .padding(start = (6 + depth * 14).dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (node.isDirectory) {
                        Icon(
                            imageVector = if (isExpanded) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight,
                            contentDescription = null,
                            tint = SlateDimGray,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(2.dp))
                        Icon(
                            imageVector = if (isExpanded) Icons.Outlined.FolderOpen else Icons.Outlined.Folder,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        Spacer(Modifier.width(16.dp))
                        Icon(
                            imageVector = when {
                                isImage -> Icons.Outlined.Image
                                isPy -> Icons.Outlined.Code
                                else -> Icons.AutoMirrored.Outlined.InsertDriveFile
                            },
                            contentDescription = null,
                            tint = when {
                                isPy -> accent
                                isImage -> accent
                                else -> SlateMutedGray
                            },
                            modifier = Modifier.size(15.dp)
                        )
                    }

                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = node.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isSelected) SlateWhite else SlateLightGray,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    if (!node.isDirectory && node.sizeBytes > 0) {
                        Text(
                            text = compactSizeLabel(node.sizeBytes),
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateDimGray,
                            modifier = Modifier.padding(start = 6.dp, end = 2.dp)
                        )
                    }

                    if (!node.isSafUri) {
                        Box {
                            IconButton(
                                onClick = { nodeMenuOpen = true },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.MoreVert,
                                    contentDescription = "File actions for ${node.name}",
                                    tint = SlateDimGray,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            DropdownMenu(
                                expanded = nodeMenuOpen,
                                onDismissRequest = { nodeMenuOpen = false },
                                containerColor = SlateSurfaceContainer
                            ) {
                                if (isPy) {
                                    DropdownMenuItem(
                                        text = { Text("Run Script", color = accent) },
                                        leadingIcon = { Icon(Icons.Outlined.PlayArrow, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp)) },
                                        onClick = {
                                            nodeMenuOpen = false
                                            onRunFileNode(node)
                                        }
                                    )
                                }
                                if (node.isDirectory) {
                                    DropdownMenuItem(
                                        text = { Text("New File Here...", color = SlateWhite) },
                                        leadingIcon = { Icon(Icons.Outlined.Add, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp)) },
                                        onClick = {
                                            nodeMenuOpen = false
                                            onRequestNewFile(node.relativePath)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("New Folder Here...", color = SlateWhite) },
                                        leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, contentDescription = null, tint = SlateLightGray, modifier = Modifier.size(16.dp)) },
                                        onClick = {
                                            nodeMenuOpen = false
                                            onRequestNewFolder(node.relativePath)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Import Files Here...", color = SlateWhite) },
                                        leadingIcon = { Icon(Icons.Outlined.UploadFile, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp)) },
                                        onClick = {
                                            nodeMenuOpen = false
                                            onRequestImportFiles(node.relativePath)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Import Folder Here...", color = SlateWhite) },
                                        leadingIcon = { Icon(Icons.Outlined.DriveFolderUpload, contentDescription = null, tint = SlateLightGray, modifier = Modifier.size(16.dp)) },
                                        onClick = {
                                            nodeMenuOpen = false
                                            onRequestImportFolder(node.relativePath)
                                        }
                                    )
                                    HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)
                                }
                                DropdownMenuItem(
                                    text = { Text("Rename", color = SlateWhite) },
                                    leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, contentDescription = null, tint = SlateLightGray, modifier = Modifier.size(16.dp)) },
                                    onClick = {
                                        nodeMenuOpen = false
                                        onRequestRenameNode(node)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp)) },
                                    onClick = {
                                        nodeMenuOpen = false
                                        onDeleteNode(node)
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

@Composable
fun ProjectManagerDialog(
    state: IdeUiState,
    onSwitchProject: (String) -> Unit,
    onRenameProject: (String) -> Unit,
    onDeleteProject: (String) -> Unit,
    onNewProject: () -> Unit,
    onImportFolderAsProject: () -> Unit,
    onImportZipAsProject: () -> Unit,
    onOpenSafFolder: () -> Unit,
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
                .widthIn(max = 620.dp)
                .testTag("project_manager_dialog"),
            shape = RoundedCornerShape(16.dp),
            color = SlateSurface
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Projects & Workspaces", style = MaterialTheme.typography.titleMedium, color = SlateWhite)
                        Text(
                            text = "${state.projectSummaries.size} local project(s) · Switch, rename, delete, or import",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMutedGray
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close project manager", tint = SlateWhite)
                    }
                }

                Spacer(Modifier.height(10.dp))
                HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)
                Spacer(Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(state.projectSummaries, key = { it.name }) { proj ->
                        val isActive = !state.isSafWorkspace && proj.name == state.activeProjectName
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isActive) accent.copy(alpha = 0.14f) else SlateSurfaceContainer)
                                .clickable {
                                    onSwitchProject(proj.name)
                                    onDismiss()
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isActive) Icons.Outlined.FolderOpen else Icons.Outlined.Folder,
                                contentDescription = null,
                                tint = if (isActive) accent else SlateLightGray,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = proj.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isActive) accent else SlateWhite,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (isActive) {
                                        Text(
                                            text = "ACTIVE",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = accent
                                        )
                                    }
                                }
                                val entryPart = proj.entryScript?.let { " · $it" } ?: ""
                                Text(
                                    text = "${proj.fileCount} files · ${proj.folderCount} folders$entryPart",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SlateMutedGray
                                )
                            }
                            IconButton(
                                onClick = { onRenameProject(proj.name) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.DriveFileRenameOutline,
                                    contentDescription = "Rename ${proj.name}",
                                    tint = SlateLightGray,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            if (state.projectSummaries.size > 1) {
                                IconButton(
                                    onClick = { onDeleteProject(proj.name) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.DeleteOutline,
                                        contentDescription = "Delete ${proj.name}",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onNewProject()
                        },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("New", color = SlateWhite, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onImportFolderAsProject()
                        },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Outlined.DriveFolderUpload, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Folder", color = SlateWhite, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onImportZipAsProject()
                        },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Outlined.Archive, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("ZIP", color = SlateWhite, maxLines = 1)
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onOpenSafFolder()
                    },
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = SlateLightGray, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open External SAF Folder In-Place", color = SlateLightGray, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private fun flattenVisibleTree(
    nodes: List<WorkspaceFileNode>,
    depth: Int,
    expandedMap: Map<String, Boolean>
): List<Pair<WorkspaceFileNode, Int>> {
    val result = mutableListOf<Pair<WorkspaceFileNode, Int>>()
    for (node in nodes) {
        result.add(node to depth)
        val expanded = expandedMap[node.relativePath] ?: true
        if (node.isDirectory && expanded) {
            result.addAll(flattenVisibleTree(node.children, depth + 1, expandedMap))
        }
    }
    return result
}

private fun compactSizeLabel(bytes: Long): String {
    return if (bytes < 1024) "${bytes}B" else "${bytes / 1024}K"
}

@Composable
private fun CompactIconAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentHighlight: Boolean = false
) {
    val accent = MaterialTheme.colorScheme.primary
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(if (accentHighlight) accent.copy(alpha = 0.14f) else SlateSurfaceContainer)
                .padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = label, tint = if (accentHighlight) accent else SlateLightGray, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(2.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = if (accentHighlight) accent else SlateLightGray,
                fontWeight = if (accentHighlight) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EnvironmentsPanel(
    environments: List<PythonEnvironment>,
    activeEnvId: String,
    isOnline: Boolean,
    onSwitchEnvironment: (String) -> Unit,
    onCreateVenv: (String) -> Unit,
    onInstallPackage: (String) -> Unit,
    onInspectPackageVersions: (String) -> Unit,
    onRefreshConnectivity: () -> Unit,
    onUninstallPackage: (String) -> Unit,
    onExportRequirements: () -> Unit
) {
    var packageInput by remember { mutableStateOf("") }
    var venvInput by remember { mutableStateOf("") }
    val activeEnv = environments.firstOrNull { it.id == activeEnvId } ?: environments.firstOrNull()
    val accent = MaterialTheme.colorScheme.primary

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!isOnline) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(7.dp))
                        .background(MaterialTheme.colorScheme.error.copy(alpha = 0.14f))
                        .padding(start = 8.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Outlined.WifiOff, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(15.dp))
                    Text(
                        "Offline · PyPI downloads blocked",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateWhite,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onRefreshConnectivity),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "Retry",
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    }
                }
            }
        }

        item {
            Text("Environments", style = MaterialTheme.typography.labelLarge, color = SlateWhite)
            Spacer(Modifier.height(4.dp))
            environments.forEach { env ->
                val isSelected = env.id == activeEnvId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(vertical = 2.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (isSelected) accent.copy(alpha = 0.14f) else SlateSurfaceContainer)
                        .clickable { onSwitchEnvironment(env.id) }
                        .padding(horizontal = 9.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(env.name, style = MaterialTheme.typography.labelLarge, color = SlateWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val versionLabel = if (env.pythonVersion.startsWith("Python", ignoreCase = true)) {
                            env.pythonVersion
                        } else {
                            "Py ${env.pythonVersion}"
                        }
                        Text(
                            "$versionLabel · ${env.packages.size} pkgs",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMutedGray,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (isSelected) {
                        Text("ACTIVE", style = MaterialTheme.typography.labelSmall, color = accent, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicTextField(
                    value = venvInput,
                    onValueChange = { venvInput = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.labelSmall.copy(color = SlateWhite),
                    cursorBrush = SolidColor(accent),
                    decorationBox = { innerTextField ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 38.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(SlateSurfaceContainer)
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (venvInput.isEmpty()) {
                                Text("New venv name...", style = MaterialTheme.typography.labelSmall, color = SlateDimGray)
                            }
                            innerTextField()
                        }
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                )
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = venvInput.isNotBlank()) {
                            onCreateVenv(venvInput)
                            venvInput = ""
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (venvInput.isNotBlank()) accent else SlateSurfaceContainer)
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "Create",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = if (venvInput.isNotBlank()) MaterialTheme.colorScheme.onPrimary else SlateDimGray
                        )
                    }
                }
            }
        }

        item {
            HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("PyPI Packages", style = MaterialTheme.typography.labelLarge, color = SlateWhite)
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onExportRequirements),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    Text(
                        text = "Export reqs",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateLightGray,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(SlateSurfaceContainer)
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicTextField(
                    value = packageInput,
                    onValueChange = { packageInput = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.labelSmall.copy(color = SlateWhite, fontFamily = JetBrainsMonoFontFamily),
                    cursorBrush = SolidColor(accent),
                    decorationBox = { innerTextField ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 38.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(SlateSurfaceContainer)
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (packageInput.isEmpty()) {
                                Text(
                                    "PyPI pkg...",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SlateDimGray,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            innerTextField()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("pip_package_input")
                )
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = packageInput.isNotBlank() && isOnline) {
                            onInspectPackageVersions(packageInput.trim())
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(SlateSurfaceHigh)
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "Ver",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (packageInput.isNotBlank() && isOnline) SlateWhite else SlateDimGray
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = packageInput.isNotBlank() && isOnline) {
                            onInstallPackage(packageInput)
                            packageInput = ""
                        }
                        .testTag("pip_install_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (packageInput.isNotBlank() && isOnline) accent else SlateSurfaceContainer)
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "Pip",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = if (packageInput.isNotBlank() && isOnline) MaterialTheme.colorScheme.onPrimary else SlateDimGray
                        )
                    }
                }
            }
        }

        items(activeEnv?.packages ?: emptyList(), key = { it.name }) { pkg ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(7.dp))
                    .background(SlateSurfaceContainer)
                    .padding(start = 9.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            pkg.name,
                            style = MaterialTheme.typography.labelLarge,
                            color = SlateWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Text(pkg.version, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = accent)
                        Text(
                            if (pkg.isPurePython) "pure" else "arm64",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = SlateLightGray,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(SlateSurfaceHigh)
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                    Text(pkg.summary, style = MaterialTheme.typography.labelSmall, color = SlateMutedGray, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (pkg.name != "pip" && pkg.name != "setuptools") {
                    if (isOnline) {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onInspectPackageVersions(pkg.name) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "Ver",
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateLightGray,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(SlateSurfaceHigh)
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    IconButton(onClick = { onUninstallPackage(pkg.name) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Uninstall ${pkg.name}", tint = SlateMutedGray, modifier = Modifier.size(17.dp))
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
                "Git operations require a local workspace folder.",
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
                        .heightIn(min = 48.dp)
                        .testTag("git_init_button")
                ) {
                    Text("git init")
                }
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = SlateBorder)
                Spacer(Modifier.height(10.dp))
                Text("Clone HTTPS Repo", style = MaterialTheme.typography.titleSmall, color = SlateWhite)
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
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Clone Repository", color = SlateWhite)
                }
            }
        } else {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(SlateSurfaceContainer)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Branch: ${git.currentBranch}", style = MaterialTheme.typography.titleSmall, color = SlateWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        git.statusMessage?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = SlateMutedGray)
                        }
                    }
                    IconButton(onClick = onRefreshGit, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh Git status", tint = SlateWhite, modifier = Modifier.size(19.dp))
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
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("git_commit_button")
                ) {
                    Text("Stage & Commit")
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
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Outlined.CloudDownload, contentDescription = null, tint = SlateWhite, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Pull", color = SlateWhite)
                    }
                    OutlinedButton(
                        onClick = { onPushGit(pushUrl) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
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
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) SlateSurfaceHigh else SlateSurfaceContainer)
                        .clickable { onSelectGitDiff(ch.path) }
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(ch.path, style = MaterialTheme.typography.bodySmall, color = SlateWhite, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 6.dp))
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
private fun HistoryPanel(
    enabled: Boolean,
    checkpoints: List<CodeCheckpoint>,
    activeTabName: String?,
    onCreateCheckpoint: (String) -> Unit,
    onPreviewDiff: (CodeCheckpoint) -> Unit,
    onRestoreCheckpoint: (CodeCheckpoint) -> Unit,
    onDeleteCheckpoint: (CodeCheckpoint) -> Unit,
    onOpenSettings: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    var labelInput by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize()) {
        if (!enabled) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(7.dp))
                    .background(SlateSurfaceContainer)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text("Auto Checkpoints are disabled in Settings.", style = MaterialTheme.typography.labelMedium, color = SlateLightGray)
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onOpenSettings),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        "Enable in Settings",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        // Manual Checkpoint row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = labelInput,
                onValueChange = { labelInput = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.labelSmall.copy(color = SlateWhite),
                cursorBrush = SolidColor(accent),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 38.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(SlateSurfaceContainer)
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (labelInput.isEmpty()) {
                            Text(
                                text = if (activeTabName != null) "Checkpoint label..." else "Open a file first",
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateDimGray
                            )
                        }
                        innerTextField()
                    }
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("checkpoint_label_input")
            )
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(enabled = activeTabName != null) {
                        onCreateCheckpoint(labelInput.ifBlank { "Manual snapshot" })
                        labelInput = ""
                    }
                    .testTag("create_checkpoint_button"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (activeTabName != null) accent else SlateSurfaceContainer)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        Icons.Outlined.BookmarkAdd,
                        contentDescription = null,
                        tint = if (activeTabName != null) MaterialTheme.colorScheme.onPrimary else SlateDimGray,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        "Save",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = if (activeTabName != null) MaterialTheme.colorScheme.onPrimary else SlateDimGray
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)
        Spacer(Modifier.height(6.dp))

        if (checkpoints.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Text(
                    "No checkpoints yet. Save or run a file to record history.",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateDimGray,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(checkpoints, key = { it.id }) { cp ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .background(SlateSurfaceContainer)
                            .padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(end = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = cp.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = SlateWhite,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = if (cp.isManual) "MANUAL" else "AUTO",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                color = if (cp.isManual) accent else SlateMutedGray,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (cp.isManual) accent.copy(alpha = 0.14f) else SlateSurfaceHigh)
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                        Text(
                            text = "${cp.targetFileRelativePath ?: ""} · ${cp.timestampLabel} · ${cp.lineCount}L",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp),
                            color = SlateMutedGray,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onPreviewDiff(cp) },
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    "Diff",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SlateLightGray,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(SlateSurfaceHigh)
                                        .padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onRestoreCheckpoint(cp) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "Restore",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accent,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(accent.copy(alpha = 0.14f))
                                        .padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(
                                onClick = { onDeleteCheckpoint(cp) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete checkpoint", tint = SlateDimGray, modifier = Modifier.size(16.dp))
                            }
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
    communityExtensions: List<IdeExtension>,
    selectedTab: Int,
    isFetching: Boolean,
    isOnline: Boolean,
    onToggleExtension: (String) -> Unit,
    onSelectTab: (Int) -> Unit,
    onFetchCommunity: () -> Unit,
    onInstallCommunity: (IdeExtension) -> Unit,
    onUninstallCustom: (String) -> Unit,
    onSideloadZip: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    val installedIds = remember(extensions) { extensions.map { it.id }.toSet() }

    Column(modifier = Modifier.fillMaxSize()) {
        // Sub-tabs: Installed | Community | + ZIP (48dp touch wrappers with balanced horizontal sizing)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .weight(1.52f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onSelectTab(0) },
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (selectedTab == 0) accent else SlateSurfaceContainer)
                        .padding(horizontal = 3.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Installed (${extensions.size})",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = if (selectedTab == 0) MaterialTheme.colorScheme.onPrimary else SlateLightGray,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box(
                modifier = Modifier
                    .weight(0.98f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onSelectTab(1) },
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (selectedTab == 1) accent else SlateSurfaceContainer)
                        .padding(horizontal = 3.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Community",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = if (selectedTab == 1) MaterialTheme.colorScheme.onPrimary else SlateLightGray,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onSideloadZip),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .height(32.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(SlateSurfaceHigh)
                        .padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Archive, contentDescription = "Sideload ZIP extension", tint = SlateWhite, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("ZIP", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = SlateWhite)
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        if (selectedTab == 0) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(extensions, key = { it.id }) { ext ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .background(SlateSurfaceContainer)
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                            Text(
                                ext.name,
                                style = MaterialTheme.typography.labelLarge,
                                color = SlateWhite,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                ext.description,
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMutedGray,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    "v${ext.version}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 9.sp,
                                        fontFamily = JetBrainsMonoFontFamily
                                    ),
                                    color = SlateLightGray,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(SlateSurfaceHigh)
                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                    maxLines = 1,
                                    softWrap = false
                                )
                                ext.capabilities.forEach { cap ->
                                    Text(
                                        cap.name.lowercase(),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                        color = accent,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(accent.copy(alpha = 0.12f))
                                            .padding(horizontal = 4.dp, vertical = 1.dp),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                        if (ext.source != ExtensionSource.BUILTIN) {
                            IconButton(
                                onClick = { onUninstallCustom(ext.id) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Uninstall ${ext.name}", tint = SlateDimGray, modifier = Modifier.size(16.dp))
                            }
                        }
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .toggleable(
                                    value = ext.enabled,
                                    role = Role.Switch,
                                    onValueChange = { onToggleExtension(ext.id) }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Switch(
                                checked = ext.enabled,
                                onCheckedChange = null,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                    checkedTrackColor = accent,
                                    uncheckedThumbColor = SlateMutedGray,
                                    uncheckedTrackColor = SlateSurfaceHigh
                                )
                            )
                        }
                    }
                }
            }
        } else {
            // Community Registry Tab
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Outlined.Public, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
                    Text("GitHub Community Hub", style = MaterialTheme.typography.labelSmall, color = SlateLightGray)
                }
                IconButton(onClick = onFetchCommunity, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh community extensions", tint = SlateLightGray, modifier = Modifier.size(17.dp))
                }
            }
            Spacer(Modifier.height(4.dp))

            if (isFetching) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp, color = accent)
                }
            } else if (communityExtensions.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = if (isOnline) "Tap refresh to load community extensions." else "Offline: Showing bundled catalog only.",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateDimGray,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(communityExtensions, key = { it.id }) { ext ->
                        val isInstalled = ext.id in installedIds
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(7.dp))
                                .background(SlateSurfaceContainer)
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                    Text(ext.name, style = MaterialTheme.typography.labelLarge, color = SlateWhite, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text("by ${ext.author} · v${ext.version}", style = MaterialTheme.typography.labelSmall, color = SlateMutedGray)
                                }
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable(enabled = !isInstalled) { onInstallCommunity(ext) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .height(30.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(if (isInstalled) SlateSurfaceHigh else accent)
                                            .padding(horizontal = 8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (isInstalled) "Installed" else "Install",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                            color = if (isInstalled) SlateMutedGray else MaterialTheme.colorScheme.onPrimary
                                        )
                                    }
                                }
                            }
                            Text(ext.description, style = MaterialTheme.typography.labelSmall, color = SlateLightGray, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (ext.capabilities.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    ext.capabilities.forEach { cap ->
                                        Text(
                                            cap.name.lowercase(),
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                            color = accent,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(3.dp))
                                                .background(accent.copy(alpha = 0.12f))
                                                .padding(horizontal = 4.dp, vertical = 1.dp)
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
