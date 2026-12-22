package com.example.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ui.theme.CarbonBg
import com.example.ui.theme.CarbonElevated
import com.example.ui.theme.CarbonHigh
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TransmitAmber
import kotlinx.coroutines.delay
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

private enum class CalcKeyType {
  DIGIT,
  FUNCTION,
  OPERATOR,
  EQUALS,
}

/**
 * Full-featured phone-style calculator cover screen.
 *
 * Behaves 100% like a standard calculator for every expression.
 * Entering `85×85` and pressing `=` unlocks the main passcode screen.
 *
 * If fingerprint login was previously enrolled, triggers the system biometric prompt
 * automatically (without displaying any fingerprint label, icon, or hint on screen) so
 * authorized users bypass both the calculator and manual passcode seamlessly.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CalculatorScreen(
  biometricLoginAvailable: Boolean,
  isAuthenticating: Boolean,
  onUnlockToLogin: () -> Unit,
  onSilentBiometricTrigger: () -> Unit,
) {
  val haptics = LocalHapticFeedback.current
  var expression by remember { mutableStateOf("") }
  var preview by remember { mutableStateOf("") }
  var hasError by remember { mutableStateOf(false) }
  var autoPrompted by remember { mutableStateOf(false) }

  val lifecycleOwner = LocalLifecycleOwner.current

  // Silently fire system biometric prompt once on launch when already enrolled (no UI hint shown)
  LaunchedEffect(biometricLoginAvailable) {
    if (biometricLoginAvailable && !autoPrompted && !isAuthenticating) {
      autoPrompted = true
      var waitedMs = 0L
      while (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && waitedMs < 1500L) {
        delay(80L)
        waitedMs += 80L
      }
      delay(120L)
      if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
        onSilentBiometricTrigger()
      }
    }
  }

  fun refreshPreview(expr: String) {
    preview = if (expr.isNotEmpty() && expr.any { it in OPS_CHAR_ARRAY }) {
      evaluateExpression(expr)?.let(::formatCalcNumber).orEmpty()
    } else {
      ""
    }
  }

  fun onDigit(d: String) {
    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    if (hasError) {
      expression = d
      hasError = false
    } else {
      if (d == ".") {
        val currentToken = expression.split(*OPS_CHAR_ARRAY).lastOrNull().orEmpty()
        if (currentToken.contains('.')) return
        expression = if (currentToken.isEmpty()) "${expression}0." else "$expression."
      } else {
        if (expression == "0") {
          expression = d
        } else if (expression.length < 28) {
          expression += d
        }
      }
    }
    refreshPreview(expression)
  }

  fun onOperator(op: String) {
    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    if (hasError) {
      expression = ""
      hasError = false
      preview = ""
      return
    }
    if (expression.isEmpty()) {
      if (op == "−") {
        expression = "−"
      }
      return
    }
    val last = expression.last().toString()
    expression = if (last in OPS) {
      expression.dropLast(1) + op
    } else {
      expression + op
    }
    refreshPreview(expression)
  }

  fun onClear() {
    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    expression = ""
    preview = ""
    hasError = false
  }

  fun onBackspace() {
    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    if (hasError) {
      expression = ""
      preview = ""
      hasError = false
      return
    }
    if (expression.isNotEmpty()) {
      expression = expression.dropLast(1)
      refreshPreview(expression)
    }
  }

  fun onPercent() {
    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    if (expression.isEmpty() || hasError) return
    val evaluated = evaluateExpression(expression) ?: return
    val divided = evaluated.divide(BigDecimal(100), MathContext.DECIMAL64)
    expression = formatCalcNumber(divided)
    preview = ""
  }

  fun onToggleSign() {
    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    if (expression.isEmpty() || hasError) return
    val evaluated = evaluateExpression(expression) ?: return
    expression = formatCalcNumber(evaluated.negate())
    preview = ""
  }

  fun onEquals() {
    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    val normalized = expression
      .replace(" ", "")
      .replace('×', '*')
      .replace('x', '*')
      .replace('X', '*')
      .replace('−', '-')

    // Secret calculator gate: 85*85 followed by "="
    if (normalized == UNLOCK_EXPRESSION) {
      expression = ""
      preview = ""
      hasError = false
      onUnlockToLogin()
      return
    }

    if (expression.isEmpty() || hasError) return
    val result = evaluateExpression(expression)
    if (result == null) {
      hasError = true
      preview = ""
    } else {
      expression = formatCalcNumber(result)
      preview = ""
    }
  }

  val displayValue = when {
    hasError -> "خطا"
    expression.isEmpty() -> "0"
    else -> expression
  }
  val displayFontSize = when {
    displayValue.length <= 7 -> 56.sp
    displayValue.length <= 10 -> 44.sp
    displayValue.length <= 14 -> 34.sp
    else -> 26.sp
  }

  CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(CarbonBg)
        .systemBarsPadding(),
      contentAlignment = Alignment.BottomCenter,
    ) {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .widthIn(max = 460.dp)
          .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.Bottom,
      ) {
        // Clean phone-style calculator display (long-press silently retries biometric if enrolled)
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f)
            .combinedClickable(
              onClick = {},
              onLongClick = {
                if (biometricLoginAvailable && !isAuthenticating) {
                  onSilentBiometricTrigger()
                }
              },
            )
            .padding(horizontal = 8.dp, vertical = 20.dp),
          verticalArrangement = Arrangement.Bottom,
          horizontalAlignment = Alignment.End,
        ) {
          Text(
            text = displayValue,
            style = MaterialTheme.typography.displayLarge.copy(
              fontFamily = JetBrainsMonoFontFamily,
              fontSize = displayFontSize,
              fontWeight = FontWeight.Medium,
              lineHeight = displayFontSize * 1.15f,
            ),
            color = if (hasError) Color(0xFFFF6B6B) else TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.StartEllipsis,
            textAlign = TextAlign.End,
            modifier = Modifier
              .fillMaxWidth()
              .testTag("calculator_display"),
          )

          Spacer(modifier = Modifier.height(10.dp))

          Text(
            text = preview,
            style = MaterialTheme.typography.headlineSmall.copy(
              fontFamily = JetBrainsMonoFontFamily,
              fontWeight = FontWeight.Normal,
            ),
            color = TextSecondary,
            maxLines = 1,
            textAlign = TextAlign.End,
            modifier = Modifier
              .fillMaxWidth()
              .height(34.dp),
          )
        }

        // Subtle divider matching native Android calculator feel
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(CarbonHigh.copy(alpha = 0.7f)),
        )

        Spacer(modifier = Modifier.height(16.dp))

        // 5x4 circular tactile keypad
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          CalcRow(
            listOf(
              CalcKeySpec("AC", CalcKeyType.FUNCTION, "calc_ac") { onClear() },
              CalcKeySpec("±", CalcKeyType.FUNCTION, "calc_sign") { onToggleSign() },
              CalcKeySpec("%", CalcKeyType.FUNCTION, "calc_percent") { onPercent() },
              CalcKeySpec("÷", CalcKeyType.OPERATOR, "calc_div") { onOperator("÷") },
            )
          )
          CalcRow(
            listOf(
              CalcKeySpec("7", CalcKeyType.DIGIT, "calc_7") { onDigit("7") },
              CalcKeySpec("8", CalcKeyType.DIGIT, "calc_8") { onDigit("8") },
              CalcKeySpec("9", CalcKeyType.DIGIT, "calc_9") { onDigit("9") },
              CalcKeySpec("×", CalcKeyType.OPERATOR, "calc_mul") { onOperator("×") },
            )
          )
          CalcRow(
            listOf(
              CalcKeySpec("4", CalcKeyType.DIGIT, "calc_4") { onDigit("4") },
              CalcKeySpec("5", CalcKeyType.DIGIT, "calc_5") { onDigit("5") },
              CalcKeySpec("6", CalcKeyType.DIGIT, "calc_6") { onDigit("6") },
              CalcKeySpec("−", CalcKeyType.OPERATOR, "calc_sub") { onOperator("−") },
            )
          )
          CalcRow(
            listOf(
              CalcKeySpec("1", CalcKeyType.DIGIT, "calc_1") { onDigit("1") },
              CalcKeySpec("2", CalcKeyType.DIGIT, "calc_2") { onDigit("2") },
              CalcKeySpec("3", CalcKeyType.DIGIT, "calc_3") { onDigit("3") },
              CalcKeySpec("+", CalcKeyType.OPERATOR, "calc_add") { onOperator("+") },
            )
          )
          CalcRow(
            listOf(
              CalcKeySpec("0", CalcKeyType.DIGIT, "calc_0") { onDigit("0") },
              CalcKeySpec(".", CalcKeyType.DIGIT, "calc_dot") { onDigit(".") },
              CalcKeySpec("DEL", CalcKeyType.DIGIT, "calc_del", isBackspace = true) { onBackspace() },
              CalcKeySpec("=", CalcKeyType.EQUALS, "calc_eq") { onEquals() },
            )
          )
        }

        Spacer(modifier = Modifier.height(8.dp))
      }
    }
  }
}

private data class CalcKeySpec(
  val label: String,
  val type: CalcKeyType,
  val testTag: String,
  val isBackspace: Boolean = false,
  val onClick: () -> Unit,
)

@Composable
private fun CalcRow(keys: List<CalcKeySpec>) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    keys.forEach { key ->
      val bgColor = when (key.type) {
        CalcKeyType.DIGIT -> CarbonSurface
        CalcKeyType.FUNCTION -> CarbonHigh
        CalcKeyType.OPERATOR -> CarbonElevated
        CalcKeyType.EQUALS -> TransmitAmber
      }
      val contentColor = when (key.type) {
        CalcKeyType.DIGIT -> TextPrimary
        CalcKeyType.FUNCTION -> TextPrimary
        CalcKeyType.OPERATOR -> TransmitAmber
        CalcKeyType.EQUALS -> CarbonBg
      }

      Surface(
        onClick = key.onClick,
        modifier = Modifier
          .weight(1f)
          .aspectRatio(1f)
          .clip(CircleShape)
          .testTag(key.testTag),
        shape = CircleShape,
        color = bgColor,
      ) {
        Box(contentAlignment = Alignment.Center) {
          if (key.isBackspace) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.Backspace,
              contentDescription = "حذف",
              tint = contentColor,
              modifier = Modifier.size(24.dp),
            )
          } else {
            Text(
              text = key.label,
              style = MaterialTheme.typography.headlineMedium.copy(
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = if (key.type == CalcKeyType.DIGIT) FontWeight.Normal else FontWeight.SemiBold,
                fontSize = if (key.label == "AC") 22.sp else 28.sp,
              ),
              color = contentColor,
            )
          }
        }
      }
    }
  }
}

private const val UNLOCK_EXPRESSION = "85*85"
private val OPS = setOf("+", "−", "×", "÷")
private val OPS_CHAR_ARRAY = charArrayOf('+', '−', '×', '÷')

private fun evaluateExpression(raw: String): BigDecimal? {
  val expr = raw.trim()
    .replace('×', '*')
    .replace('÷', '/')
    .replace('−', '-')
  if (expr.isEmpty()) return null

  val tokens = mutableListOf<String>()
  var i = 0
  while (i < expr.length) {
    val c = expr[i]
    val isUnaryMinus = c == '-' && (tokens.isEmpty() || tokens.last() in listOf("+", "-", "*", "/"))
    if (c.isDigit() || c == '.' || isUnaryMinus) {
      val sb = StringBuilder()
      if (isUnaryMinus) {
        sb.append('-')
        i++
      }
      while (i < expr.length && (expr[i].isDigit() || expr[i] == '.')) {
        sb.append(expr[i])
        i++
      }
      if (sb.toString() == "-" || sb.toString() == "." || sb.toString() == "-.") {
        return null
      }
      tokens.add(sb.toString())
    } else if (c == '+' || c == '-' || c == '*' || c == '/') {
      tokens.add(c.toString())
      i++
    } else {
      return null
    }
  }

  if (tokens.isEmpty()) return null
  if (tokens.last() in listOf("+", "-", "*", "/")) {
    tokens.removeAt(tokens.lastIndex)
  }
  if (tokens.isEmpty()) return null

  return try {
    // Pass 1: handle multiplication & division
    val mdTokens = mutableListOf<String>()
    var idx = 0
    while (idx < tokens.size) {
      val tok = tokens[idx]
      if (tok == "*" || tok == "/") {
        val leftStr = mdTokens.removeAt(mdTokens.lastIndex)
        val rightStr = tokens.getOrNull(idx + 1) ?: return null
        val left = BigDecimal(leftStr)
        val right = BigDecimal(rightStr)
        val res = if (tok == "*") {
          left.multiply(right, MathContext.DECIMAL64)
        } else {
          if (right.compareTo(BigDecimal.ZERO) == 0) return null
          left.divide(right, 10, RoundingMode.HALF_UP)
        }
        mdTokens.add(res.toPlainString())
        idx += 2
      } else {
        mdTokens.add(tok)
        idx++
      }
    }

    // Pass 2: handle addition & subtraction
    var total = BigDecimal(mdTokens[0])
    var p = 1
    while (p < mdTokens.size - 1) {
      val op = mdTokens[p]
      val right = BigDecimal(mdTokens[p + 1])
      total = when (op) {
        "+" -> total.add(right, MathContext.DECIMAL64)
        "-" -> total.subtract(right, MathContext.DECIMAL64)
        else -> return null
      }
      p += 2
    }
    total.stripTrailingZeros()
  } catch (_: Exception) {
    null
  }
}

private fun formatCalcNumber(value: BigDecimal): String {
  val stripped = value.stripTrailingZeros()
  if (stripped.compareTo(BigDecimal.ZERO) == 0) return "0"
  return stripped.toPlainString().take(18)
}
