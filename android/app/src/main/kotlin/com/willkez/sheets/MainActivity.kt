package com.willkez.sheets

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import com.willkez.sheets.grid.GridScreen
import com.willkez.sheets.ui.Pal

/** TODO(step 3): replace with Splash -> Onboarding -> Home -> GridScreen (see docs/KICKOFF_PROMPT.md). */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            Pal.systemDark = isSystemInDarkTheme()
            GridScreen()
        }
    }
}
