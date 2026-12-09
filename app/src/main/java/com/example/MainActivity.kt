package com.example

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
import androidx.compose.runtime.key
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
import com.example.ui.theme.SlateWhite
import com.example.viewmodel.IdeViewModel
import com.example.workspace.WorkspaceRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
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

                val currentUser by remember { Firebase.auth.authStateFlow() }
                    .collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

                var autoAuthChecked by remember { mutableStateOf(Firebase.auth.currentUser != null) }
                var allowLocalMode by remember { mutableStateOf(false) }
                var authError by remember { mutableStateOf<String?>(null) }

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
                        val sessionKey = uid ?: "local"
                        key(sessionKey) {
                            val factory = remember(sessionKey) {
                                viewModelFactory {
                                    initializer {
                                        val syncRepo = if (uid != null) {
                                            val db = FirebaseFirestore.getInstance(
                                                appContext.getString(R.string.firestore_database_id)
                                            )
                                            CloudSyncRepository(db)
                                        } else {
                                            null
                                        }
                                        IdeViewModel(
                                            appContext = appContext,
                                            currentUserId = uid,
                                            settingsStore = settingsStore,
                                            workspaceRepo = WorkspaceRepository(appContext),
                                            runtimeManager = PythonRuntimeManager(appContext),
                                            gitManager = GitRepositoryManager(),
                                            syncRepository = syncRepo
                                        )
                                    }
                                }
                            }
                            val ideViewModel: IdeViewModel = viewModel(key = sessionKey, factory = factory)

                            IdeWorkspaceScreen(
                                viewModel = ideViewModel,
                                userEmail = currentUser?.email ?: currentUser?.displayName,
                                onGoogleSignInClicked = {
                                    onGoogleSignInClicked(
                                        context = context,
                                        credentialManager = credentialManager,
                                        scope = scope,
                                        onAuthSuccess = { authError = null },
                                        onAuthError = { msg -> authError = msg },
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
    }
}
