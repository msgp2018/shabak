package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val TacticalDarkColorScheme = darkColorScheme(
  primary = TransmitAmber,
  onPrimary = CarbonBg,
  primaryContainer = TransmitDeep,
  onPrimaryContainer = TransmitGlow,
  secondary = ReceiveCyan,
  onSecondary = CarbonBg,
  secondaryContainer = ReceiveDeep,
  onSecondaryContainer = ReceiveGlow,
  tertiary = SignalGreen,
  onTertiary = CarbonBg,
  tertiaryContainer = SignalGreenDim,
  onTertiaryContainer = SignalGreen,
  background = CarbonBg,
  onBackground = TextPrimary,
  surface = CarbonSurface,
  onSurface = TextPrimary,
  surfaceVariant = CarbonElevated,
  onSurfaceVariant = TextSecondary,
  surfaceContainerLowest = CarbonBg,
  surfaceContainerLow = CarbonSurface,
  surfaceContainer = CarbonElevated,
  surfaceContainerHigh = CarbonHigh,
  surfaceContainerHighest = CarbonHigh,
  outline = BevelStrong,
  outlineVariant = BevelLine,
  error = AlertRed,
  onError = TextPrimary,
  errorContainer = AlertRedDeep,
  onErrorContainer = AlertRed,
)

private val TacticalShapes = Shapes(
  small = RoundedCornerShape(8.dp),
  medium = RoundedCornerShape(14.dp),
  large = RoundedCornerShape(20.dp),
  extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun TacticalRadioTheme(
  content: @Composable () -> Unit,
) {
  MaterialTheme(
    colorScheme = TacticalDarkColorScheme,
    typography = Typography,
    shapes = TacticalShapes,
    content = content,
  )
}
