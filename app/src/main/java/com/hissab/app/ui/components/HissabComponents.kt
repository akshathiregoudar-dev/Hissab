package com.hissab.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hissab.app.data.ExpenseCategory
import com.hissab.app.ui.theme.HissabTheme

fun ExpenseCategory.icon(): ImageVector = when (this) {
    ExpenseCategory.FOOD -> Icons.Rounded.Restaurant
    ExpenseCategory.FUEL -> Icons.Rounded.LocalGasStation
    ExpenseCategory.STAY -> Icons.Rounded.Hotel
}

/**
 * Reusable card that renders a vivid, animated glowing orange halo on pending debts/items
 * across ALL Android versions (API 26+) while guaranteeing ultra-high-contrast text
 * in both Day and Night themes.
 */
@Composable
fun GlowingStatusCard(
    isGlowing: Boolean,
    isSettledStyle: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val extras = HissabTheme.extras
    val corner = 16.dp

    val pulse = if (isGlowing) {
        val transition = rememberInfiniteTransition(label = "orangeGlow")
        val anim by transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "glowAlpha"
        )
        anim
    } else {
        0f
    }

    val containerColor = when {
        isGlowing -> extras.glowCardBg
        isSettledStyle -> extras.settledCardBg
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }

    val borderStroke = when {
        isGlowing -> BorderStroke(2.dp, extras.glowCardBorder.copy(alpha = (0.75f + pulse * 0.25f).coerceAtMost(1f)))
        isSettledStyle -> BorderStroke(1.2.dp, extras.settledCardBorder)
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    val glowModifier = if (isGlowing) {
        Modifier.drawBehind {
            val r = corner.toPx()
            val haloColor = extras.glowCardHalo
            // Outer soft glow rings (works identically on API 26+ including Samsung/Xiaomi)
            drawRoundRect(
                color = haloColor.copy(alpha = 0.14f * pulse),
                topLeft = Offset(-6.dp.toPx(), -6.dp.toPx()),
                size = Size(size.width + 12.dp.toPx(), size.height + 12.dp.toPx()),
                cornerRadius = CornerRadius(r + 6.dp.toPx(), r + 6.dp.toPx()),
                style = Stroke(width = 10.dp.toPx())
            )
            drawRoundRect(
                color = haloColor.copy(alpha = 0.32f * pulse),
                topLeft = Offset(-2.dp.toPx(), -2.dp.toPx()),
                size = Size(size.width + 4.dp.toPx(), size.height + 4.dp.toPx()),
                cornerRadius = CornerRadius(r + 2.dp.toPx(), r + 2.dp.toPx()),
                style = Stroke(width = 4.dp.toPx())
            )
        }
    } else {
        Modifier
    }

    val clickModifier = if (onClick != null) {
        Modifier.clickable(onClick = onClick)
    } else {
        Modifier
    }

    val contentColor = when {
        isGlowing -> extras.glowCardTitle
        isSettledStyle -> extras.settledCardTitle
        else -> MaterialTheme.colorScheme.onSurface
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(glowModifier)
            .clip(RoundedCornerShape(corner))
            .then(clickModifier),
        shape = RoundedCornerShape(corner),
        color = containerColor,
        contentColor = contentColor,
        border = borderStroke,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            content = content
        )
    }
}

@Composable
fun CategoryIconBadge(
    category: ExpenseCategory,
    isGlowing: Boolean,
    isSettledStyle: Boolean = false
) {
    val extras = HissabTheme.extras
    val bg = when {
        isGlowing -> extras.glowBadgeBg
        isSettledStyle -> extras.settledBadgeBg
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val fg = when {
        isGlowing -> extras.glowBadgeText
        isSettledStyle -> extras.settledBadgeText
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }
    Box(
        modifier = Modifier
            .size(42.dp)
            .background(bg, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = category.icon(),
            contentDescription = category.label,
            tint = fg,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
fun HighContrastBadge(
    text: String,
    bgColor: Color,
    textColor: Color,
    icon: ImageVector? = null
) {
    Row(
        modifier = Modifier
            .background(bgColor, RoundedCornerShape(20.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = textColor,
                modifier = Modifier.size(13.dp)
            )
        }
        Text(
            text = text,
            color = textColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun readableTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = MaterialTheme.colorScheme.onSurface,
    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
    focusedLabelColor = MaterialTheme.colorScheme.primary,
    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
    cursorColor = MaterialTheme.colorScheme.primary,
    focusedLeadingIconColor = MaterialTheme.colorScheme.primary,
    unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    focusedTrailingIconColor = MaterialTheme.colorScheme.primary,
    unfocusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
    unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
    focusedContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedContainerColor = MaterialTheme.colorScheme.surface
)
