package pt.rasto.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import pt.rasto.app.ui.*

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        setContent { RastoTheme { Shell(model) } }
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
