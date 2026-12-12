package ye.alkamel.cardsender.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import ye.alkamel.cardsender.ContestOutOfWindowEntry
import ye.alkamel.cardsender.ContestOutOfWindowReason
import ye.alkamel.cardsender.ContestQuestion
import ye.alkamel.cardsender.ContestQuestionStatus
import ye.alkamel.cardsender.SimRouting
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelBottomSheet
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelSecondaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTextField
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelRadius
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelColors
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

private data class DurationPreset(val label: String, val minutes: Int)

private val durationPresets = listOf(
    DurationPreset("15 د", 15),
    DurationPreset("30 د", 30),
    DurationPreset("1 س", 60),
    DurationPreset("3 س", 180),
    DurationPreset("12 س", 720),
    DurationPreset("24 س", 1440)
)

private enum class ContestTimingMode(val labelAr: String, val tag: String) {
    MANUAL_DURATION("مدة السؤال يدوياً", "contest_timing_mode_manual"),
    SCHEDULED_WINDOW("جدولة بالتاريخ والوقت", "contest_timing_mode_scheduled")
}

private fun formatDateOnly(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))

private fun formatTimeOnly(millis: Long): String =
    SimpleDateFormat("HH:mm", Locale.US).format(Date(millis))

private fun formatDateTimeShort(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(millis))

private fun openDatePicker(
    context: Context,
    initialMillis: Long,
    onPicked: (Long) -> Unit
) {
    val cal = Calendar.getInstance().apply { timeInMillis = initialMillis }
    DatePickerDialog(
        context,
        { _, year, month, dayOfMonth ->
            val updated = Calendar.getInstance().apply {
                timeInMillis = initialMillis
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, month)
                set(Calendar.DAY_OF_MONTH, dayOfMonth)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            onPicked(updated.timeInMillis)
        },
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH),
        cal.get(Calendar.DAY_OF_MONTH)
    ).show()
}

private fun openTimePicker(
    context: Context,
    initialMillis: Long,
    onPicked: (Long) -> Unit
) {
    val cal = Calendar.getInstance().apply { timeInMillis = initialMillis }
    TimePickerDialog(
        context,
        { _, hourOfDay, minute ->
            val updated = Calendar.getInstance().apply {
                timeInMillis = initialMillis
                set(Calendar.HOUR_OF_DAY, hourOfDay)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            onPicked(updated.timeInMillis)
        },
        cal.get(Calendar.HOUR_OF_DAY),
        cal.get(Calendar.MINUTE),
        true
    ).show()
}

@Composable
internal fun ContestQuestionEditorSheet(
    existing: ContestQuestion?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    val titleColor = if (ext.isDark) AlkamelColors.DarkTextPrimary else AlkamelColors.LightTextPrimary

    val initialNowRounded = remember(existing?.id) {
        Calendar.getInstance().apply {
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    var questionText by remember(existing?.id) { mutableStateOf(existing?.questionText.orEmpty()) }
    var correctAnswerText by remember(existing?.id) { mutableStateOf(existing?.correctAnswer.orEmpty()) }
    val simCategories = remember { CardStore.categories(context, SimRouting.DEFAULT_SIM) }
    var prizeCategoryText by remember(existing?.id) {
        mutableStateOf(
            existing?.prizeCategory?.toString()
                ?: simCategories.firstOrNull()?.toString()
                ?: "100"
        )
    }
    var timingMode by remember(existing?.id) {
        mutableStateOf(
            if (existing != null && (existing.isScheduledMode || existing.status == ContestQuestionStatus.SCHEDULED)) {
                ContestTimingMode.SCHEDULED_WINDOW
            } else {
                ContestTimingMode.MANUAL_DURATION
            }
        )
    }
    var hoursText by remember(existing?.id) {
        mutableStateOf(((existing?.durationMinutes ?: 60) / 60).toString())
    }
    var minutesText by remember(existing?.id) {
        mutableStateOf(((existing?.durationMinutes ?: 60) % 60).toString())
    }
    var resetTimerFromNow by remember(existing?.id) { mutableStateOf(false) }

    var scheduledStartMillis by remember(existing?.id) {
        mutableLongStateOf(
            existing?.startsAtMillis?.takeIf { it > 0L } ?: (initialNowRounded + 15L * 60_000L)
        )
    }
    var scheduledEndMillis by remember(existing?.id) {
        mutableLongStateOf(
            existing?.endsAtMillis?.takeIf { it > 0L } ?: (initialNowRounded + 75L * 60_000L)
        )
    }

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
                    val stock = CardStore.count(context, category, SimRouting.DEFAULT_SIM)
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

        // Timing Mode Switcher: Manual Duration vs Scheduled Date & Time
        Text(
            text = "توقيت وتفعيل السؤال",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = titleColor
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ContestTimingMode.entries.forEach { mode ->
                val selected = timingMode == mode
                val chipShape = RoundedCornerShape(14.dp)
                val accent = if (mode == ContestTimingMode.SCHEDULED_WINDOW) {
                    AlkamelColors.BrandOrangeBright
                } else {
                    AlkamelColors.BrandBlueBright
                }
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag(mode.tag)
                        .clip(chipShape)
                        .clickable { timingMode = mode },
                    shape = chipShape,
                    color = if (selected) accent else MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(
                        1.dp,
                        if (selected) Color.White.copy(alpha = 0.28f) else ext.cardBorder
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = if (mode == ContestTimingMode.SCHEDULED_WINDOW) AlKamelIcons.Calendar else AlKamelIcons.Queue,
                            contentDescription = mode.labelAr,
                            tint = if (selected) Color.White else accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            text = mode.labelAr,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Black,
                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (timingMode == ContestTimingMode.MANUAL_DURATION) {
            // Manual Duration Section (preserved identically)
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
        } else {
            // Scheduled Start / End Date & Time Section
            ContestScheduleWindowCard(
                title = "تاريخ ووقت بدء التفعيل",
                accent = ext.brandBlue,
                millis = scheduledStartMillis,
                dateTag = "contest_pick_start_date",
                timeTag = "contest_pick_start_time",
                quickChips = listOf(
                    "الآن" to {
                        val now = System.currentTimeMillis()
                        val currentSpan = (scheduledEndMillis - scheduledStartMillis).coerceAtLeast(30L * 60_000L)
                        scheduledStartMillis = now
                        scheduledEndMillis = now + currentSpan
                    },
                    "+15 د" to {
                        val start = System.currentTimeMillis() + 15L * 60_000L
                        val currentSpan = (scheduledEndMillis - scheduledStartMillis).coerceAtLeast(30L * 60_000L)
                        scheduledStartMillis = start
                        scheduledEndMillis = start + currentSpan
                    },
                    "+1 س" to {
                        val start = System.currentTimeMillis() + 60L * 60_000L
                        val currentSpan = (scheduledEndMillis - scheduledStartMillis).coerceAtLeast(60L * 60_000L)
                        scheduledStartMillis = start
                        scheduledEndMillis = start + currentSpan
                    },
                    "غداً" to {
                        val cal = Calendar.getInstance().apply {
                            add(Calendar.DAY_OF_MONTH, 1)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                        val currentSpan = (scheduledEndMillis - scheduledStartMillis).coerceAtLeast(60L * 60_000L)
                        scheduledStartMillis = cal.timeInMillis
                        scheduledEndMillis = cal.timeInMillis + currentSpan
                    }
                ),
                onPickDate = {
                    openDatePicker(context, scheduledStartMillis) { picked ->
                        val span = (scheduledEndMillis - scheduledStartMillis).coerceAtLeast(30L * 60_000L)
                        scheduledStartMillis = picked
                        if (scheduledEndMillis <= picked) {
                            scheduledEndMillis = picked + span
                        }
                    }
                },
                onPickTime = {
                    openTimePicker(context, scheduledStartMillis) { picked ->
                        val span = (scheduledEndMillis - scheduledStartMillis).coerceAtLeast(30L * 60_000L)
                        scheduledStartMillis = picked
                        if (scheduledEndMillis <= picked) {
                            scheduledEndMillis = picked + span
                        }
                    }
                }
            )

            ContestScheduleWindowCard(
                title = "تاريخ ووقت انتهاء التفعيل",
                accent = ext.brandOrange,
                millis = scheduledEndMillis,
                dateTag = "contest_pick_end_date",
                timeTag = "contest_pick_end_time",
                quickChips = listOf(
                    "+30 د" to { scheduledEndMillis = scheduledStartMillis + 30L * 60_000L },
                    "+1 س" to { scheduledEndMillis = scheduledStartMillis + 60L * 60_000L },
                    "+3 س" to { scheduledEndMillis = scheduledStartMillis + 180L * 60_000L },
                    "+12 س" to { scheduledEndMillis = scheduledStartMillis + 720L * 60_000L },
                    "+24 س" to { scheduledEndMillis = scheduledStartMillis + 1440L * 60_000L }
                ),
                onPickDate = {
                    openDatePicker(context, scheduledEndMillis) { picked ->
                        scheduledEndMillis = picked
                    }
                },
                onPickTime = {
                    openTimePicker(context, scheduledEndMillis) { picked ->
                        scheduledEndMillis = picked
                    }
                }
            )

            // Live Schedule Preview & Validation Banner
            val nowCheck = System.currentTimeMillis()
            val invalidOrder = scheduledEndMillis <= scheduledStartMillis
            val endsInPast = scheduledEndMillis <= nowCheck
            val isFutureStart = scheduledStartMillis > nowCheck
            val computedDurationMin = if (!invalidOrder) {
                ceil((scheduledEndMillis - scheduledStartMillis) / 60_000.0).toInt().coerceAtLeast(1)
            } else {
                0
            }

            val previewAccent = when {
                invalidOrder || endsInPast -> ext.brandRed
                isFutureStart -> ext.brandBlue
                else -> ext.success
            }
            val previewTone = when {
                invalidOrder || endsInPast -> BadgeTone.DANGER
                isFutureStart -> BadgeTone.INFO
                else -> BadgeTone.SUCCESS
            }
            val previewBadge = when {
                invalidOrder || endsInPast -> "توقيت غير صالح"
                isFutureStart -> "سيُحفظ كمجدول"
                else -> "تفعيل فوري"
            }
            val previewMessage = when {
                invalidOrder -> "وقت الانتهاء يجب أن يكون بعد وقت البدء."
                endsInPast -> "وقت الانتهاء يجب أن يكون في المستقبل."
                isFutureStart -> "المدة: ${formatDurationMinutesAr(computedDurationMin)} • سيتفعل السؤال تلقائياً عند ${ArabicTextFormat.ltr(formatDateTimeShort(scheduledStartMillis))} ويُغلق وتُصرف الجوائز عند ${ArabicTextFormat.ltr(formatDateTimeShort(scheduledEndMillis))}."
                else -> "المدة: ${formatDurationMinutesAr(computedDurationMin)} • سيتفعل السؤال فوراً وينتهي وتُصرف الجوائز تلقائياً عند ${ArabicTextFormat.ltr(formatDateTimeShort(scheduledEndMillis))}."
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("contest_schedule_preview"),
                shape = RoundedCornerShape(AlKamelRadius.md),
                color = previewAccent.copy(alpha = if (ext.isDark) 0.14f else 0.09f),
                border = BorderStroke(1.dp, previewAccent.copy(alpha = 0.36f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AlKamelBadge(
                        label = previewBadge,
                        tone = previewTone,
                        showDot = true
                    )
                    Text(
                        text = previewMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (invalidOrder || endsInPast) ext.brandRed else titleColor
                    )
                }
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
                val now = System.currentTimeMillis()
                when {
                    cleanQ.isBlank() -> Toast.makeText(context, "أدخل نص السؤال أولاً", Toast.LENGTH_SHORT).show()
                    normalizedAns == null -> Toast.makeText(context, "الإجابة الصحيحة يجب أن تكون رقماً صحيحاً", Toast.LENGTH_SHORT).show()
                    prizeCat <= 0 -> Toast.makeText(context, "اختر فئة كرت صحيحة للجائزة", Toast.LENGTH_SHORT).show()
                    timingMode == ContestTimingMode.MANUAL_DURATION -> {
                        val totalMin = (hoursText.toIntOrNull() ?: 0) * 60 + (minutesText.toIntOrNull() ?: 0)
                        if (totalMin <= 0) {
                            Toast.makeText(context, "حدد مدة السؤال بدقيقة واحدة على الأقل", Toast.LENGTH_SHORT).show()
                        } else {
                            val saved = if (existing == null) {
                                ContestManager.createQuestion(
                                    context = context,
                                    questionText = cleanQ,
                                    correctAnswerRaw = normalizedAns,
                                    prizeCategory = prizeCat,
                                    durationMinutes = totalMin,
                                    sim = SimRouting.DEFAULT_SIM,
                                    nowMillis = now
                                )
                            } else {
                                ContestManager.updateQuestion(
                                    context = context,
                                    questionId = existing.id,
                                    questionText = cleanQ,
                                    correctAnswerRaw = normalizedAns,
                                    prizeCategory = prizeCat,
                                    durationMinutes = totalMin,
                                    sim = SimRouting.DEFAULT_SIM,
                                    resetTimerFromNow = resetTimerFromNow,
                                    nowMillis = now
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
                    scheduledEndMillis <= scheduledStartMillis -> {
                        Toast.makeText(context, "يجب أن يكون وقت الانتهاء بعد وقت البدء", Toast.LENGTH_SHORT).show()
                    }
                    scheduledEndMillis <= now -> {
                        Toast.makeText(context, "يجب أن يكون وقت الانتهاء في المستقبل", Toast.LENGTH_SHORT).show()
                    }
                    else -> {
                        val saved = if (existing == null) {
                            ContestManager.createScheduledQuestion(
                                context = context,
                                questionText = cleanQ,
                                correctAnswerRaw = normalizedAns,
                                prizeCategory = prizeCat,
                                startsAtMillis = scheduledStartMillis,
                                endsAtMillis = scheduledEndMillis,
                                sim = SimRouting.DEFAULT_SIM,
                                nowMillis = now
                            )
                        } else {
                            ContestManager.updateScheduledQuestion(
                                context = context,
                                questionId = existing.id,
                                questionText = cleanQ,
                                correctAnswerRaw = normalizedAns,
                                prizeCategory = prizeCat,
                                startsAtMillis = scheduledStartMillis,
                                endsAtMillis = scheduledEndMillis,
                                sim = SimRouting.DEFAULT_SIM,
                                nowMillis = now
                            )
                        }
                        if (saved != null) {
                            val msg = when {
                                existing != null -> "تم تحديث جدولة السؤال بنجاح"
                                saved.status == ContestQuestionStatus.SCHEDULED ->
                                    "تم حفظ السؤال كمجدول؛ سيتفعل تلقائياً عند وقت البدء"
                                else -> "تم إنشاء السؤال وتفعيله حتى وقت الانتهاء المحدد"
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            onSaved()
                        } else {
                            Toast.makeText(context, "تعذر حفظ جدولة السؤال؛ تأكد من صحة الأوقات", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        )
    }
}

@Composable
private fun ContestScheduleWindowCard(
    title: String,
    accent: Color,
    millis: Long,
    dateTag: String,
    timeTag: String,
    quickChips: List<Pair<String, () -> Unit>>,
    onPickDate: () -> Unit,
    onPickTime: () -> Unit
) {
    val ext = AlKamelTheme.colors
    val titleColor = if (ext.isDark) AlkamelColors.DarkTextPrimary else AlkamelColors.LightTextPrimary

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AlKamelRadius.md),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (ext.isDark) 0.55f else 0.65f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = titleColor
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SchedulePickerTile(
                    label = "التاريخ",
                    value = ArabicTextFormat.ltr(formatDateOnly(millis)),
                    icon = AlKamelIcons.Calendar,
                    accent = accent,
                    tag = dateTag,
                    onClick = onPickDate,
                    modifier = Modifier.weight(1.2f)
                )
                SchedulePickerTile(
                    label = "الوقت",
                    value = ArabicTextFormat.ltr(formatTimeOnly(millis)),
                    icon = AlKamelIcons.Queue,
                    accent = accent,
                    tag = timeTag,
                    onClick = onPickTime,
                    modifier = Modifier.weight(1f)
                )
            }

            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(quickChips) { (label, action) ->
                    val shape = RoundedCornerShape(10.dp)
                    Surface(
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .clip(shape)
                            .clickable(onClick = action),
                        shape = shape,
                        color = accent.copy(alpha = if (ext.isDark) 0.16f else 0.10f),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.32f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = accent
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SchedulePickerTile(
    label: String,
    value: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = AlKamelTheme.colors
    val shape = RoundedCornerShape(12.dp)
    Surface(
        modifier = modifier
            .heightIn(min = 52.dp)
            .testTag(tag)
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ext.cardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.textMuted,
                    maxLines = 1
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private enum class ParticipantFilter(val label: String, val tag: String) {
    ALL("الكل", "contest_part_filter_all"),
    WINNERS("الفائزون", "contest_part_filter_winners"),
    ELIGIBLE("الأولى المعتمدة", "contest_part_filter_eligible"),
    DUPLICATES("مكررة", "contest_part_filter_duplicates"),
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
            ParticipantFilter.WINNERS -> question.entries.filter { it.isWinner || it.isAlreadyAwardedToday }
            ParticipantFilter.ELIGIBLE -> question.entries.filter { it.isPrimaryAccepted }
            ParticipantFilter.DUPLICATES -> question.entries.filter { it.isDuplicateIgnored }
            ParticipantFilter.INELIGIBLE -> question.entries.filter { !it.eligible && !it.isDuplicateIgnored }
        }
        base.sortedByDescending { it.receivedAtMillis }
    }

    AlKamelBottomSheet(
        title = "المشاركون والفائزون",
        subtitle = "${question.questionText.take(55)} • ج ${question.correctAnswer} • ${question.id}",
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
                    ParticipantFilter.WINNERS -> question.winnersCount + question.alreadyAwardedTodayCount
                    ParticipantFilter.ELIGIBLE -> question.acceptedCount
                    ParticipantFilter.DUPLICATES -> question.duplicateIgnoredCount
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
                description = "ستظهر هنا رسائل المشتركين المطابقة لصيغة «ج <رقم>» المرتبطة بهذا السؤال مع حالة الأهلية والفوز وصرف الكرت."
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
internal fun ContestOutOfWindowSheet(
    entries: List<ContestOutOfWindowEntry>,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val ext = AlKamelTheme.colors

    AlKamelBottomSheet(
        title = "الإجابات خارج وقت السؤال",
        subtitle = "سجل مستقل للإجابات الواردة قبل بدء السؤال أو بعد انتهائه دون خلطها مع المشاركات المعتمدة",
        onDismiss = onDismiss
    ) {
        if (entries.isEmpty()) {
            AlKamelEmptyState(
                icon = AlKamelIcons.Info,
                title = "لا توجد إجابات خارج وقت السؤال",
                description = "عند وصول أي إجابة بصيغة «ج <رقم>» قبل بدء سؤال مجدول أو بعد انتهاء وقته ستُحفظ هنا بوضوح."
            )
        } else {
            AlKamelSecondaryButton(
                text = "مسح سجل الإجابات خارج الوقت (${ArabicTextFormat.number(entries.size)})",
                icon = AlKamelIcons.Delete,
                modifier = Modifier.fillMaxWidth(),
                tag = "contest_clear_out_of_window_button",
                onClick = onClear
            )
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                entries.forEach { entry ->
                    val tone = when (entry.reason) {
                        ContestOutOfWindowReason.BEFORE_START -> BadgeTone.INFO
                        ContestOutOfWindowReason.AFTER_END -> BadgeTone.WARNING
                        ContestOutOfWindowReason.NO_ACTIVE_QUESTION -> BadgeTone.NEUTRAL
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("contest_oow_row_${entry.id}"),
                        shape = RoundedCornerShape(AlKamelRadius.md),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, ext.cardBorder)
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
                                    label = entry.reason.labelAr,
                                    tone = tone,
                                    showDot = true
                                )
                            }
                            Text(
                                text = "الإجابة: ${entry.rawMessage.ifBlank { "ج ${entry.parsedAnswer}" }}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = ext.brandBlue
                            )
                            if (entry.note.isNotBlank()) {
                                Text(
                                    text = entry.note,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ext.textMuted
                                )
                            }
                            Text(
                                text = "وقت الاستلام: ${ArabicTextFormat.ltr(entry.formattedReceivedTime())}" +
                                    if (entry.nearestQuestionId.isNotBlank()) " • مرجع السؤال: ${ArabicTextFormat.ltr(entry.nearestQuestionId)}" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.textMuted
                            )
                        }
                    }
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
        ContestEntryStatus.WINNER_ALREADY_AWARDED_TODAY -> BadgeTone.WARNING
        ContestEntryStatus.WAITING_EVALUATION -> BadgeTone.INFO
        ContestEntryStatus.WRONG_ANSWER -> BadgeTone.NEUTRAL
        ContestEntryStatus.DUPLICATE_IGNORED -> BadgeTone.WARNING
        ContestEntryStatus.REJECTED_INELIGIBLE -> BadgeTone.WARNING
    }
    val borderAccent = when (entry.status) {
        ContestEntryStatus.WINNER_AWARDED -> ext.success
        ContestEntryStatus.WINNER_SENDING -> ext.brandOrange
        ContestEntryStatus.WINNER_ALREADY_AWARDED_TODAY -> ext.brandOrange.copy(alpha = 0.7f)
        ContestEntryStatus.WINNER_NO_STOCK,
        ContestEntryStatus.WINNER_SEND_FAILED -> ext.brandRed
        ContestEntryStatus.DUPLICATE_IGNORED -> ext.textMuted.copy(alpha = 0.65f)
        else -> ext.cardBorder
    }
    val rowBg = if (entry.isDuplicateIgnored) {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (ext.isDark) 0.42f else 0.55f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val rankLabel = when {
        entry.isDuplicateIgnored -> "إجابة لاحقة/مكررة • غير معتمدة"
        entry.isAlreadyAwardedToday -> "الإجابة الأولى صحيحة • غير مستحق لكرت إضافي اليوم"
        entry.eligible -> "الإجابة الأولى المعتمدة"
        else -> "المحاولة الأولى • غير مؤهل"
    }
    val rankTone = when {
        entry.isDuplicateIgnored -> BadgeTone.NEUTRAL
        entry.isAlreadyAwardedToday -> BadgeTone.WARNING
        entry.isWinner -> BadgeTone.SUCCESS
        entry.eligible -> BadgeTone.INFO
        else -> BadgeTone.WARNING
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("contest_entry_row_${entry.id}"),
        shape = RoundedCornerShape(AlKamelRadius.md),
        color = rowBg,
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
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AlKamelBadge(
                    label = rankLabel,
                    tone = rankTone,
                    showDot = false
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
                    color = if (entry.isDuplicateIgnored) ext.textMuted else ext.brandBlue,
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
                    text = "كرت الجائزة (${ArabicTextFormat.riyal(prizeCategory)}): ${ArabicTextFormat.ltr(entry.prizeCard)}",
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
                text = "السؤال: ${ArabicTextFormat.ltr(entry.questionId)} • الاستلام: ${ArabicTextFormat.ltr(entry.formattedReceivedTime())}" +
                    if (entry.formattedAwardedTime().isNotBlank()) " • الصرف: ${ArabicTextFormat.ltr(entry.formattedAwardedTime())}" else "",
                style = MaterialTheme.typography.labelSmall,
                color = ext.textMuted
            )
        }
    }
}
