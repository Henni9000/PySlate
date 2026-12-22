package de.henni9000.viewmodel

import android.content.Context
import android.net.Uri
import de.henni9000.extension.ExtensionManager
import de.henni9000.model.CompatibilityWarningKind
import de.henni9000.model.IdeExtension
import de.henni9000.model.PackageCompatibilityWarning
import de.henni9000.model.SettingsDataStore
import de.henni9000.runtime.ImportResolver
import de.henni9000.runtime.PythonRuntimeManager
import de.henni9000.workspace.WorkspaceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

internal class PackageAndExtensionCoordinator(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<IdeUiState>,
    private val settingsStore: SettingsDataStore,
    private val workspaceRepo: WorkspaceRepository,
    private val runtimeManager: PythonRuntimeManager,
    private val extensionManager: ExtensionManager,
    private val appendTerminal: (String, Boolean, Boolean, Boolean) -> Unit,
    private val resetRepl: (File?, Set<String>, String) -> Unit
) {
    fun switchEnvironment(envId: String) {
        scope.launch {
            settingsStore.saveActiveEnvId(envId)
            val pkgs = uiState.value.environments.firstOrNull { it.id == envId }?.packages?.map { it.name }?.toSet() ?: emptySet()
            val spDir = runtimeManager.sitePackagesDir(envId)
            uiState.update { it.copy(activeEnvId = envId, sitePackagesDir = spDir, snackbarMessage = "Activated environment $envId") }
            resetRepl(uiState.value.activeProjectDir, pkgs, envId)
        }
    }

    fun createVirtualEnv(name: String) {
        scope.launch {
            val envs = runtimeManager.createVirtualEnv(name)
            val newest = envs.lastOrNull()?.id ?: uiState.value.activeEnvId
            settingsStore.saveActiveEnvId(newest)
            val spDir = runtimeManager.sitePackagesDir(newest)
            uiState.update { it.copy(environments = envs, activeEnvId = newest, sitePackagesDir = spDir, snackbarMessage = "Created venv '$name'") }
            resetRepl(uiState.value.activeProjectDir, emptySet(), newest)
        }
    }

    fun installPackageByName(packageName: String) {
        val clean = packageName.trim()
        if (clean.isBlank()) return
        refreshConnectivity()
        if (!uiState.value.isOnline) {
            uiState.update { it.copy(snackbarMessage = "Installation blocked: No internet connection") }
            appendTerminal("ERROR: Cannot install '$clean' — device is offline.", true, false, false)
            return
        }
        if (clean.contains("==")) {
            val parts = clean.split("==", limit = 2)
            val pkgName = parts[0].trim()
            val ver = parts[1].trim()
            if (pkgName.isNotEmpty() && ver.isNotEmpty()) {
                val resolvedName = ImportResolver.IMPORT_TO_PYPI_MAP[pkgName] ?: pkgName
                installSelectedPackageVersion(resolvedName, ver)
                return
            }
        }
        scope.launch {
            val envId = uiState.value.activeEnvId
            val spDir = runtimeManager.sitePackagesDir(envId)
            val resolvedName = ImportResolver.IMPORT_TO_PYPI_MAP[clean] ?: clean
            uiState.update { it.copy(snackbarMessage = "Resolving $resolvedName on PyPI...") }
            appendTerminal("pip install $resolvedName...", false, false, true)
            val pkg = ImportResolver.fetchPypiPackageDetails(resolvedName, spDir)
            if (pkg == null) {
                appendTerminal("ERROR: Could not find or download '$resolvedName' from PyPI.", true, false, false)
                uiState.update { it.copy(snackbarMessage = "Failed to install '$resolvedName' from PyPI") }
                return@launch
            }
            val envs = runtimeManager.installPackage(envId, pkg)
            uiState.update { it.copy(environments = envs, snackbarMessage = "Installed ${pkg.name}==${pkg.version}") }
            appendTerminal("Successfully installed ${pkg.name}==${pkg.version}", false, false, true)
            val pkgs = envs.firstOrNull { it.id == envId }?.packages?.map { it.name }?.toSet() ?: emptySet()
            resetRepl(uiState.value.activeProjectDir, pkgs, envId)
        }
    }

    fun uninstallPackage(pkgName: String) {
        scope.launch {
            val envs = runtimeManager.uninstallPackage(uiState.value.activeEnvId, pkgName)
            uiState.update { it.copy(environments = envs, snackbarMessage = "Removed $pkgName") }
        }
    }

    fun exportRequirementsTxt() {
        val state = uiState.value
        if (state.isSafWorkspace) {
            uiState.update { it.copy(snackbarMessage = "Requirements export is supported in local workspaces") }
            return
        }
        val dir = state.activeProjectDir ?: return
        val pkgs = state.activeEnv?.packages?.filter { it.name != "pip" && it.name != "setuptools" } ?: emptyList()
        scope.launch {
            val content = pkgs.joinToString("\n") { "${it.name}==${it.version}" } + "\n"
            workspaceRepo.createLocalFile(dir, "requirements.txt", "")
            val reqFile = File(dir, "requirements.txt")
            workspaceRepo.writeFile(reqFile.absolutePath, null, content)
            val tree = workspaceRepo.buildLocalTree(dir)
            uiState.update { cur ->
                val tabs = cur.openTabs.map { tab ->
                    if (tab.relativePath == "requirements.txt" || tab.absolutePath == reqFile.absolutePath) {
                        tab.copy(content = content, savedContent = content)
                    } else tab
                }
                cur.copy(fileTree = tree, openTabs = tabs, snackbarMessage = "Exported requirements.txt")
            }
        }
    }

    fun toggleExtension(id: String) {
        scope.launch {
            val updated = uiState.value.extensions.map { if (it.id == id) it.copy(enabled = !it.enabled) else it }
            val disabledIds = updated.filterNot { it.enabled }.map { it.id }.toSet()
            settingsStore.saveDisabledExtensions(disabledIds)
            uiState.update { it.copy(extensions = updated) }
        }
    }

    fun isExtensionEnabled(id: String): Boolean =
        uiState.value.extensions.firstOrNull { it.id == id }?.enabled ?: true

    fun refreshConnectivity() {
        val online = ImportResolver.checkConnectivity(appContext)
        uiState.update { it.copy(isOnline = online) }
    }

    fun inspectPackageVersions(packageName: String) {
        refreshConnectivity()
        if (!uiState.value.isOnline) {
            uiState.update {
                it.copy(
                    snackbarMessage = "Cannot fetch versions: Device is offline",
                    packageCompatibilityWarnings = listOf(
                        PackageCompatibilityWarning(
                            kind = CompatibilityWarningKind.OFFLINE,
                            title = "No Internet Connection",
                            description = "Cannot verify or download packages from PyPI without an active network connection."
                        )
                    ),
                    showPackageVersionDialog = true,
                    selectedPackageForVersionInstall = packageName,
                    packageVersionResults = emptyList()
                )
            }
            return
        }

        scope.launch {
            uiState.update {
                it.copy(
                    isCheckingPackageVersions = true,
                    selectedPackageForVersionInstall = packageName,
                    showPackageVersionDialog = true,
                    packageVersionResults = emptyList(),
                    packageCompatibilityWarnings = emptyList()
                )
            }
            val releases = ImportResolver.fetchPackageReleases(packageName)
            val currentEnvPackages = uiState.value.activeEnv?.packages ?: emptyList()
            val latestVersion = releases.firstOrNull()?.version ?: ""
            val warnings = ImportResolver.analyzePackageCompatibility(
                context = appContext,
                packageName = packageName,
                version = latestVersion,
                installedPackages = currentEnvPackages
            )

            uiState.update {
                it.copy(
                    isCheckingPackageVersions = false,
                    packageVersionResults = releases,
                    packageCompatibilityWarnings = warnings
                )
            }
        }
    }

    fun installSelectedPackageVersion(packageName: String, version: String) {
        refreshConnectivity()
        if (!uiState.value.isOnline) {
            uiState.update { it.copy(snackbarMessage = "Installation blocked: No internet connection") }
            return
        }
        val envId = uiState.value.activeEnvId
        val spDir = runtimeManager.sitePackagesDir(envId)
        scope.launch {
            uiState.update {
                it.copy(
                    showPackageVersionDialog = false,
                    snackbarMessage = "Installing $packageName==$version..."
                )
            }
            appendTerminal("pip install $packageName==$version...", false, false, true)
            val installed = ImportResolver.installSpecificPackageVersion(
                packageName = packageName,
                version = version,
                sitePackagesDir = spDir
            )
            if (installed != null) {
                val envs = runtimeManager.installPackage(envId, installed)
                appendTerminal("Successfully installed ${installed.name}==${installed.version}", false, false, true)
                uiState.update {
                    it.copy(
                        environments = envs,
                        snackbarMessage = "Installed ${installed.name}==${installed.version}"
                    )
                }
                val pkgs = envs.firstOrNull { it.id == envId }?.packages?.map { it.name }?.toSet() ?: emptySet()
                resetRepl(uiState.value.activeProjectDir, pkgs, envId)
            } else {
                appendTerminal("Installation failed: Could not download $packageName==$version from PyPI", true, false, false)
                uiState.update { it.copy(snackbarMessage = "Failed to install $packageName==$version") }
            }
        }
    }

    fun closePackageVersionDialog() {
        uiState.update {
            it.copy(
                showPackageVersionDialog = false,
                selectedPackageForVersionInstall = null,
                packageVersionResults = emptyList(),
                packageCompatibilityWarnings = emptyList()
            )
        }
    }

    fun setSelectedExtensionTab(tabIndex: Int) {
        uiState.update { it.copy(selectedExtensionTab = tabIndex) }
        if (tabIndex == 1 && uiState.value.communityExtensions.isEmpty()) {
            fetchCommunityExtensions()
        }
    }

    fun fetchCommunityExtensions() {
        scope.launch {
            uiState.update { it.copy(isFetchingExtensions = true) }
            val list = extensionManager.fetchCommunityRegistry()
            uiState.update {
                it.copy(
                    isFetchingExtensions = false,
                    communityExtensions = list
                )
            }
        }
    }

    fun installExtensionFromCommunity(ext: IdeExtension) {
        scope.launch {
            uiState.update { it.copy(snackbarMessage = "Installing extension ${ext.name}...") }
            val ok = extensionManager.installCommunityExtension(ext)
            if (ok) {
                refreshExtensions()
                fetchCommunityExtensions()
                uiState.update { it.copy(snackbarMessage = "Installed ${ext.name}") }
                appendTerminal("Extension ${ext.name} installed.", false, false, true)
            } else {
                uiState.update { it.copy(snackbarMessage = "Failed to install ${ext.name}") }
            }
        }
    }

    fun installExtensionFromZipUri(uri: Uri) {
        scope.launch {
            val res = extensionManager.installFromZipUri(uri)
            res.onSuccess { installed ->
                refreshExtensions()
                uiState.update { it.copy(snackbarMessage = "Installed ${installed.name} from ZIP") }
                appendTerminal("Extension ${installed.name} sideloaded from ZIP.", false, false, true)
            }
            res.onFailure { e ->
                uiState.update { it.copy(snackbarMessage = "Sideload failed: ${e.message}") }
            }
        }
    }

    fun uninstallCustomExtension(extId: String) {
        scope.launch {
            val success = extensionManager.uninstallExtension(extId)
            if (success) {
                refreshExtensions()
                uiState.update { it.copy(snackbarMessage = "Uninstalled extension") }
            }
        }
    }

    fun refreshExtensions() {
        scope.launch {
            val disabled = settingsStore.disabledExtensionsFlow.first()
            val list = extensionManager.listInstalledExtensions(disabled)
            uiState.update { it.copy(extensions = list) }
        }
    }
}
