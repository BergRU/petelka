// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.bergru.petelka.ui.PetelkaApp
import io.github.bergru.petelka.ui.PetelkaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PetelkaTheme {
                PetelkaApp()
            }
        }
    }
}
