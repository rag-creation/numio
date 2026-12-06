package com.rr.numio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.rr.numio.ui.NumioNavGraph
import com.rr.numio.ui.theme.NumioTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            // A calculator reads left to right in every language, so the
            // layout never mirrors, even when the phone uses an RTL language
            // like Arabic or Hebrew (issue #11).
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                NumioTheme {
                    Scaffold(modifier = Modifier.fillMaxSize()) { _ ->
                        NumioNavGraph()
                    }
                }
            }
        }
    }
}