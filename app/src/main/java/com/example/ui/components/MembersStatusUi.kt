package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.network.MemberStatus
import com.example.network.RoomMember
import com.example.ui.theme.AlertRed
import com.example.ui.theme.BevelLine
import com.example.ui.theme.CarbonElevated
import com.example.ui.theme.CarbonHigh
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ReceiveBlue
import com.example.ui.theme.ReceiveCyan
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TransmitAmber
import com.example.ui.theme.WarningYellow

@Composable
fun MemberStatusStrip(
  members: List<RoomMember>,
  selfClientId: Int,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  if (members.isEmpty()) return

  val cdOpen = stringResource(R.string.cd_open_members)

  val uniqueMembers = remember(members) { members.distinctBy { it.id } }

  LazyRow(
    modifier = modifier
      .fillMaxWidth()
      .testTag("member_status_strip")
      .semantics { contentDescription = cdOpen },
    contentPadding = PaddingValues(horizontal = 2.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    items(uniqueMembers, key = { it.id }) { member ->
      val isSelf = member.id == selfClientId
      val statusColor by animateColorAsState(
        targetValue = memberStatusColor(member.status, isSelf),
        label = "chipStatusColor",
      )
      val shouldPulse = member.status == MemberStatus.TALKING || member.status == MemberStatus.RECONNECTING
      val pulse = rememberStatusPulse(active = shouldPulse, fast = member.status == MemberStatus.TALKING)

      Surface(
        modifier = Modifier
          .heightIn(min = 48.dp)
          .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (member.status == MemberStatus.TALKING) {
          statusColor.copy(alpha = 0.14f)
        } else {
          CarbonSurface.copy(alpha = 0.9f)
        },
        border = BorderStroke(
          1.dp,
          if (member.status == MemberStatus.TALKING) statusColor.copy(alpha = 0.65f) else BevelLine,
        ),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
          Box(
            modifier = Modifier
              .size(8.dp)
              .alpha(pulse)
              .background(statusColor, CircleShape)
          )
          Text(
            text = if (isSelf) {
              "${member.label} (${stringResource(R.string.members_you_tag)})"
            } else {
              member.label
            },
            style = MaterialTheme.typography.labelMedium.copy(
              fontWeight = if (isSelf || member.status == MemberStatus.TALKING) {
                FontWeight.Bold
              } else {
                FontWeight.Medium
              },
            ),
            color = if (member.status == MemberStatus.OFFLINE) TextMuted else TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
  }
}

@Composable
fun MemberStatusCardList(
  members: List<RoomMember>,
  selfClientId: Int,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier
      .fillMaxWidth()
      .testTag("members_list_card"),
    shape = RoundedCornerShape(18.dp),
    color = CarbonSurface.copy(alpha = 0.95f),
    border = BorderStroke(1.dp, BevelLine),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.People,
          contentDescription = null,
          tint = ReceiveCyan,
          modifier = Modifier.size(18.dp),
        )
        Text(
          text = stringResource(R.string.members_title),
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = TextPrimary,
        )
      }

      if (members.isEmpty()) {
        Text(
          text = stringResource(R.string.members_empty),
          style = MaterialTheme.typography.bodySmall,
          color = TextMuted,
          modifier = Modifier.padding(vertical = 8.dp),
        )
      } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          members.distinctBy { it.id }.forEach { member ->
            MemberStatusRow(
              member = member,
              isSelf = member.id == selfClientId,
              onCallClick = null,
            )
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MembersBottomSheet(
  members: List<RoomMember>,
  selfClientId: Int,
  onlineCount: Int,
  onCallMember: (RoomMember) -> Unit = {},
  canInitiateCall: Boolean = true,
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
        .padding(horizontal = 20.dp)
        .padding(bottom = 28.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.People,
            contentDescription = null,
            tint = SignalGreen,
            modifier = Modifier.size(22.dp),
          )
          Text(
            text = stringResource(R.string.members_title),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = TextPrimary,
          )
        }

        Surface(
          shape = RoundedCornerShape(50),
          color = SignalGreen.copy(alpha = 0.14f),
          border = BorderStroke(1.dp, SignalGreen.copy(alpha = 0.45f)),
        ) {
          Text(
            text = stringResource(R.string.online_count_format, onlineCount),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = SignalGreen,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
          )
        }
      }

      if (members.isEmpty()) {
        Text(
          text = stringResource(R.string.members_empty),
          style = MaterialTheme.typography.bodyMedium,
          color = TextSecondary,
          modifier = Modifier.padding(vertical = 16.dp),
        )
      } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          members.distinctBy { it.id }.forEach { member ->
            val callable = canInitiateCall &&
              member.id != selfClientId &&
              (member.status == MemberStatus.ONLINE || member.status == MemberStatus.TALKING) &&
              !member.inCall
            MemberStatusRow(
              member = member,
              isSelf = member.id == selfClientId,
              onCallClick = if (callable) {
                {
                  onCallMember(member)
                  onDismiss()
                }
              } else {
                null
              },
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(4.dp))
    }
  }
}

@Composable
private fun MemberStatusRow(
  member: RoomMember,
  isSelf: Boolean,
  onCallClick: (() -> Unit)? = null,
) {
  val statusColor by animateColorAsState(
    targetValue = memberStatusColor(member.status, isSelf),
    label = "rowStatusColor",
  )
  val pulse = rememberStatusPulse(
    active = member.status == MemberStatus.TALKING || member.status == MemberStatus.IN_CALL || member.status == MemberStatus.RECONNECTING,
    fast = member.status == MemberStatus.TALKING || member.status == MemberStatus.IN_CALL,
  )
  val statusLabel = stringResource(
    when (member.status) {
      MemberStatus.TALKING -> R.string.member_status_talking
      MemberStatus.IN_CALL -> R.string.member_status_in_call
      MemberStatus.ONLINE -> R.string.member_status_online
      MemberStatus.RECONNECTING -> R.string.member_status_reconnecting
      MemberStatus.OFFLINE -> R.string.member_status_offline
    }
  )

  val icon = when (member.status) {
    MemberStatus.TALKING -> Icons.Rounded.GraphicEq
    MemberStatus.IN_CALL -> Icons.Rounded.Call
    MemberStatus.ONLINE -> Icons.Rounded.Person
    MemberStatus.RECONNECTING -> Icons.Rounded.Sync
    MemberStatus.OFFLINE -> Icons.Rounded.WifiOff
  }

  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(14.dp),
    color = if (member.status == MemberStatus.TALKING || member.status == MemberStatus.IN_CALL) {
      statusColor.copy(alpha = 0.12f)
    } else {
      CarbonHigh.copy(alpha = 0.65f)
    },
    border = BorderStroke(
      1.dp,
      if (member.status == MemberStatus.TALKING || member.status == MemberStatus.IN_CALL) statusColor.copy(alpha = 0.5f) else BevelLine,
    ),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(start = 12.dp, end = if (onCallClick != null) 4.dp else 12.dp, top = 8.dp, bottom = 8.dp),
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
            .background(statusColor.copy(alpha = 0.16f), CircleShape),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = icon,
            contentDescription = null,
            tint = statusColor,
            modifier = Modifier
              .size(18.dp)
              .alpha(pulse),
          )
        }
        Text(
          text = if (isSelf) {
            "${member.label} (${stringResource(R.string.members_you_tag)})"
          } else {
            member.label
          },
          style = MaterialTheme.typography.bodyMedium.copy(
            fontWeight = if (isSelf || member.status == MemberStatus.TALKING || member.status == MemberStatus.IN_CALL) {
              FontWeight.Bold
            } else {
              FontWeight.Medium
            },
          ),
          color = if (member.status == MemberStatus.OFFLINE) TextSecondary else TextPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Spacer(modifier = Modifier.width(6.dp))

      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Surface(
          shape = RoundedCornerShape(50),
          color = statusColor.copy(alpha = 0.14f),
          border = BorderStroke(1.dp, statusColor.copy(alpha = 0.42f)),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Box(
              modifier = Modifier
                .size(7.dp)
                .alpha(pulse)
                .background(statusColor, CircleShape)
            )
            Text(
              text = statusLabel,
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
              color = statusColor,
              maxLines = 1,
            )
          }
        }

        if (onCallClick != null) {
          IconButton(
            onClick = onCallClick,
            modifier = Modifier.testTag("call_member_${member.number}"),
          ) {
            Box(
              modifier = Modifier
                .size(34.dp)
                .background(SignalGreen.copy(alpha = 0.18f), CircleShape),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector = Icons.Rounded.Call,
                contentDescription = stringResource(R.string.cd_direct_call),
                tint = SignalGreen,
                modifier = Modifier.size(18.dp),
              )
            }
          }
        }
      }
    }
  }
}

private fun memberStatusColor(status: MemberStatus, isSelf: Boolean): Color {
  return when (status) {
    MemberStatus.TALKING -> if (isSelf) SignalGreen else ReceiveBlue
    MemberStatus.IN_CALL -> ReceiveBlue
    MemberStatus.ONLINE -> SignalGreen
    MemberStatus.RECONNECTING -> WarningYellow
    MemberStatus.OFFLINE -> AlertRed
  }
}

@Composable
private fun rememberStatusPulse(active: Boolean, fast: Boolean): Float {
  if (!active) return 1f
  val inf = rememberInfiniteTransition(label = "memberStatusPulse")
  val value by inf.animateFloat(
    initialValue = 1f,
    targetValue = 0.35f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = if (fast) 420 else 800),
      repeatMode = RepeatMode.Reverse,
    ),
    label = "memberStatusAlpha",
  )
  return value
}
