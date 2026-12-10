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
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import ye.alkamel.cardsender.CardQueueProcessor
import ye.alkamel.cardsender.CardStore
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelChoiceChipsRow
import ye.alkamel.cardsender.ui.components.AlKamelConfirmDialog
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelOutlinedButton
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTextField
import ye.alkamel.cardsender.ui.components.AlKamelTopBar
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

@Composable
fun MoveCardsScreen(
    onBack: () -> Unit,
    onDataChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    var refreshKey by remember { mutableIntStateOf(0) }
    var fromCat by rememberSaveable { mutableIntStateOf(-1) }
    var toCat by rememberSaveable { mutableIntStateOf(-1) }
    var cardsRaw by rememberSaveable { mutableStateOf("") }
    var showConfirmMove by remember { mutableStateOf(false) }

    val categories = remember(refreshKey) { CardStore.categories(context) }
    val activeFromCat = if (fromCat in categories) fromCat else categories.firstOrNull() ?: -1
    val activeToCat = if (toCat in categories) toCat else categories.lastOrNull() ?: -1

    val sourceCards = remember(activeFromCat, refreshKey) {
        if (activeFromCat > 0) CardStore.cards(context, activeFromCat) else emptyList()
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = "نقل الكروت وتصحيح الفئة",
            subtitle = "نقل آمن للكرت من فئة إلى أخرى داخل المخزون",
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
            if (categories.size < 2) {
                item {
                    AlKamelEmptyState(
                        icon = AlKamelIcons.MoveCards,
                        title = "لا توجد فئات كافية للنقل",
                        description = "تأكد من وجود فئتين على الأقل لنقل الكروت بينهما."
                    )
                }
            } else {
                item {
                    AlKamelCard {
                        SectionHeader(title = "1. الفئة المصدر (من)")
                        AlKamelChoiceChipsRow(
                            items = categories.map { amount ->
                                amount to "${ArabicTextFormat.number(amount)} ر.ي (${ArabicTextFormat.number(CardStore.count(context, amount))})"
                            },
                            selected = activeFromCat,
                            onSelect = { fromCat = it }
                        )
                    }
                }

                item {
                    AlKamelCard {
                        SectionHeader(title = "2. الفئة الوجهة (إلى)")
                        AlKamelChoiceChipsRow(
                            items = categories.map { amount ->
                                amount to "${ArabicTextFormat.number(amount)} ر.ي (${ArabicTextFormat.number(CardStore.count(context, amount))})"
                            },
                            selected = activeToCat,
                            onSelect = { toCat = it }
                        )
                    }
                }

                item {
                    AlKamelCard {
                        Text(
                            text = "3. الكروت المراد نقلها (المتاح في المصدر: ${ArabicTextFormat.number(sourceCards.size)} كرت)",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
                        ) {
                            AlKamelOutlinedButton(
                                text = "تحديد أول 10",
                                modifier = Modifier.weight(1f),
                                enabled = sourceCards.isNotEmpty(),
                                onClick = { cardsRaw = sourceCards.take(10).joinToString("\n") }
                            )
                            AlKamelOutlinedButton(
                                text = "تحديد الكل (${sourceCards.size})",
                                modifier = Modifier.weight(1f),
                                enabled = sourceCards.isNotEmpty(),
                                onClick = { cardsRaw = sourceCards.joinToString("\n") }
                            )
                        }
                        Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                        AlKamelTextField(
                            value = cardsRaw,
                            onValueChange = { cardsRaw = it },
                            label = "أرقام الكروت المطلوب نقلها",
                            singleLine = false,
                            minLines = 5,
                            maxLines = 10,
                            forceLtrContent = true,
                            tag = "move_cards_input"
                        )
                        Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
                        val sameTarget = activeFromCat == activeToCat
                        AlKamelPrimaryButton(
                            text = "نقل الكروت الآن",
                            icon = AlKamelIcons.MoveCards,
                            enabled = !sameTarget && cardsRaw.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                            tag = "move_cards_confirm_btn",
                            onClick = { showConfirmMove = true }
                        )
                        if (sameTarget) {
                            Spacer(modifier = Modifier.height(AlKamelSpacing.xxs))
                            Text(
                                text = "اختر فئة وجهة مختلفة عن الفئة المصدر.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
        }
    }

    if (showConfirmMove) {
        AlKamelConfirmDialog(
            title = "تأكيد نقل الكروت",
            message = "نقل الكروت المحددة من ${ArabicTextFormat.riyal(activeFromCat)} إلى ${ArabicTextFormat.riyal(activeToCat)}؟",
            confirmLabel = "تأكيد النقل",
            onConfirm = {
                val moved = CardStore.moveCards(
                    context = context,
                    fromAmount = activeFromCat,
                    toAmount = activeToCat,
                    raw = cardsRaw
                )
                showConfirmMove = false
                if (moved > 0) {
                    cardsRaw = ""
                    refreshKey++
                    CardQueueProcessor.process(context)
                    onDataChanged()
                    Toast.makeText(context, "تم نقل $moved كرت بنجاح", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(context, "لم يُنقل أي كرت (تأكد من وجود الأرقام في المصدر وعدم تكرارها في الوجهة)", Toast.LENGTH_LONG).show()
                }
            },
            onDismiss = { showConfirmMove = false }
        )
    }
}
