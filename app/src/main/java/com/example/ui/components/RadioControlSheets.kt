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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.DirectCallState
import com.example.ui.theme.AlertRed
import com.example.ui.theme.AlertRedDeep
import com.example.ui.theme.BevelLine
import com.example.ui.theme.CarbonBg
import com.example.ui.theme.CarbonElevated
import com.example.ui.theme.CarbonHigh
import com.example.ui.theme.ReceiveBlue
import com.example.ui.theme.ReceiveBlueDeep
import com.example.ui.theme.ReceiveBlueGlow
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalGreenDim
import com.example.ui.theme.SignalGreenGlow
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningYellow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Segmented Green -> Amber -> Red LED audio level & quality VU meter bar.
 * Reacts live to actual voice energy during TX (green/red) and RX (blue-tinted/green-red peak).
 */
@Composable
fun LiveVuQualityMeter(
  level: Float,
  isActive: Boolean,
  isReceiving: Boolean,
  modifier: Modifier = Modifier,
) {
  val inf = rememberInfiniteTransition(label = "vuWave")
  val phase by inf.animateFloat(
    initialValue = 0f,
    targetValue = 6.28318f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 800),
      repeatMode = RepeatMode.Restart,
    ),
    label = "vuPhase",
  )
  val levelPercent = if (isActive) (level * 100f).roundToInt().coerceIn(0, 100) else 0

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Canvas(
      modifier = Modifier
        .fillMaxWidth()
        .height(22.dp),
    ) {
      val barCount = 26
      val gap = 3.5.dp.toPx()
      val barWidth = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(2.dp.toPx())
      val activeBars = if (isActive) {
        (level * barCount * 1.12f).roundToInt().coerceIn(2, barCount)
      } else {
        0
      }

      for (i in 0 until barCount) {
        val ratio = i.toFloat() / (barCount - 1).coerceAtLeast(1)
        val segmentColor = when {
          ratio < 0.56f -> if (isReceiving && ratio < 0.35f) ReceiveBlueGlow else SignalGreenGlow
          ratio < 0.78f -> WarningYellow
          else -> AlertRed
        }
        val wave = 0.72f + 0.28f * sin(phase + i * 0.55f)
        val isLit = i < activeBars
        val barHeightFrac = if (isLit) {
          (0.42f + ratio * 0.45f) * wave
        } else {
          0.26f
        }.coerceIn(0.24f, 1f)

        val h = size.height * barHeightFrac
        val x = i * (barWidth + gap)
        val y = (size.height - h) / 2f

        drawRoundRect(
          color = if (isLit) segmentColor else BevelLine.copy(alpha = 0.65f),
          topLeft = Offset(x, y),
          size = Size(barWidth, h),
          cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
        )
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
      ) {
        Box(
          modifier = Modifier
            .size(6.dp)
            .background(
              when {
                !isActive -> TextMuted
                levelPercent >= 78 -> AlertRed
                levelPercent >= 56 -> WarningYellow
                else -> SignalGreen
              },
              CircleShape,
            ),
        )
        Text(
          text = stringResource(R.string.ptt_audio_level_format, levelPercent),
          style = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp,
          ),
          color = when {
            !isActive -> TextMuted
            levelPercent >= 78 -> AlertRed
            else -> TextSecondary
          },
        )
      }

      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier.testTag("encrypted_notice_badge"),
      ) {
        Icon(
          imageVector = Icons.Rounded.Lock,
          contentDescription = null,
          tint = SignalGreen.copy(alpha = 0.9f),
          modifier = Modifier.size(12.dp),
        )
        Text(
          text = stringResource(R.string.ptt_encrypted_notice),
          style = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
          ),
          color = SignalGreen.copy(alpha = 0.92f),
        )
      }
    }
  }
}

@Composable
fun DirectCallBannerCard(
  callState: DirectCallState,
  isHandsFreeEnabled: Boolean = true,
  isSpeakerEnabled: Boolean = false,
  onAccept: () -> Unit,
  onReject: () -> Unit,
  onEnd: () -> Unit,
  onSilenceRing: () -> Unit = {},
  onToggleHandsFree: () -> Unit = {},
  onToggleSpeaker: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  if (callState is DirectCallState.Idle) return

  val inf = rememberInfiniteTransition(label = "callPulse")
  val pulse by inf.animateFloat(
    initialValue = 1f,
    targetValue = 0.45f,
    animationSpec = infiniteRepeatable(
      animation = tween(550),
      repeatMode = RepeatMode.Reverse,
    ),
    label = "callPulseAlpha",
  )

  val accent by animateColorAsState(
    targetValue = when (callState) {
      is DirectCallState.RingingIn -> SignalGreen
      is DirectCallState.RingingOut -> WarningYellow
      is DirectCallState.Active -> ReceiveBlueGlow
      DirectCallState.Idle -> Color.Transparent
    },
    label = "callAccent",
  )

  val bg = when (callState) {
    is DirectCallState.RingingIn -> SignalGreenDim.copy(alpha = 0.85f)
    is DirectCallState.RingingOut -> CarbonElevated.copy(alpha = 0.96f)
    is DirectCallState.Active -> ReceiveBlueDeep.copy(alpha = 0.92f)
    DirectCallState.Idle -> CarbonElevated
  }

  Surface(
    modifier = modifier
      .fillMaxWidth()
      .testTag("direct_call_banner"),
    shape = RoundedCornerShape(18.dp),
    color = bg,
    border = BorderStroke(1.5.dp, accent.copy(alpha = 0.72f)),
  ) {
    when (callState) {
      is DirectCallState.RingingIn -> {
        Column(
          modifier = Modifier.padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Box(
              modifier = Modifier
                .size(38.dp)
                .alpha(pulse)
                .background(SignalGreen.copy(alpha = 0.24f), CircleShape),
              contentAlignment = Alignment.Center,
            ) {
              Icon(Icons.Rounded.Call, contentDescription = null, tint = SignalGreenGlow)
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = stringResource(R.string.direct_call_incoming_title),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = SignalGreenGlow,
              )
              Text(
                text = stringResource(R.string.direct_call_incoming_from, callState.peerLabel),
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary,
              )
            }
            IconButton(
              onClick = onSilenceRing,
              modifier = Modifier.testTag("silence_ringing_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.NotificationsOff,
                contentDescription = stringResource(R.string.direct_call_silence_ring),
                tint = WarningYellow,
              )
            }
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Button(
              onClick = onAccept,
              modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("direct_call_accept_button"),
              shape = RoundedCornerShape(12.dp),
              colors = ButtonDefaults.buttonColors(
                containerColor = SignalGreen,
                contentColor = CarbonBg,
              ),
            ) {
              Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(stringResource(R.string.direct_call_accept), fontWeight = FontWeight.Bold)
            }
            Button(
              onClick = onReject,
              modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("direct_call_reject_button"),
              shape = RoundedCornerShape(12.dp),
              colors = ButtonDefaults.buttonColors(
                containerColor = AlertRed,
                contentColor = TextPrimary,
              ),
            ) {
              Icon(Icons.Rounded.CallEnd, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(stringResource(R.string.direct_call_reject), fontWeight = FontWeight.Bold)
            }
          }
        }
      }

      is DirectCallState.RingingOut -> {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Box(
              modifier = Modifier
                .size(10.dp)
                .alpha(pulse)
                .background(WarningYellow, CircleShape),
            )
            Text(
              text = stringResource(R.string.direct_call_ringing_to, callState.peerLabel),
              style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
              color = TextPrimary,
            )
          }
          Button(
            onClick = onEnd,
            modifier = Modifier
              .heightIn(min = 48.dp)
              .testTag("direct_call_cancel_button"),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
              containerColor = AlertRedDeep,
              contentColor = AlertRed,
            ),
            border = BorderStroke(1.dp, AlertRed.copy(alpha = 0.6f)),
          ) {
            Text(stringResource(R.string.direct_call_cancel), fontWeight = FontWeight.Bold)
          }
        }
      }

      is DirectCallState.Active -> {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(13.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Box(
              modifier = Modifier
                .size(38.dp)
                .background(
                  if (isHandsFreeEnabled) SignalGreen.copy(alpha = 0.22f) else ReceiveBlue.copy(alpha = 0.25f),
                  CircleShape,
                ),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector = Icons.Rounded.PhoneInTalk,
                contentDescription = null,
                tint = if (isHandsFreeEnabled) SignalGreenGlow else ReceiveBlueGlow,
                modifier = Modifier.size(20.dp),
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = stringResource(R.string.direct_call_active_with, callState.peerLabel),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = ReceiveBlueGlow,
              )
              Text(
                text = stringResource(
                  if (isHandsFreeEnabled) R.string.direct_call_active_hint else R.string.direct_call_ptt_hint
                ),
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
              )
            }
            Button(
              onClick = onEnd,
              modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("direct_call_end_button"),
              shape = RoundedCornerShape(12.dp),
              colors = ButtonDefaults.buttonColors(
                containerColor = AlertRed,
                contentColor = TextPrimary,
              ),
            ) {
              Icon(Icons.Rounded.CallEnd, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text(stringResource(R.string.direct_call_end), fontWeight = FontWeight.Bold)
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Surface(
              onClick = onToggleHandsFree,
              modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("call_handsfree_toggle_button"),
              shape = RoundedCornerShape(12.dp),
              color = if (isHandsFreeEnabled) SignalGreenDim else CarbonHigh,
              border = BorderStroke(
                1.dp,
                if (isHandsFreeEnabled) SignalGreenGlow.copy(alpha = 0.7f) else BevelLine,
              ),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
              ) {
                Icon(
                  imageVector = Icons.Rounded.Mic,
                  contentDescription = null,
                  tint = if (isHandsFreeEnabled) SignalGreenGlow else TextSecondary,
                  modifier = Modifier.size(17.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text = stringResource(
                    if (isHandsFreeEnabled) R.string.direct_call_handsfree_on else R.string.direct_call_handsfree_off
                  ),
                  style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                  color = if (isHandsFreeEnabled) SignalGreenGlow else TextPrimary,
                  maxLines = 1,
                )
              }
            }

            Surface(
              onClick = onToggleSpeaker,
              modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("call_earpiece_speaker_button"),
              shape = RoundedCornerShape(12.dp),
              color = if (isSpeakerEnabled) ReceiveBlue.copy(alpha = 0.22f) else CarbonHigh,
              border = BorderStroke(
                1.dp,
                if (isSpeakerEnabled) ReceiveBlueGlow.copy(alpha = 0.7f) else BevelLine,
              ),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
              ) {
                Icon(
                  imageVector = if (isSpeakerEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.Rounded.Hearing,
                  contentDescription = null,
                  tint = if (isSpeakerEnabled) ReceiveBlueGlow else SignalGreenGlow,
                  modifier = Modifier.size(17.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text = stringResource(
                    if (isSpeakerEnabled) R.string.direct_call_speaker else R.string.direct_call_earpiece
                  ),
                  style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                  color = if (isSpeakerEnabled) ReceiveBlueGlow else TextPrimary,
                  maxLines = 1,
                )
              }
            }
          }
        }
      }

      DirectCallState.Idle -> Unit
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackgroundSettingsSheet(
  isSpeakerMuted: Boolean = false,
  isAlarmMuted: Boolean = false,
  isCallSilent: Boolean = false,
  isCallVibrateEnabled: Boolean = true,
  isCallSpeakerDefault: Boolean = false,
  isBackgroundEnabled: Boolean,
  hasNotificationPermission: Boolean,
  onToggleSpeakerMute: () -> Unit = {},
  onToggleAlarmMute: () -> Unit = {},
  onToggleCallSilent: () -> Unit = {},
  onToggleCallVibrate: () -> Unit = {},
  onToggleCallSpeakerDefault: () -> Unit = {},
  onToggleBackground: (Boolean) -> Unit,
  onRequestNotificationPermission: () -> Unit,
  onOpenBatterySettings: () -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = CarbonElevated,
    contentColor = TextPrimary,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp)
        .padding(bottom = 28.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.Settings,
          contentDescription = null,
          tint = SignalGreen,
          modifier = Modifier.size(22.dp),
        )
        Text(
          text = stringResource(R.string.settings_title),
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
          color = TextPrimary,
        )
      }

      Text(
        text = stringResource(R.string.settings_section_audio),
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
        color = SignalGreenGlow,
      )

      SettingsSwitchCard(
        icon = if (isSpeakerMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
        iconTint = if (isSpeakerMuted) AlertRed else SignalGreen,
        title = stringResource(R.string.settings_speaker_title),
        subtitle = stringResource(R.string.settings_speaker_desc),
        checked = !isSpeakerMuted,
        onCheckedChange = { onToggleSpeakerMute() },
        switchTestTag = "settings_speaker_mute_switch",
      )

      SettingsSwitchCard(
        icon = if (isAlarmMuted) Icons.Rounded.NotificationsOff else Icons.Rounded.NotificationsActive,
        iconTint = if (isAlarmMuted) AlertRed else WarningYellow,
        title = stringResource(R.string.settings_alarm_title),
        subtitle = stringResource(R.string.settings_alarm_desc),
        checked = !isAlarmMuted,
        onCheckedChange = { onToggleAlarmMute() },
        switchTestTag = "settings_alarm_mute_switch",
      )

      SettingsSwitchCard(
        icon = Icons.Rounded.NotificationsOff,
        iconTint = if (isCallSilent) AlertRed else TextSecondary,
        title = stringResource(R.string.settings_call_silent_title),
        subtitle = stringResource(R.string.settings_call_silent_desc),
        checked = isCallSilent,
        onCheckedChange = { onToggleCallSilent() },
        switchTestTag = "settings_call_silent_switch",
        activeAccent = WarningYellow,
      )

      SettingsSwitchCard(
        icon = Icons.Rounded.Vibration,
        iconTint = if (isCallVibrateEnabled) SignalGreenGlow else TextMuted,
        title = stringResource(R.string.settings_call_vibrate_title),
        subtitle = stringResource(R.string.settings_call_vibrate_desc),
        checked = isCallVibrateEnabled,
        onCheckedChange = { onToggleCallVibrate() },
        switchTestTag = "settings_call_vibrate_switch",
      )

      SettingsSwitchCard(
        icon = if (isCallSpeakerDefault) Icons.AutoMirrored.Rounded.VolumeUp else Icons.Rounded.Hearing,
        iconTint = if (isCallSpeakerDefault) ReceiveBlueGlow else SignalGreenGlow,
        title = stringResource(R.string.settings_call_earpiece_title),
        subtitle = stringResource(R.string.settings_call_earpiece_desc),
        checked = !isCallSpeakerDefault,
        onCheckedChange = { onToggleCallSpeakerDefault() },
        switchTestTag = "settings_call_earpiece_switch",
      )

      Spacer(modifier = Modifier.height(2.dp))

      Text(
        text = stringResource(R.string.settings_section_background),
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
        color = ReceiveBlueGlow,
      )

      SettingsSwitchCard(
        icon = Icons.Rounded.PhoneInTalk,
        iconTint = if (isBackgroundEnabled) SignalGreenGlow else TextSecondary,
        title = stringResource(R.string.bg_mode_title),
        subtitle = stringResource(R.string.bg_mode_desc),
        checked = isBackgroundEnabled,
        onCheckedChange = onToggleBackground,
        switchTestTag = "background_mode_switch",
      )

      if (!hasNotificationPermission) {
        Button(
          onClick = onRequestNotificationPermission,
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("grant_notification_button"),
          shape = RoundedCornerShape(14.dp),
          colors = ButtonDefaults.buttonColors(
            containerColor = ReceiveBlue,
            contentColor = TextPrimary,
          ),
        ) {
          Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(8.dp))
          Text(stringResource(R.string.bg_notif_grant_button), fontWeight = FontWeight.Bold)
        }
      }

      Surface(
        shape = RoundedCornerShape(16.dp),
        color = CarbonHigh.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, BevelLine),
      ) {
        Column(
          modifier = Modifier.padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Text(
            text = stringResource(R.string.bg_battery_hint),
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
          )
          OutlinedButton(
            onClick = onOpenBatterySettings,
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("open_battery_settings_button"),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, SignalGreen.copy(alpha = 0.55f)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalGreenGlow),
          ) {
            Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.bg_battery_button), fontWeight = FontWeight.Bold)
          }
        }
      }
    }
  }
}

@Composable
private fun SettingsSwitchCard(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  iconTint: Color,
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  switchTestTag: String,
  activeAccent: Color = SignalGreen,
) {
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = CarbonHigh.copy(alpha = 0.72f),
    border = BorderStroke(
      1.dp,
      if (checked) activeAccent.copy(alpha = 0.5f) else BevelLine,
    ),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 14.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Box(
          modifier = Modifier
            .size(34.dp)
            .background(iconTint.copy(alpha = 0.14f), CircleShape),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(18.dp),
          )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = TextPrimary,
          )
          Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
          )
        }
      }
      Spacer(modifier = Modifier.width(8.dp))
      Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = Modifier.testTag(switchTestTag),
        colors = SwitchDefaults.colors(
          checkedThumbColor = CarbonBg,
          checkedTrackColor = activeAccent,
        ),
      )
    }
  }
}
