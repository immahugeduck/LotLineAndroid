package com.lotlines.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.lotlines.app.firebase.configureAppCheck
import com.lotlines.app.ui.studio.StudioScreen
import com.lotlines.app.ui.theme.LotLinesPalette
import com.lotlines.app.ui.theme.LotLinesTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Configure Firebase App Check before any Firebase SDK or ViewModel runs.
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        setContent {
            LotLinesTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = LotLinesPalette.Bg
                ) {
                    StudioScreen()
                }
            }
        }
    }
}
