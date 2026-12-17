package de.henni9000.model

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.File

private val Context.ideDataStore by preferencesDataStore(name = "pyslate_preferences")
private val Context.secureCredentialDataStore by preferencesDataStore(name = "pyslate_secure_credentials")

class SettingsDataStore(
    private val context: Context,
    private val customDataStoreDir: File? = null
) {

    private val prefStore: DataStore<Preferences> by lazy {
        if (customDataStoreDir != null) {
            customDataStoreDir.mkdirs()
            PreferenceDataStoreFactory.create(
                produceFile = { File(customDataStoreDir, "pyslate_preferences.preferences_pb") }
            )
        } else {
            context.ideDataStore
        }
    }

    private val credStore: DataStore<Preferences> by lazy {
        if (customDataStoreDir != null) {
            customDataStoreDir.mkdirs()
            PreferenceDataStoreFactory.create(
                produceFile = { File(customDataStoreDir, "pyslate_secure_credentials.preferences_pb") }
            )
        } else {
            context.secureCredentialDataStore
        }
    }

    private object Keys {
        val FONT_SIZE = intPreferencesKey("font_size_sp")
        val TAB_WIDTH = intPreferencesKey("tab_width")
        val LINE_HEIGHT_SCALE = floatPreferencesKey("line_height_scale")
        val SOFT_WRAP = booleanPreferencesKey("soft_wrap")
        val LINE_NUMBERS = booleanPreferencesKey("show_line_numbers")
        val HIGHLIGHT_CURRENT_LINE = booleanPreferencesKey("highlight_current_line")
        val SHOW_INDENT_GUIDES = booleanPreferencesKey("show_indent_guides")
        val SHOW_WHITESPACE = booleanPreferencesKey("show_whitespace")
        val BOLD_KEYWORDS = booleanPreferencesKey("bold_keywords")
        val ITALIC_COMMENTS = booleanPreferencesKey("italic_comments")
        val AUTO_INDENT = booleanPreferencesKey("auto_indent")
        val AUTO_BRACKETS = booleanPreferencesKey("auto_close_brackets")
        val COMMENT_AT_LINE_START = booleanPreferencesKey("comment_shortcut_at_line_start")
        val AUTO_SAVE = booleanPreferencesKey("auto_save_enabled")
        val FORMAT_ON_SAVE = booleanPreferencesKey("format_on_save")
        val REAL_TIME_LINT = booleanPreferencesKey("real_time_linting")
        val LIGATURES = booleanPreferencesKey("ligatures_enabled")
        val ZEN_DEFAULT = booleanPreferencesKey("zen_mode_default")
        val AUTO_INSTALL_IMPORTS = booleanPreferencesKey("auto_install_missing_imports")
        val WATCHDOG_RATE = intPreferencesKey("watchdog_max_rate")
        val SYNTAX_THEME_ID = stringPreferencesKey("syntax_theme_id")
        val CUSTOM_SYNTAX_SPEC = stringPreferencesKey("custom_syntax_spec")
        val ACCENT_COLOR_HEX = stringPreferencesKey("accent_color_hex")
        val GIT_NAME = stringPreferencesKey("git_user_name")
        val GIT_EMAIL = stringPreferencesKey("git_user_email")
        val GIT_TOKEN = stringPreferencesKey("git_pat_token")
        val GIT_TOKEN_ENCRYPTED = stringPreferencesKey("git_pat_token_enc")
        val TOOLBAR_KEYS = stringPreferencesKey("toolbar_key_ids")
        val ACTIVE_ENV = stringPreferencesKey("active_env_id")
        val SAF_TREE_URI = stringPreferencesKey("saf_tree_uri")
        val RUNTIME_BOOTSTRAPPED = booleanPreferencesKey("runtime_bootstrapped")
        val DISABLED_EXTENSIONS = stringPreferencesKey("disabled_extensions")
        val UPDATE_REPO_SLUG = stringPreferencesKey("update_repo_slug")
        val INCLUDE_PRERELEASES = booleanPreferencesKey("include_prerelease_updates")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        val ENABLE_CHECKPOINTS = booleanPreferencesKey("enable_code_checkpoints")
        val MAX_CHECKPOINTS_FILE = intPreferencesKey("max_checkpoints_per_file")
        val ACTIVE_RUN_ARGS = stringPreferencesKey("active_run_args")
        val ACTIVE_RUN_ENV = stringPreferencesKey("active_run_env")
    }

    val settingsFlow: Flow<IdeSettings> = prefStore.data.map { prefs ->
        val rawToolbar = prefs[Keys.TOOLBAR_KEYS]
        val toolbarIds = if (rawToolbar.isNullOrBlank()) {
            DEFAULT_TOOLBAR_KEYS.map { it.id }
        } else {
            rawToolbar.split(",").filter { it.isNotBlank() }
        }
        IdeSettings(
            fontSizeSp = prefs[Keys.FONT_SIZE] ?: 14,
            tabWidth = prefs[Keys.TAB_WIDTH] ?: 4,
            lineHeightScale = (prefs[Keys.LINE_HEIGHT_SCALE] ?: 1.35f).coerceIn(1.0f, 2.0f),
            softWrap = prefs[Keys.SOFT_WRAP] ?: false,
            showLineNumbers = prefs[Keys.LINE_NUMBERS] ?: true,
            highlightCurrentLine = prefs[Keys.HIGHLIGHT_CURRENT_LINE] ?: true,
            showIndentGuides = prefs[Keys.SHOW_INDENT_GUIDES] ?: true,
            showWhitespace = prefs[Keys.SHOW_WHITESPACE] ?: false,
            boldKeywords = prefs[Keys.BOLD_KEYWORDS] ?: true,
            italicComments = prefs[Keys.ITALIC_COMMENTS] ?: true,
            autoIndent = prefs[Keys.AUTO_INDENT] ?: true,
            autoCloseBrackets = prefs[Keys.AUTO_BRACKETS] ?: true,
            commentShortcutAtLineStart = prefs[Keys.COMMENT_AT_LINE_START] ?: true,
            autoSaveEnabled = prefs[Keys.AUTO_SAVE] ?: false,
            formatOnSave = prefs[Keys.FORMAT_ON_SAVE] ?: false,
            realTimeLinting = prefs[Keys.REAL_TIME_LINT] ?: true,
            ligaturesEnabled = prefs[Keys.LIGATURES] ?: true,
            zenModeByDefault = prefs[Keys.ZEN_DEFAULT] ?: false,
            autoInstallMissingImports = prefs[Keys.AUTO_INSTALL_IMPORTS] ?: false,
            watchdogMaxOutputLinesPerSec = prefs[Keys.WATCHDOG_RATE] ?: 500,
            syntaxThemeId = prefs[Keys.SYNTAX_THEME_ID] ?: "vivid_dark",
            customSyntaxSpec = prefs[Keys.CUSTOM_SYNTAX_SPEC] ?: "",
            accentColorHex = prefs[Keys.ACCENT_COLOR_HEX] ?: "#38BDF8",
            gitUserName = prefs[Keys.GIT_NAME] ?: "PySlate Developer",
            gitUserEmail = prefs[Keys.GIT_EMAIL] ?: "dev@pyslate.local",
            toolbarKeyIds = toolbarIds,
            updateRepoSlug = prefs[Keys.UPDATE_REPO_SLUG]?.ifBlank { null } ?: de.henni9000.BuildConfig.DEFAULT_UPDATE_REPO,
            includePreReleaseUpdates = prefs[Keys.INCLUDE_PRERELEASES] ?: true,
            autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true,
            enableCodeCheckpoints = prefs[Keys.ENABLE_CHECKPOINTS] ?: false,
            maxCheckpointsPerFile = prefs[Keys.MAX_CHECKPOINTS_FILE] ?: 40,
            activeRunArgs = prefs[Keys.ACTIVE_RUN_ARGS] ?: "",
            activeRunEnv = prefs[Keys.ACTIVE_RUN_ENV] ?: ""
        )
    }

    val gitTokenFlow: Flow<String> = combine(
        credStore.data,
        prefStore.data
    ) { securePrefs, legacyPrefs ->
        val enc = securePrefs[Keys.GIT_TOKEN_ENCRYPTED]
        if (!enc.isNullOrBlank()) {
            GitTokenCipher.decrypt(enc)
        } else {
            val legacy = legacyPrefs[Keys.GIT_TOKEN] ?: ""
            GitTokenCipher.decrypt(legacy)
        }
    }
    val activeEnvIdFlow: Flow<String> = prefStore.data.map { it[Keys.ACTIVE_ENV] ?: "base-py313" }
    val safTreeUriFlow: Flow<String?> = prefStore.data.map { it[Keys.SAF_TREE_URI] }
    val runtimeBootstrappedFlow: Flow<Boolean> = prefStore.data.map { it[Keys.RUNTIME_BOOTSTRAPPED] ?: false }
    val disabledExtensionsFlow: Flow<Set<String>> = prefStore.data.map { prefs ->
        prefs[Keys.DISABLED_EXTENSIONS]?.split(",")?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
    }

    suspend fun saveSettings(settings: IdeSettings) {
        prefStore.edit { prefs ->
            prefs[Keys.FONT_SIZE] = settings.fontSizeSp.coerceIn(10, 24)
            prefs[Keys.TAB_WIDTH] = settings.tabWidth.coerceIn(2, 8)
            prefs[Keys.LINE_HEIGHT_SCALE] = settings.lineHeightScale.coerceIn(1.0f, 2.0f)
            prefs[Keys.SOFT_WRAP] = settings.softWrap
            prefs[Keys.LINE_NUMBERS] = settings.showLineNumbers
            prefs[Keys.HIGHLIGHT_CURRENT_LINE] = settings.highlightCurrentLine
            prefs[Keys.SHOW_INDENT_GUIDES] = settings.showIndentGuides
            prefs[Keys.SHOW_WHITESPACE] = settings.showWhitespace
            prefs[Keys.BOLD_KEYWORDS] = settings.boldKeywords
            prefs[Keys.ITALIC_COMMENTS] = settings.italicComments
            prefs[Keys.AUTO_INDENT] = settings.autoIndent
            prefs[Keys.AUTO_BRACKETS] = settings.autoCloseBrackets
            prefs[Keys.COMMENT_AT_LINE_START] = settings.commentShortcutAtLineStart
            prefs[Keys.AUTO_SAVE] = settings.autoSaveEnabled
            prefs[Keys.FORMAT_ON_SAVE] = settings.formatOnSave
            prefs[Keys.REAL_TIME_LINT] = settings.realTimeLinting
            prefs[Keys.LIGATURES] = settings.ligaturesEnabled
            prefs[Keys.ZEN_DEFAULT] = settings.zenModeByDefault
            prefs[Keys.AUTO_INSTALL_IMPORTS] = settings.autoInstallMissingImports
            prefs[Keys.WATCHDOG_RATE] = settings.watchdogMaxOutputLinesPerSec
            prefs[Keys.SYNTAX_THEME_ID] = settings.syntaxThemeId
            prefs[Keys.CUSTOM_SYNTAX_SPEC] = settings.customSyntaxSpec
            prefs[Keys.ACCENT_COLOR_HEX] = settings.accentColorHex
            prefs[Keys.GIT_NAME] = settings.gitUserName
            prefs[Keys.GIT_EMAIL] = settings.gitUserEmail
            prefs[Keys.TOOLBAR_KEYS] = settings.toolbarKeyIds.joinToString(",")
            prefs[Keys.UPDATE_REPO_SLUG] = settings.updateRepoSlug.trim()
            prefs[Keys.INCLUDE_PRERELEASES] = settings.includePreReleaseUpdates
            prefs[Keys.AUTO_CHECK_UPDATES] = settings.autoCheckUpdates
            prefs[Keys.ENABLE_CHECKPOINTS] = settings.enableCodeCheckpoints
            prefs[Keys.MAX_CHECKPOINTS_FILE] = settings.maxCheckpointsPerFile
            prefs[Keys.ACTIVE_RUN_ARGS] = settings.activeRunArgs
            prefs[Keys.ACTIVE_RUN_ENV] = settings.activeRunEnv
        }
    }

    suspend fun saveGitToken(token: String) {
        val clean = token.trim()
        credStore.edit { prefs ->
            if (clean.isEmpty()) {
                prefs.remove(Keys.GIT_TOKEN_ENCRYPTED)
            } else {
                prefs[Keys.GIT_TOKEN_ENCRYPTED] = GitTokenCipher.encrypt(clean)
            }
        }
        // Always wipe legacy plaintext key if present
        prefStore.edit { prefs ->
            prefs.remove(Keys.GIT_TOKEN)
        }
    }

    suspend fun migrateLegacyGitTokenIfNeeded() {
        val legacyPrefs = prefStore.data.first()
        val legacyToken = legacyPrefs[Keys.GIT_TOKEN]
        if (!legacyToken.isNullOrBlank()) {
            val plaintext = GitTokenCipher.decrypt(legacyToken)
            if (plaintext.isNotBlank()) {
                saveGitToken(plaintext)
            } else {
                prefStore.edit { it.remove(Keys.GIT_TOKEN) }
            }
        }
    }

    suspend fun saveActiveEnvId(envId: String) {
        prefStore.edit { it[Keys.ACTIVE_ENV] = envId }
    }

    suspend fun saveSafTreeUri(uri: String?) {
        prefStore.edit {
            if (uri == null) it.remove(Keys.SAF_TREE_URI) else it[Keys.SAF_TREE_URI] = uri
        }
    }

    suspend fun markRuntimeBootstrapped() {
        prefStore.edit { it[Keys.RUNTIME_BOOTSTRAPPED] = true }
    }

    suspend fun saveDisabledExtensions(ids: Set<String>) {
        prefStore.edit { it[Keys.DISABLED_EXTENSIONS] = ids.joinToString(",") }
    }

    suspend fun setActiveRunArgs(args: String) {
        prefStore.edit { it[Keys.ACTIVE_RUN_ARGS] = args }
    }

    suspend fun setActiveRunEnv(env: String) {
        prefStore.edit { it[Keys.ACTIVE_RUN_ENV] = env }
    }

    internal suspend fun readRawEncryptedToken(): String? =
        credStore.data.first()[Keys.GIT_TOKEN_ENCRYPTED]

    internal suspend fun readRawLegacyToken(): String? =
        prefStore.data.first()[Keys.GIT_TOKEN]

    internal suspend fun writeRawLegacyTokenForTest(token: String) {
        prefStore.edit { it[Keys.GIT_TOKEN] = token }
    }
}
