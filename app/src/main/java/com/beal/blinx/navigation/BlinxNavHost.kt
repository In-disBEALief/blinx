package com.beal.blinx.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.beal.blinx.ui.home.HomeScreen
import com.beal.blinx.ui.receive.ReceiveScreen
import com.beal.blinx.ui.send.SendScreen
import com.beal.blinx.ui.settings.SettingsScreen

private object Routes {
    const val HOME = "home"
    const val SEND = "send"
    const val RECEIVE = "receive"
    const val SETTINGS = "settings"
}

@Composable
fun BlinxNavHost() {
    val navController = rememberNavController()
    val back: () -> Unit = { navController.popBackStack() }

    NavHost(navController = navController, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeScreen(
                onSend = { navController.navigate(Routes.SEND) },
                onReceive = { navController.navigate(Routes.RECEIVE) },
                onSettings = { navController.navigate(Routes.SETTINGS) },
            )
        }
        composable(Routes.SEND) { SendScreen(onBack = back) }
        composable(Routes.RECEIVE) { ReceiveScreen(onBack = back) }
        composable(Routes.SETTINGS) { SettingsScreen(onBack = back) }
    }
}
