package ye.alkamel.cardsender.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ye.alkamel.cardsender.ContestEntryStatus
import ye.alkamel.cardsender.ContestManager
import ye.alkamel.cardsender.ContestQuestion
import ye.alkamel.cardsender.ContestQuestionGroup
import ye.alkamel.cardsender.ContestQuestionStatus
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelIconActionButton
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelSecondaryButton
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelRadius
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelColors
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun isQuestionEnded(question: ContestQuestion, nowMillis: Long): Boolean {
    return question.status == ContestQuestionStatus.ENDED ||
        question.status == ContestQuestionStatus.SETTLED ||
        nowMillis >= question.endsAtMillis
}

internal fun formatQuestionDateOnly(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))

internal fun formatQuestionTimeOnly(millis: Long): String =
    SimpleDateFormat("HH:mm", Locale.US).format(Date(millis))

internal fun formatQuestionScheduleDateLine(question: ContestQuestion): String {
    val startDate = formatQuestionDateOnly(question.startsAtMillis)
    val endDate = formatQuestionDateOnly(question.endsAtMillis)
    val startTime = formatQuestionTimeOnly(question.startsAtMillis)
    val endTime = formatQuestionTimeOnly(question.endsAtMillis)
    return if (startDate == endDate) {
        "تاريخ السؤال: ${ArabicTextFormat.ltr(startDate)} • من ${ArabicTextFormat.ltr(startTime)} إلى ${ArabicTextFormat.ltr(endTime)}"
    } else {
        "من ${ArabicTextFormat.ltr("$startDate $startTime")} إلى ${ArabicTextFormat.ltr("$endDate $endTime")}"
    }
}

@Composable
internal fun ContestRuleLine(number: String, text: String) {
    val ext = AlKamelTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(ext.brandBlue.copy(alpha = if (ext.isDark) 0.18f else 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = number,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Black,
                color = ext.brandBlue
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = if (ext.isDark) AlkamelColors.DarkTextSecondary else AlkamelColors.LightTextSecondary,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
internal fun ContestGroupCard(
    group: ContestQuestionGroup,
    groupQuestions: List<ContestQuestion>,
    nowMillis: Long,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onToggleEnabled: () -> Unit,
    onDelete: () -> Unit
) {
    val ext = AlKamelTheme.colors
    val titleColor = if (ext.isDark) AlkamelColors.DarkTextPrimary else AlkamelColors.LightTextPrimary

    val endedInGroup = groupQuestions.count { isQuestionEnded(it, nowMillis) }
    val activeInGroup = groupQuestions.count { it.status == ContestQuestionStatus.ACTIVE && !isQuestionEnded(it, nowMillis) }
    val scheduledInGroup = groupQuestions.count { it.status == ContestQuestionStatus.SCHEDULED && !isQuestionEnded(it, nowMillis) }
    val awardedInGroup = groupQuestions.sumOf { it.awardedCount }
    val totalCount = maxOf(group.items.size, groupQuestions.size)

    val accent = when {
        !group.enabled -> ext.textMuted
        activeInGroup > 0 -> ext.brandOrange
        scheduledInGroup > 0 -> ext.brandBlue
        endedInGroup > 0 -> ext.brandRed
        else -> ext.brandBlue
    }

    AlKamelCard(
        onClick = onOpen,
        accentColor = accent,
        accentRightBarColor = accent,
        tag = "contest_group_card_${group.id}"
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header row: status + question count + management icon actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    AlKamelBadge(
                        label = if (group.enabled) "نشطة يومياً" else "متوقفة مؤقتاً",
                        tone = if (group.enabled) BadgeTone.SUCCESS else BadgeTone.WARNING,
                        showDot = true
                    )
                    AlKamelBadge(
                        label = "${ArabicTextFormat.number(totalCount)} أسئلة",
                        tone = BadgeTone.INFO,
                        showDot = false
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    AlKamelIconActionButton(
                        icon = AlKamelIcons.Edit,
                        contentDescription = "تعديل المجموعة",
                        tint = ext.brandBlue,
                        containerColor = ext.infoContainer,
                        tag = "contest_group_edit_${group.id}",
                        onClick = onEdit
                    )
                    AlKamelIconActionButton(
                        icon = AlKamelIcons.Maintenance,
                        contentDescription = if (group.enabled) "إيقاف المجموعة مؤقتاً" else "تفعيل المجموعة",
                        tint = if (group.enabled) ext.brandOrange else ext.success,
                        containerColor = if (group.enabled) ext.brandOrange.copy(alpha = 0.14f) else ext.success.copy(alpha = 0.14f),
                        tag = "contest_group_toggle_${group.id}",
                        onClick = onToggleEnabled
                    )
                    AlKamelIconActionButton(
                        icon = AlKamelIcons.Delete,
                        contentDescription = "حذف المجموعة",
                        tint = ext.brandRed,
                        containerColor = ext.dangerContainer,
                        tag = "contest_group_delete_${group.id}",
                        onClick = onDelete
                    )
                }
            }

            // Group Title
            Text(
                text = group.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black,
                color = titleColor
            )

            // Daily schedule + start date
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ContestInfoChip(
                    label = "التوقيت اليومي",
                    value = ArabicTextFormat.ltr(group.formattedDailyWindow()),
                    accent = ext.brandBlue,
                    modifier = Modifier.weight(1.15f)
                )
                ContestInfoChip(
                    label = "تاريخ البدء",
                    value = ArabicTextFormat.ltr(group.startDateKey),
                    accent = ext.brandOrange,
                    modifier = Modifier.weight(0.85f)
                )
            }

            // Status summary counters (نشط / مجدول / منتهي / تم الصرف)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ContestMiniCounter("نشط", activeInGroup, ext.brandOrange, Modifier.weight(1f))
                ContestMiniCounter("مجدول", scheduledInGroup, ext.brandBlue, Modifier.weight(1f))
                ContestMiniCounter("منتهي", endedInGroup, ext.brandRed, Modifier.weight(1f))
                ContestMiniCounter("تم الصرف", awardedInGroup, ext.success, Modifier.weight(1f))
            }

            // Tap affordance footer
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = accent.copy(alpha = if (ext.isDark) 0.14f else 0.08f),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.24f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "اضغط لعرض أسئلة المجموعة (${ArabicTextFormat.number(groupQuestions.size)})",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = accent
                    )
                    Icon(
                        imageVector = AlKamelIcons.Chevron,
                        contentDescription = "فتح أسئلة المجموعة",
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun StandaloneQuestionsGroupCard(
    standaloneQuestions: List<ContestQuestion>,
    nowMillis: Long,
    onOpen: () -> Unit
) {
    val ext = AlKamelTheme.colors
    val titleColor = if (ext.isDark) AlkamelColors.DarkTextPrimary else AlkamelColors.LightTextPrimary

    val endedCount = standaloneQuestions.count { isQuestionEnded(it, nowMillis) }
    val activeCount = standaloneQuestions.count { it.status == ContestQuestionStatus.ACTIVE && !isQuestionEnded(it, nowMillis) }
    val scheduledCount = standaloneQuestions.count { it.status == ContestQuestionStatus.SCHEDULED && !isQuestionEnded(it, nowMillis) }
    val awardedCount = standaloneQuestions.sumOf { it.awardedCount }

    val accent = when {
        activeCount > 0 -> ext.brandOrange
        scheduledCount > 0 -> ext.brandBlue
        else -> ext.brandRed
    }

    AlKamelCard(
        onClick = onOpen,
        accentColor = accent,
        accentRightBarColor = accent,
        tag = "contest_group_card_standalone"
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AlKamelBadge(
                    label = "أسئلة فردية",
                    tone = BadgeTone.GOLD,
                    showDot = true
                )
                AlKamelBadge(
                    label = "${ArabicTextFormat.number(standaloneQuestions.size)} سؤال",
                    tone = BadgeTone.INFO,
                    showDot = false
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "الأسئلة الفردية المستقلة",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Black,
                    color = titleColor
                )
                Text(
                    text = "الأسئلة المنشأة يدوياً أو المجدولة بشكل فردي خارج المجموعات",
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.textMuted
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ContestMiniCounter("نشط", activeCount, ext.brandOrange, Modifier.weight(1f))
                ContestMiniCounter("مجدول", scheduledCount, ext.brandBlue, Modifier.weight(1f))
                ContestMiniCounter("منتهي", endedCount, ext.brandRed, Modifier.weight(1f))
                ContestMiniCounter("تم الصرف", awardedCount, ext.success, Modifier.weight(1f))
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = accent.copy(alpha = if (ext.isDark) 0.14f else 0.08f),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.24f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "اضغط لعرض الأسئلة الفردية (${ArabicTextFormat.number(standaloneQuestions.size)})",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = accent
                    )
                    Icon(
                        imageVector = AlKamelIcons.Chevron,
                        contentDescription = "فتح الأسئلة الفردية",
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun ContestQuestionCard(
    question: ContestQuestion,
    nowMillis: Long,
    availableStock: Int,
    onViewParticipants: () -> Unit,
    onEdit: () -> Unit,
    onEndEarly: () -> Unit,
    onRetryPrizes: () -> Unit,
    onDelete: () -> Unit
) {
    val ext = AlKamelTheme.colors
    val titleColor = if (ext.isDark) AlkamelColors.DarkTextPrimary else AlkamelColors.LightTextPrimary
    val ended = isQuestionEnded(question, nowMillis)

    // Clear visual distinction:
    // - Ended / Settled -> high-contrast crimson accent bar & border + prominent "منتهي" danger badge
    // - Active -> vibrant orange accent bar & live countdown
    // - Scheduled -> vibrant blue accent bar & starts-in badge
    val accent = when {
        ended -> ext.brandRed
        question.status == ContestQuestionStatus.ACTIVE -> ext.brandOrange
        else -> ext.brandBlue
    }
    val retryableCount = question.entries.count {
        it.status == ContestEntryStatus.WINNER_NO_STOCK ||
            (it.status == ContestEntryStatus.WINNER_SEND_FAILED && it.prizeCard.isBlank())
    }
    val startsIn = question.startsInMillis(nowMillis)
    val remaining = question.remainingMillis(nowMillis)

    AlKamelCard(
        accentColor = if (ended) ext.brandRed.copy(alpha = 0.72f) else accent,
        accentRightBarColor = accent,
        tag = "contest_question_card_${question.id}"
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header row: status badges (distinct "منتهي" badge for expired questions) + edit/delete
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    if (ended) {
                        AlKamelBadge(
                            label = "منتهي",
                            tone = BadgeTone.DANGER,
                            showDot = true,
                            modifier = Modifier.testTag("contest_ended_badge_${question.id}")
                        )
                        if (question.status == ContestQuestionStatus.SETTLED) {
                            AlKamelBadge(
                                label = "تم الفرز والصرف",
                                tone = BadgeTone.SUCCESS,
                                showDot = false
                            )
                        }
                    } else if (question.status == ContestQuestionStatus.SCHEDULED) {
                        AlKamelBadge(
                            label = question.status.labelAr,
                            tone = BadgeTone.INFO,
                            showDot = true
                        )
                        AlKamelBadge(
                            label = "يبدأ: ${formatRemainingCountdown(startsIn)}",
                            tone = BadgeTone.INFO,
                            showDot = false
                        )
                    } else {
                        AlKamelBadge(
                            label = question.status.labelAr,
                            tone = BadgeTone.GOLD,
                            showDot = true
                        )
                        AlKamelBadge(
                            label = formatRemainingCountdown(remaining),
                            tone = BadgeTone.INFO,
                            showDot = false
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!ended && (question.status == ContestQuestionStatus.ACTIVE || question.status == ContestQuestionStatus.SCHEDULED)) {
                        AlKamelIconActionButton(
                            icon = AlKamelIcons.Edit,
                            contentDescription = "تعديل السؤال",
                            tint = ext.brandBlue,
                            containerColor = ext.infoContainer,
                            tag = "contest_edit_${question.id}",
                            onClick = onEdit
                        )
                    }
                    AlKamelIconActionButton(
                        icon = AlKamelIcons.Delete,
                        contentDescription = "حذف السؤال",
                        tint = ext.brandRed,
                        containerColor = ext.dangerContainer,
                        tag = "contest_delete_${question.id}",
                        onClick = onDelete
                    )
                }
            }

            // Prominent Question Date & Scheduled Start/End Banner
            val dateBannerTint = if (ended) ext.brandRed else ext.brandBlue
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("contest_question_date_${question.id}"),
                shape = RoundedCornerShape(12.dp),
                color = dateBannerTint.copy(alpha = if (ext.isDark) 0.16f else 0.09f),
                border = BorderStroke(1.dp, dateBannerTint.copy(alpha = if (ended) 0.42f else 0.28f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = AlKamelIcons.Calendar,
                        contentDescription = "تاريخ السؤال",
                        tint = dateBannerTint,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = formatQuestionScheduleDateLine(question),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Black,
                            color = if (ended) ext.brandRed else titleColor
                        )
                        val subDateLine = if (ended) {
                            "انتهى وقت هذا السؤال (${formatDurationMinutesAr(question.durationMinutes)})" +
                                if (question.formattedSettledTime().isNotBlank()) " • تم الفرز: ${ArabicTextFormat.ltr(question.formattedSettledTime())}" else ""
                        } else {
                            "المدة: ${formatDurationMinutesAr(question.durationMinutes)}" +
                                if (question.groupName.isNotBlank()) " • ${question.groupName}" else ""
                        }
                        Text(
                            text = subDateLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (ended) ext.brandRed.copy(alpha = 0.85f) else ext.textMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Question text
            Text(
                text = question.questionText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black,
                color = if (ended) titleColor.copy(alpha = 0.82f) else titleColor
            )

            // Answer + Prize + SIM Stock details row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ContestInfoChip(
                    label = "الإجابة الصحيحة",
                    value = "ج ${ArabicTextFormat.ltr(question.correctAnswer)}",
                    accent = ext.brandBlue,
                    modifier = Modifier.weight(1f)
                )
                ContestInfoChip(
                    label = "الجائزة",
                    value = "${ArabicTextFormat.riyal(question.prizeCategory)} • متاح ${ArabicTextFormat.number(availableStock)}",
                    accent = if (availableStock > 0) ext.brandOrange else ext.brandRed,
                    modifier = Modifier.weight(1.35f)
                )
            }

            // Optional duplicate / daily-cap notice line
            val dupSuffix = if (question.duplicateIgnoredCount > 0) {
                "إجابات مكررة غير معتمدة: ${ArabicTextFormat.number(question.duplicateIgnoredCount)}"
            } else {
                ""
            }
            val dailyCapSuffix = if (question.alreadyAwardedTodayCount > 0) {
                "فائز سابق اليوم: ${ArabicTextFormat.number(question.alreadyAwardedTodayCount)}"
            } else {
                ""
            }
            val notesLine = listOf(dupSuffix, dailyCapSuffix).filter { it.isNotBlank() }.joinToString(" • ")
            if (notesLine.isNotBlank()) {
                Text(
                    text = notesLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.textMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Participant & Winner counters row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ContestMiniCounter("مؤهلون", question.acceptedCount, ext.brandBlue, Modifier.weight(1f))
                ContestMiniCounter("غير مؤهل", question.rejectedIneligibleCount, ext.textMuted, Modifier.weight(1f))
                ContestMiniCounter("الفائزون", question.winnersCount, ext.brandOrange, Modifier.weight(1f))
                ContestMiniCounter("تم الصرف", question.awardedCount, ext.success, Modifier.weight(1f))
            }

            // Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AlKamelSecondaryButton(
                    text = "المشاركون والفائزون (${ArabicTextFormat.number(question.entries.size)})",
                    icon = AlKamelIcons.Subscribers,
                    modifier = Modifier.weight(1f),
                    tag = "contest_participants_${question.id}",
                    onClick = onViewParticipants
                )
                if (!ended && question.status == ContestQuestionStatus.ACTIVE) {
                    AlKamelPrimaryButton(
                        text = "فرز الآن",
                        icon = AlKamelIcons.Success,
                        modifier = Modifier.weight(0.75f),
                        tag = "contest_end_early_${question.id}",
                        onClick = onEndEarly
                    )
                }
            }

            if (retryableCount > 0) {
                AlKamelPrimaryButton(
                    text = "إعادة صرف الجوائز المتبقية (${ArabicTextFormat.number(retryableCount)})",
                    icon = AlKamelIcons.Refresh,
                    modifier = Modifier.fillMaxWidth(),
                    tag = "contest_retry_prizes_${question.id}",
                    onClick = onRetryPrizes
                )
            }
        }
    }
}

@Composable
internal fun ContestInfoChip(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val ext = AlKamelTheme.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(AlKamelRadius.md),
        color = accent.copy(alpha = if (ext.isDark) 0.14f else 0.09f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.30f))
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
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Black,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun ContestMiniCounter(
    label: String,
    value: Int,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val ext = AlKamelTheme.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (ext.isDark) 0.55f else 0.70f),
        border = BorderStroke(1.dp, ext.cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = ArabicTextFormat.number(value),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Black,
                color = accent
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = ext.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
