package app.codexusage.ui

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.codexusage.ui.screens.DashboardScreen
import app.codexusage.ui.screens.SettingsScreen
import app.codexusage.ui.screens.SignInScreen

object Routes {
    const val DASHBOARD = "dashboard"
    const val SETTINGS = "settings"
    const val SIGN_IN = "sign_in"
}

@Composable
fun AppNavHost(viewModel: MainViewModel) {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = Routes.DASHBOARD) {
        composable(Routes.DASHBOARD) {
            DashboardScreen(
                viewModel = viewModel,
                onOpenSettings = { nav.navigate(Routes.SETTINGS) },
                onSignIn = { nav.navigate(Routes.SIGN_IN) },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(viewModel = viewModel, onBack = { nav.popBackStack() })
        }
        composable(Routes.SIGN_IN) {
            SignInScreen(viewModel = viewModel, onDone = { nav.popBackStack(Routes.DASHBOARD, inclusive = false) })
        }
    }
}
