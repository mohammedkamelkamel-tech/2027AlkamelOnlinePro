package ye.alkamel.cardsender.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ye.alkamel.cardsender.AutoWallet
import ye.alkamel.cardsender.WalletMessageParser
import ye.alkamel.cardsender.WalletSubscriber
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelBottomSheet
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTextField
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelRadius
import ye.alkamel.cardsender.ui.theme.AlKamelSizes
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

@Composable
fun WalletEditorSheet(
    editingWallet: AutoWallet?,
    onDismiss: () -> Unit,
    onSave: (name: String, sender: String, sampleMessage: String, enabled: Boolean) -> Unit
) {
    val ext = AlKamelTheme.colors
    var name by remember(editingWallet) { mutableStateOf(editingWallet?.name.orEmpty()) }
    var sender by remember(editingWallet) { mutableStateOf(editingWallet?.senderAddress.orEmpty()) }
    var sampleMessage by remember(editingWallet) { mutableStateOf(editingWallet?.sampleMessage.orEmpty()) }
    var enabled by remember(editingWallet) { mutableStateOf(editingWallet?.enabled ?: true) }

    val analysis = remember(sampleMessage) {
        if (sampleMessage.isBlank()) null else WalletMessageParser.analyzeTemplate(sampleMessage)
    }

    AlKamelBottomSheet(
        title = if (editingWallet == null) "إضافة محفظة جديدة" else "تعديل المحفظة",
        subtitle = "أدخل بيانات المحفظة وألصق نموذج رسالة الحوالة الواردة للتعرف التلقائي على المبلغ والاسم والرصيد.",
        onDismiss = onDismiss
    ) {
        AlKamelTextField(
            value = name,
            onValueChange = { name = it },
            label = "اسم المحفظة",
            placeholder = "مثال: ون كاش أو جوالي أو جيب",
            leadingIcon = AlKamelIcons.Loans,
            tag = "auto_wallet_name_input"
        )

        AlKamelTextField(
            value = sender,
            onValueChange = { sender = it },
            label = "رقم أو معرّف المرسل (Sender)",
            placeholder = "مثال: OneCash أو Jawali أو Jaib",
            leadingIcon = AlKamelIcons.SmsTemplate,
            forceLtrContent = true,
            tag = "auto_wallet_sender_input"
        )

        AlKamelTextField(
            value = sampleMessage,
            onValueChange = { sampleMessage = it },
            label = "صيغة رسالة الحوالة الواردة",
            placeholder = "استلمت 100.00\nمن محمد كامل\nرصيدك1,191.64 ر.ي",
            supportingText = "ألصق رسالة حوالة حقيقية كما تصل من المحفظة؛ سيتعرّف التطبيق تلقائياً على بنية الرسالة.",
            singleLine = false,
            minLines = 4,
            maxLines = 8,
            tag = "auto_wallet_sample_input"
        )

        // Live structural detection preview
        if (analysis != null) {
            val isOk = analysis.isValid
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(AlKamelRadius.md),
                color = if (isOk) ext.successContainer else ext.dangerContainer,
                border = BorderStroke(1.dp, if (isOk) ext.successStroke else ext.dangerStroke)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(AlKamelSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (isOk) AlKamelIcons.Success else AlKamelIcons.Error,
                            contentDescription = null,
                            tint = if (isOk) ext.success else ext.danger,
                            modifier = Modifier.size(AlKamelSizes.iconSmall)
                        )
                        Text(
                            text = if (isOk) "تم تحليل صيغة المحفظة بنجاح" else "تعذر تحليل الصيغة",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (isOk) ext.success else ext.danger
                        )
                    }
                    if (isOk) {
                        val cat = analysis.sampleAmount?.let { WalletMessageParser.toExactCardCategory(it) }
                        Text(
                            text = "• مبلغ الحوالة: ${ArabicTextFormat.ltr(analysis.sampleAmountText)}" +
                                (if (cat != null) " (فئة $cat ريال)" else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "• اسم المحوّل: ${analysis.sampleSenderName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (!analysis.sampleRemainingBalance.isNullOrBlank()) {
                            Text(
                                text = "• الرصيد المتبقي: ${ArabicTextFormat.ltr(analysis.sampleRemainingBalance)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    } else {
                        Text(
                            text = analysis.errorReason,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        if (editingWallet != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("تفعيل التحويل التلقائي للمحفظة", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = if (enabled) "المحفظة تستقبل الرسائل وترسل الكروت تلقائياً"
                        else "المحفظة معطّلة مؤقتاً ولن تعالج أي رسائل",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = enabled, onCheckedChange = { enabled = it })
            }
        }

        Spacer(modifier = Modifier.height(AlKamelSpacing.xxs))

        AlKamelPrimaryButton(
            text = if (editingWallet == null) "حفظ المحفظة وإنشاء التبويب" else "حفظ التعديلات",
            icon = AlKamelIcons.Success,
            enabled = name.isNotBlank() && sender.isNotBlank() && (analysis?.isValid == true),
            modifier = Modifier.fillMaxWidth(),
            tag = "auto_wallet_save_btn",
            onClick = { onSave(name, sender, sampleMessage, enabled) }
        )
    }
}

@Composable
fun SubscriberEditorSheet(
    wallet: AutoWallet,
    editingSubscriber: WalletSubscriber?,
    onDismiss: () -> Unit,
    onSave: (pastedMessage: String, phone: String, fallbackContactName: String) -> Unit
) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    var pastedMessage by remember(editingSubscriber) {
        mutableStateOf(editingSubscriber?.sourceMessage.orEmpty())
    }
    var phone by remember(editingSubscriber) {
        mutableStateOf(editingSubscriber?.phone.orEmpty())
    }
    var pickedContactName by remember(editingSubscriber) {
        mutableStateOf(
            if (editingSubscriber != null && editingSubscriber.sourceMessage.isBlank()) {
                editingSubscriber.extractedName
            } else {
                ""
            }
        )
    }
    var phoneFeedback by remember(editingSubscriber) { mutableStateOf<String?>(null) }
    var phoneFeedbackIsError by remember(editingSubscriber) { mutableStateOf(false) }
    var pendingContactIntent by remember { mutableStateOf<Intent?>(null) }

    val extracted = remember(pastedMessage, wallet.sampleMessage) {
        if (pastedMessage.isBlank()) null
        else WalletMessageParser.extractSubscriberFromMessage(wallet.sampleMessage, pastedMessage)
    }

    fun applyPickedContactResult(data: Intent?, onSecurityError: (() -> Unit)?) {
        try {
            val info = SubscriberContactHelper.extractContactFromPickerResult(context, data)
            if (!info.phone.isNullOrBlank()) {
                phone = info.phone
                val shouldUpdateName = extracted == null &&
                    pastedMessage.isBlank() &&
                    pickedContactName.isBlank() &&
                    !info.displayName.isNullOrBlank()
                if (shouldUpdateName) {
                    pickedContactName = info.displayName!!
                }
                phoneFeedbackIsError = false
                phoneFeedback = if (shouldUpdateName) {
                    "تم جلب الرقم واسم المشترك (${info.displayName}) من جهات الاتصال"
                } else {
                    "تم جلب رقم الجوال من جهات الاتصال بنجاح"
                }
            } else {
                phoneFeedbackIsError = true
                phoneFeedback = "جهة الاتصال المختارة لا تحتوي على رقم جوال صالح؛ يمكنك لصق الرقم أو كتابته يدوياً"
            }
        } catch (_: SecurityException) {
            if (onSecurityError != null) {
                onSecurityError()
            } else {
                phoneFeedbackIsError = true
                phoneFeedback = "يرجى منح صلاحية جهات الاتصال لقراءة الرقم، أو يمكنك لصقه أو كتابته يدوياً"
            }
        } catch (_: Exception) {
            phoneFeedbackIsError = true
            phoneFeedback = "تعذر قراءة الرقم من جهة الاتصال؛ يمكنك لصق الرقم أو كتابته يدوياً"
        }
    }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val deferred = pendingContactIntent
        pendingContactIntent = null
        if (deferred != null) {
            if (granted) {
                applyPickedContactResult(deferred, onSecurityError = null)
            } else {
                phoneFeedbackIsError = true
                phoneFeedback = "تم رفض صلاحية جهات الاتصال؛ يمكنك لصق الرقم من الحافظة أو كتابته يدوياً"
            }
        }
    }

    val contactPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            applyPickedContactResult(result.data) {
                pendingContactIntent = result.data
                contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
            }
        }
    }

    fun launchContactPicker() {
        phoneFeedback = null
        phoneFeedbackIsError = false
        for (intent in SubscriberContactHelper.buildContactPickerIntents()) {
            try {
                contactPickerLauncher.launch(intent)
                return
            } catch (_: Exception) {
                // Try next picker intent
            }
        }
        phoneFeedbackIsError = true
        phoneFeedback = "لا يوجد تطبيق جهات اتصال متاح على هذا الجهاز؛ يمكنك اللصق أو الكتابة يدوياً"
    }

    fun pastePhoneFromClipboard() {
        when (val pasted = SubscriberContactHelper.readPhoneFromClipboard(context)) {
            is SubscriberContactHelper.ClipboardPasteResult.Success -> {
                phone = pasted.phone
                phoneFeedbackIsError = false
                phoneFeedback = "تم لصق رقم الجوال من الحافظة"
            }
            SubscriberContactHelper.ClipboardPasteResult.Empty -> {
                phoneFeedbackIsError = true
                phoneFeedback = "الحافظة فارغة حالياً؛ انسخ رقم الجوال ثم اضغط لصق"
            }
            SubscriberContactHelper.ClipboardPasteResult.NoValidPhone -> {
                phoneFeedbackIsError = true
                phoneFeedback = "النص المنسوخ لا يحتوي على رقم جوال صالح (7 أرقام على الأقل)"
            }
        }
    }

    val usingContactFallbackName = extracted == null && pastedMessage.isBlank() && pickedContactName.isNotBlank()
    val hasValidSubscriberName = extracted != null || usingContactFallbackName

    AlKamelBottomSheet(
        title = if (editingSubscriber == null) "إضافة مشترك جديد" else "تعديل بيانات المشترك",
        subtitle = "محفظة: ${wallet.name} • ألصق رسالة الحوالة كاملة لاستخراج الاسم تلقائياً، واختر رقم الجوال من جهات الاتصال أو ألصقه مباشرة.",
        onDismiss = onDismiss
    ) {
        AlKamelTextField(
            value = pastedMessage,
            onValueChange = { pastedMessage = it },
            label = "صيغة رسالة المشترك (ألصق الرسالة كاملة)",
            placeholder = wallet.sampleMessage.ifBlank { "استلمت 100.00\nمن محمد كامل\nرصيدك1,191.64 ر.ي" },
            singleLine = false,
            minLines = 4,
            maxLines = 8,
            tag = "subscriber_message_input"
        )

        // Automatic name extraction preview (with optional contact name fallback if no message pasted yet)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(AlKamelRadius.md),
            color = when {
                extracted != null -> ext.successContainer
                usingContactFallbackName -> ext.brandBlue.copy(alpha = if (ext.isDark) 0.14f else 0.09f)
                pastedMessage.isBlank() -> MaterialTheme.colorScheme.surfaceVariant
                else -> ext.dangerContainer
            },
            border = BorderStroke(
                1.dp,
                when {
                    extracted != null -> ext.successStroke
                    usingContactFallbackName -> ext.brandBlue.copy(alpha = 0.40f)
                    pastedMessage.isBlank() -> ext.cardBorder
                    else -> ext.dangerStroke
                }
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(AlKamelSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (usingContactFallbackName) "اسم المشترك (من جهات الاتصال)" else "اسم المشترك المستخرج تلقائياً",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (extracted != null) {
                        AlKamelBadge(label = "تم الاستخراج", tone = BadgeTone.SUCCESS, showDot = false)
                    } else if (usingContactFallbackName) {
                        AlKamelBadge(label = "من جهات الاتصال", tone = BadgeTone.INFO, showDot = false)
                    }
                }
                when {
                    extracted != null -> {
                        Text(
                            text = extracted.senderName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = ext.success
                        )
                    }
                    usingContactFallbackName -> {
                        Text(
                            text = pickedContactName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = ext.brandBlue,
                            modifier = Modifier.testTag("subscriber_contact_name_preview")
                        )
                        Text(
                            text = "تم جلب الاسم من جهة الاتصال؛ وعند لصق رسالة الحوالة سيُعتمد الاسم المستخرج من الرسالة تلقائياً.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    pastedMessage.isBlank() -> {
                        Text(
                            text = "بانتظار لصق رسالة الحوالة لاستخراج الاسم تلقائياً أو اختيار جهة اتصال…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    else -> {
                        Text(
                            text = "تعذر استخراج اسم المشترك من هذا النص. تأكد من لصق رسالة حوالة مطابقة لصيغة المحفظة.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.danger
                        )
                    }
                }
            }
        }

        // Phone Input + Quick Contacts Picker & Clipboard Paste Actions
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AlKamelTextField(
                    value = phone,
                    onValueChange = {
                        phone = it
                        phoneFeedback = null
                        phoneFeedbackIsError = false
                    },
                    label = "رقم جوال المشترك (لإرسال رقم الكرت)",
                    placeholder = "مثال: 772072056",
                    leadingIcon = AlKamelIcons.SmsTemplate,
                    forceLtrContent = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.weight(1f),
                    tag = "subscriber_phone_input"
                )

                Surface(
                    onClick = { launchContactPicker() },
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .size(width = 50.dp, height = 56.dp)
                        .testTag("subscriber_pick_contact_btn"),
                    shape = RoundedCornerShape(AlKamelRadius.md),
                    color = ext.brandBlue.copy(alpha = if (ext.isDark) 0.18f else 0.11f),
                    border = BorderStroke(1.dp, ext.brandBlue.copy(alpha = if (ext.isDark) 0.45f else 0.35f))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Contacts,
                            contentDescription = "اختيار من جهات الاتصال",
                            tint = ext.brandBlue,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Surface(
                    onClick = { pastePhoneFromClipboard() },
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .size(width = 50.dp, height = 56.dp)
                        .testTag("subscriber_paste_phone_btn"),
                    shape = RoundedCornerShape(AlKamelRadius.md),
                    color = ext.brandOrange.copy(alpha = if (ext.isDark) 0.18f else 0.11f),
                    border = BorderStroke(1.dp, ext.brandOrange.copy(alpha = if (ext.isDark) 0.45f else 0.35f))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.ContentPaste,
                            contentDescription = "لصق الرقم من الحافظة",
                            tint = ext.brandOrange,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            if (!phoneFeedback.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                        .testTag("subscriber_phone_feedback"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (phoneFeedbackIsError) AlKamelIcons.Warning else AlKamelIcons.Success,
                        contentDescription = null,
                        tint = if (phoneFeedbackIsError) ext.danger else ext.success,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = phoneFeedback!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (phoneFeedbackIsError) ext.danger else ext.success
                    )
                }
            } else {
                Text(
                    text = "اختر من جهات الاتصال، أو الصق الرقم من الحافظة بنقرة واحدة، أو اكتبه يدوياً.",
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.textMuted,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(AlKamelSpacing.xxs))

        AlKamelPrimaryButton(
            text = "حفظ المشترك",
            icon = AlKamelIcons.Success,
            enabled = hasValidSubscriberName && WalletMessageParser.normalizePhone(phone).length >= 7,
            modifier = Modifier.fillMaxWidth(),
            tag = "subscriber_save_btn",
            onClick = { onSave(pastedMessage, phone, pickedContactName) }
        )
    }
}
