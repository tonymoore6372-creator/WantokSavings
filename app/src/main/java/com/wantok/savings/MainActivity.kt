package com.wantok.savings

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

class MainActivity : ComponentActivity() {
    private val vm: Vm by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Prefs(this)
        tokPisin = prefs.tok
        isAdmin = prefs.role != "MEMBER"
        scheduleReminders(this)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFFC8102E),
                    onPrimary = Color.White,
                    secondary = Color(0xFF111111),
                    tertiary = Color(0xFFFCD116)
                )
            ) {
                Surface(Modifier.fillMaxSize()) { App(vm, prefs) }
            }
        }
    }
}
