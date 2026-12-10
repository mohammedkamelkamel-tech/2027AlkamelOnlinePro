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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ye.alkamel.cardsender.StorageConstants
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelOutlinedButton
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTextField
import ye.alkamel.cardsender.ui.components.AlKamelTopBar
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelRadius
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

@Composable
fun MessageSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(StorageConstants.PREF_MESSAGE_SETTINGS, Context.MODE_PRIVATE) }
    val defaultTemplate = ye.alkamel.cardsender.CardMessageTemplates.DEFAULT_TEMPLATE

    var sim1Template by rememberSaveable {
        mutableStateOf(ye.alkamel.cardsender.CardMessageTemplates.loadForSim(context, 1))
    }
    var sim2Template by rememberSaveable {
        mutableStateOf(ye.alkamel.cardsender.CardMessageTemplates.loadForSim(context, 2))
    }

    val maxLen = ye.alkamel.cardsender.CardMessageTemplates.MAX_LENGTH
    val sim1Valid = sim1Template.length <= maxLen
    val sim2Valid = sim2Template.length <= maxLen

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = "إعدادات نصوص الرسائل",
            subtitle = "الحد الأقصى 44 حرفاً لكل شريحة قبل رقم الكرت",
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("نص رسالة ${ArabicTextFormat.simLabel(1)}", style = MaterialTheme.typography.titleMedium)
                        AlKamelBadge(
                            label = "${sim1Template.length} / $maxLen",
                            tone = if (sim1Valid) BadgeTone.SIM1 else BadgeTone.DANGER,
                            showDot = false
                        )
                    }
                    Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                    AlKamelTextField(
                        value = sim1Template,
                        onValueChange = { sim1Template = it },
                        label = "قالب رسالة الشريحة الأولى",
                        errorText = if (!sim1Valid) "يجب ألا يتجاوز النص $maxLen حرفاً" else null,
                        supportingText = "استخدم {السعر} ليتم استبداله بقيمة الكرت تلقائياً",
                        singleLine = false,
                        minLines = 3,
                        maxLines = 5,
                        tag = "msg_sim1_input"
                    )
                    Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                    PreviewSmsBubble(sim1Template)
                }
            }

            item {
                AlKamelCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("نص رسالة ${ArabicTextFormat.simLabel(2)}", style = MaterialTheme.typography.titleMedium)
                        AlKamelBadge(
                            label = "${sim2Template.length} / $maxLen",
                            tone = if (sim2Valid) BadgeTone.SIM2 else BadgeTone.DANGER,
                            showDot = false
                        )
                    }
                    Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                    AlKamelTextField(
                        value = sim2Template,
                        onValueChange = { sim2Template = it },
                        label = "قالب رسالة الشريحة الثانية",
                        errorText = if (!sim2Valid) "يجب ألا يتجاوز النص $maxLen حرفاً" else null,
                        supportingText = "استخدم {السعر} ليتم استبداله بقيمة الكرت تلقائياً",
                        singleLine = false,
                        minLines = 3,
                        maxLines = 5,
                        tag = "msg_sim2_input"
                    )
                    Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                    PreviewSmsBubble(sim2Template)
                }
            }

            item {
                AlKamelPrimaryButton(
                    text = "حفظ نصوص الشريحتين",
                    icon = AlKamelIcons.Success,
                    modifier = Modifier.fillMaxWidth(),
                    tag = "msg_save_btn",
                    onClick = {
                        if (sim1Template.length > maxLen || sim2Template.length > maxLen) {
                            Toast.makeText(context, "يجب ألا يتجاوز نص كل شريحة 44 حرفًا", Toast.LENGTH_LONG).show()
                        } else {
                            prefs.edit()
                                .putString("template", sim1Template)
                                .putString("template_sim1", sim1Template)
                                .putString("template_sim2", sim2Template)
                                .apply()
                            Toast.makeText(context, "تم حفظ نصوص SIM1 و SIM2 بنجاح", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }

            item {
                AlKamelOutlinedButton(
                    text = "استعادة النص الافتراضي",
                    icon = AlKamelIcons.Restore,
                    modifier = Modifier.fillMaxWidth(),
                    tag = "msg_reset_btn",
                    onClick = {
                        sim1Template = defaultTemplate
                        sim2Template = defaultTemplate
                    }
                )
            }

            item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
        }
    }
}

@Composable
private fun PreviewSmsBubble(template: String) {
    val rendered = template
        .replace("\\r\\n", "\n")
        .replace("\\n", "\n")
        .replace("{السعر}", "250") + "1846693320"
    Surface(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(AlKamelRadius.sm),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(AlKamelSpacing.sm)) {
            Text(
                text = "معاينة الرسالة التي تصل للعميل:",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = rendered, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
