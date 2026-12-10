package ye.alkamel.cardsender.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelRadius
import ye.alkamel.cardsender.ui.theme.AlKamelSizes
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme

enum class BadgeTone { SUCCESS, WARNING, DANGER, INFO, GOLD, SIM1, SIM2, NEUTRAL }

@Composable
fun AlKamelBadge(
    label: String,
    tone: BadgeTone,
    modifier: Modifier = Modifier,
    showDot: Boolean = true
) {
    val ext = AlKamelTheme.colors
    val (fg, bg, stroke) = when (tone) {
        BadgeTone.SUCCESS -> Triple(ext.success, ext.successContainer, ext.successStroke)
        BadgeTone.WARNING -> Triple(ext.warning, ext.warningContainer, ext.warningStroke)
        BadgeTone.DANGER -> Triple(ext.danger, ext.dangerContainer, ext.dangerStroke)
        BadgeTone.INFO -> Triple(ext.info, ext.infoContainer, ext.infoStroke)
        BadgeTone.GOLD -> Triple(ext.gold, ext.goldContainer, ext.gold.copy(alpha = if (ext.isDark) 0.28f else 0.45f))
        BadgeTone.SIM1 -> Triple(ext.sim1, ext.sim1Container, ext.sim1.copy(alpha = if (ext.isDark) 0.24f else 0.42f))
        BadgeTone.SIM2 -> Triple(ext.sim2, ext.sim2Container, ext.sim2.copy(alpha = if (ext.isDark) 0.24f else 0.42f))
        BadgeTone.NEUTRAL -> Triple(
            if (ext.isDark) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            if (ext.isDark) MaterialTheme.colorScheme.surfaceVariant else ext.recessedSurface,
            if (ext.isDark) ext.cardBorder else ext.cardBorderStrong
        )
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(AlKamelRadius.pill),
        color = bg,
        border = BorderStroke(1.dp, stroke)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showDot) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(fg)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = fg,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun AlKamelLoadingIndicator(
    message: String = "جارٍ التحميل…",
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AlKamelRadius.lg),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(AlKamelSizes.cardStroke, AlKamelTheme.colors.cardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AlKamelSpacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                strokeWidth = 2.5.dp,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(AlKamelSpacing.sm))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun AlKamelEmptyState(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AlKamelRadius.lg),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(AlKamelSizes.cardStroke, AlKamelTheme.colors.cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AlKamelSpacing.xl, vertical = AlKamelSpacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
        ) {
            Box(
                modifier = Modifier
                    .size(AlKamelSizes.iconBoxLarge)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(AlKamelSizes.iconLarge)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (!actionLabel.isNullOrBlank() && onAction != null) {
                Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                AlKamelSecondaryButton(text = actionLabel, onClick = onAction)
            }
        }
    }
}

@Composable
fun AlKamelErrorState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    retryLabel: String? = "إعادة المحاولة",
    onRetry: (() -> Unit)? = null
) {
    val ext = AlKamelTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AlKamelRadius.lg),
        color = ext.dangerContainer,
        border = BorderStroke(1.dp, ext.dangerStroke)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AlKamelSpacing.md),
            verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
            ) {
                Icon(
                    imageVector = AlKamelIcons.Error,
                    contentDescription = null,
                    tint = ext.danger,
                    modifier = Modifier.size(AlKamelSizes.iconMedium)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = ext.danger
                )
            }
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!retryLabel.isNullOrBlank() && onRetry != null) {
                Spacer(modifier = Modifier.height(AlKamelSpacing.xxs))
                AlKamelDangerButton(
                    text = retryLabel,
                    icon = AlKamelIcons.Refresh,
                    onClick = onRetry
                )
            }
        }
    }
}

@Composable
fun AlKamelInfoDialog(
    title: String,
    message: String,
    dismissLabel: String = "حسنًا",
    icon: ImageVector = AlKamelIcons.Info,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        icon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = { Text(text = title, style = MaterialTheme.typography.titleLarge) },
        text = { Text(text = message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            AlKamelPrimaryButton(text = dismissLabel, onClick = onDismiss)
        }
    )
}

@Composable
fun AlKamelConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    dismissLabel: String = "إلغاء",
    isDestructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        icon = {
            Icon(
                imageVector = if (isDestructive) AlKamelIcons.Warning else AlKamelIcons.Info,
                contentDescription = null,
                tint = if (isDestructive) AlKamelTheme.colors.danger else MaterialTheme.colorScheme.primary
            )
        },
        title = { Text(text = title, style = MaterialTheme.typography.titleLarge) },
        text = { Text(text = message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            if (isDestructive) {
                AlKamelDangerButton(text = confirmLabel, onClick = onConfirm, tag = "confirm_dialog_ok_btn")
            } else {
                AlKamelPrimaryButton(text = confirmLabel, onClick = onConfirm, tag = "confirm_dialog_ok_btn")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(dismissLabel, style = MaterialTheme.typography.labelLarge)
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlKamelBottomSheet(
    title: String,
    subtitle: String? = null,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = AlKamelRadius.xl, topEnd = AlKamelRadius.xl),
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle(color = AlKamelTheme.colors.cardBorderStrong) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AlKamelSpacing.lg)
                .padding(bottom = AlKamelSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(AlKamelSpacing.xxs))
            content()
        }
    }
}
