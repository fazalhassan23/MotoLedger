package com.personal.vehicleledger.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.ui.theme.LedgerTone

@Composable
fun PremiumCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
            shadowElevation = 0.5.dp,
            tonalElevation = 0.dp,
        ) {
            Column(content = content)
        }
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
            shadowElevation = 0.5.dp,
            tonalElevation = 0.dp,
        ) {
            Column(content = content)
        }
    }
}

@Composable
fun IconSquircle(
    icon: ImageVector,
    backgroundColor: Color,
    iconTint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
    iconSize: Dp = 19.dp,
    cornerRadius: Dp = 11.dp,
) {
    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(cornerRadius),
        color = backgroundColor,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(iconSize))
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    backgroundColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    textColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = backgroundColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = textColor,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun StatusPill(text: String, tone: LedgerTone, modifier: Modifier = Modifier) =
    StatusPill(text, tone.container, tone.content, modifier)

/** Shown wherever a screen needs a vehicle and there is none yet. */
@Composable
fun NoVehicleState(onAddVehicle: () -> Unit) {
    EmptyStateCard(
        title = "Add a vehicle first",
        message = "Fuel, costs, trips and reminders are kept separately for each vehicle.",
        actionLabel = "Add vehicle",
        onAction = onAddVehicle,
    )
}

@Composable
fun EmptyStateCard(
    title: String,
    message: String,
    actionLabel: String? = null,
    icon: ImageVector = Icons.Default.DirectionsCar,
    onAction: (() -> Unit)? = null,
) {
    PremiumCard {
        Column(
            modifier = Modifier.padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            IconSquircle(
                icon = icon,
                backgroundColor = MaterialTheme.colorScheme.secondaryContainer,
                iconTint = MaterialTheme.colorScheme.secondary,
                size = 44.dp,
                iconSize = 22.dp,
                cornerRadius = 13.dp,
            )
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(2.dp))
                PrimaryButton(
                    onClick = onAction,
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

fun humanizeFillKind(raw: String): String = when (raw.uppercase()) {
    "FULL" -> "Full"
    "PARTIAL" -> "Partial"
    "VIRTUAL" -> "By gauge"
    "UNKNOWN" -> "Unknown"
    else -> raw.lowercase().replaceFirstChar { it.uppercase() }
}

fun humanizeStatus(raw: String): String = when (raw.uppercase()) {
    "RECORDING" -> "Recording"
    "PAUSED" -> "Paused"
    "RECOVERABLE" -> "Interrupted"
    "SAVED" -> "Saved"
    "REVIEW" -> "Needs Review"
    "ACTIVE" -> "Active"
    "COMPLETED" -> "Completed"
    "UNRESOLVED" -> "Needs Info"
    "DUE" -> "Due"
    "URGENT" -> "Soon"
    "UPCOMING" -> "Upcoming"
    "NONE" -> "Scheduled"
    "DRAFT" -> "Draft"
    "ACTUAL" -> "Actual"
    else -> raw.lowercase().replaceFirstChar { it.uppercase() }
}
