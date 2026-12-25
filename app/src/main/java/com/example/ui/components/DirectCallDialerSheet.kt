package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.People
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.network.MemberStatus
import com.example.network.RoomMember
import com.example.ui.theme.AlertRed
import com.example.ui.theme.AlertRedDeep
import com.example.ui.theme.BevelLine
import com.example.ui.theme.CarbonBg
import com.example.ui.theme.CarbonElevated
import com.example.ui.theme.CarbonHigh
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ReceiveBlue
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalGreenDim
import com.example.ui.theme.SignalGreenGlow
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningYellow

/**
 * Dedicated numeric dialer screen for placing direct 1-to-1 calls by user number (100, 101, 102...).
 * Supports both keypad dialing and quick-select online member chips.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DirectCallDialerSheet(
  members: List<RoomMember>,
  selfClientId: Int,
  selfNumber: Int,
  selfLabel: String,
  isConnected: Boolean,
  canInitiateCall: Boolean,
  onCallNumber: (Int) -> Unit,
  onOpenMembersList: () -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  val haptics = LocalHapticFeedback.current
  var dialedText by remember { mutableStateOf("") }

  val parsedNumber = dialedText.toIntOrNull()
  val matchedMember = remember(members, parsedNumber) {
    if (parsedNumber == null || parsedNumber <= 0) null
    else members.firstOrNull { it.number == parsedNumber }
  }
  val isSelfTarget = parsedNumber != null && (
    (selfNumber > 0 && parsedNumber == selfNumber) ||
      (matchedMember != null && matchedMember.id == selfClientId)
    )

  val callablePeers = remember(members, selfClientId) {
    members
      .distinctBy { it.id }
      .filter { it.id != selfClientId && it.number > 0 && it.status != MemberStatus.OFFLINE }
      .sortedBy { it.number }
  }

  val matchColor by animateColorAsState(
    targetValue = when {
      !isConnected -> AlertRed
      dialedText.isEmpty() -> TextMuted
      isSelfTarget -> WarningYellow
      matchedMember == null -> TextSecondary
      matchedMember.inCall -> AlertRed
      matchedMember.status == MemberStatus.ONLINE -> SignalGreenGlow
      matchedMember.status == MemberStatus.TALKING -> ReceiveBlue
      matchedMember.status == MemberStatus.RECONNECTING -> WarningYellow
      else -> AlertRed
    },
    label = "dialerMatchColor",
  )

  val matchMessage = when {
    !isConnected -> stringResource(R.string.dialer_status_disconnected)
    dialedText.isEmpty() -> stringResource(R.string.dialer_hint_enter_number)
    isSelfTarget -> stringResource(R.string.dialer_self_error)
    matchedMember != null && matchedMember.inCall ->
      stringResource(R.string.dialer_match_busy, matchedMember.label)
    matchedMember != null && matchedMember.status == MemberStatus.ONLINE ->
      stringResource(R.string.dialer_match_online, matchedMember.label)
    matchedMember != null && matchedMember.status == MemberStatus.TALKING ->
      stringResource(R.string.dialer_match_talking, matchedMember.label)
    matchedMember != null && matchedMember.status == MemberStatus.RECONNECTING ->
      stringResource(R.string.dialer_match_reconnecting, matchedMember.label)
    matchedMember != null ->
      stringResource(R.string.dialer_match_offline, matchedMember.label)
    else -> stringResource(R.string.dialer_match_unknown, dialedText)
  }

  val isCallAllowed = isConnected &&
    canInitiateCall &&
    parsedNumber != null &&
    parsedNumber > 0 &&
    !isSelfTarget &&
    (matchedMember == null || (matchedMember.status != MemberStatus.OFFLINE && !matchedMember.inCall))

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = CarbonElevated,
    contentColor = TextPrimary,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 20.dp)
        .padding(bottom = 24.dp)
        .testTag("direct_call_dialer_sheet"),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      // Header
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Box(
            modifier = Modifier
              .size(38.dp)
              .background(SignalGreen.copy(alpha = 0.16f), CircleShape),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Rounded.Dialpad,
              contentDescription = null,
              tint = SignalGreenGlow,
              modifier = Modifier.size(20.dp),
            )
          }
          Column {
            Text(
              text = stringResource(R.string.dialer_title),
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
              color = TextPrimary,
            )
            if (selfLabel.isNotBlank()) {
              Text(
                text = stringResource(R.string.dialer_subtitle_self, selfLabel),
                style = MaterialTheme.typography.labelSmall,
                color = SignalGreenGlow,
              )
            }
          }
        }

        TextButton(
          onClick = {
            onDismiss()
            onOpenMembersList()
          },
          modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("dialer_open_members_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.People,
            contentDescription = null,
            tint = ReceiveBlue,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(4.dp))
          Text(
            text = stringResource(R.string.dialer_open_list),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = ReceiveBlue,
          )
        }
      }

      // Glowing Number Display
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = CarbonBg.copy(alpha = 0.96f),
        border = BorderStroke(
          1.5.dp,
          when {
            dialedText.isEmpty() -> BevelLine
            isSelfTarget || (matchedMember != null && (matchedMember.inCall || matchedMember.status == MemberStatus.OFFLINE)) ->
              AlertRed.copy(alpha = 0.65f)
            matchedMember != null && matchedMember.status == MemberStatus.ONLINE ->
              SignalGreenGlow.copy(alpha = 0.72f)
            else -> ReceiveBlue.copy(alpha = 0.55f)
          },
        ),
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Spacer(modifier = Modifier.width(48.dp))
              Text(
                text = if (dialedText.isEmpty()) {
                  stringResource(R.string.dialer_input_placeholder)
                } else {
                  dialedText
                },
                style = if (dialedText.isEmpty()) {
                  MaterialTheme.typography.bodyMedium
                } else {
                  MaterialTheme.typography.headlineLarge.copy(
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 3.sp,
                  )
                },
                color = if (dialedText.isEmpty()) TextMuted else TextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier
                  .weight(1f)
                  .testTag("dialer_number_display"),
              )
              IconButton(
                onClick = {
                  if (dialedText.isNotEmpty()) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    dialedText = dialedText.dropLast(1)
                  }
                },
                enabled = dialedText.isNotEmpty(),
                modifier = Modifier.testTag("dialer_backspace_button"),
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Rounded.Backspace,
                  contentDescription = stringResource(R.string.dialer_backspace),
                  tint = if (dialedText.isNotEmpty()) TextSecondary else TextMuted.copy(alpha = 0.4f),
                  modifier = Modifier.size(22.dp),
                )
              }
            }
          }

          Surface(
            shape = RoundedCornerShape(50),
            color = matchColor.copy(alpha = 0.12f),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Box(
                modifier = Modifier
                  .size(7.dp)
                  .background(matchColor, CircleShape),
              )
              Text(
                text = matchMessage,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = matchColor,
                maxLines = 1,
              )
            }
          }
        }
      }

      // Quick Online Peers Strip
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
          text = stringResource(R.string.dialer_online_users_label),
          style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
          color = TextSecondary,
        )
        if (callablePeers.isEmpty()) {
          Text(
            text = stringResource(R.string.dialer_no_other_users),
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            modifier = Modifier.padding(vertical = 4.dp),
          )
        } else {
          LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 1.dp),
          ) {
            items(callablePeers, key = { it.id }) { peer ->
              val isSelected = parsedNumber == peer.number
              val dotColor = when {
                peer.inCall -> AlertRed
                peer.status == MemberStatus.TALKING -> ReceiveBlue
                peer.status == MemberStatus.RECONNECTING -> WarningYellow
                else -> SignalGreen
              }
              Surface(
                modifier = Modifier
                  .heightIn(min = 48.dp)
                  .testTag("dialer_quick_chip_${peer.number}")
                  .clickable {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    dialedText = peer.number.toString()
                  },
                shape = RoundedCornerShape(12.dp),
                color = if (isSelected) SignalGreenDim else CarbonHigh.copy(alpha = 0.85f),
                border = BorderStroke(
                  1.dp,
                  if (isSelected) SignalGreenGlow else BevelLine,
                ),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  Box(
                    modifier = Modifier
                      .size(7.dp)
                      .background(dotColor, CircleShape),
                  )
                  Text(
                    text = peer.number.toString(),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = if (isSelected) SignalGreenGlow else TextPrimary,
                  )
                }
              }
            }
          }
        }
      }

      // Standard Phone Keypad (LTR grid for muscle memory)
      CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        val rows = listOf(
          listOf("1", "2", "3"),
          listOf("4", "5", "6"),
          listOf("7", "8", "9"),
        )
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          rows.forEach { row ->
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              row.forEach { digit ->
                DialerDigitKey(
                  label = digit,
                  modifier = Modifier
                    .weight(1f)
                    .testTag("dialer_key_$digit"),
                  onClick = {
                    if (dialedText.length < 6) {
                      haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                      dialedText += digit
                    }
                  },
                )
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Surface(
              onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                dialedText = ""
              },
              modifier = Modifier
                .weight(1f)
                .height(58.dp)
                .testTag("dialer_clear_button"),
              shape = RoundedCornerShape(16.dp),
              color = if (dialedText.isNotEmpty()) AlertRedDeep.copy(alpha = 0.7f) else CarbonSurface,
              border = BorderStroke(
                1.dp,
                if (dialedText.isNotEmpty()) AlertRed.copy(alpha = 0.45f) else BevelLine,
              ),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Text(
                  text = stringResource(R.string.dialer_clear),
                  style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                  color = if (dialedText.isNotEmpty()) AlertRed else TextMuted,
                )
              }
            }

            DialerDigitKey(
              label = "0",
              modifier = Modifier
                .weight(1f)
                .testTag("dialer_key_0"),
              onClick = {
                if (dialedText.length < 6) {
                  haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                  dialedText += "0"
                }
              },
            )

            Surface(
              onClick = {
                if (dialedText.isNotEmpty()) {
                  haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                  dialedText = dialedText.dropLast(1)
                }
              },
              modifier = Modifier
                .weight(1f)
                .height(58.dp)
                .testTag("dialer_key_back"),
              shape = RoundedCornerShape(16.dp),
              color = CarbonSurface,
              border = BorderStroke(1.dp, BevelLine),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.AutoMirrored.Rounded.Backspace,
                  contentDescription = stringResource(R.string.dialer_backspace),
                  tint = if (dialedText.isNotEmpty()) TextPrimary else TextMuted,
                  modifier = Modifier.size(22.dp),
                )
              }
            }
          }
        }
      }

      Spacer(modifier = Modifier.height(2.dp))

      // Primary Call Button
      Button(
        onClick = {
          val num = parsedNumber ?: return@Button
          haptics.performHapticFeedback(HapticFeedbackType.LongPress)
          onCallNumber(num)
          onDismiss()
        },
        enabled = isCallAllowed,
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(min = 56.dp)
          .testTag("dialer_call_button"),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
          containerColor = SignalGreen,
          contentColor = CarbonBg,
          disabledContainerColor = CarbonHigh,
          disabledContentColor = TextMuted,
        ),
      ) {
        Icon(
          imageVector = Icons.Rounded.Call,
          contentDescription = null,
          modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = if (parsedNumber != null && parsedNumber > 0) {
            stringResource(R.string.dialer_call_button_number, dialedText)
          } else {
            stringResource(R.string.dialer_call_button)
          },
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
        )
      }
    }
  }
}

@Composable
private fun DialerDigitKey(
  label: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    onClick = onClick,
    modifier = modifier.height(58.dp),
    shape = RoundedCornerShape(16.dp),
    color = CarbonHigh.copy(alpha = 0.92f),
    border = BorderStroke(1.dp, BevelLine),
  ) {
    Box(contentAlignment = Alignment.Center) {
      Text(
        text = label,
        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
        color = TextPrimary,
      )
    }
  }
}
