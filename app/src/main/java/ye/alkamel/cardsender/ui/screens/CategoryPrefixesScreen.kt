package ye.alkamel.cardsender.ui.screens

import android.content.Context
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
import ye.alkamel.cardsender.StorageConstants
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
fun CategoryPrefixesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var selectedSim by rememberSaveable { mutableIntStateOf(1) }
    val categories = remember(selectedSim) { CardStore.categories(context, selectedSim) }
    val drafts = remember { mutableStateMapOf<Int, String>() }

    fun prefsFor(sim: Int) = context.getSharedPreferences(
        if (sim == 2) StorageConstants.PREF_CATEGORY_PREFIXES_SIM2 else StorageConstants.PREF_CATEGORY_PREFIXES_SIM1,
        Context.MODE_PRIVATE
    )

    LaunchedEffect(selectedSim, categories) {
        drafts.clear()
        val prefs = prefsFor(selectedSim)
        categories.forEach { amount ->
            drafts[amount] = prefs.getString(amount.toString(), "").orEmpty()
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = "بادئات فئات الكروت",
            subtitle = "تمنع إضافة كروت فئة بالخطأ داخل فئة أخرى",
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
                        icon = AlKamelIcons.Prefixes,
                        title = "لا توجد فئات في ${ArabicTextFormat.simLabel(selectedSim)}",
                        description = "أضف فئات كروت أولاً لتخصيص بادئاتها."
                    )
                }
            } else {
                items(categories, key = { "${selectedSim}_$it" }) { amount ->
                    val current = drafts[amount].orEmpty()
                    AlKamelCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("فئة ${ArabicTextFormat.riyal(amount)}", style = MaterialTheme.typography.titleMedium)
                            AlKamelBadge(
                                label = if (current.isNotBlank()) "البادئة: ${ArabicTextFormat.ltr(current)}" else "بدون بادئة",
                                tone = if (current.isNotBlank()) BadgeTone.INFO else BadgeTone.NEUTRAL,
                                showDot = false
                            )
                        }
                        Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                        AlKamelTextField(
                            value = current,
                            onValueChange = { drafts[amount] = it.filter(Char::isDigit) },
                            label = "الأرقام الأولى للكرت (اختياري)",
                            placeholder = "مثال: 41 أو 10",
                            forceLtrContent = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            tag = "prefix_input_$amount"
                        )
                    }
                }

                item {
                    AlKamelPrimaryButton(
                        text = "حفظ بادئات ${ArabicTextFormat.simLabel(selectedSim)}",
                        icon = AlKamelIcons.Success,
                        modifier = Modifier.fillMaxWidth(),
                        tag = "prefixes_save_btn",
                        onClick = {
                            val seen = mutableMapOf<String, Int>()
                            for (amount in categories) {
                                val p = drafts[amount]?.trim().orEmpty()
                                if (p.isNotEmpty()) {
                                    val dup = seen[p]
                                    if (dup != null) {
                                        Toast.makeText(
                                            context,
                                            "لا يمكن تكرار نفس البادئة ($p) بين فئة $dup وفئة $amount ريال",
                                            Toast.LENGTH_LONG
                                        ).show()
                                        return@AlKamelPrimaryButton
                                    }
                                    seen[p] = amount
                                }
                            }
                            val editor = prefsFor(selectedSim).edit()
                            categories.forEach { amount ->
                                val p = drafts[amount]?.trim().orEmpty()
                                if (p.isEmpty()) editor.remove(amount.toString()) else editor.putString(amount.toString(), p)
                            }
                            editor.apply()
                            Toast.makeText(context, "تم حفظ بادئات ${ArabicTextFormat.simLabel(selectedSim)} بنجاح", Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
        }
    }
}
