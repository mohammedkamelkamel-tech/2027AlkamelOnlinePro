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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ye.alkamel.cardsender.CardStore
import ye.alkamel.cardsender.StockNotification
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTextField
import ye.alkamel.cardsender.ui.components.AlKamelTopBar
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.components.SimSelectorBar
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

@Composable
fun StockAlertsScreen(
    onBack: () -> Unit,
    onDataChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    var selectedSim by rememberSaveable { mutableIntStateOf(1) }
    val categories = remember(selectedSim) { CardStore.categories(context, selectedSim) }
    val thresholds = remember { mutableStateMapOf<Int, String>() }

    LaunchedEffect(selectedSim, categories) {
        thresholds.clear()
        categories.forEach { amount ->
            thresholds[amount] = StockNotification.getThreshold(context, amount, selectedSim).toString()
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = "تنبيهات انخفاض المخزون",
            subtitle = "إشعار فوري عند هبوط الرصيد إلى الحد المحدد أو أقل",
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
                SimSelectorBar(selectedSim = selectedSim, onSelect = { selectedSim = it })
            }

            if (categories.isEmpty()) {
                item {
                    AlKamelEmptyState(
                        icon = AlKamelIcons.StockAlert,
                        title = "لا توجد فئات مسجلة",
                        description = "أضف فئات كروت لتفعيل حدود التنبيه لها."
                    )
                }
            } else {
                items(categories, key = { "${selectedSim}_$it" }) { amount ->
                    val currentStock = CardStore.count(context, amount, selectedSim)
                    val draft = thresholds[amount].orEmpty()
                    val tVal = draft.toIntOrNull() ?: 0
                    val isLow = tVal > 0 && currentStock <= tVal

                    AlKamelCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("فئة ${ArabicTextFormat.riyal(amount)}", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "المتاح حالياً: ${ArabicTextFormat.number(currentStock)} كرت",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            AlKamelBadge(
                                label = when {
                                    tVal <= 0 -> "متوقف"
                                    isLow -> "تحت الحد"
                                    else -> "آمن"
                                },
                                tone = when {
                                    tVal <= 0 -> BadgeTone.NEUTRAL
                                    isLow -> BadgeTone.DANGER
                                    else -> BadgeTone.SUCCESS
                                }
                            )
                        }
                        Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                        AlKamelTextField(
                            value = draft,
                            onValueChange = { thresholds[amount] = it.filter(Char::isDigit) },
                            label = "حد التنبيه (0 لإيقاف تنبيه هذه الفئة)",
                            forceLtrContent = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            tag = "alert_threshold_$amount"
                        )
                    }
                }

                item {
                    AlKamelPrimaryButton(
                        text = "حفظ حدود التنبيه لـ ${ArabicTextFormat.simLabel(selectedSim)}",
                        icon = AlKamelIcons.Success,
                        modifier = Modifier.fillMaxWidth(),
                        tag = "alerts_save_btn",
                        onClick = {
                            categories.forEach { amount ->
                                val v = thresholds[amount]?.toIntOrNull() ?: 0
                                StockNotification.setThreshold(context, amount, v.coerceAtLeast(0), selectedSim)
                            }
                            onDataChanged()
                            Toast.makeText(context, "تم حفظ إعدادات تنبيهات ${ArabicTextFormat.simLabel(selectedSim)}", Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
        }
    }
}
