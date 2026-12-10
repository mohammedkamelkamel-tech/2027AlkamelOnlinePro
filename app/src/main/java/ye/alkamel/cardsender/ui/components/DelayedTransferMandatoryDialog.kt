package ye.alkamel.cardsender.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ye.alkamel.cardsender.DelayedTransferAlert
import ye.alkamel.cardsender.DelayedTransferManager
import ye.alkamel.cardsender.SimRouting
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelColors
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

/**
 * Mandatory blocking popup dialog mounted globally in AlKamelNavHost.
 *
 * Appears automatically on top of ANY screen whenever a delayed wallet notification
 * arrives for a subscriber who already received a manual card in «الحوالات المتأخرة».
 * Cannot be dismissed by tapping outside or pressing Back — forces an explicit operator
 * decision: «رفض إرسال كرت ثاني» or «سماح (حوالة جديدة منفصلة)».
 */
@Composable
fun DelayedTransferMandatoryDialogHost(
    onDataChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    val ledgerVersion by DelayedTransferManager.changes.collectAsStateWithLifecycle()
    val pendingAlerts = remember(ledgerVersion) {
        DelayedTransferManager.pendingAlerts(context)
    }
    val currentAlert = pendingAlerts.firstOrNull() ?: return

    DelayedTransferMandatoryDialog(
        alert = currentAlert,
        totalPendingCount = pendingAlerts.size,
        onReject = {
            val outcome = DelayedTransferManager.rejectAlert(context, currentAlert.id)
            Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
            onDataChanged()
        },
        onAllow = {
            val outcome = DelayedTransferManager.allowSecondCard(context, currentAlert.id)
            Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
            onDataChanged()
        }
    )
}

@Composable
fun DelayedTransferMandatoryDialog(
    alert: DelayedTransferAlert,
    totalPendingCount: Int,
    onReject: () -> Unit,
    onAllow: () -> Unit
) {
    val ext = AlKamelTheme.colors
    var confirmingAllow by remember(alert.id) { mutableStateOf(false) }
    val elapsedText = remember(alert.id, alert.delayMillis) {
        DelayedTransferManager.formatElapsedArabic(alert.delayMillis)
    }

    Dialog(
        onDismissRequest = { /* Mandatory decision — cannot be dismissed without choosing Reject or Allow */ },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp)
                .widthIn(max = 520.dp)
                .testTag("delayed_mandatory_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 10.dp,
            border = BorderStroke(1.5.dp, AlkamelColors.BrandRed.copy(alpha = 0.65f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                // Urgent Header Banner
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    AlkamelColors.BrandRed,
                                    AlkamelColors.BrandOrange
                                )
                            )
                        )
                        .padding(horizontal = 18.dp, vertical = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = AlKamelIcons.Warning,
                                contentDescription = "تحذير حوالة متأخرة",
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "إشعار حوالة متأخر!",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Black,
                                color = Color.White
                            )
                            Text(
                                text = "تم إيقاف الصرف التلقائي لمنع تكرار الكرت",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.92f)
                            )
                        }
                        if (totalPendingCount > 1) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color.Black.copy(alpha = 0.28f)
                            ) {
                                Text(
                                    text = "1 من ${ArabicTextFormat.number(totalPendingCount)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "وصل إشعار محفظة متأخر لنفس المشترك الذي تم صرف كرت له يدوياً مسبقاً. لم يتم إرسال أي كرت تلقائياً بانتظار قرارك:",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    // Structured Comparison Box
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = ext.surfaceElevated,
                        border = BorderStroke(1.dp, ext.cardBorder)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DetailRow(label = "رقم المشترك", value = ArabicTextFormat.ltr(alert.phone), highlight = true)
                            DetailRow(label = "مصدر الإشعار", value = "${alert.senderLabel} • ${SimRouting.label(alert.sim)}")
                            DetailRow(label = "مبلغ الإشعار المتأخر", value = ArabicTextFormat.riyal(alert.amount), highlight = true)
                            DetailRow(label = "وقت وصول الإشعار", value = ArabicTextFormat.ltr(DelayedTransferManager.formatTimestamp(alert.receivedAtMillis)))
                            DetailRow(label = "مدة التأخر بعد اليدوي", value = "بعد $elapsedText", accentColor = ext.brandOrange)

                            HorizontalDivider(color = ext.cardBorder)

                            DetailRow(
                                label = "الكرت المصروف يدوياً مسبقاً",
                                value = "${ArabicTextFormat.ltr(alert.manualCard)} (${ArabicTextFormat.riyal(alert.manualAmount)})",
                                accentColor = ext.brandBlue
                            )
                            DetailRow(
                                label = "وقت الصرف اليدوي السابق",
                                value = ArabicTextFormat.ltr(DelayedTransferManager.formatTimestamp(alert.manualDispatchedAtMillis))
                            )
                        }
                    }

                    if (alert.rawBody.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, ext.cardBorder)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "نص الإشعار المتأخر:",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = ext.textMuted
                                )
                                Text(
                                    text = alert.rawBody,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Decision Buttons
                    AlKamelDangerButton(
                        text = "رفض إرسال كرت ثاني",
                        icon = AlKamelIcons.Clear,
                        onClick = onReject,
                        modifier = Modifier.fillMaxWidth(),
                        tag = "delayed_popup_reject_btn"
                    )

                    if (!confirmingAllow) {
                        AlKamelOutlinedButton(
                            text = "سماح (حوالة جديدة منفصلة)",
                            icon = AlKamelIcons.Send,
                            onClick = { confirmingAllow = true },
                            modifier = Modifier.fillMaxWidth(),
                            tag = "delayed_popup_allow_btn"
                        )
                    } else {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = ext.warningContainer,
                            border = BorderStroke(1.dp, ext.warningStroke)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "تأكيد السماح: هل تحققت أن هذه حوالة جديدة منفصلة وليست إشعار الحوالة السابقة؟ سيتم سحب وإرسال كرت فئة ${ArabicTextFormat.riyal(alert.amount)} الآن.",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    AlKamelPrimaryButton(
                                        text = "تأكيد السماح والصرف",
                                        icon = AlKamelIcons.Success,
                                        onClick = onAllow,
                                        modifier = Modifier.weight(1f),
                                        tag = "delayed_popup_confirm_allow_btn"
                                    )
                                    AlKamelSecondaryButton(
                                        text = "تراجع",
                                        onClick = { confirmingAllow = false },
                                        tag = "delayed_popup_cancel_allow_btn"
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                }
            }
        }
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    highlight: Boolean = false,
    accentColor: Color? = null
) {
    val ext = AlKamelTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = ext.textMuted
        )
        Text(
            text = value,
            style = if (highlight) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall,
            fontWeight = if (highlight || accentColor != null) FontWeight.ExtraBold else FontWeight.SemiBold,
            color = accentColor ?: MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
