package com.example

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
import com.example.auth.attemptAutoSignIn
import com.example.auth.authStateFlow
import com.example.auth.onGoogleSignInClicked
import com.example.auth.safeFirebaseAuth
import com.example.auth.signOut
import com.example.git.GitRepositoryManager
import com.example.model.IdeSettings
import com.example.model.SettingsDataStore
import com.example.model.parseHexColorInt
import com.example.runtime.PythonRuntimeManager
import com.example.sync.CloudSyncRepository
import com.example.ui.screens.IdeWorkspaceScreen
import com.example.ui.screens.WelcomeGateScreen
import com.example.ui.theme.PySlateTheme
import com.example.ui.theme.SlateBg
import com.example.viewmodel.IdeViewModel
import com.example.workspace.WorkspaceRepository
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
                            onGoogleSignInClicked = {
                                onGoogleSignInClicked(
                                    context = context,
                                    credentialManager = credentialManager,
                                    scope = scope,
                                    onAuthSuccess = {
                                        authError = null
                                        allowLocalMode = false
                                    },
                                    onAuthError = { msg -> authError = msg },
                                    onAuthCancelled = { authError = null }
                                )
                            },
                            onContinueLocalClicked = {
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
                            onGoogleSignInClicked = {
                                onGoogleSignInClicked(
                                    context = context,
                                    credentialManager = credentialManager,
                                    scope = scope,
                                    onAuthSuccess = { authError = null },
                                    onAuthError = { msg ->
                                        authError = msg
                                        ideViewModel.showInfoSnackbar("Sign-in error: $msg")
                                    },
                                    onAuthCancelled = { authError = null }
                                )
                            },
                            onSignOutClicked = {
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
            "com.example.action.NEW_SCRIPT",
            "com.example.action.DEVICE_EXPLORER",
            "com.example.action.OPEN_REPL" -> true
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
            "com.example.action.NEW_SCRIPT",
            "com.example.action.DEVICE_EXPLORER",
            "com.example.action.OPEN_REPL" -> {
                viewModel.handleAppShortcutAction(intent.action)
            }
        }
    }
}
