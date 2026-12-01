package com.example

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.signOutUser
import com.example.data.model.AppLanguage
import com.example.data.remote.GameRepository
import com.example.ui.AuthScreen
import com.example.ui.GameHudScreen
import com.example.ui.GameViewModel
import com.example.ui.theme.ApexMetroTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ApexMetroTheme {
                AppContent(activity = this@MainActivity)
            }
        }
    }
}

private class LocalizedContextWrapper(
    base: Context,
    private val localizedResources: Resources
) : ContextWrapper(base) {
    override fun getResources(): Resources = localizedResources
}

@Composable
fun AppContent(activity: android.app.Activity) {
    val scope = rememberCoroutineScope()
    val credentialManager = remember(activity) { CredentialManager.create(activity) }

    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    var selectedLanguage by remember {
        mutableStateOf(AppLanguage.fromCode(Locale.getDefault().language))
    }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val localizedConfig = remember(activity, selectedLanguage) {
        val locale = Locale.forLanguageTag(selectedLanguage.code)
        Locale.setDefault(locale)
        Configuration(activity.resources.configuration).apply {
            setLocale(locale)
        }
    }

    val localizedContext = remember(activity, localizedConfig) {
        val res = activity.createConfigurationContext(localizedConfig).resources
        LocalizedContextWrapper(activity, res)
    }

    CompositionLocalProvider(
        LocalContext provides localizedContext,
        LocalConfiguration provides localizedConfig
    ) {
        key(selectedLanguage.code) {
            val user = currentUser
            if (user == null) {
                AuthScreen(
                    activity = activity,
                    selectedLanguage = selectedLanguage,
                    onLanguageSelected = { selectedLanguage = it },
                    onAuthSuccess = { currentUser = Firebase.auth.currentUser }
                )
            } else {
                val uid = user.uid
                val driverName = user.displayName ?: "ApexDriver"
                key(uid) {
                    val vm: GameViewModel = viewModel(
                        key = uid,
                        factory = viewModelFactory {
                            initializer {
                                val app = checkNotNull(this[APPLICATION_KEY]) {
                                    "APPLICATION_KEY missing from CreationExtras"
                                }
                                GameViewModel(
                                    repository = GameRepository(app),
                                    currentUserId = uid,
                                    initialDriverName = driverName,
                                    initialLanguageCode = selectedLanguage.code
                                )
                            }
                        }
                    )
                    GameHudScreen(
                        viewModel = vm,
                        onLanguageSelected = { selectedLanguage = it },
                        onSignOut = {
                            signOutUser(
                                credentialManager = credentialManager,
                                scope = scope,
                                onCleanupBeforeSignOut = { vm.cleanupBeforeSignOut() },
                                onSignOutComplete = { currentUser = null }
                            )
                        }
                    )
                }
            }
        }
    }
}
