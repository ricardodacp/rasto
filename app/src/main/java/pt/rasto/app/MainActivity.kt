package pt.rasto.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import pt.rasto.app.ui.*

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()
    private var incoming by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        if (savedInstanceState == null) incoming = intent?.dataString
        setContent {
            RastoTheme {
                LaunchedEffect(incoming, model.ready) {
                    val link = incoming
                    if (link != null && model.ready) {
                        model.importShared(link)
                        incoming = null
                    }
                }
                Shell(model)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        incoming = intent.dataString
    }

    override fun onStart() {
        super.onStart()
        model.visible = true
        model.followLanguage()
    }

    override fun onStop() {
        model.visible = false
        super.onStop()
    }
}
