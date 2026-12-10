package ye.alkamel.cardsender.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import ye.alkamel.cardsender.SalafniMessageTemplateKey
import ye.alkamel.cardsender.SalafniMessageTemplates
import ye.alkamel.cardsender.SalafniTemplateVariable
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelOutlinedButton
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelRadius
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

/**
 * Renders the «جميع صيغ الرسائل الخاصة بسلفني» tab inside [LoansScreen]'s [LazyColumn].
 */
fun LazyListScope.salafniMessageTemplatesItems(
    templates: List<SalafniMessageTemplateKey>,
    drafts: Map<SalafniMessageTemplateKey, String>,
    savedTemplates: Map<SalafniMessageTemplateKey, String>,
    enabledStates: Map<SalafniMessageTemplateKey, Boolean>,
    hasUnsavedChanges: Boolean,
    customizedCount: Int,
    onDraftChange: (SalafniMessageTemplateKey, String) -> Unit,
    onToggleEnabled: (SalafniMessageTemplateKey, Boolean) -> Unit,
    onSaveSingle: (SalafniMessageTemplateKey) -> Unit,
    onResetSingle: (SalafniMessageTemplateKey) -> Unit,
    onSaveAll: () -> Unit,
    onRequestResetAll: () -> Unit
) {
    val enabledCount = SalafniMessageTemplateKey.entries.count { enabledStates[it] ?: true }

    item(key = "salafni_templates_header") {
        SectionHeader(
            title = "جميع صيغ الرسائل الخاصة بسلفني (${ArabicTextFormat.number(SalafniMessageTemplateKey.entries.size)})"
        )
    }

    item(key = "salafni_templates_summary") {
        SalafniTemplatesToolbarCard(
            totalCount = SalafniMessageTemplateKey.entries.size,
            enabledCount = enabledCount,
            customizedCount = customizedCount,
            hasUnsavedChanges = hasUnsavedChanges,
            onSaveAll = onSaveAll,
            onRequestResetAll = onRequestResetAll
        )
    }

    if (templates.isEmpty()) {
        item(key = "salafni_templates_empty") {
            AlKamelEmptyState(
                icon = AlKamelIcons.SmsTemplate,
                title = "لا توجد صيغ مطابقة للبحث",
                description = "امسح نص البحث لعرض جميع صيغ رسائل خدمة «سلفني»."
            )
        }
    } else {
        items(templates, key = { "salafni_tpl_${it.storageKey}" }) { templateKey ->
            val currentDraft = drafts[templateKey] ?: savedTemplates[templateKey] ?: templateKey.defaultTemplate
            val savedValue = savedTemplates[templateKey] ?: templateKey.defaultTemplate
            val isEnabled = enabledStates[templateKey] ?: true
            SalafniTemplateEditorCard(
                templateKey = templateKey,
                draftValue = currentDraft,
                savedValue = savedValue,
                isEnabled = isEnabled,
                onToggleEnabled = { checked -> onToggleEnabled(templateKey, checked) },
                onValueChange = { onDraftChange(templateKey, it) },
                onSave = { onSaveSingle(templateKey) },
                onReset = { onResetSingle(templateKey) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SalafniTemplatesToolbarCard(
    totalCount: Int,
    enabledCount: Int,
    customizedCount: Int,
    hasUnsavedChanges: Boolean,
    onSaveAll: () -> Unit,
    onRequestResetAll: () -> Unit
) {
    val disabledCount = (totalCount - enabledCount).coerceAtLeast(0)
    AlKamelCard(modifier = Modifier.testTag("salafni_templates_toolbar_card")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "إدارة صيغ رسائل SMS لخدمة سلفني",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            AlKamelBadge(
                label = "مفعّلة: ${ArabicTextFormat.number(enabledCount)} / ${ArabicTextFormat.number(totalCount)}",
                tone = if (disabledCount == 0) BadgeTone.SUCCESS else BadgeTone.WARNING,
                showDot = false,
                modifier = Modifier.testTag("salafni_templates_enabled_count_badge")
            )
        }
        if (customizedCount > 0 || disabledCount > 0) {
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (customizedCount > 0) {
                    AlKamelBadge(
                        label = "معدّلة: ${ArabicTextFormat.number(customizedCount)}",
                        tone = BadgeTone.INFO,
                        showDot = false
                    )
                }
                if (disabledCount > 0) {
                    AlKamelBadge(
                        label = "معطّلة: ${ArabicTextFormat.number(disabledCount)}",
                        tone = BadgeTone.DANGER,
                        showDot = false
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
        Text(
            text = "يمكنك تفعيل أو تعطيل كل صيغة بشكل مستقل وتعديل نصها بحرية؛ الحد الموصى به للرسالة الواحدة هو 69 حرفاً شاملاً فواصل الأسطر، وتُحفظ جميع الإعدادات محلياً وفي النسخ الاحتياطي.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
        ) {
            AlKamelPrimaryButton(
                text = if (hasUnsavedChanges) "حفظ الكل *" else "حفظ الكل",
                icon = AlKamelIcons.Success,
                modifier = Modifier.weight(1f),
                tag = "salafni_tpl_save_all_btn",
                onClick = onSaveAll
            )
            AlKamelOutlinedButton(
                text = "استعادة الكل",
                icon = AlKamelIcons.Restore,
                modifier = Modifier.weight(1f),
                tag = "salafni_tpl_reset_all_btn",
                onClick = onRequestResetAll
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SalafniTemplateEditorCard(
    templateKey: SalafniMessageTemplateKey,
    draftValue: String,
    savedValue: String,
    isEnabled: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    onValueChange: (String) -> Unit,
    onSave: () -> Unit,
    onReset: () -> Unit
) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    val isDirty = draftValue.replace("\r\n", "\n").trim() != savedValue.replace("\r\n", "\n").trim()
    val isCustomized = savedValue.replace("\r\n", "\n").trim() != templateKey.defaultTemplate.trim()
    val charCount = SalafniMessageTemplates.charLength(draftValue)
    val maxLimit = SalafniMessageTemplates.MAX_RECOMMENDED_LENGTH
    val exceedsLimit = charCount > maxLimit
    val previewText = SalafniMessageTemplates.renderTemplate(
        rawTemplate = draftValue.ifBlank { templateKey.defaultTemplate },
        values = templateKey.sampleValues,
        ensureCardNumberIncluded = templateKey.requiresCardNumber
    )

    AlKamelCard(modifier = Modifier.testTag("salafni_tpl_card_${templateKey.storageKey}")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = templateKey.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = templateKey.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.padding(horizontal = 4.dp))
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                AlKamelBadge(
                    label = if (isEnabled) "مفعّلة" else "معطّلة",
                    tone = if (isEnabled) BadgeTone.SUCCESS else BadgeTone.DANGER,
                    showDot = true,
                    modifier = Modifier.testTag("salafni_tpl_status_badge_${templateKey.storageKey}")
                )
                AlKamelBadge(
                    label = when {
                        isDirty -> "غير محفوظة"
                        isCustomized -> "معدّلة"
                        else -> "افتراضية"
                    },
                    tone = when {
                        isDirty -> BadgeTone.WARNING
                        isCustomized -> BadgeTone.INFO
                        else -> BadgeTone.NEUTRAL
                    },
                    showDot = false
                )
            }
        }

        Spacer(modifier = Modifier.height(AlKamelSpacing.xs))

        // Per-template enable/disable toggle row
        Surface(
            shape = RoundedCornerShape(AlKamelRadius.sm),
            color = if (isEnabled) {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = if (ext.isDark) 0.28f else 0.45f)
            },
            border = BorderStroke(
                width = 1.dp,
                color = if (isEnabled) {
                    if (ext.isDark) ext.cardBorder else ext.cardBorderStrong
                } else {
                    MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                }
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AlKamelSpacing.sm, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isEnabled) "الإرسال التلقائي مفعّل" else "الإرسال التلقائي معطّل",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (isEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = if (isEnabled) {
                            "تُرسل هذه الرسالة تلقائياً عند حدوث حالتها."
                        } else {
                            "لن يتم إرسال هذه الرسالة تلقائياً حتى تعيد تفعيلها."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = isEnabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("salafni_tpl_toggle_${templateKey.storageKey}")
                )
            }
        }

        if (!isEnabled) {
            Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
            Surface(
                shape = RoundedCornerShape(AlKamelRadius.sm),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = if (ext.isDark) 0.22f else 0.35f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("salafni_tpl_disabled_banner_${templateKey.storageKey}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = AlKamelSpacing.sm, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = AlKamelIcons.Warning,
                        contentDescription = "تنبيه صيغة معطّلة",
                        tint = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = "تنبيه: هذه الصيغة معطّلة حالياً ولن تُرسل تلقائياً؛ يمكنك تعديلها ومعاينتها وإعادة تفعيلها بأي وقت.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(AlKamelSpacing.sm))

        if (templateKey.variables.isNotEmpty()) {
            Text(
                text = "متغيرات ديناميكية (اضغط للإدراج):",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                templateKey.variables.forEach { variable ->
                    SalafniVariableChip(
                        variable = variable,
                        tag = "salafni_var_${templateKey.storageKey}_${variable.token}",
                        onClick = {
                            val separator = if (draftValue.isNotEmpty() && !draftValue.endsWith(" ") && !draftValue.endsWith("\n") && !draftValue.endsWith("👈")) " " else ""
                            onValueChange(draftValue + separator + variable.token)
                        }
                    )
                }
            }
            Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
        }

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            OutlinedTextField(
                value = draftValue,
                onValueChange = onValueChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("salafni_tpl_input_${templateKey.storageKey}"),
                label = { Text("نص الرسالة", style = MaterialTheme.typography.bodyMedium) },
                placeholder = {
                    Text(
                        text = templateKey.defaultTemplate,
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                isError = exceedsLimit,
                supportingText = {
                    val countText = "عدد الأحرف (شاملاً فواصل الأسطر): ${ArabicTextFormat.number(charCount)} / ${ArabicTextFormat.number(maxLimit)}"
                    val extra = if (templateKey.requiresCardNumber) " • يُنصح ببقاء {رقم_الكرت}" else ""
                    Text(
                        text = countText + extra,
                        color = if (exceedsLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (exceedsLimit) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.testTag("salafni_tpl_counter_${templateKey.storageKey}")
                    )
                },
                textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Rtl),
                singleLine = false,
                minLines = 3,
                maxLines = 7,
                shape = RoundedCornerShape(AlKamelRadius.md),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                    focusedLabelColor = if (exceedsLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    unfocusedLabelColor = if (exceedsLimit) MaterialTheme.colorScheme.error else ext.textMuted,
                    focusedPlaceholderColor = ext.textMuted,
                    unfocusedPlaceholderColor = ext.textMuted,
                    unfocusedBorderColor = if (exceedsLimit) MaterialTheme.colorScheme.error else if (ext.isDark) ext.cardBorder else ext.cardBorderStrong,
                    focusedBorderColor = if (exceedsLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            )
        }

        if (exceedsLimit) {
            val overBy = charCount - maxLimit
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(AlKamelRadius.sm),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = if (ext.isDark) 0.22f else 0.35f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("salafni_tpl_limit_warning_${templateKey.storageKey}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = AlKamelSpacing.sm, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = AlKamelIcons.Warning,
                        contentDescription = "تحذير تجاوز عدد الأحرف",
                        tint = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = "تحذير: تجاوزت الصيغة الحد الموصى به (${ArabicTextFormat.number(maxLimit)} حرفاً) بـ ${ArabicTextFormat.number(overBy)} حرف — قد تُرسل كأكثر من رسالة SMS، ويمكنك الحفظ أو استعادة الافتراضي.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(AlKamelSpacing.xs))

        Surface(
            shape = RoundedCornerShape(AlKamelRadius.sm),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(
                width = 1.dp,
                color = if (ext.isDark) ext.cardBorder else ext.cardBorderStrong
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("salafni_tpl_preview_${templateKey.storageKey}")
        ) {
            Column(
                modifier = Modifier.padding(AlKamelSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isEnabled) "معاينة الرسالة التي تصل للعميل:" else "معاينة النص (معطّلة — لن تُرسل تلقائياً):",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isEnabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = "${ArabicTextFormat.number(SalafniMessageTemplates.charLength(previewText))} حرف",
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.textMuted
                    )
                }
                Text(
                    text = previewText,
                    style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Rtl),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Spacer(modifier = Modifier.height(AlKamelSpacing.sm))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
        ) {
            AlKamelPrimaryButton(
                text = "حفظ التعديلات",
                icon = AlKamelIcons.Success,
                modifier = Modifier.weight(1f),
                tag = "salafni_tpl_save_${templateKey.storageKey}",
                onClick = {
                    if (draftValue.isBlank()) {
                        Toast.makeText(context, "لا يمكن حفظ صيغة فارغة — استخدم «استعادة الافتراضي» بدلاً من ذلك", Toast.LENGTH_SHORT).show()
                    } else {
                        onSave()
                    }
                }
            )
            AlKamelOutlinedButton(
                text = "استعادة الافتراضي",
                icon = AlKamelIcons.Restore,
                modifier = Modifier.weight(1f),
                tag = "salafni_tpl_reset_${templateKey.storageKey}",
                onClick = onReset
            )
        }
    }
}

@Composable
private fun SalafniVariableChip(
    variable: SalafniTemplateVariable,
    tag: String,
    onClick: () -> Unit
) {
    val ext = AlKamelTheme.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(AlKamelRadius.pill),
        color = MaterialTheme.colorScheme.primary.copy(alpha = if (ext.isDark) 0.16f else 0.10f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier
            .heightIn(min = 36.dp)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = variable.token,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = "• ${variable.label}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
