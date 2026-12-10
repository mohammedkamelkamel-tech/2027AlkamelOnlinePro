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
import ye.alkamel.cardsender.ui.components.SimSelectorBar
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
    var fromSim by rememberSaveable { mutableIntStateOf(1) }
    var toSim by rememberSaveable { mutableIntStateOf(1) }
    var fromCat by rememberSaveable { mutableIntStateOf(-1) }
    var toCat by rememberSaveable { mutableIntStateOf(-1) }
    var cardsRaw by rememberSaveable { mutableStateOf("") }
    var showConfirmMove by remember { mutableStateOf(false) }

    val fromCategories = remember(fromSim, refreshKey) { CardStore.categories(context, fromSim) }
    val toCategories = remember(toSim, refreshKey) { CardStore.categories(context, toSim) }
    val activeFromCat = if (fromCat in fromCategories) fromCat else fromCategories.firstOrNull() ?: -1
    val activeToCat = if (toCat in toCategories) toCat else toCategories.lastOrNull() ?: -1

    val sourceCards = remember(activeFromCat, fromSim, refreshKey) {
        if (activeFromCat > 0) CardStore.cards(context, activeFromCat, fromSim) else emptyList()
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = "نقل الكروت وتصحيح الفئة",
            subtitle = "نقل ذري آمن بين الفئات أو بين ${ArabicTextFormat.simLabel(1)} و ${ArabicTextFormat.simLabel(2)}",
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
            if (fromCategories.isEmpty() || toCategories.isEmpty()) {
                item {
                    AlKamelEmptyState(
                        icon = AlKamelIcons.MoveCards,
                        title = "لا توجد فئات كافية للنقل",
                        description = "تأكد من وجود فئات مهيأة في الشريحة المصدر والشريحة الهدف."
                    )
                }
            } else {
                item {
                    AlKamelCard {
                        SectionHeader(title = "1. المصدر (من)")
                        SimSelectorBar(selectedSim = fromSim, onSelect = { fromSim = it })
                        Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                        AlKamelChoiceChipsRow(
                            items = fromCategories.map { amount ->
                                amount to "${ArabicTextFormat.number(amount)} ر.ي (${ArabicTextFormat.number(CardStore.count(context, amount, fromSim))})"
                            },
                            selected = activeFromCat,
                            onSelect = { fromCat = it }
                        )
                    }
                }

                item {
                    AlKamelCard {
                        SectionHeader(title = "2. الوجهة (إلى)")
                        SimSelectorBar(selectedSim = toSim, onSelect = { toSim = it })
                        Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                        AlKamelChoiceChipsRow(
                            items = toCategories.map { amount ->
                                amount to "${ArabicTextFormat.number(amount)} ر.ي (${ArabicTextFormat.number(CardStore.count(context, amount, toSim))})"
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
                        val sameTarget = fromSim == toSim && activeFromCat == activeToCat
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
                                text = "اختر فئة أو شريحة وجهة مختلفة عن المصدر.",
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
            message = "نقل الكروت المحددة من ${ArabicTextFormat.riyal(activeFromCat)} (${ArabicTextFormat.simLabel(fromSim)}) إلى ${ArabicTextFormat.riyal(activeToCat)} (${ArabicTextFormat.simLabel(toSim)})؟",
            confirmLabel = "تأكيد النقل",
            onConfirm = {
                val moved = CardStore.moveCardsBetween(
                    context = context,
                    fromAmount = activeFromCat,
                    toAmount = activeToCat,
                    raw = cardsRaw,
                    fromSim = fromSim,
                    toSim = toSim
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
