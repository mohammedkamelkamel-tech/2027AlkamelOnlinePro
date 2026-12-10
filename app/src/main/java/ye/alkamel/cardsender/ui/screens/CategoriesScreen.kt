package ye.alkamel.cardsender.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelListItem
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTextField
import ye.alkamel.cardsender.ui.components.AlKamelTopBar
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

@Composable
fun CategoriesScreen(
    onBack: () -> Unit,
    onDataChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    var refreshKey by remember { mutableIntStateOf(0) }
    var newAmountText by rememberSaveable { mutableStateOf("") }

    val categories = remember(refreshKey) { CardStore.categories(context) }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = "إدارة فئات الكروت",
            subtitle = "إضافة وإدارة فئات الكروت المتوفرة في المخزون",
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
                    Text(
                        text = "إضافة فئة جديدة",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                    AlKamelTextField(
                        value = newAmountText,
                        onValueChange = { newAmountText = it.filter(Char::isDigit) },
                        label = "قيمة الفئة بالريال",
                        placeholder = "مثال: 300 أو 1000",
                        leadingIcon = AlKamelIcons.Categories,
                        forceLtrContent = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        tag = "categories_new_amount_input"
                    )
                    Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
                    AlKamelPrimaryButton(
                        text = "إضافة الفئة",
                        icon = AlKamelIcons.AddCard,
                        modifier = Modifier.fillMaxWidth(),
                        tag = "categories_add_btn",
                        onClick = {
                            val amount = newAmountText.toIntOrNull() ?: 0
                            if (amount <= 0) {
                                Toast.makeText(context, "أدخل قيمة صحيحة أكبر من صفر", Toast.LENGTH_SHORT).show()
                            } else {
                                val added = CardStore.addCategory(context, amount)
                                if (added) {
                                    newAmountText = ""
                                    refreshKey++
                                    onDataChanged()
                                    Toast.makeText(context, "تمت إضافة فئة $amount ريال", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "هذه الفئة موجودة مسبقاً", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    )
                }
            }

            item { SectionHeader(title = "الفئات المسجلة (${ArabicTextFormat.number(categories.size)})") }

            if (categories.isEmpty()) {
                item {
                    AlKamelEmptyState(
                        icon = AlKamelIcons.Categories,
                        title = "لا توجد فئات مسجلة",
                        description = "أضف فئة جديدة باستخدام النموذج أعلاه."
                    )
                }
            } else {
                items(categories, key = { "cat_$it" }) { amount ->
                    val count = CardStore.count(context, amount)
                    val threshold = StockNotification.getThreshold(context, amount)
                    val isLow = threshold > 0 && count <= threshold
                    AlKamelListItem(
                        title = "فئة ${ArabicTextFormat.riyal(amount)}",
                        subtitle = "حد التنبيه: ${ArabicTextFormat.number(threshold)}",
                        leadingIcon = AlKamelIcons.Card,
                        trailingBadgeLabel = "${ArabicTextFormat.number(count)} كرت",
                        trailingBadgeTone = when {
                            isLow -> BadgeTone.DANGER
                            count > 0 -> BadgeTone.SUCCESS
                            else -> BadgeTone.WARNING
                        }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
        }
    }
}
