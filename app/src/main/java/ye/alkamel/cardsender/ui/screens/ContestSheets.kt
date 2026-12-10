package ye.alkamel.cardsender.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ye.alkamel.cardsender.CardStore
import ye.alkamel.cardsender.ContestEntry
import ye.alkamel.cardsender.ContestEntryStatus
import ye.alkamel.cardsender.ContestManager
import ye.alkamel.cardsender.ContestQuestion
import ye.alkamel.cardsender.SimRouting
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelBottomSheet
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTextField
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelRadius
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelColors
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

private data class DurationPreset(val label: String, val minutes: Int)

private val durationPresets = listOf(
    DurationPreset("15 د", 15),
    DurationPreset("30 د", 30),
    DurationPreset("1 س", 60),
    DurationPreset("3 س", 180),
    DurationPreset("12 س", 720),
    DurationPreset("24 س", 1440)
)

@Composable
internal fun ContestQuestionEditorSheet(
    existing: ContestQuestion?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    val titleColor = if (ext.isDark) AlkamelColors.DarkTextPrimary else AlkamelColors.LightTextPrimary

    var questionText by remember(existing?.id) { mutableStateOf(existing?.questionText.orEmpty()) }
    var correctAnswerText by remember(existing?.id) { mutableStateOf(existing?.correctAnswer.orEmpty()) }
    var selectedSim by remember(existing?.id) { mutableIntStateOf(existing?.sim ?: SimRouting.SIM1) }
    val simCategories = remember(selectedSim) { CardStore.categories(context, selectedSim) }
    var prizeCategoryText by remember(existing?.id) {
        mutableStateOf(
            existing?.prizeCategory?.toString()
                ?: simCategories.firstOrNull()?.toString()
                ?: "100"
        )
    }
    var hoursText by remember(existing?.id) {
        mutableStateOf(((existing?.durationMinutes ?: 60) / 60).toString())
    }
    var minutesText by remember(existing?.id) {
        mutableStateOf(((existing?.durationMinutes ?: 60) % 60).toString())
    }
    var resetTimerFromNow by remember(existing?.id) { mutableStateOf(false) }

    AlKamelBottomSheet(
        title = if (existing == null) "إنشاء سؤال مسابقة جديد" else "تعديل سؤال المسابقة",
        subtitle = "يُصرف كرت الجائزة تلقائياً لجميع الفائزين المؤهلين بعد انتهاء مدة السؤال",
        onDismiss = onDismiss
    ) {
        AlKamelTextField(
            value = questionText,
            onValueChange = { questionText = it },
            label = "نص السؤال",
            placeholder = "مثال: متى انتهت الحرب العالمية الثانية؟",
            singleLine = false,
            maxLines = 3,
            tag = "contest_input_question"
        )

        AlKamelTextField(
            value = correctAnswerText,
            onValueChange = { input ->
                correctAnswerText = ContestManager.normalizeDigits(input).filter(Char::isDigit)
            },
            label = "الإجابة الصحيحة (رقمية فقط)",
            placeholder = "مثال: 1945 (يرسل المشترك: ج 1945)",
            forceLtrContent = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            tag = "contest_input_answer"
        )

        // SIM Selector
        Text(
            text = "شريحة مخزون الجائزة والإرسال",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = titleColor
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(SimRouting.SIM1, SimRouting.SIM2).forEach { sim ->
                val isSelected = selectedSim == sim
                val simAccent = if (sim == SimRouting.SIM1) AlkamelColors.BrandBlueBright else AlkamelColors.BrandOrangeBright
                Surface(
                    onClick = {
                        selectedSim = sim
                        val cats = CardStore.categories(context, sim)
                        if (cats.isNotEmpty() && prizeCategoryText.toIntOrNull() !in cats) {
                            prizeCategoryText = cats.first().toString()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("contest_sim_option_$sim"),
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) simAccent.copy(alpha = if (ext.isDark) 0.22f else 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, if (isSelected) simAccent else ext.cardBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = ArabicTextFormat.simLabel(sim),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Black,
                            color = if (isSelected) simAccent else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        // Prize Category Selector Chips + Custom Input
        Text(
            text = "فئة الكرت المخصصة للجائزة",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = titleColor
        )
        if (simCategories.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(simCategories) { category ->
                    val stock = CardStore.count(context, category, selectedSim)
                    val isSelected = prizeCategoryText.toIntOrNull() == category
                    val chipShape = RoundedCornerShape(14.dp)
                    Surface(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("contest_prize_cat_$category")
                            .clip(chipShape)
                            .clickable { prizeCategoryText = category.toString() },
                        shape = chipShape,
                        color = if (isSelected) AlkamelColors.BrandOrangeBright else MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) Color.White.copy(alpha = 0.28f) else ext.cardBorder
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = ArabicTextFormat.riyal(category),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Black,
                                color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "متاح: ${ArabicTextFormat.number(stock)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) Color.White.copy(alpha = 0.9f) else ext.textMuted
                            )
                        }
                    }
                }
            }
        }
        AlKamelTextField(
            value = prizeCategoryText,
            onValueChange = { prizeCategoryText = ContestManager.normalizeDigits(it).filter(Char::isDigit) },
            label = "قيمة فئة كرت الجائزة (بالريال)",
            placeholder = "مثال: 100",
            forceLtrContent = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            tag = "contest_input_prize_category"
        )

        // Manual Duration Section
        Text(
            text = "مدة السؤال يدوياً",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = titleColor
        )
        val totalMinutesNow = (hoursText.toIntOrNull() ?: 0) * 60 + (minutesText.toIntOrNull() ?: 0)
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(durationPresets) { preset ->
                val isSelected = totalMinutesNow == preset.minutes
                val chipShape = RoundedCornerShape(12.dp)
                Surface(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("contest_duration_preset_${preset.minutes}")
                        .clip(chipShape)
                        .clickable {
                            hoursText = (preset.minutes / 60).toString()
                            minutesText = (preset.minutes % 60).toString()
                        },
                    shape = chipShape,
                    color = if (isSelected) AlkamelColors.BrandBlueBright else MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, if (isSelected) Color.White.copy(alpha = 0.25f) else ext.cardBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AlKamelTextField(
                value = hoursText,
                onValueChange = { hoursText = ContestManager.normalizeDigits(it).filter(Char::isDigit).take(3) },
                label = "الساعات",
                placeholder = "0",
                forceLtrContent = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
                tag = "contest_input_hours"
            )
            AlKamelTextField(
                value = minutesText,
                onValueChange = { minutesText = ContestManager.normalizeDigits(it).filter(Char::isDigit).take(3) },
                label = "الدقائق",
                placeholder = "30",
                forceLtrContent = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
                tag = "contest_input_minutes"
            )
        }

        if (existing != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { resetTimerFromNow = !resetTimerFromNow },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = resetTimerFromNow,
                    onCheckedChange = { resetTimerFromNow = it },
                    modifier = Modifier.testTag("contest_reset_timer_checkbox")
                )
                Text(
                    text = "إعادة احتساب مدة انتهاء السؤال بدءاً من الآن",
                    style = MaterialTheme.typography.bodySmall,
                    color = titleColor
                )
            }
        }

        AlKamelPrimaryButton(
            text = if (existing == null) "حفظ وتفعيل السؤال" else "حفظ التعديلات",
            icon = AlKamelIcons.Success,
            modifier = Modifier.fillMaxWidth(),
            tag = "contest_save_question_button",
            onClick = {
                val cleanQ = questionText.trim()
                val normalizedAns = ContestManager.normalizeCorrectAnswer(correctAnswerText)
                val prizeCat = prizeCategoryText.toIntOrNull() ?: 0
                val totalMin = (hoursText.toIntOrNull() ?: 0) * 60 + (minutesText.toIntOrNull() ?: 0)
                when {
                    cleanQ.isBlank() -> Toast.makeText(context, "أدخل نص السؤال أولاً", Toast.LENGTH_SHORT).show()
                    normalizedAns == null -> Toast.makeText(context, "الإجابة الصحيحة يجب أن تكون رقماً صحيحاً", Toast.LENGTH_SHORT).show()
                    prizeCat <= 0 -> Toast.makeText(context, "اختر فئة كرت صحيحة للجائزة", Toast.LENGTH_SHORT).show()
                    totalMin <= 0 -> Toast.makeText(context, "حدد مدة السؤال بدقيقة واحدة على الأقل", Toast.LENGTH_SHORT).show()
                    else -> {
                        val saved = if (existing == null) {
                            ContestManager.createQuestion(
                                context = context,
                                questionText = cleanQ,
                                correctAnswerRaw = normalizedAns,
                                prizeCategory = prizeCat,
                                durationMinutes = totalMin,
                                sim = selectedSim
                            )
                        } else {
                            ContestManager.updateQuestion(
                                context = context,
                                questionId = existing.id,
                                questionText = cleanQ,
                                correctAnswerRaw = normalizedAns,
                                prizeCategory = prizeCat,
                                durationMinutes = totalMin,
                                sim = selectedSim,
                                resetTimerFromNow = resetTimerFromNow
                            )
                        }
                        if (saved != null) {
                            Toast.makeText(
                                context,
                                if (existing == null) "تم إنشاء السؤال وتفعيله بنجاح" else "تم تحديث السؤال بنجاح",
                                Toast.LENGTH_SHORT
                            ).show()
                            onSaved()
                        } else {
                            Toast.makeText(context, "تعذر حفظ السؤال؛ تأكد من صحة البيانات", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        )
    }
}

private enum class ParticipantFilter(val label: String, val tag: String) {
    ALL("الكل", "contest_part_filter_all"),
    WINNERS("الفائزون", "contest_part_filter_winners"),
    ELIGIBLE("المؤهلون", "contest_part_filter_eligible"),
    INELIGIBLE("غير مؤهلين", "contest_part_filter_ineligible")
}

@Composable
internal fun ContestParticipantsSheet(
    question: ContestQuestion,
    onDismiss: () -> Unit
) {
    val ext = AlKamelTheme.colors
    var filter by remember { mutableStateOf(ParticipantFilter.ALL) }

    val filtered = remember(question.entries, filter) {
        val base = when (filter) {
            ParticipantFilter.ALL -> question.entries
            ParticipantFilter.WINNERS -> question.entries.filter { it.isWinner }
            ParticipantFilter.ELIGIBLE -> question.entries.filter { it.eligible }
            ParticipantFilter.INELIGIBLE -> question.entries.filter { !it.eligible }
        }
        base.sortedByDescending { it.receivedAtMillis }
    }

    AlKamelBottomSheet(
        title = "المشاركون والفائزون",
        subtitle = "${question.questionText.take(65)} • الإجابة: ج ${question.correctAnswer}",
        onDismiss = onDismiss
    ) {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(ParticipantFilter.entries) { item ->
                val selected = filter == item
                val count = when (item) {
                    ParticipantFilter.ALL -> question.entries.size
                    ParticipantFilter.WINNERS -> question.winnersCount
                    ParticipantFilter.ELIGIBLE -> question.acceptedCount
                    ParticipantFilter.INELIGIBLE -> question.rejectedIneligibleCount
                }
                val shape = RoundedCornerShape(12.dp)
                Surface(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(item.tag)
                        .clip(shape)
                        .clickable { filter = item },
                    shape = shape,
                    color = if (selected) ext.brandOrange else MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, if (selected) Color.White.copy(alpha = 0.25f) else if (ext.isDark) ext.cardBorder else ext.cardBorderStrong)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "(${ArabicTextFormat.number(count)})",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Black,
                            color = if (selected) Color.White else ext.brandOrange
                        )
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            AlKamelEmptyState(
                icon = AlKamelIcons.Subscribers,
                title = "لا توجد مشاركات في هذا القسم",
                description = "ستظهر هنا رسائل المشتركين المطابقة لصيغة «ج <رقم>» مع حالة الأهلية والفوز وصرف الكرت."
            )
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                filtered.forEach { entry ->
                    ContestParticipantRow(entry = entry, prizeCategory = question.prizeCategory)
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun ContestParticipantRow(
    entry: ContestEntry,
    prizeCategory: Int
) {
    val ext = AlKamelTheme.colors
    val tone = when (entry.status) {
        ContestEntryStatus.WINNER_AWARDED -> BadgeTone.SUCCESS
        ContestEntryStatus.WINNER_SENDING -> BadgeTone.GOLD
        ContestEntryStatus.WINNER_NO_STOCK,
        ContestEntryStatus.WINNER_SEND_FAILED -> BadgeTone.DANGER
        ContestEntryStatus.WAITING_EVALUATION -> BadgeTone.INFO
        ContestEntryStatus.WRONG_ANSWER -> BadgeTone.NEUTRAL
        ContestEntryStatus.REJECTED_INELIGIBLE -> BadgeTone.WARNING
    }
    val borderAccent = when (entry.status) {
        ContestEntryStatus.WINNER_AWARDED -> ext.success
        ContestEntryStatus.WINNER_SENDING -> ext.brandOrange
        ContestEntryStatus.WINNER_NO_STOCK,
        ContestEntryStatus.WINNER_SEND_FAILED -> ext.brandRed
        else -> ext.cardBorder
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("contest_entry_row_${entry.id}"),
        shape = RoundedCornerShape(AlKamelRadius.md),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, borderAccent.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = ArabicTextFormat.ltr(entry.phone),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onSurface
                )
                AlKamelBadge(
                    label = entry.status.labelAr,
                    tone = tone,
                    showDot = true
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "الإجابة: ${entry.rawMessage.ifBlank { "ج ${entry.parsedAnswer}" }}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ext.brandBlue,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "المشتريات: ${ArabicTextFormat.number(entry.purchaseCountAtEntry)}/${ArabicTextFormat.number(ContestManager.REQUIRED_TRANSFER_PURCHASES)}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (entry.eligible) ext.success else ext.brandRed
                )
            }

            if (entry.prizeCard.isNotBlank()) {
                Text(
                    text = "كرت الجائزة (${ArabicTextFormat.riyal(prizeCategory)} • ${ArabicTextFormat.simLabel(entry.prizeSim)}): ${ArabicTextFormat.ltr(entry.prizeCard)}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = ext.brandOrange
                )
            }

            if (entry.note.isNotBlank()) {
                Text(
                    text = entry.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.textMuted
                )
            }

            Text(
                text = "الاستلام: ${ArabicTextFormat.ltr(entry.formattedReceivedTime())}" +
                    if (entry.formattedAwardedTime().isNotBlank()) " • الصرف: ${ArabicTextFormat.ltr(entry.formattedAwardedTime())}" else "",
                style = MaterialTheme.typography.labelSmall,
                color = ext.textMuted
            )
        }
    }
}
