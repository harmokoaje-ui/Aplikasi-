package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.auth.attemptAutoSignIn
import com.example.auth.authStateFlow
import com.example.data.local.LocalProjectStore
import com.example.data.preferences.StudioPreferences
import com.example.ui.screens.EditorStudioScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.theme.BukhoriEditorTheme
import com.example.ui.viewmodel.StudioViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

const val ROUTE_HOME = "home"
const val ROUTE_STUDIO = "studio/{projectId}"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs = remember { StudioPreferences(applicationContext) }
            val darkMode by prefs.darkModeFlow.collectAsState(initial = true)
            BukhoriEditorTheme(darkTheme = darkMode) {
                AppNavigation()
            }
        }
    }
}

@Composable
fun AppNavigation() {
    val auth = Firebase.auth
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    LaunchedEffect(Unit) {
        if (auth.currentUser == null) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = {},
                onUnauthenticated = {},
                scope = scope
            )
        }
    }

    val uid = currentUser?.uid
    val sessionKey = uid ?: LocalProjectStore.LOCAL_OWNER_ID

    key(sessionKey) {
        val appContext = context.applicationContext
        val studioViewModel: StudioViewModel = viewModel(
            key = sessionKey,
            factory = StudioViewModel.factory(appContext, uid)
        )
        val navController = rememberNavController()

        NavHost(
            navController = navController,
            startDestination = ROUTE_HOME
        ) {
            composable(ROUTE_HOME) {
                HomeScreen(
                    viewModel = studioViewModel,
                    onOpenProject = { projectId ->
                        navController.navigate("studio/$projectId")
                    }
                )
            }
            composable(
                route = ROUTE_STUDIO,
                arguments = listOf(navArgument("projectId") { type = NavType.StringType })
            ) { backStackEntry ->
                val projectId = backStackEntry.arguments?.getString("projectId") ?: return@composable
                EditorStudioScreen(
                    projectId = projectId,
                    viewModel = studioViewModel,
                    onNavigateBack = {
                        navController.popBackStack()
                    }
                )
            }
        }
    }
}
