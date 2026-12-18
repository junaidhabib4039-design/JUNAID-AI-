package com.junaid.ai

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.junaid.ai.ui.JunaidViewModel
import com.junaid.ai.ui.screens.ChatScreen
import com.junaid.ai.ui.screens.HomeScreen
import com.junaid.ai.ui.screens.MemoryAndPreferencesScreen
import com.junaid.ai.ui.screens.ProductivityAndRemindersScreen
import com.junaid.ai.ui.screens.SettingsScreen
import com.junaid.ai.ui.screens.VoiceScreen
import com.junaid.ai.ui.theme.JunaidTheme

class MainActivity : ComponentActivity() {

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestCorePermissions()

        setContent {
            JunaidTheme {
                val vm: JunaidViewModel = viewModel()
                val navController = rememberNavController()

                NavHost(navController = navController, startDestination = "home") {
                    composable("home") {
                        HomeScreen(vm = vm, onNavigate = { route -> navController.navigate(route) })
                    }
                    composable("voice") {
                        VoiceScreen(vm = vm, onBack = { navController.popBackStack() })
                    }
                    composable("chat") {
                        ChatScreen(vm = vm, onBack = { navController.popBackStack() })
                    }
                    composable("memory") {
                        MemoryAndPreferencesScreen(vm = vm, onBack = { navController.popBackStack() })
                    }
                    composable("productivity") {
                        ProductivityAndRemindersScreen(vm = vm, onBack = { navController.popBackStack() })
                    }
                    composable("settings") {
                        SettingsScreen(vm = vm, onBack = { navController.popBackStack() })
                    }
                }
            }
        }
    }

    private fun requestCorePermissions() {
        val perms = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }
}
