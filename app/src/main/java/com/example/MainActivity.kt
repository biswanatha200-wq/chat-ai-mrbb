package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.ai.LocalGgufApiClient
import com.example.data.ai.NativeGgufEngine
import com.example.data.ai.PersonaAiOrchestrator
import com.example.data.local.AppLocalDatabase
import com.example.data.local.GgufModelDownloader
import com.example.data.local.NetworkConnectivityObserver
import com.example.data.local.ThemePreferencesRepository
import com.example.data.remote.PersonaCloudRepository
import com.example.security.E2eeCryptoManager
import com.example.security.configureAppCheck
import com.example.ui.auth.AuthAndOnboardingScreen
import com.example.ui.screens.AdaptiveHomeScreen
import com.example.ui.theme.PersonaChatTheme
import com.example.ui.theme.ThemeMode
import com.example.ui.viewmodel.MainViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Step 1: Configure Firebase App Check with launch intent before UI or ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        setContent {
            val prefsRepo = remember { ThemePreferencesRepository(applicationContext) }
            val themeMode by prefsRepo.themeModeFlow.collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)

            PersonaChatTheme(themeMode = themeMode) {
                PersonaChatRoot(prefsRepo = prefsRepo)
            }
        }
    }
}

@Composable
private fun PersonaChatRoot(prefsRepo: ThemePreferencesRepository) {
    val scope = rememberCoroutineScope()
    val passphrase by prefsRepo.e2eePassphraseFlow.collectAsStateWithLifecycle(initialValue = "")
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthAndOnboardingScreen(
            initialPassphrase = passphrase,
            onSavePassphrase = { newPass ->
                scope.launch { prefsRepo.setE2eePassphrase(newPass) }
            },
            onAuthSuccess = {
                currentUser = Firebase.auth.currentUser
            }
        )
    } else {
        val uid = user.uid
        key(uid) {
            val mainViewModel: MainViewModel = viewModel(
                key = uid,
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY]) {
                            "APPLICATION_KEY missing from CreationExtras"
                        }
                        val dbId = app.getString(R.string.firestore_database_id)
                        val firestore = FirebaseFirestore.getInstance(dbId)
                        val localDb = AppLocalDatabase.getInstance(app)
                        val crypto = E2eeCryptoManager()
                        val localClient = LocalGgufApiClient()
                        val nativeEngine = NativeGgufEngine(app)
                        MainViewModel(
                            repository = PersonaCloudRepository(firestore, localDb, crypto),
                            prefsRepo = ThemePreferencesRepository(app),
                            connectivityObserver = NetworkConnectivityObserver(app),
                            aiOrchestrator = PersonaAiOrchestrator(localClient, nativeEngine),
                            localGgufClient = localClient,
                            nativeEngine = nativeEngine,
                            ggufDownloader = GgufModelDownloader(app),
                            cryptoManager = crypto,
                            currentUserId = uid,
                            currentUserName = user.displayName ?: "Persona User",
                            currentUserEmail = user.email.orEmpty()
                        )
                    }
                }
            )
            AdaptiveHomeScreen(
                viewModel = mainViewModel,
                userDisplayName = user.displayName ?: "Persona User",
                userEmail = user.email.orEmpty()
            )
        }
    }
}
