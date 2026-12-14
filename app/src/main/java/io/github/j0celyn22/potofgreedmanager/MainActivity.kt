package io.github.j0celyn22.potofgreedmanager

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue

class MainActivity : ComponentActivity() {
    private lateinit var controller: ScannerController

    override fun onStart() {
        super.onStart()
        controller.onForeground(true)
    }

    override fun onStop() {
        controller.onForeground(false)
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        controller = ScannerController(applicationContext)
        controller.loadModels()
        controller.loadCardData()
        setContent {
            MaterialTheme {
                val uiState by controller.state.collectAsState()
                // Keep the screen on only while analysis runs and the scene is alive (moving, not dark, new cards).
                val keepScreenOn = (uiState.active && uiState.outcome?.keepScreenAwake == true) || uiState.benchmarkRunning
                LaunchedEffect(keepScreenOn) {
                    if (keepScreenOn) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }
                ScannerScreen(controller, this@MainActivity)
            }
        }
    }
}
