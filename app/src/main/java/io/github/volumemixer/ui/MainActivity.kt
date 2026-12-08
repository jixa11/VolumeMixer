package io.github.volumemixer.ui

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.volumemixer.audio.MixerEngine
import io.github.volumemixer.service.MixerService

class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        MixerEngine.init(this)
        if (MixerEngine.store.serviceEnabled) MixerService.start(this)

        setContent {
            MixerTheme {
                MixerScreen(onLanguageChange = { lang ->
                    AppLocale.set(this, lang)
                    recreate()
                })
            }
        }
    }
}
