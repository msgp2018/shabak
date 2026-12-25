package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.network.RoomMember
import com.example.ui.ConnectionStatus
import com.example.ui.DirectCallState
import com.example.ui.RadioUiState
import com.example.ui.components.BackgroundSettingsSheet
import com.example.ui.components.ConnectionQualityBadge
import com.example.ui.components.ConnectionStatusPill
import com.example.ui.components.DirectCallBannerCard
import com.example.ui.components.DirectCallDialerSheet
import com.example.ui.components.LiveVuQualityMeter
import com.example.ui.components.MemberStatusStrip
import com.example.ui.components.MembersBottomSheet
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
import com.example.ui.theme.ReceiveBlue
import com.example.ui.theme.ReceiveBlueDeep
import com.example.ui.theme.ReceiveBlueGlow
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalGreenDim
import com.example.ui.theme.SignalGreenGlow
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TransmitAmber
import com.example.ui.theme.WarningYellow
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
  onToggleAlarmMute: () -> Unit,
  onReconnect: () -> Unit,
  onLogout: () -> Unit,
  hasNotificationPermission: Boolean = true,
  onRequestNotificationPermission: () -> Unit = {},
  onToggleBackgroundMode: (Boolean) -> Unit = {},
  onOpenBatterySettings: () -> Unit = {},
  onStartDirectCall: (RoomMember) -> Unit = {},
  onStartDirectCallByNumber: (Int) -> Unit = {},
  onAcceptDirectCall: () -> Unit = {},
  onRejectDirectCall: () -> Unit = {},
  onEndDirectCall: () -> Unit = {},
) {
  BackHandler { onLogout() }

  val latestOnPttStop by rememberUpdatedState(onPttStop)
  DisposableEffect(Unit) {
    onDispose {
      latestOnPttStop()
    }
  }

  var showMembersSheet by remember { mutableStateOf(false) }
  var showDialerSheet by remember { mutableStateOf(false) }
  var showSettingsSheet by remember { mutableStateOf(false) }

  val isConnected = uiState.connectionStatus == ConnectionStatus.CONNECTED
  val isReconnecting = !isConnected && uiState.connectionStatus == ConnectionStatus.CONNECTING
  val inDirectCall = uiState.directCallState is DirectCallState.Active
  val effectiveRxCount = maxOf(
    uiState.activeRxSpeakers,
    if (!uiState.isTransmitting && !inDirectCall) uiState.serverTalkingCount else 0,
  )
  val isReceiving = !uiState.isTransmitting && effectiveRxCount > 0 && isConnected
  val isBusyAlert = uiState.isBusyAlertActive && !uiState.isTransmitting && isConnected
  val isChannelBusy = !inDirectCall && (
    isReceiving ||
      (!uiState.isTransmitting && isConnected && uiState.activeSpeakerId != null && uiState.activeSpeakerId != uiState.selfClientId)
    )

  // Highlighted Persian live badge glow pulse (dim <-> bright)
  val badgePulse = rememberInfiniteTransition(label = "liveBadgePulse")
  val badgeGlow by badgePulse.animateFloat(
    initialValue = 0.42f,
    targetValue = 1.0f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = if (uiState.isTransmitting || isBusyAlert) 480 else 1050),
      repeatMode = RepeatMode.Reverse,
    ),
    label = "liveBadgeGlow",
  )

  val ambientColor by animateColorAsState(
    targetValue = when {
      isBusyAlert -> AlertRed
      uiState.isTransmitting -> SignalGreen
      isReceiving || inDirectCall -> ReceiveBlue
      isConnected -> SignalGreen.copy(alpha = 0.45f)
      else -> AlertRed.copy(alpha = 0.55f)
    },
    animationSpec = tween(220),
    label = "radioAmbientColor",
  )

  val activeLevel by animateFloatAsState(
    targetValue = when {
      uiState.isTransmitting -> uiState.txAudioLevel
      isReceiving -> maxOf(uiState.rxAudioLevel, 0.22f)
      else -> 0f
    },
    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
    label = "audioLevelSmooth",
  )

  val statusHeadline = when {
    isReconnecting && uiState.reconnectAttempt > 0 ->
      stringResource(R.string.status_reconnecting_attempt, uiState.reconnectAttempt)
    isReconnecting ->
      stringResource(R.string.status_connecting)
    !isConnected ->
      stringResource(R.string.ptt_offline)
    isBusyAlert ->
      stringResource(R.string.ptt_channel_busy)
    uiState.isTransmitting ->
      stringResource(R.string.ptt_transmitting)
    inDirectCall && uiState.directCallState is DirectCallState.Active ->
      stringResource(R.string.direct_call_active_with, uiState.directCallState.peerLabel)
    isChannelBusy && effectiveRxCount > 1 ->
      stringResource(R.string.ptt_receiving_multi, effectiveRxCount)
    isChannelBusy && !uiState.activeSpeakerLabel.isNullOrBlank() ->
      stringResource(R.string.ptt_receiving_who, uiState.activeSpeakerLabel)
    isChannelBusy ->
      stringResource(R.string.ptt_receiving)
    else ->
      stringResource(R.string.ptt_standby)
  }

  val modeTag = when {
    isReconnecting -> stringResource(R.string.ptt_live_badge_retry)
    !isConnected -> stringResource(R.string.ptt_live_badge_off)
    isBusyAlert -> stringResource(R.string.ptt_live_badge_busy)
    uiState.isTransmitting -> stringResource(R.string.ptt_live_badge_tx)
    isReceiving -> stringResource(R.string.ptt_live_badge_rx)
    isChannelBusy -> stringResource(R.string.ptt_live_badge_busy)
    else -> stringResource(R.string.ptt_live_badge_standby)
  }

  val modeSubtext = when {
    isReconnecting -> stringResource(R.string.status_connecting)
    !isConnected -> stringResource(R.string.ptt_mode_off)
    isBusyAlert -> stringResource(R.string.ptt_channel_busy_detail)
    uiState.isTransmitting -> stringResource(R.string.ptt_mode_tx)
    isReceiving -> stringResource(R.string.ptt_mode_rx)
    inDirectCall -> stringResource(R.string.direct_call_active_hint)
    else -> stringResource(R.string.ptt_mode_idle)
  }

  val statusColor by animateColorAsState(
    targetValue = when {
      isReconnecting -> WarningYellow
      !isConnected -> AlertRed
      isBusyAlert -> AlertRed
      uiState.isTransmitting -> SignalGreenGlow
      isReceiving || inDirectCall -> ReceiveBlueGlow
      isChannelBusy -> AlertRed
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
        .padding(horizontal = 18.dp, vertical = 10.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      // Top telemetry bar
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          ConnectionStatusPill(status = uiState.connectionStatus)

          AnimatedVisibility(visible = isConnected || uiState.members.isNotEmpty()) {
            Surface(
              modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("online_count_badge")
                .clickable { showMembersSheet = true },
              shape = RoundedCornerShape(50),
              color = CarbonElevated.copy(alpha = 0.94f),
              border = BorderStroke(1.dp, SignalGreen.copy(alpha = 0.42f)),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.People,
                  contentDescription = null,
                  tint = SignalGreenGlow,
                  modifier = Modifier.size(16.dp),
                )
                Text(
                  text = stringResource(R.string.online_count_format, uiState.onlineCount),
                  style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                  color = TextPrimary,
                  maxLines = 1,
                )
              }
            }
          }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(
            onClick = { showSettingsSheet = true },
            modifier = Modifier.testTag("settings_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Settings,
              contentDescription = stringResource(R.string.cd_open_settings),
              tint = if (uiState.isBackgroundEnabled) SignalGreenGlow else TextSecondary,
              modifier = Modifier.size(22.dp),
            )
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
      }

      Spacer(modifier = Modifier.height(10.dp))

      // Live Channel Status & Green->Red VU Meter Console Card
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = CarbonSurface.copy(alpha = 0.94f),
        border = BorderStroke(
          1.2.dp,
          when {
            isBusyAlert -> AlertRed.copy(alpha = 0.78f)
            uiState.isTransmitting -> SignalGreen.copy(alpha = 0.72f)
            isReceiving || inDirectCall -> ReceiveBlue.copy(alpha = 0.72f)
            else -> BevelLine
          },
        ),
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 13.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
              Text(
                text = statusHeadline,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = statusColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Text(
                  text = modeSubtext,
                  style = MaterialTheme.typography.bodySmall,
                  color = TextSecondary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f, fill = false),
                )
                if (uiState.selfLabel.isNotBlank()) {
                  Surface(
                    shape = RoundedCornerShape(50),
                    color = CarbonHigh.copy(alpha = 0.9f),
                    border = BorderStroke(1.dp, SignalGreen.copy(alpha = 0.35f)),
                  ) {
                    Text(
                      text = stringResource(R.string.ptt_self_badge, uiState.selfLabel),
                      style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp,
                      ),
                      color = SignalGreenGlow,
                      modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                  }
                }
              }
            }

            Spacer(modifier = Modifier.width(8.dp))

            // Highlighted pulsing Persian LIVE badge (zero English words)
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = statusColor.copy(alpha = 0.14f + 0.18f * badgeGlow),
              border = BorderStroke(1.2.dp, statusColor.copy(alpha = 0.38f + 0.62f * badgeGlow)),
              modifier = Modifier.testTag("live_mode_badge"),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Box(
                  modifier = Modifier
                    .size(7.dp)
                    .alpha(badgeGlow)
                    .background(statusColor, CircleShape),
                )
                if (uiState.isTransmitting) {
                  CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                      text = formatElapsed(uiState.txElapsedMs),
                      style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                      ),
                      color = statusColor,
                    )
                  }
                } else {
                  Text(
                    text = modeTag,
                    style = MaterialTheme.typography.labelSmall.copy(
                      fontWeight = FontWeight.ExtraBold,
                      fontSize = 12.sp,
                    ),
                    color = statusColor.copy(alpha = 0.72f + 0.28f * badgeGlow),
                  )
                }
              }
            }
          }

          LiveVuQualityMeter(
            level = activeLevel,
            isActive = uiState.isTransmitting || isReceiving,
            isReceiving = isReceiving,
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            ConnectionQualityBadge(
              percent = uiState.connectionQualityPercent,
              pingMs = uiState.pingMs,
              status = uiState.connectionStatus,
            )

            if (uiState.isBackgroundEnabled) {
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = SignalGreenDim.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, SignalGreen.copy(alpha = 0.4f)),
              ) {
                Text(
                  text = stringResource(R.string.bg_mode_title),
                  style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                  ),
                  color = SignalGreenGlow,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
              }
            }
          }
        }
      }

      if (uiState.directCallState !is DirectCallState.Idle) {
        Spacer(modifier = Modifier.height(10.dp))
        DirectCallBannerCard(
          callState = uiState.directCallState,
          onAccept = onAcceptDirectCall,
          onReject = onRejectDirectCall,
          onEnd = onEndDirectCall,
        )
      }

      if (uiState.members.isNotEmpty()) {
        Spacer(modifier = Modifier.height(8.dp))
        MemberStatusStrip(
          members = uiState.members,
          selfClientId = uiState.selfClientId,
          onClick = { showMembersSheet = true },
        )
      }

      // Main adaptive Push-to-Talk center stage
      BoxWithConstraints(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth(),
        contentAlignment = Alignment.Center,
      ) {
        val maxSide = minOf(maxWidth, maxHeight)
        val buttonSize = (maxSide * 0.65f).coerceIn(192.dp, 266.dp)
        val ringSize = buttonSize + 84.dp

        TacticalPttControl(
          buttonSize = buttonSize,
          ringSize = ringSize,
          isConnected = isConnected,
          isTransmitting = uiState.isTransmitting,
          isReceiving = isReceiving,
          isBusyAlert = isBusyAlert,
          isChannelBusy = isChannelBusy,
          inDirectCall = inDirectCall,
          audioLevel = activeLevel,
          hasMicPermission = hasMicPermission,
          onRequestMicPermission = onRequestMicPermission,
          onPttStart = onPttStart,
          onPttStop = onPttStop,
        )
      }

      // Action banners (presence event / reconnect / permission / busy / error)
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        AnimatedVisibility(
          visible = uiState.recentEventBanner != null,
          enter = fadeIn(),
          exit = fadeOut(),
        ) {
          val isAlert = uiState.recentEventIsAlert
          Surface(
            modifier = Modifier
              .fillMaxWidth()
              .testTag("presence_event_banner"),
            shape = RoundedCornerShape(12.dp),
            color = if (isAlert) AlertRedDeep.copy(alpha = 0.85f) else SignalGreenDim.copy(alpha = 0.72f),
            border = BorderStroke(
              1.dp,
              if (isAlert) AlertRed.copy(alpha = 0.6f) else SignalGreen.copy(alpha = 0.55f),
            ),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Box(
                modifier = Modifier
                  .size(8.dp)
                  .background(if (isAlert) AlertRed else SignalGreenGlow, CircleShape),
              )
              Text(
                text = uiState.recentEventBanner.orEmpty(),
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = TextPrimary,
              )
            }
          }
        }

        AnimatedVisibility(
          visible = uiState.connectionStatus == ConnectionStatus.DISCONNECTED || uiState.isAutoReconnecting,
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
              containerColor = if (uiState.isAutoReconnecting) CarbonElevated else AlertRedDeep,
              contentColor = if (uiState.isAutoReconnecting) WarningYellow else TextPrimary,
            ),
            border = BorderStroke(
              1.dp,
              if (uiState.isAutoReconnecting) WarningYellow.copy(alpha = 0.55f) else AlertRed.copy(alpha = 0.6f),
            ),
          ) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = stringResource(
                if (uiState.isAutoReconnecting) R.string.ptt_reconnect_now else R.string.ptt_reconnect
              ),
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
                Icon(Icons.Rounded.MicOff, contentDescription = null, tint = TransmitAmber, modifier = Modifier.size(18.dp))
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
          visible = uiState.channelBusyBanner != null,
          enter = fadeIn(),
          exit = fadeOut(),
        ) {
          Surface(
            modifier = Modifier
              .fillMaxWidth()
              .testTag("channel_busy_banner"),
            shape = RoundedCornerShape(12.dp),
            color = AlertRedDeep.copy(alpha = 0.9f),
            border = BorderStroke(1.2.dp, AlertRed.copy(alpha = 0.75f)),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(Icons.Rounded.Lock, contentDescription = null, tint = AlertRed, modifier = Modifier.size(18.dp))
              Text(
                text = uiState.channelBusyBanner.orEmpty(),
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary,
              )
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
              Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = AlertRed, modifier = Modifier.size(18.dp))
              Text(
                text = uiState.radioErrorBanner.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary,
              )
            }
          }
        }
      }

      // Bottom sleek 3-control dock (Direct Call + Alarm + Speaker)
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = CarbonSurface.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, BevelLine),
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 10.dp),
          verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            // Direct Call launcher (opens numeric dialer screen)
            Surface(
              onClick = { showDialerSheet = true },
              modifier = Modifier
                .weight(1.1f)
                .heightIn(min = 48.dp)
                .testTag("direct_call_dock_button"),
              shape = RoundedCornerShape(12.dp),
              color = if (inDirectCall) ReceiveBlueDeep else CarbonHigh,
              border = BorderStroke(
                1.dp,
                if (inDirectCall) ReceiveBlueGlow.copy(alpha = 0.65f) else SignalGreen.copy(alpha = 0.35f),
              ),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
              ) {
                Icon(
                  imageVector = Icons.Rounded.Call,
                  contentDescription = stringResource(R.string.cd_direct_call),
                  tint = if (inDirectCall) ReceiveBlueGlow else SignalGreenGlow,
                  modifier = Modifier.size(17.dp),
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                  text = stringResource(R.string.ptt_direct_call_short),
                  style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                  color = if (inDirectCall) ReceiveBlueGlow else TextPrimary,
                  maxLines = 1,
                )
              }
            }

            // Alarm Mute toggle
            Surface(
              onClick = onToggleAlarmMute,
              modifier = Modifier
                .weight(0.95f)
                .heightIn(min = 48.dp)
                .testTag("alarm_mute_toggle_button"),
              shape = RoundedCornerShape(12.dp),
              color = if (uiState.isAlarmMuted) AlertRedDeep else CarbonHigh,
              border = BorderStroke(
                1.dp,
                if (uiState.isAlarmMuted) AlertRed.copy(alpha = 0.55f) else BevelLine,
              ),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
              ) {
                Icon(
                  imageVector = if (uiState.isAlarmMuted) Icons.Rounded.NotificationsOff else Icons.Rounded.NotificationsActive,
                  contentDescription = stringResource(R.string.cd_toggle_alarm),
                  tint = if (uiState.isAlarmMuted) AlertRed else WarningYellow,
                  modifier = Modifier.size(17.dp),
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                  text = stringResource(if (uiState.isAlarmMuted) R.string.ptt_alarm_muted else R.string.ptt_alarm_on),
                  style = MaterialTheme.typography.labelMedium,
                  color = if (uiState.isAlarmMuted) AlertRed else TextPrimary,
                  maxLines = 1,
                )
              }
            }

            // Speaker Mute toggle
            Surface(
              onClick = onToggleMute,
              modifier = Modifier
                .weight(0.95f)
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
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
              ) {
                Icon(
                  imageVector = if (uiState.isSpeakerMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                  contentDescription = stringResource(R.string.cd_toggle_mute),
                  tint = if (uiState.isSpeakerMuted) AlertRed else SignalGreen,
                  modifier = Modifier.size(17.dp),
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                  text = stringResource(if (uiState.isSpeakerMuted) R.string.ptt_speaker_muted else R.string.ptt_speaker_on),
                  style = MaterialTheme.typography.labelMedium,
                  color = if (uiState.isSpeakerMuted) AlertRed else TextPrimary,
                  maxLines = 1,
                )
              }
            }
          }

          Text(
            text = stringResource(R.string.ptt_codec_info),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = TextMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }
    }

    if (showDialerSheet) {
      DirectCallDialerSheet(
        members = uiState.members,
        selfClientId = uiState.selfClientId,
        selfNumber = uiState.selfNumber,
        selfLabel = uiState.selfLabel,
        isConnected = isConnected,
        canInitiateCall = isConnected && uiState.directCallState is DirectCallState.Idle,
        onCallNumber = onStartDirectCallByNumber,
        onOpenMembersList = { showMembersSheet = true },
        onDismiss = { showDialerSheet = false },
      )
    }

    if (showMembersSheet) {
      MembersBottomSheet(
        members = uiState.members,
        selfClientId = uiState.selfClientId,
        onlineCount = uiState.onlineCount,
        onCallMember = onStartDirectCall,
        canInitiateCall = isConnected && uiState.directCallState is DirectCallState.Idle,
        onDismiss = { showMembersSheet = false },
      )
    }

    if (showSettingsSheet) {
      BackgroundSettingsSheet(
        isBackgroundEnabled = uiState.isBackgroundEnabled,
        hasNotificationPermission = hasNotificationPermission,
        onToggleBackground = onToggleBackgroundMode,
        onRequestNotificationPermission = onRequestNotificationPermission,
        onOpenBatterySettings = onOpenBatterySettings,
        onDismiss = { showSettingsSheet = false },
      )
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
  isBusyAlert: Boolean,
  isChannelBusy: Boolean,
  inDirectCall: Boolean,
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

  val inf = rememberInfiniteTransition(label = "sonarPulse")
  val sonarProgress by inf.animateFloat(
    initialValue = 0f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 1150),
      repeatMode = RepeatMode.Restart,
    ),
    label = "sonarProgress",
  )

  val pressScale by animateFloatAsState(
    targetValue = if (isTransmitting) 0.94f else 1f,
    animationSpec = spring(
      dampingRatio = Spring.DampingRatioMediumBouncy,
      stiffness = Spring.StiffnessMedium,
    ),
    label = "pttScale",
  )

  // Exact user color specification:
  // Sending -> GREEN scaled by voice volume
  // Busy alert -> RED
  // Receiving -> BLUE
  val ringAccent by animateColorAsState(
    targetValue = when {
      isBusyAlert -> AlertRed
      isTransmitting -> SignalGreenGlow
      isReceiving -> ReceiveBlueGlow
      isChannelBusy -> AlertRed.copy(alpha = 0.85f)
      inDirectCall -> ReceiveBlue
      isConnected -> SignalGreen.copy(alpha = 0.55f)
      else -> AlertRed.copy(alpha = 0.45f)
    },
    label = "pttRingColor",
  )

  val cdPtt = stringResource(R.string.cd_ptt_button)

  Box(
    modifier = Modifier.size(ringSize),
    contentAlignment = Alignment.Center,
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      val center = Offset(size.width / 2f, size.height / 2f)
      val maxRadius = size.minDimension / 2f
      val baseRingRadius = (maxRadius - 26.dp.toPx()).coerceAtLeast(1f)

      // Expanding live sonar rings for TX (GREEN), RX (BLUE), or Busy Alert (RED)
      if (isTransmitting || isReceiving || isBusyAlert) {
        val rippleColor = when {
          isBusyAlert -> AlertRed
          isTransmitting -> SignalGreenGlow
          else -> ReceiveBlueGlow
        }
        val expand = if (isTransmitting) (18f + 22f * audioLevel).dp.toPx() else 26.dp.toPx()
        val r1 = baseRingRadius + sonarProgress * expand
        val a1 = (1f - sonarProgress) * (0.48f + 0.38f * audioLevel)
        drawCircle(
          color = rippleColor.copy(alpha = a1.coerceIn(0f, 0.9f)),
          radius = r1,
          center = center,
          style = Stroke(width = (2.2f + if (isTransmitting) audioLevel * 2.5f else 0.8f).dp.toPx()),
        )

        val p2 = (sonarProgress + 0.5f) % 1f
        val r2 = baseRingRadius + p2 * expand
        val a2 = (1f - p2) * (0.36f + 0.28f * audioLevel)
        drawCircle(
          color = rippleColor.copy(alpha = a2.coerceIn(0f, 0.72f)),
          radius = r2,
          center = center,
          style = Stroke(width = 1.8.dp.toPx()),
        )
      }

      // Machined outer bezel ring
      drawCircle(
        brush = Brush.linearGradient(
          colors = listOf(BevelStrong, CarbonSurface, BevelLine),
        ),
        radius = baseRingRadius + 4.dp.toPx(),
        center = center,
        style = Stroke(width = 1.5.dp.toPx()),
      )

      // 60 radial dial ticks responding proportionally to mic volume (GREEN) / RX (BLUE) / Busy (RED)
      val tickCount = 60
      val innerTick = baseRingRadius - 7.dp.toPx()
      val outerTickMajor = baseRingRadius + 3.dp.toPx()
      val outerTickMinor = baseRingRadius - 2.dp.toPx()
      val litThreshold = when {
        isBusyAlert -> 1.0f
        isTransmitting -> (0.18f + audioLevel * 0.82f)
        isReceiving -> (0.28f + audioLevel * 0.72f)
        else -> 0f
      }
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

        val isLit = (isTransmitting || isReceiving || isBusyAlert) &&
          (i.toFloat() / tickCount <= litThreshold)
        val tickColor = when {
          isLit && isBusyAlert -> AlertRed
          isLit && isTransmitting -> if (i > 48 && audioLevel > 0.78f) AlertRed else SignalGreenGlow
          isLit && isReceiving -> ReceiveBlueGlow
          isMajor -> ringAccent
          else -> BevelLine
        }

        drawLine(
          color = tickColor,
          start = start,
          end = end,
          strokeWidth = if (isMajor || isLit) 2.6.dp.toPx() else 1.2.dp.toPx(),
          cap = StrokeCap.Round,
        )
      }
    }

    val capBrush = when {
      isBusyAlert -> Brush.radialGradient(
        colors = listOf(AlertRed.copy(alpha = 0.75f), AlertRedDeep, CarbonSurface),
      )
      isTransmitting -> Brush.radialGradient(
        colors = listOf(SignalGreenGlow, SignalGreen, SignalGreenDim),
      )
      isReceiving -> Brush.radialGradient(
        colors = listOf(ReceiveBlue.copy(alpha = 0.65f), ReceiveBlueDeep, CarbonSurface),
      )
      isChannelBusy -> Brush.radialGradient(
        colors = listOf(AlertRedDeep.copy(alpha = 0.85f), CarbonElevated, CarbonSurface),
      )
      inDirectCall -> Brush.radialGradient(
        colors = listOf(ReceiveBlueDeep.copy(alpha = 0.9f), CarbonElevated, CarbonSurface),
      )
      isConnected -> Brush.radialGradient(
        colors = listOf(Color(0xFF22303C), CarbonElevated, CarbonSurface),
      )
      else -> Brush.radialGradient(
        colors = listOf(CarbonElevated.copy(alpha = 0.78f), CarbonSurface),
      )
    }

    val capBorderColor = when {
      isBusyAlert -> AlertRed
      isTransmitting -> SignalGreenGlow
      isReceiving -> ReceiveBlueGlow
      isChannelBusy -> AlertRed.copy(alpha = 0.85f)
      inDirectCall -> ReceiveBlue
      isConnected -> SignalGreen.copy(alpha = 0.6f)
      else -> AlertRed.copy(alpha = 0.5f)
    }

    val borderWidth = if (isTransmitting) {
      (3.dp + (4.dp * audioLevel))
    } else if (isReceiving || isBusyAlert) {
      4.dp
    } else {
      2.5.dp
    }

    Box(
      modifier = Modifier
        .size(buttonSize)
        .scale(pressScale)
        .clip(CircleShape)
        .background(capBrush)
        .border(width = borderWidth, color = capBorderColor, shape = CircleShape)
        .testTag("ptt_button")
        .semantics { contentDescription = cdPtt }
        .pointerInput(Unit) {
          awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            if (!latestConnected) {
              haptics.performHapticFeedback(HapticFeedbackType.LongPress)
              latestStart()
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
            isBusyAlert || isChannelBusy -> Icons.Rounded.Lock
            isTransmitting -> Icons.Rounded.Mic
            isReceiving -> Icons.Rounded.GraphicEq
            else -> Icons.Rounded.Mic
          },
          contentDescription = null,
          tint = when {
            isTransmitting -> CarbonBg
            isBusyAlert -> AlertRed
            isReceiving -> ReceiveBlueGlow
            isChannelBusy -> AlertRed
            !isConnected -> AlertRed
            else -> TextPrimary
          },
          modifier = Modifier.size(62.dp),
        )

        Spacer(modifier = Modifier.height(10.dp))

        Text(
          text = when {
            !isConnected -> stringResource(R.string.status_disconnected)
            isBusyAlert -> stringResource(R.string.ptt_channel_busy_button)
            isTransmitting -> stringResource(R.string.ptt_transmitting)
            isReceiving -> stringResource(R.string.ptt_live_badge_rx)
            isChannelBusy -> stringResource(R.string.ptt_channel_busy_button)
            else -> stringResource(R.string.ptt_hold_to_talk)
          },
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
          color = when {
            isTransmitting -> CarbonBg
            isBusyAlert || isChannelBusy -> AlertRed
            isReceiving -> ReceiveBlueGlow
            !isConnected -> TextSecondary
            else -> TextPrimary
          },
          textAlign = TextAlign.Center,
        )

        if (isConnected && !isTransmitting && !isBusyAlert && !isChannelBusy && !isReceiving) {
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = if (inDirectCall) {
              stringResource(R.string.ptt_direct_call_short)
            } else {
              stringResource(R.string.ptt_live_badge_standby)
            },
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = if (inDirectCall) ReceiveBlueGlow else SignalGreenGlow.copy(alpha = 0.85f),
            modifier = Modifier.alpha(0.9f),
          )
        }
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
