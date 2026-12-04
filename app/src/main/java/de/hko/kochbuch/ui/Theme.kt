package de.hko.kochbuch.ui

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFFB5452F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDAD2),
    onPrimaryContainer = Color(0xFF3E0600),
    secondary = Color(0xFF6B5D3F),
    secondaryContainer = Color(0xFFF3E1BB),
    onSecondaryContainer = Color(0xFF241A04),
    tertiary = Color(0xFF4F6538),
    tertiaryContainer = Color(0xFFD1EBB2),
    background = Color(0xFFFBF7F2),
    surface = Color(0xFFFBF7F2),
    surfaceVariant = Color(0xFFF1E4DD),
    surfaceContainer = Color(0xFFF5EDE7),
    surfaceContainerHigh = Color(0xFFEFE6E0),
    surfaceContainerLow = Color(0xFFF8F1EC),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFFFB4A3),
    onPrimary = Color(0xFF631100),
    primaryContainer = Color(0xFF8E2F1B),
    onPrimaryContainer = Color(0xFFFFDAD2),
    secondary = Color(0xFFD7C5A0),
    secondaryContainer = Color(0xFF52462A),
    tertiary = Color(0xFFB5CF98),
    tertiaryContainer = Color(0xFF384D23),
    background = Color(0xFF1C1715),
    surface = Color(0xFF1C1715),
)

/** Keine Klick-Animation (Welle) bei einfachen klickbaren Elementen. */
private object NoIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = object : Modifier.Node() {}
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 0
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KochbuchTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light) {
        CompositionLocalProvider(
            // Material-Buttons, Listen, Chips usw. ohne Welle
            LocalRippleConfiguration provides null,
            LocalIndication provides NoIndication,
            content = content,
        )
    }
}
