package io.github.volumemixer.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import io.github.volumemixer.R

private val Vazirmatn = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
)

private fun TextStyle.vazir() = copy(fontFamily = Vazirmatn)

private val AppTypography = Typography().let { t ->
    Typography(
        displayLarge = t.displayLarge.vazir(),
        displayMedium = t.displayMedium.vazir(),
        displaySmall = t.displaySmall.vazir(),
        headlineLarge = t.headlineLarge.vazir(),
        headlineMedium = t.headlineMedium.vazir(),
        headlineSmall = t.headlineSmall.vazir().copy(fontWeight = FontWeight.Bold),
        titleLarge = t.titleLarge.vazir().copy(fontWeight = FontWeight.Bold),
        titleMedium = t.titleMedium.vazir().copy(fontWeight = FontWeight.Bold),
        titleSmall = t.titleSmall.vazir().copy(fontWeight = FontWeight.Medium),
        bodyLarge = t.bodyLarge.vazir(),
        bodyMedium = t.bodyMedium.vazir(),
        bodySmall = t.bodySmall.vazir(),
        labelLarge = t.labelLarge.vazir().copy(fontWeight = FontWeight.Medium),
        labelMedium = t.labelMedium.vazir().copy(fontWeight = FontWeight.Medium),
        labelSmall = t.labelSmall.vazir(),
    )
}

private val Teal = Color(0xFF2BD4BD)
private val DeepTeal = Color(0xFF00897B)

@Composable
fun MixerTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(context)
        dark -> darkColorScheme(primary = Teal, secondary = Teal, onPrimary = Color(0xFF00382F))
        else -> lightColorScheme(primary = DeepTeal, secondary = DeepTeal)
    }
    MaterialTheme(colorScheme = colors, typography = AppTypography, content = content)
}
