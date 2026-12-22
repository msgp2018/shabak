package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.ConnectionStatus
import com.example.ui.RadioUiState
import com.example.ui.components.ConnectionStatusPill
import com.example.ui.components.TacticalBackdrop
import com.example.ui.theme.AlertRed
import com.example.ui.theme.AlertRedDeep
import com.example.ui.theme.BevelLine
import com.example.ui.theme.BevelStrong
import com.example.ui.theme.CarbonBg
import com.example.ui.theme.CarbonElevated
import com.example.ui.theme.CarbonHigh
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ReceiveCyan
import com.example.ui.theme.ReceiveDeep
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TransmitAmber
import com.example.ui.theme.TransmitDeep
import com.example.ui.theme.TransmitGlow
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun RadioScreen(
  uiState: RadioUiState,
  hasMicPermission: Boolean,
  onRequestMicPermission: () -> Unit,
  onPttStart: () -> Unit,
  onPttStop: () -> Unit,
  onToggleMute: () -> Unit,
  onReconnect: () -> Unit,
  onLogout: () -> Unit,
) {
  BackHandler { onLogout() }

  val latestOnPttStop by rememberUpdatedState(onPttStop)
  DisposableEffect(Unit) {
    onDispose {
      latestOnPttStop()
    }
  }

  val isConnected = uiState.connectionStatus == ConnectionStatus.CONNECTED
  val isReceiving = !uiState.isTransmitting && uiState.activeRxSpeakers > 0 && isConnected

  val ambientColor by animateColorAsState(
    targetValue = when {
      uiState.isTransmitting -> TransmitAmber
      isReceiving -> ReceiveCyan
      isConnected -> SignalGreen.copy(alpha = 0.4f)
      else -> AlertRed.copy(alpha = 0.55f)
    },
    animationSpec = tween(220),
    label = "radioAmbientColor",
  )

  val activeLevel by animateFloatAsState(
    targetValue = when {
      uiState.isTransmitting -> uiState.txAudioLevel
      isReceiving -> uiState.rxAudioLevel
      else -> 0f
    },
    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
    label = "audioLevelSmooth",
  )

  val statusHeadline = when {
    !isConnected && uiState.connectionStatus == ConnectionStatus.CONNECTING ->
      stringResource(R.string.status_connecting)
    !isConnected ->
      stringResource(R.string.ptt_offline)
    uiState.isTransmitting ->
      stringResource(R.string.ptt_transmitting)
    uiState.activeRxSpeakers > 1 ->
      stringResource(R.string.ptt_receiving_multi, uiState.activeRxSpeakers)
    uiState.activeRxSpeakers == 1 ->
      stringResource(R.string.ptt_receiving)
    else ->
      stringResource(R.string.ptt_standby)
  }

  val statusColor by animateColorAsState(
    targetValue = when {
      !isConnected -> AlertRed
      uiState.isTransmitting -> TransmitGlow
      isReceiving -> ReceiveCyan
      else -> SignalGreen
    },
    label = "headlineColor",
  )

  Box(modifier = Modifier.fillMaxSize()) {
    TacticalBackdrop(accentTint = ambientColor)

    Column(
      modifier = Modifier
        .fillMaxSize()
        .systemBarsPadding()
        .padding(horizontal = 20.dp, vertical = 12.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      // Top telemetry bar: status pill, online counter, logout button
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          ConnectionStatusPill(status = uiState.connectionStatus)

          AnimatedVisibility(visible = isConnected) {
            Surface(
              modifier = Modifier.testTag("online_count_badge"),
              shape = RoundedCornerShape(50),
              color = CarbonElevated.copy(alpha = 0.92f),
              border = BorderStroke(1.dp, BevelLine),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.People,
                  contentDescription = null,
                  tint = TextSecondary,
                  modifier = Modifier.size(16.dp),
                )
                Text(
                  text = stringResource(R.string.online_count_format, uiState.onlineCount),
                  style = MaterialTheme.typography.labelMedium,
                  color = TextPrimary,
                )
              }
            }
          }
        }

        IconButton(
          onClick = onLogout,
          modifier = Modifier.testTag("logout_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.Logout,
            contentDescription = stringResource(R.string.cd_disconnect_logout),
            tint = TextSecondary,
            modifier = Modifier.size(22.dp),
          )
        }
      }

      Spacer(modifier = Modifier.height(16.dp))

      // Live channel state readout (pure audio — no text chat/history)
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(top = 8.dp),
      ) {
        Text(
          text = statusHeadline,
          style = MaterialTheme.typography.headlineSmall,
          color = statusColor,
          textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(6.dp))
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
          Text(
            text = if (uiState.isTransmitting) {
              formatElapsed(uiState.txElapsedMs)
            } else {
              "CH-01 · PTT"
            },
            style = MaterialTheme.typography.labelSmall.copy(
              fontFamily = JetBrainsMonoFontFamily,
              fontSize = 14.sp,
              letterSpacing = 1.6.sp,
            ),
            color = if (uiState.isTransmitting) TransmitGlow else TextMuted,
          )
        }
      }

      // Main adaptive Push-to-Talk center stage
      BoxWithConstraints(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth(),
        contentAlignment = Alignment.Center,
      ) {
        val maxSide = minOf(maxWidth, maxHeight)
        val buttonSize = (maxSide * 0.66f).coerceIn(196.dp, 268.dp)
        val ringSize = buttonSize + 72.dp

        TacticalPttControl(
          buttonSize = buttonSize,
          ringSize = ringSize,
          isConnected = isConnected,
          isTransmitting = uiState.isTransmitting,
          isReceiving = isReceiving,
          audioLevel = activeLevel,
          hasMicPermission = hasMicPermission,
          onRequestMicPermission = onRequestMicPermission,
          onPttStart = onPttStart,
          onPttStop = onPttStop,
        )
      }

      // Action banners (reconnect / permission / error)
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        AnimatedVisibility(
          visible = uiState.connectionStatus == ConnectionStatus.DISCONNECTED,
          enter = fadeIn(),
          exit = fadeOut(),
        ) {
          Button(
            onClick = onReconnect,
            modifier = Modifier
              .height(48.dp)
              .testTag("reconnect_button"),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
              containerColor = AlertRedDeep,
              contentColor = TextPrimary,
            ),
            border = BorderStroke(1.dp, AlertRed.copy(alpha = 0.6f)),
          ) {
            Icon(
              imageVector = Icons.Rounded.Refresh,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = stringResource(R.string.ptt_reconnect),
              style = MaterialTheme.typography.labelLarge,
            )
          }
        }

        AnimatedVisibility(
          visible = uiState.micPermissionMissing || (!hasMicPermission && isConnected),
          enter = fadeIn(),
          exit = fadeOut(),
        ) {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = CarbonElevated,
            border = BorderStroke(1.dp, TransmitAmber.copy(alpha = 0.55f)),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.MicOff,
                  contentDescription = null,
                  tint = TransmitAmber,
                  modifier = Modifier.size(18.dp),
                )
                Text(
                  text = stringResource(R.string.ptt_mic_permission_required),
                  style = MaterialTheme.typography.bodySmall,
                  color = TextPrimary,
                )
              }
              TextButton(
                onClick = onRequestMicPermission,
                modifier = Modifier.testTag("grant_mic_button"),
              ) {
                Text(
                  text = stringResource(R.string.ptt_mic_permission_grant),
                  style = MaterialTheme.typography.labelLarge,
                  color = TransmitAmber,
                )
              }
            }
          }
        }

        AnimatedVisibility(
          visible = uiState.radioErrorBanner != null,
          enter = fadeIn(),
          exit = fadeOut(),
        ) {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = AlertRedDeep.copy(alpha = 0.78f),
            border = BorderStroke(1.dp, AlertRed.copy(alpha = 0.45f)),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = AlertRed,
                modifier = Modifier.size(18.dp),
              )
              Text(
                text = uiState.radioErrorBanner.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary,
              )
            }
          }
        }
      }

      // Bottom minimal hardware control bar
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = CarbonSurface.copy(alpha = 0.9f),
        border = BorderStroke(1.dp, BevelLine),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
              text = stringResource(R.string.ptt_codec_info),
              style = MaterialTheme.typography.labelSmall,
              color = TextMuted,
            )
          }

          Surface(
            onClick = onToggleMute,
            modifier = Modifier
              .heightIn(min = 48.dp)
              .testTag("mute_toggle_button"),
            shape = RoundedCornerShape(12.dp),
            color = if (uiState.isSpeakerMuted) AlertRedDeep else CarbonHigh,
            border = BorderStroke(
              1.dp,
              if (uiState.isSpeakerMuted) AlertRed.copy(alpha = 0.55f) else BevelLine,
            ),
          ) {
            Row(
              modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .semantics {
                  contentDescription = if (uiState.isSpeakerMuted) "بی‌صدا" else "صدا فعال"
                },
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(
                imageVector = if (uiState.isSpeakerMuted) {
                  Icons.AutoMirrored.Rounded.VolumeOff
                } else {
                  Icons.AutoMirrored.Rounded.VolumeUp
                },
                contentDescription = stringResource(R.string.cd_toggle_mute),
                tint = if (uiState.isSpeakerMuted) AlertRed else TextPrimary,
                modifier = Modifier.size(18.dp),
              )
              Text(
                text = stringResource(
                  if (uiState.isSpeakerMuted) R.string.ptt_speaker_muted else R.string.ptt_speaker_on
                ),
                style = MaterialTheme.typography.labelMedium,
                color = if (uiState.isSpeakerMuted) AlertRed else TextPrimary,
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun TacticalPttControl(
  buttonSize: Dp,
  ringSize: Dp,
  isConnected: Boolean,
  isTransmitting: Boolean,
  isReceiving: Boolean,
  audioLevel: Float,
  hasMicPermission: Boolean,
  onRequestMicPermission: () -> Unit,
  onPttStart: () -> Unit,
  onPttStop: () -> Unit,
) {
  val haptics = LocalHapticFeedback.current
  val latestConnected by rememberUpdatedState(isConnected)
  val latestHasMic by rememberUpdatedState(hasMicPermission)
  val latestRequestMic by rememberUpdatedState(onRequestMicPermission)
  val latestStart by rememberUpdatedState(onPttStart)
  val latestStop by rememberUpdatedState(onPttStop)

  val pressScale by animateFloatAsState(
    targetValue = if (isTransmitting) 0.94f else 1f,
    animationSpec = spring(
      dampingRatio = Spring.DampingRatioMediumBouncy,
      stiffness = Spring.StiffnessMedium,
    ),
    label = "pttScale",
  )

  val ringAccent by animateColorAsState(
    targetValue = when {
      isTransmitting -> TransmitAmber
      isReceiving -> ReceiveCyan
      isConnected -> BevelStrong
      else -> AlertRed.copy(alpha = 0.45f)
    },
    label = "pttRingColor",
  )

  val cdPtt = stringResource(R.string.cd_ptt_button)

  Box(
    modifier = Modifier.size(ringSize),
    contentAlignment = Alignment.Center,
  ) {
    // Hardware knurled ring & reactive audio wave Canvas
    Canvas(modifier = Modifier.fillMaxSize()) {
      val center = Offset(size.width / 2f, size.height / 2f)
      val maxRadius = size.minDimension / 2f
      val baseRingRadius = maxRadius - 20.dp.toPx()

      // Dynamic acoustic ripple rings
      if (isTransmitting || isReceiving) {
        val rippleColor = if (isTransmitting) TransmitAmber else ReceiveCyan
        val expand1 = baseRingRadius + (4.dp.toPx() + 18.dp.toPx() * audioLevel)
        val expand2 = baseRingRadius + (10.dp.toPx() + 26.dp.toPx() * audioLevel)

        drawCircle(
          color = rippleColor.copy(alpha = 0.28f + 0.35f * audioLevel),
          radius = expand1,
          center = center,
          style = Stroke(width = 3.dp.toPx()),
        )
        drawCircle(
          color = rippleColor.copy(alpha = 0.14f + 0.2f * audioLevel),
          radius = expand2,
          center = center,
          style = Stroke(width = 1.5.dp.toPx()),
        )
      }

      // Precision radial dial ticks (60 hardware notches)
      val tickCount = 60
      val innerTick = baseRingRadius - 6.dp.toPx()
      val outerTickMajor = baseRingRadius + 4.dp.toPx()
      val outerTickMinor = baseRingRadius
      for (i in 0 until tickCount) {
        val angle = (i * 2.0 * PI / tickCount) - (PI / 2.0)
        val isMajor = i % 5 == 0
        val outer = if (isMajor) outerTickMajor else outerTickMinor
        val start = Offset(
          x = center.x + (cos(angle) * innerTick).toFloat(),
          y = center.y + (sin(angle) * innerTick).toFloat(),
        )
        val end = Offset(
          x = center.x + (cos(angle) * outer).toFloat(),
          y = center.y + (sin(angle) * outer).toFloat(),
        )

        val isLit = (isTransmitting || isReceiving) && (i.toFloat() / tickCount <= (0.25f + audioLevel * 0.75f))
        val tickColor = when {
          isLit && isTransmitting -> TransmitGlow
          isLit && isReceiving -> ReceiveCyan
          isMajor -> ringAccent
          else -> BevelLine
        }

        drawLine(
          color = tickColor,
          start = start,
          end = end,
          strokeWidth = if (isMajor) 2.5.dp.toPx() else 1.2.dp.toPx(),
          cap = StrokeCap.Round,
        )
      }
    }

    // Large circular tactile PTT hardware cap
    val capBrush = when {
      isTransmitting -> Brush.radialGradient(
        colors = listOf(TransmitGlow, TransmitAmber, TransmitDeep),
      )
      isReceiving -> Brush.radialGradient(
        colors = listOf(ReceiveDeep.copy(alpha = 0.95f), CarbonElevated, CarbonSurface),
      )
      isConnected -> Brush.radialGradient(
        colors = listOf(CarbonHigh, CarbonElevated, CarbonSurface),
      )
      else -> Brush.radialGradient(
        colors = listOf(CarbonElevated.copy(alpha = 0.75f), CarbonSurface),
      )
    }

    val capBorderColor = when {
      isTransmitting -> TransmitGlow
      isReceiving -> ReceiveCyan
      isConnected -> BevelStrong
      else -> AlertRed.copy(alpha = 0.5f)
    }

    Box(
      modifier = Modifier
        .size(buttonSize)
        .scale(pressScale)
        .clip(CircleShape)
        .background(capBrush)
        .border(
          width = if (isTransmitting || isReceiving) 4.dp else 2.5.dp,
          color = capBorderColor,
          shape = CircleShape,
        )
        .testTag("ptt_button")
        .semantics { contentDescription = cdPtt }
        .pointerInput(Unit) {
          awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            if (!latestConnected) {
              haptics.performHapticFeedback(HapticFeedbackType.LongPress)
              latestStart() // Plays disconnect error tone
              waitForUpOrCancellation()
              return@awaitEachGesture
            }
            if (!latestHasMic) {
              latestRequestMic()
              waitForUpOrCancellation()
              return@awaitEachGesture
            }

            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            latestStart()
            waitForUpOrCancellation()
            latestStop()
          }
        },
      contentAlignment = Alignment.Center,
    ) {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.padding(20.dp),
      ) {
        Icon(
          imageVector = when {
            !isConnected -> Icons.Rounded.WifiOff
            isTransmitting -> Icons.Rounded.Mic
            isReceiving -> Icons.Rounded.GraphicEq
            else -> Icons.Rounded.Mic
          },
          contentDescription = null,
          tint = when {
            isTransmitting -> CarbonBg
            isReceiving -> ReceiveCyan
            !isConnected -> AlertRed
            else -> TextPrimary
          },
          modifier = Modifier.size(60.dp),
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
          text = when {
            !isConnected -> stringResource(R.string.status_disconnected)
            isTransmitting -> stringResource(R.string.ptt_transmitting)
            else -> stringResource(R.string.ptt_hold_to_talk)
          },
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
          color = when {
            isTransmitting -> CarbonBg
            !isConnected -> TextSecondary
            else -> TextPrimary
          },
          textAlign = TextAlign.Center,
        )
      }
    }
  }
}

private fun formatElapsed(ms: Long): String {
  val totalSeconds = ms / 1000L
  val minutes = totalSeconds / 60L
  val seconds = totalSeconds % 60L
  val tenths = (ms % 1000L) / 100L
  return String.format(Locale.US, "%02d:%02d.%d", minutes, seconds, tenths)
}
