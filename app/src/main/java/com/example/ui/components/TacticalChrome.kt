package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.ConnectionStatus
import com.example.ui.theme.AlertRed
import com.example.ui.theme.BevelLine
import com.example.ui.theme.CarbonBg
import com.example.ui.theme.CarbonElevated
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.WarningYellow

@Composable
fun TacticalBackdrop(
  accentTint: Color = Color.Transparent,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier = modifier
      .fillMaxSize()
      .background(CarbonBg)
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      // Soft overhead vignette
      drawRect(
        brush = Brush.radialGradient(
          colors = listOf(
            accentTint.copy(alpha = 0.14f),
            Color(0xFF141B22).copy(alpha = 0.35f),
            CarbonBg,
          ),
          center = Offset(size.width * 0.5f, size.height * 0.45f),
          radius = maxOf(size.width, size.height) * 0.72f,
        )
      )

      // Subtle precision hardware grid lines
      val gridStep = 44.dp.toPx()
      val gridColor = Color(0xFF1E2630).copy(alpha = 0.28f)
      var x = gridStep
      while (x < size.width) {
        drawLine(
          color = gridColor,
          start = Offset(x, 0f),
          end = Offset(x, size.height),
          strokeWidth = 1f,
        )
        x += gridStep
      }
      var y = gridStep
      while (y < size.height) {
        drawLine(
          color = gridColor,
          start = Offset(0f, y),
          end = Offset(size.width, y),
          strokeWidth = 1f,
        )
        y += gridStep
      }
    }
  }
}

@Composable
fun ConnectionStatusPill(
  status: ConnectionStatus,
  modifier: Modifier = Modifier,
) {
  val labelRes = when (status) {
    ConnectionStatus.CONNECTED -> R.string.status_connected
    ConnectionStatus.CONNECTING -> R.string.status_connecting
    ConnectionStatus.DISCONNECTED -> R.string.status_disconnected
  }
  val dotColor by animateColorAsState(
    targetValue = when (status) {
      ConnectionStatus.CONNECTED -> SignalGreen
      ConnectionStatus.CONNECTING -> WarningYellow
      ConnectionStatus.DISCONNECTED -> AlertRed
    },
    label = "statusDotColor",
  )

  val infiniteTransition = rememberInfiniteTransition(label = "statusPulse")
  val pulseAlpha by infiniteTransition.animateFloat(
    initialValue = 1f,
    targetValue = 0.35f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = if (status == ConnectionStatus.CONNECTING) 500 else 1200),
      repeatMode = RepeatMode.Reverse,
    ),
    label = "statusPulseAlpha",
  )

  val cd = stringResource(R.string.cd_connection_indicator)

  Surface(
    modifier = modifier
      .testTag("connection_status_badge")
      .semantics { contentDescription = cd },
    shape = RoundedCornerShape(50),
    color = CarbonElevated.copy(alpha = 0.92f),
    border = BorderStroke(1.dp, if (status == ConnectionStatus.DISCONNECTED) AlertRed.copy(alpha = 0.45f) else BevelLine),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Box(
        modifier = Modifier
          .size(9.dp)
          .alpha(if (status == ConnectionStatus.DISCONNECTED) 1f else pulseAlpha)
          .background(dotColor, CircleShape)
      )
      Text(
        text = stringResource(labelRes),
        style = MaterialTheme.typography.labelMedium,
        color = TextPrimary,
      )
    }
  }
}
