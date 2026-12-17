package de.henni9000

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import de.henni9000.auth.attemptAutoSignIn
import de.henni9000.auth.authStateFlow
import de.henni9000.auth.onGoogleSignInClicked
import de.henni9000.auth.safeFirebaseAuth
import de.henni9000.auth.signOut
import de.henni9000.git.GitRepositoryManager
import de.henni9000.model.IdeSettings
import de.henni9000.model.SettingsDataStore
import de.henni9000.model.parseHexColorInt
import de.henni9000.runtime.PythonRuntimeManager
import de.henni9000.sync.CloudSyncRepository
import de.henni9000.ui.screens.IdeWorkspaceScreen
import de.henni9000.ui.screens.WelcomeGateScreen
import de.henni9000.ui.theme.PySlateTheme
import de.henni9000.ui.theme.SlateBg
import de.henni9000.viewmodel.IdeViewModel
import de.henni9000.workspace.WorkspaceRepository
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow

class MainActivity : ComponentActivity() {

    private val incomingIntentFlow = MutableStateFlow<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (hasActionableIntent(intent)) {
            incomingIntentFlow.value = intent
        }

        setContent {
            val context = LocalContext.current
            val appContext = context.applicationContext
            val settingsStore = remember(appContext) { SettingsDataStore(appContext) }
            val liveSettings by settingsStore.settingsFlow.collectAsStateWithLifecycle(initialValue = IdeSettings())
            val customAccentColor = remember(liveSettings.accentColorHex) {
                Color(parseHexColorInt(liveSettings.accentColorHex, 0xFF38BDF8.toInt()))
            }

            PySlateTheme(accentColor = customAccentColor) {
                val scope = rememberCoroutineScope()
                val credentialManager = remember(context) { CredentialManager.create(context) }
                val firebaseAuth = remember { safeFirebaseAuth() }

                val currentUser by remember(firebaseAuth) {
                    firebaseAuth?.authStateFlow() ?: emptyFlow()
                }.collectAsStateWithLifecycle(initialValue = firebaseAuth?.currentUser)

                val pendingIntent by incomingIntentFlow.collectAsStateWithLifecycle()

                var autoAuthChecked by remember { mutableStateOf(firebaseAuth == null || firebaseAuth.currentUser != null) }
                var allowLocalMode by remember { mutableStateOf(hasActionableIntent(intent)) }
                var authError by remember { mutableStateOf<String?>(null) }
                var isSigningIn by remember { mutableStateOf(false) }

                LaunchedEffect(pendingIntent) {
                    if (pendingIntent != null) {
                        allowLocalMode = true
                        autoAuthChecked = true
                    }
                }

                LaunchedEffect(Unit) {
                    if (!autoAuthChecked) {
                        attemptAutoSignIn(
                            context = context,
                            credentialManager = credentialManager,
                            scope = scope,
                            onAuthSuccess = {
                                authError = null
                                isSigningIn = false
                                autoAuthChecked = true
                            },
                            onUnauthenticated = {
                                autoAuthChecked = true
                            }
                        )
                    }
                }

                when {
                    !autoAuthChecked -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(SlateBg),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = customAccentColor)
                        }
                    }

                    currentUser == null && !allowLocalMode -> {
                        WelcomeGateScreen(
                            authErrorMessage = authError,
                            isSigningIn = isSigningIn,
                            onGoogleSignInClicked = {
                                if (!isSigningIn) {
                                    isSigningIn = true
                                    authError = null
                                    onGoogleSignInClicked(
                                        context = context,
                                        credentialManager = credentialManager,
                                        scope = scope,
                                        onAuthSuccess = {
                                            isSigningIn = false
                                            authError = null
                                            allowLocalMode = false
                                        },
                                        onAuthError = { msg ->
                                            isSigningIn = false
                                            authError = msg
                                        },
                                        onAuthCancelled = {
                                            isSigningIn = false
                                            authError = null
                                        }
                                    )
                                }
                            },
                            onContinueLocalClicked = {
                                isSigningIn = false
                                authError = null
                                allowLocalMode = true
                            }
                        )
                    }

                    else -> {
                        val uid = currentUser?.uid
                        val syncRepo = remember(uid, appContext) {
                            if (uid != null) {
                                runCatching {
                                    val dbId = appContext.getString(R.string.firestore_database_id)
                                    val db = FirebaseFirestore.getInstance(dbId)
                                    CloudSyncRepository(db)
                                }.getOrNull()
                            } else {
                                null
                            }
                        }

                        val factory = remember(appContext) {
                            viewModelFactory {
                                initializer {
                                    IdeViewModel(
                                        appContext = appContext,
                                        initialUserId = uid,
                                        settingsStore = settingsStore,
                                        workspaceRepo = WorkspaceRepository(appContext),
                                        runtimeManager = PythonRuntimeManager(appContext),
                                        gitManager = GitRepositoryManager(),
                                        initialSyncRepository = syncRepo
                                    )
                                }
                            }
                        }
                        val ideViewModel: IdeViewModel = viewModel(factory = factory)

                        LaunchedEffect(uid, syncRepo) {
                            ideViewModel.setAuthSession(uid, syncRepo)
                        }

                        LaunchedEffect(pendingIntent) {
                            val targetIntent = pendingIntent ?: return@LaunchedEffect
                            dispatchIncomingIntent(targetIntent, ideViewModel)
                            incomingIntentFlow.value = null
                        }

                        IdeWorkspaceScreen(
                            viewModel = ideViewModel,
                            userEmail = currentUser?.email ?: currentUser?.displayName,
                            isSigningIn = isSigningIn,
                            authErrorMessage = authError,
                            onGoogleSignInClicked = {
                                if (!isSigningIn) {
                                    isSigningIn = true
                                    authError = null
                                    onGoogleSignInClicked(
                                        context = context,
                                        credentialManager = credentialManager,
                                        scope = scope,
                                        onAuthSuccess = {
                                            isSigningIn = false
                                            authError = null
                                        },
                                        onAuthError = { msg ->
                                            isSigningIn = false
                                            authError = msg
                                            ideViewModel.showInfoSnackbar("Sign-in error: $msg")
                                        },
                                        onAuthCancelled = {
                                            isSigningIn = false
                                            authError = null
                                        }
                                    )
                                }
                            },
                            onSignOutClicked = {
                                isSigningIn = false
                                authError = null
                                allowLocalMode = true
                                signOut(credentialManager = credentialManager, scope = scope)
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (hasActionableIntent(intent)) {
            incomingIntentFlow.value = intent
        }
    }

    private fun hasActionableIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        return when (intent.action) {
            Intent.ACTION_VIEW,
            Intent.ACTION_EDIT,
            Intent.ACTION_SEND,
            "de.henni9000.action.NEW_SCRIPT",
            "de.henni9000.action.DEVICE_EXPLORER",
            "de.henni9000.action.OPEN_REPL" -> true
            else -> false
        }
    }

    private fun dispatchIncomingIntent(intent: Intent, viewModel: IdeViewModel) {
        when (intent.action) {
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> {
                val uri = intent.data
                if (uri != null) {
                    viewModel.openExternalUri(uri)
                }
            }
            Intent.ACTION_SEND -> {
                val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (streamUri != null) {
                    viewModel.openExternalUri(streamUri)
                } else {
                    val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                    val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
                    if (!sharedText.isNullOrBlank()) {
                        viewModel.openSharedCodeText(sharedText, subject)
                    }
                }
            }
            "de.henni9000.action.NEW_SCRIPT",
            "de.henni9000.action.DEVICE_EXPLORER",
            "de.henni9000.action.OPEN_REPL" -> {
                viewModel.handleAppShortcutAction(intent.action)
            }
        }
    }
}
