package com.stoneofhope.stoneofhope.ui.subscription

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stoneofhope.stoneofhope.ui.theme.AppTheme

/** The ocean blue look of the account / subscription screens (iOS `SubscriptionStyle`); the app-wide colors are unchanged. */
data class SubscriptionColors(
    val page: Color,
    val card: Color,
    val accent: Color,
    val tint: Color,
    /** Text on an [accent] fill: the accent is light in dark mode. */
    val onAccent: Color,
    val text: Color,
    val secondary: Color,
    val outline: Color,
    val divider: Color,
    val danger: Color,
    val isDark: Boolean,
)

val subscriptionColors: SubscriptionColors
    @Composable get() {
        val c = AppTheme.colors
        val dark = c.surface0.luminance() < 0.5f
        return SubscriptionColors(
            page = if (dark) c.pageBackground else Color(0xFFF1F4F8),
            card = c.surface0, accent = c.blue100, tint = c.blue20,
            onAccent = if (dark) Color(0xFF121214) else Color.White,
            text = c.neutral100, secondary = c.neutral90, outline = c.neutral50, divider = c.neutral20,
            danger = c.red80, isDark = dark,
        )
    }

@Composable
fun SubscribeButton(text: String, enabled: Boolean, onClick: () -> Unit, tag: String) {
    val colors = subscriptionColors
    Button(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.accent, contentColor = colors.onAccent,
            disabledContainerColor = colors.accent.copy(alpha = 0.5f), disabledContentColor = colors.onAccent,
        ),
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(tag),
    ) { Text(text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
}
