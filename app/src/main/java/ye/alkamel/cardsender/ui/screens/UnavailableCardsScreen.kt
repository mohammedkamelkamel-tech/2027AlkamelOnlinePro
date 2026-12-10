package ye.alkamel.cardsender.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import ye.alkamel.cardsender.UnavailableCardManager
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelListItem
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTextField
import ye.alkamel.cardsender.ui.components.AlKamelTopBar
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.components.KpiStatCard
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

@Composable
fun UnavailableCardsScreen(
    onBack: () -> Unit,
    onDataChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    var refreshKey by remember { mutableIntStateOf(0) }
    var messageDraft by rememberSaveable { mutableStateOf(UnavailableCardManager.message(context)) }

    val enabled = remember(refreshKey) { UnavailableCardManager.isEnabled(context) }
    val sentCount = remember(refreshKey) { UnavailableCardManager.sentCount(context) }
    val pendingCount = remember(refreshKey) { UnavailableCardManager.pendingCount(context) }
    val history = remember(refreshKey) { UnavailableCardManager.history(context) }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = "الكروت غير المتوفرة",
            subtitle = "اعتذار تلقائي للمبالغ الأقل من 500 ريال",
            onBack = onBack
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(
                horizontal = AlKamelSpacing.screenHorizontal,
                vertical = AlKamelSpacing.sm
            ),
            verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
        ) {
            item {
                AlKamelCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("تفعيل إشعار عدم التوفر", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "عند وصول حوالة أقل من 500 ريال لفئة غير متوفرة في المخزون، تُرسل رسالة اعتذار مرة واحدة للعميل.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = enabled,
                            onCheckedChange = { checked ->
                                UnavailableCardManager.setEnabled(context, checked)
                                refreshKey++
                                onDataChanged()
                            },
                            modifier = Modifier.testTag("unavailable_toggle_switch")
                        )
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
                ) {
                    KpiStatCard(
                        title = "إشعارات مرسلة",
                        value = ArabicTextFormat.number(sentCount),
                        subtitle = "مرة واحدة لكل رقم",
                        icon = AlKamelIcons.Unavailable,
                        accentColor = ext.warning,
                        modifier = Modifier.weight(1f)
                    )
                    KpiStatCard(
                        title = "قيد الإرسال",
                        value = ArabicTextFormat.number(pendingCount),
                        subtitle = "بانتظار تأكيد SMS",
                        icon = AlKamelIcons.Queue,
                        accentColor = ext.info,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                AlKamelCard {
                    Text("نص رسالة الاعتذار", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                    AlKamelTextField(
                        value = messageDraft,
                        onValueChange = { messageDraft = it },
                        label = "نص الرسالة المرسلة للعميل",
                        singleLine = false,
                        minLines = 3,
                        maxLines = 5,
                        tag = "unavailable_message_input"
                    )
                    Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
                    AlKamelPrimaryButton(
                        text = "حفظ نص الاعتذار",
                        icon = AlKamelIcons.Success,
                        modifier = Modifier.fillMaxWidth(),
                        tag = "unavailable_save_btn",
                        onClick = {
                            val clean = messageDraft.trim()
                            if (clean.isEmpty()) {
                                Toast.makeText(context, "أدخل نص رسالة الاعتذار أولاً", Toast.LENGTH_SHORT).show()
                            } else {
                                UnavailableCardManager.setMessage(context, clean)
                                Toast.makeText(context, "تم حفظ رسالة عدم التوفر بنجاح", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                }
            }

            item { SectionHeader(title = "سجل الإشعارات المرسلة (${ArabicTextFormat.number(history.size)})") }

            if (history.isEmpty()) {
                item {
                    AlKamelEmptyState(
                        icon = AlKamelIcons.Unavailable,
                        title = "لا توجد إشعارات مسجلة بعد",
                        description = "سيظهر هنا كل إشعار اعتذار تم إرساله عند عدم توفر الفئة المطلوبة."
                    )
                }
            } else {
                itemsIndexed(history.take(80)) { _, row ->
                    AlKamelListItem(
                        title = "${ArabicTextFormat.riyal(row.amount)} • ${ArabicTextFormat.ltr(row.phone)}",
                        subtitle = "تم إرسال إشعار عدم توفر الفئة",
                        meta = "${ArabicTextFormat.ltr(row.time)} • ${ArabicTextFormat.simLabel(row.sim)}",
                        leadingIcon = AlKamelIcons.Unavailable,
                        accentColor = ext.warning,
                        trailingBadgeLabel = ArabicTextFormat.simLabel(row.sim),
                        trailingBadgeTone = if (row.sim == 2) BadgeTone.SIM2 else BadgeTone.SIM1
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
        }
    }
}
