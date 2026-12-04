package com.beal.blinx

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.beal.blinx.navigation.BlinxNavHost
import com.beal.blinx.ui.theme.BLInXTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BLInXTheme {
                BlinxNavHost()
            }
        }
    }
}
