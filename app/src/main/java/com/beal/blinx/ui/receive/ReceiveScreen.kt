package com.beal.blinx.ui.receive

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.beal.blinx.ui.common.BlinxTopBar

/** Stub until phase 3. */
@Composable
fun ReceiveScreen(onBack: () -> Unit) {
    Scaffold(topBar = { BlinxTopBar("Receive", onBack) }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            Text("Not implemented yet")
        }
    }
}
