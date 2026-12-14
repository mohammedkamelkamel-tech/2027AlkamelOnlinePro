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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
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
import ye.alkamel.cardsender.ContestGroupManager
import ye.alkamel.cardsender.ContestGroupQuestionDraft
import ye.alkamel.cardsender.ContestManager
import ye.alkamel.cardsender.ContestQuestionGroup
import ye.alkamel.cardsender.SimRouting
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelBottomSheet
import ye.alkamel.cardsender.ui.components.AlKamelIconActionButton
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelSecondaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTextField
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelRadius
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelColors
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat
import java.util.Calendar

private data class DailyWindowPreset(
    val label: String,
    val startMinute: Int,
    val endMinute: Int
)

private val dailyWindowPresets = listOf(
    DailyWindowPreset("10:00 - 11:00", 10 * 60, 11 * 60),
    DailyWindowPreset("14:00 - 15:00", 14 * 60, 15 * 60),
    DailyWindowPreset("18:00 - 19:00", 18 * 60, 19 * 60),
    DailyWindowPreset("20:00 - 21:00", 20 * 60, 21 * 60),
    DailyWindowPreset("21:00 - 22:00", 21 * 60, 22 * 60)
)

private data class EditableGroupQuestionRow(
    val localKey: String,
    val itemId: String? = null,
    val questionText: String = "",
    val correctAnswer: String = "",
    val prizeCategoryText: String = "100"
)

private fun openGroupDateKeyPicker(
    context: Context,
    currentDateKey: String,
    onPicked: (String) -> Unit
) {
    val cal = Calendar.getInstance()
    val parts = currentDateKey.trim().split("-")
    if (parts.size == 3) {
        val y = parts[0].toIntOrNull()
        val m = parts[1].toIntOrNull()
        val d = parts[2].toIntOrNull()
        if (y != null && m != null && d != null && m in 1..12 && d in 1..31) {
            cal.set(Calendar.YEAR, y)
            cal.set(Calendar.MONTH, m - 1)
            cal.set(Calendar.DAY_OF_MONTH, d)
        }
    }
    DatePickerDialog(
        context,
        { _, year, month, dayOfMonth ->
            val picked = Calendar.getInstance().apply {
                clear()
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, month)
                set(Calendar.DAY_OF_MONTH, dayOfMonth)
            }
            onPicked(ContestManager.localDayKey(picked.timeInMillis))
        },
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH),
        cal.get(Calendar.DAY_OF_MONTH)
    ).show()
}

private fun openGroupTimeMinutePicker(
    context: Context,
    initialMinuteOfDay: Int,
    onPicked: (Int) -> Unit
) {
    val safeMin = ((initialMinuteOfDay % (24 * 60)) + (24 * 60)) % (24 * 60)
    TimePickerDialog(
        context,
        { _, hourOfDay, minute ->
            onPicked((hourOfDay * 60 + minute).coerceIn(0, 24 * 60 - 1))
        },
        safeMin / 60,
        safeMin % 60,
        true
    ).show()
}

@Composable
internal fun ContestGroupEditorSheet(
    existing: ContestQuestionGroup?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    val titleColor = if (ext.isDark) AlkamelColors.DarkTextPrimary else AlkamelColors.LightTextPrimary

    val categories = remember {
        CardStore.categories(context, SimRouting.SIM1).sorted()
    }
    val defaultPrizeCat = remember(categories) {
        (categories.firstOrNull() ?: 100).toString()
    }

    var groupName by remember(existing?.id) {
        mutableStateOf(existing?.name.orEmpty())
    }
    var enabled by remember(existing?.id) {
        mutableStateOf(existing?.enabled ?: true)
    }
    var dailyStartMinute by remember(existing?.id) {
        mutableIntStateOf(existing?.dailyStartMinuteOfDay ?: (20 * 60))
    }
    var dailyEndMinute by remember(existing?.id) {
        mutableIntStateOf(existing?.dailyEndMinuteOfDay ?: (21 * 60))
    }
    var startDateKey by remember(existing?.id) {
        mutableStateOf(
            existing?.startDateKey ?: ContestGroupManager.defaultStartDateKey(
                dailyStartMinuteOfDay = 20 * 60,
                dailyEndMinuteOfDay = 21 * 60
            )
        )
    }
    var nextRowCounter by remember(existing?.id) {
        mutableIntStateOf((existing?.items?.size ?: 1) + 1)
    }

    val rows = remember(existing?.id) {
        mutableStateListOf<EditableGroupQuestionRow>().apply {
            if (existing != null && existing.items.isNotEmpty()) {
                existing.items.forEachIndexed { idx, item ->
                    add(
                        EditableGroupQuestionRow(
                            localKey = "row_${item.id}_$idx",
                            itemId = item.id,
                            questionText = item.questionText,
                            correctAnswer = item.correctAnswer,
                            prizeCategoryText = item.prizeCategory.toString()
                        )
                    )
                }
            } else {
                add(
                    EditableGroupQuestionRow(
                        localKey = "row_init_0",
                        itemId = null,
                        questionText = "",
                        correctAnswer = "",
                        prizeCategoryText = defaultPrizeCat
                    )
                )
            }
        }
    }

    val todayKey = remember { ContestManager.localDayKey(System.currentTimeMillis()) }
    val tomorrowKey = remember {
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, 1) }
        ContestManager.localDayKey(cal.timeInMillis)
    }

    val invalidTimeWindow = dailyStartMinute == dailyEndMinute
    val isOvernight = dailyEndMinute < dailyStartMinute
    val durationMinutes = if (dailyEndMinute > dailyStartMinute) {
        dailyEndMinute - dailyStartMinute
    } else if (dailyEndMinute < dailyStartMinute) {
        (24 * 60 - dailyStartMinute) + dailyEndMinute
    } else {
        0
    }
    val lastQuestionDateKey = ContestGroupManager.itemDateKey(startDateKey, (rows.size - 1).coerceAtLeast(0))

    AlKamelBottomSheet(
        title = if (existing == null) "إنشاء مجموعة أسئلة يومية" else "تعديل مجموعة الأسئلة",
        subtitle = "كل مجموعة تعمل بجدولتها اليومية المستقلة دون إلغاء المجموعات السابقة، مع تنبيه محلي مرة واحدة عند بدء كل سؤال",
        onDismiss = onDismiss
    ) {
        // 1. Group Name & Enabled Switch
        AlKamelTextField(
            value = groupName,
            onValueChange = { groupName = it },
            label = "اسم المجموعة",
            placeholder = "مثال: مسابقة المساء اليومية أو مجموعة رمضان",
            tag = "contest_group_name_input"
        )

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(AlKamelRadius.md))
                .clickable { enabled = !enabled }
                .testTag("contest_group_enabled_toggle"),
            shape = RoundedCornerShape(AlKamelRadius.md),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (ext.isDark) 0.55f else 0.7f),
            border = BorderStroke(1.dp, ext.cardBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (enabled) "تفعيل الجدولة اليومية للمجموعة" else "حفظ المجموعة متوقفة مؤقتاً",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = titleColor
                    )
                    Text(
                        text = if (enabled) {
                            "ستُجدول أسئلة المجموعة تلقائياً وتُصرف الجوائز عبر الشريحة 1"
                        } else {
                            "لن تتفعل الأسئلة القادمة حتى تعيد تشغيل المجموعة"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.textMuted
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = { enabled = it }
                )
            }
        }

        // 2. Daily Schedule Configuration Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(AlKamelRadius.md),
            color = ext.brandBlue.copy(alpha = if (ext.isDark) 0.12f else 0.06f),
            border = BorderStroke(1.dp, ext.brandBlue.copy(alpha = 0.28f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = AlKamelIcons.Calendar,
                        contentDescription = "الجدولة اليومية للمجموعة",
                        tint = ext.brandBlue,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "الجدولة اليومية الخاصة بهذه المجموعة",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Black,
                        color = titleColor
                    )
                }

                // Start Date Picker Row + Today/Tomorrow Quick Chips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GroupPickerTile(
                        label = "تاريخ بدء المجموعة",
                        value = ArabicTextFormat.ltr(startDateKey),
                        accent = ext.brandBlue,
                        tag = "contest_group_pick_start_date",
                        modifier = Modifier.weight(1.35f),
                        onClick = {
                            openGroupDateKeyPicker(context, startDateKey) { picked ->
                                startDateKey = picked
                            }
                        }
                    )
                    GroupQuickChip(
                        label = "اليوم",
                        selected = startDateKey == todayKey,
                        tag = "contest_group_date_today",
                        onClick = { startDateKey = todayKey }
                    )
                    GroupQuickChip(
                        label = "غداً",
                        selected = startDateKey == tomorrowKey,
                        tag = "contest_group_date_tomorrow",
                        onClick = { startDateKey = tomorrowKey }
                    )
                }

                // Daily Start & Daily End Time Pickers
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GroupPickerTile(
                        label = "وقت البدء يومياً",
                        value = ArabicTextFormat.ltr(ContestGroupManager.formatMinuteOfDay(dailyStartMinute)),
                        accent = ext.brandBlue,
                        tag = "contest_group_pick_start_time",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            openGroupTimeMinutePicker(context, dailyStartMinute) { picked ->
                                dailyStartMinute = picked
                            }
                        }
                    )
                    GroupPickerTile(
                        label = "وقت الانتهاء يومياً",
                        value = ArabicTextFormat.ltr(ContestGroupManager.formatMinuteOfDay(dailyEndMinute)),
                        accent = ext.brandOrange,
                        tag = "contest_group_pick_end_time",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            openGroupTimeMinutePicker(context, dailyEndMinute) { picked ->
                                dailyEndMinute = picked
                            }
                        }
                    )
                }

                // Quick Daily Window Presets
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(dailyWindowPresets) { preset ->
                        val isSelected = dailyStartMinute == preset.startMinute && dailyEndMinute == preset.endMinute
                        GroupQuickChip(
                            label = preset.label,
                            selected = isSelected,
                            tag = "contest_group_preset_${preset.startMinute}_${preset.endMinute}",
                            onClick = {
                                dailyStartMinute = preset.startMinute
                                dailyEndMinute = preset.endMinute
                            }
                        )
                    }
                }

                // Live Daily Schedule Preview Banner
                val previewAccent = if (invalidTimeWindow) ext.brandRed else ext.success
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("contest_group_schedule_preview"),
                    shape = RoundedCornerShape(12.dp),
                    color = previewAccent.copy(alpha = if (ext.isDark) 0.14f else 0.09f),
                    border = BorderStroke(1.dp, previewAccent.copy(alpha = 0.32f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        AlKamelBadge(
                            label = if (invalidTimeWindow) "وقت غير صالح" else "المدة اليومية: ${formatDurationMinutesAr(durationMinutes)}",
                            tone = if (invalidTimeWindow) BadgeTone.DANGER else BadgeTone.SUCCESS,
                            showDot = true
                        )
                        Text(
                            text = if (invalidTimeWindow) {
                                "يجب أن يختلف وقت الانتهاء اليومي عن وقت البدء اليومي."
                            } else {
                                "يُفعَّل سؤال واحد يومياً من ${ArabicTextFormat.ltr(ContestGroupManager.formatDailyWindow(dailyStartMinute, dailyEndMinute))} ابتداءً من ${ArabicTextFormat.ltr(startDateKey)} وحتى ${ArabicTextFormat.ltr(lastQuestionDateKey)} (${ArabicTextFormat.number(rows.size)} أسئلة)." +
                                    if (isOvernight) " (تمتد النافذة لليوم التالي)" else ""
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (invalidTimeWindow) ext.brandRed else titleColor
                        )
                    }
                }
            }
        }

        // 3. Questions List Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "أسئلة المجموعة (${ArabicTextFormat.number(rows.size)})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Black,
                color = titleColor
            )
            Text(
                text = "سؤال واحد لكل يوم بالتسلسل",
                style = MaterialTheme.typography.labelSmall,
                color = ext.textMuted
            )
        }

        // 4. Dynamic Question Cards (1..N)
        rows.forEachIndexed { index, row ->
            val assignedDate = ContestGroupManager.itemDateKey(startDateKey, index)
            val dailyWindowLabel = ContestGroupManager.formatDailyWindow(dailyStartMinute, dailyEndMinute)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("contest_group_item_card_$index"),
                shape = RoundedCornerShape(AlKamelRadius.md),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, if (ext.isDark) ext.cardBorder else ext.cardBorderStrong)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "السؤال ${ArabicTextFormat.number(index + 1)} • اليوم ${ArabicTextFormat.number(index + 1)}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Black,
                                color = ext.brandOrange
                            )
                            Text(
                                text = "${ArabicTextFormat.ltr(assignedDate)} • ${ArabicTextFormat.ltr(dailyWindowLabel)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.textMuted
                            )
                        }
                        if (rows.size > 1) {
                            AlKamelIconActionButton(
                                icon = AlKamelIcons.Delete,
                                contentDescription = "حذف السؤال ${index + 1}",
                                tint = ext.brandRed,
                                containerColor = ext.dangerContainer,
                                tag = "contest_group_remove_item_$index",
                                onClick = { rows.removeAt(index) }
                            )
                        }
                    }

                    AlKamelTextField(
                        value = row.questionText,
                        onValueChange = { updated ->
                            rows[index] = row.copy(questionText = updated)
                        },
                        label = "نص السؤال ${ArabicTextFormat.number(index + 1)}",
                        placeholder = "مثال: في أي عام تأسست شركة...؟",
                        singleLine = false,
                        maxLines = 3,
                        tag = "contest_group_item_text_$index"
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AlKamelTextField(
                            value = row.correctAnswer,
                            onValueChange = { updated ->
                                rows[index] = row.copy(
                                    correctAnswer = ContestManager.normalizeDigits(updated).filter(Char::isDigit)
                                )
                            },
                            label = "الإجابة الرقمية",
                            placeholder = "1945",
                            forceLtrContent = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            tag = "contest_group_item_answer_$index"
                        )
                        AlKamelTextField(
                            value = row.prizeCategoryText,
                            onValueChange = { updated ->
                                rows[index] = row.copy(
                                    prizeCategoryText = ContestManager.normalizeDigits(updated).filter(Char::isDigit)
                                )
                            },
                            label = "فئة كرت الجائزة",
                            placeholder = "100",
                            forceLtrContent = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            tag = "contest_group_item_prize_$index"
                        )
                    }

                    if (categories.isNotEmpty()) {
                        val selectedCat = row.prizeCategoryText.toIntOrNull()
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(categories, key = { "${row.localKey}_cat_$it" }) { cat ->
                                val isSelected = selectedCat == cat
                                val stock = CardStore.count(context, cat, SimRouting.SIM1)
                                val chipShape = RoundedCornerShape(10.dp)
                                Surface(
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(chipShape)
                                        .clickable {
                                            rows[index] = row.copy(prizeCategoryText = cat.toString())
                                        },
                                    shape = chipShape,
                                    color = if (isSelected) AlkamelColors.BrandOrangeBright else MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isSelected) Color.White.copy(alpha = 0.28f) else ext.cardBorder
                                    )
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Text(
                                            text = ArabicTextFormat.riyal(cat),
                                            style = MaterialTheme.typography.labelMedium,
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
                }
            }
        }

        // 5. Add Another Question Button
        AlKamelSecondaryButton(
            text = "إضافة سؤال جديد للمجموعة",
            icon = AlKamelIcons.AddCard,
            modifier = Modifier.fillMaxWidth(),
            tag = "contest_group_add_item_button",
            onClick = {
                val inheritedPrize = rows.lastOrNull()?.prizeCategoryText?.takeIf { it.isNotBlank() } ?: defaultPrizeCat
                val key = "row_new_$nextRowCounter"
                nextRowCounter++
                rows.add(
                    EditableGroupQuestionRow(
                        localKey = key,
                        itemId = null,
                        questionText = "",
                        correctAnswer = "",
                        prizeCategoryText = inheritedPrize
                    )
                )
            }
        )

        // 6. Save Group Button
        AlKamelPrimaryButton(
            text = if (existing == null) "حفظ المجموعة وجدولة الأسئلة" else "حفظ تعديلات المجموعة",
            icon = AlKamelIcons.Success,
            modifier = Modifier.fillMaxWidth(),
            tag = "contest_group_save_button",
            onClick = {
                val cleanName = groupName.trim()
                if (cleanName.isBlank()) {
                    Toast.makeText(context, "أدخل اسم المجموعة أولاً", Toast.LENGTH_SHORT).show()
                    return@AlKamelPrimaryButton
                }
                if (invalidTimeWindow) {
                    Toast.makeText(context, "يجب أن يختلف وقت الانتهاء اليومي عن وقت البدء اليومي", Toast.LENGTH_SHORT).show()
                    return@AlKamelPrimaryButton
                }
                if (rows.isEmpty()) {
                    Toast.makeText(context, "أضف سؤالاً واحداً على الأقل داخل المجموعة", Toast.LENGTH_SHORT).show()
                    return@AlKamelPrimaryButton
                }

                val drafts = mutableListOf<ContestGroupQuestionDraft>()
                rows.forEachIndexed { idx, row ->
                    val qText = row.questionText.trim()
                    val ans = ContestManager.normalizeCorrectAnswer(row.correctAnswer)
                    val prize = row.prizeCategoryText.toIntOrNull() ?: 0
                    when {
                        qText.isBlank() -> {
                            Toast.makeText(context, "أدخل نص السؤال رقم ${idx + 1}", Toast.LENGTH_SHORT).show()
                            return@AlKamelPrimaryButton
                        }
                        ans == null -> {
                            Toast.makeText(context, "الإجابة الصحيحة للسؤال رقم ${idx + 1} يجب أن تكون رقماً", Toast.LENGTH_SHORT).show()
                            return@AlKamelPrimaryButton
                        }
                        prize <= 0 -> {
                            Toast.makeText(context, "حدد فئة كرت جائزة صحيحة للسؤال رقم ${idx + 1}", Toast.LENGTH_SHORT).show()
                            return@AlKamelPrimaryButton
                        }
                        else -> drafts.add(
                            ContestGroupQuestionDraft(
                                id = row.itemId,
                                questionText = qText,
                                correctAnswerRaw = ans,
                                prizeCategory = prize
                            )
                        )
                    }
                }

                val saved = if (existing == null) {
                    ContestGroupManager.createGroup(
                        context = context,
                        name = cleanName,
                        startDateKey = startDateKey,
                        dailyStartMinuteOfDay = dailyStartMinute,
                        dailyEndMinuteOfDay = dailyEndMinute,
                        drafts = drafts,
                        enabled = enabled
                    )
                } else {
                    ContestGroupManager.updateGroup(
                        context = context,
                        groupId = existing.id,
                        name = cleanName,
                        startDateKey = startDateKey,
                        dailyStartMinuteOfDay = dailyStartMinute,
                        dailyEndMinuteOfDay = dailyEndMinute,
                        drafts = drafts,
                        enabled = enabled
                    )
                }

                if (saved == null) {
                    Toast.makeText(context, "تعذر حفظ المجموعة؛ تحقق من التواريخ وبيانات الأسئلة", Toast.LENGTH_LONG).show()
                } else {
                    val statusMsg = if (saved.enabled) {
                        "تم حفظ مجموعة «${saved.name}» وجدولة ${saved.items.size} أسئلة يومياً (${saved.formattedDailyWindow()})"
                    } else {
                        "تم حفظ مجموعة «${saved.name}» بوضع الإيقاف المؤقت"
                    }
                    Toast.makeText(context, statusMsg, Toast.LENGTH_LONG).show()
                    onSaved()
                }
            }
        )

        Spacer(modifier = Modifier.size(4.dp))
    }
}

@Composable
private fun GroupPickerTile(
    label: String,
    value: String,
    accent: Color,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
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
        border = BorderStroke(1.dp, accent.copy(alpha = 0.38f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = ext.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Black,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun GroupQuickChip(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    val ext = AlKamelTheme.colors
    val shape = RoundedCornerShape(10.dp)
    Surface(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag(tag)
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = if (selected) AlkamelColors.BrandBlueBright else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (selected) Color.White.copy(alpha = 0.28f) else ext.cardBorder
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}
