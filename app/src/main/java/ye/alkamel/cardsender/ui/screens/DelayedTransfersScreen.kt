package ye.alkamel.cardsender.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alkamel.sales.ui.graphics3d.Interactive3DBentoCard
import ye.alkamel.cardsender.CardStore
import ye.alkamel.cardsender.DelayedAlertDecision
import ye.alkamel.cardsender.DelayedGuardStatus
import ye.alkamel.cardsender.DelayedManualDispatch
import ye.alkamel.cardsender.DelayedSendStatus
import ye.alkamel.cardsender.DelayedTransferAlert
import ye.alkamel.cardsender.DelayedTransferManager
import ye.alkamel.cardsender.SimRouting
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelConfirmDialog
import ye.alkamel.cardsender.ui.components.AlKamelDangerButton
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelFilterChip
import ye.alkamel.cardsender.ui.components.AlKamelOutlinedButton
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelSecondaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTextField
import ye.alkamel.cardsender.ui.components.AlKamelTopBar
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.components.KpiStatCard
import ye.alkamel.cardsender.ui.components.QuickCardDispatcher
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelColors
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

private enum class DelayedTab(val label: String, val tag: String) {
    ALERTS("تنبيهات الإشعارات المتأخرة", "delayed_tab_alerts"),
    GUARDS("الصرف اليدوي المحمي", "delayed_tab_guards")
}

@Composable
fun DelayedTransfersScreen(
    onBack: () -> Unit,
    onDataChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    val ledgerVersion by DelayedTransferManager.changes.collectAsStateWithLifecycle()
    var stockRefresh by remember { mutableIntStateOf(0) }

    var selectedSim by remember { mutableIntStateOf(SimRouting.SIM1) }
    var phoneInput by remember { mutableStateOf("") }
    var noteInput by remember { mutableStateOf("") }
    var selectedTab by remember { mutableStateOf(DelayedTab.ALERTS) }
    var pendingAllowAlert by remember { mutableStateOf<DelayedTransferAlert?>(null) }

    val categoriesForSim = remember(selectedSim, stockRefresh, ledgerVersion) {
        CardStore.categories(context, selectedSim).sorted()
    }
    var selectedCategory by remember(selectedSim, categoriesForSim) {
        mutableStateOf(categoriesForSim.firstOrNull { CardStore.count(context, it, selectedSim) > 0 } ?: categoriesForSim.firstOrNull())
    }

    val alerts = remember(ledgerVersion) { DelayedTransferManager.alerts(context) }
    val dispatches = remember(ledgerVersion) { DelayedTransferManager.manualDispatches(context) }
    val pendingAlertsCount = remember(alerts) { alerts.count { it.decision == DelayedAlertDecision.PENDING_DECISION } }
    val activeGuardsCount = remember(dispatches) { dispatches.count { it.isGuardActive() } }

    val contactPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val extracted = QuickCardDispatcher.extractPhoneFromPickerResult(context, result.data)
            if (!extracted.isNullOrBlank()) {
                phoneInput = extracted
            } else {
                Toast.makeText(context, "لم يتم العثور على رقم صالح لجهة الاتصال", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            contactPickerLauncher.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
        } else {
            Toast.makeText(context, "يرجى منح صلاحية جهات الاتصال لاختيار الرقم", Toast.LENGTH_SHORT).show()
        }
    }

    fun launchContactPicker() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            contactPickerLauncher.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
        } else {
            contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("delayed_transfers_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = "الحوالات المتأخرة",
            subtitle = if (pendingAlertsCount > 0) {
                "${ArabicTextFormat.number(pendingAlertsCount)} إشعار متأخر بانتظار قرارك"
            } else {
                "إرسال فوري وحماية تلقائية ضد تكرار الإشعار المتأخر"
            },
            onBack = onBack
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("delayed_transfers_list"),
            contentPadding = PaddingValues(
                horizontal = AlKamelSpacing.screenHorizontal,
                vertical = AlKamelSpacing.sm
            ),
            verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
        ) {
            // 1. KPI Overview Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
                ) {
                    KpiStatCard(
                        title = "تنبيهات معلّقة",
                        value = ArabicTextFormat.number(pendingAlertsCount),
                        subtitle = if (pendingAlertsCount > 0) "تحتاج قرارك الآن" else "لا توجد تنبيهات",
                        icon = AlKamelIcons.Warning,
                        accentColor = if (pendingAlertsCount > 0) ext.brandRed else ext.success,
                        modifier = Modifier.weight(1f)
                    )
                    KpiStatCard(
                        title = "حمايات نشطة",
                        value = ArabicTextFormat.number(activeGuardsCount),
                        subtitle = "منع الصرف التلقائي المتأخر",
                        icon = AlKamelIcons.License,
                        accentColor = ext.brandBlue,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 2. Immediate Manual Card Dispatch Form
            item {
                Interactive3DBentoCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    darkTheme = ext.isDark
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "صرف يدوي فوري عند تأخر الإشعار",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Black,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "يسحب الكرت فوراً ويحميك من صرف كرت ثاني إذا وصل الإشعار بعد ساعة أو أكثر.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ext.textMuted
                                )
                            }
                            AlKamelBadge(label = "قسم مستقل", tone = BadgeTone.INFO, showDot = false)
                        }

                        // SIM 1 / SIM 2 Selector
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SimChoicePill(
                                label = "SIM 1",
                                selected = selectedSim == SimRouting.SIM1,
                                onClick = { selectedSim = SimRouting.SIM1 },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("delayed_sim_1")
                            )
                            SimChoicePill(
                                label = "SIM 2",
                                selected = selectedSim == SimRouting.SIM2,
                                onClick = { selectedSim = SimRouting.SIM2 },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("delayed_sim_2")
                            )
                        }

                        val (resolvedTargetPhone, matchedAlternateId) = remember(phoneInput, selectedSim) {
                            DelayedTransferManager.resolvePhoneOrAlternate(context, phoneInput, selectedSim)
                        }

                        // Phone / Alternate ID Input + Contacts Picker
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AlKamelTextField(
                                value = phoneInput,
                                onValueChange = { phoneInput = it },
                                label = "رقم المشترك أو الرقم البديل",
                                placeholder = "مثال: 772072056 أو الرقم البديل المسجّل",
                                supportingText = if (!matchedAlternateId.isNullOrBlank() && resolvedTargetPhone.length >= 7) {
                                    "تم ربط الرقم البديل ($matchedAlternateId) بالرقم: $resolvedTargetPhone"
                                } else null,
                                forceLtrContent = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                modifier = Modifier.weight(1f),
                                tag = "delayed_phone_input"
                            )
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = ext.surfaceElevated,
                                border = BorderStroke(1.dp, if (ext.isDark) ext.cardBorder else ext.cardBorderStrong),
                                modifier = Modifier
                                    .size(52.dp)
                                    .testTag("delayed_pick_contact_btn")
                            ) {
                                IconButton(onClick = ::launchContactPicker) {
                                    Icon(
                                        imageVector = Icons.Rounded.Contacts,
                                        contentDescription = "اختيار من جهات الاتصال",
                                        tint = ext.brandBlue
                                    )
                                }
                            }
                        }

                        // Category Selector with live stock counts
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "اختر فئة الكرت (${SimRouting.label(selectedSim)}):",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (categoriesForSim.isEmpty()) {
                                Text(
                                    text = "لا توجد فئات مضافة لهذه الشريحة.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ext.brandRed
                                )
                            } else {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(categoriesForSim) { cat ->
                                        val stock = CardStore.count(context, cat, selectedSim)
                                        val isSelected = selectedCategory == cat
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = if (isSelected) {
                                                if (ext.isDark) ext.brandOrange.copy(alpha = 0.18f) else AlkamelColors.BrandOrangeSoft
                                            } else ext.surfaceElevated,
                                            border = BorderStroke(
                                                width = if (isSelected) 1.5.dp else 1.dp,
                                                color = if (isSelected) ext.brandOrange else if (ext.isDark) ext.cardBorder else ext.cardBorderStrong
                                            ),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .clickable { selectedCategory = cat }
                                                .testTag("delayed_cat_$cat")
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                Text(
                                                    text = ArabicTextFormat.riyal(cat),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = if (isSelected) {
                                                        if (ext.isDark) ext.brandOrange else AlkamelColors.BrandOrangeDeep
                                                    } else MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = "المتاح: ${ArabicTextFormat.number(stock)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (stock > 0) ext.textMuted else ext.brandRed
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        AlKamelTextField(
                            value = noteInput,
                            onValueChange = { noteInput = it },
                            label = "ملاحظة اختيارية (اسم المحفظة أو مرجع التحويل)",
                            placeholder = "مثال: جيب — تأخر الإشعار",
                            tag = "delayed_note_input"
                        )

                        val canDispatch = resolvedTargetPhone.length >= 7 &&
                            selectedCategory != null &&
                            CardStore.count(context, selectedCategory!!, selectedSim) > 0

                        AlKamelPrimaryButton(
                            text = "إرسال الكرت الآن وتفعيل الحماية",
                            icon = AlKamelIcons.Send,
                            enabled = canDispatch,
                            onClick = {
                                val cat = selectedCategory ?: return@AlKamelPrimaryButton
                                val outcome = DelayedTransferManager.dispatchManualCard(
                                    context = context,
                                    rawPhone = phoneInput,
                                    amount = cat,
                                    sim = selectedSim,
                                    note = noteInput
                                )
                                Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
                                if (outcome.success) {
                                    phoneInput = ""
                                    noteInput = ""
                                    stockRefresh++
                                    onDataChanged()
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            tag = "delayed_dispatch_btn"
                        )
                    }
                }
            }

            // 3. Tabs Switcher
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DelayedTab.entries.forEach { tab ->
                        val count = if (tab == DelayedTab.ALERTS) alerts.size else dispatches.size
                        AlKamelFilterChip(
                            label = "${tab.label} (${ArabicTextFormat.number(count)})",
                            selected = selectedTab == tab,
                            onClick = { selectedTab = tab },
                            modifier = Modifier.weight(1f),
                            tag = tab.tag
                        )
                    }
                }
            }

            // 4. Tab Content
            if (selectedTab == DelayedTab.ALERTS) {
                item { SectionHeader(title = "سجل الإشعارات المتأخرة المضبوطة") }
                if (alerts.isEmpty()) {
                    item {
                        AlKamelEmptyState(
                            icon = AlKamelIcons.Notifications,
                            title = "لا توجد إشعارات متأخرة حتى الآن",
                            description = "عند وصول أي إشعار محفظة متأخر لمشترك تم صرف كرت له يدوياً، سيظهر هنا فوراً مع تنبيه في الخلفية ونافذة منبثقة إجبارية."
                        )
                    }
                } else {
                    items(alerts, key = { it.id }) { alert ->
                        DelayedAlertItemCard(
                            alert = alert,
                            onReject = {
                                val outcome = DelayedTransferManager.rejectAlert(context, alert.id)
                                Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
                                onDataChanged()
                            },
                            onRequestAllow = { pendingAllowAlert = alert }
                        )
                    }
                }
            } else {
                item { SectionHeader(title = "سجل الصرف اليدوي المحمي") }
                if (dispatches.isEmpty()) {
                    item {
                        AlKamelEmptyState(
                            icon = AlKamelIcons.License,
                            title = "لا توجد عمليات صرف يدوي مسجّلة",
                            description = "استخدم نموذج الصرف الفوري أعلاه عند تأخر إشعار المحفظة لتأمين المشترك ضد تكرار الصرف."
                        )
                    }
                } else {
                    items(dispatches, key = { it.id }) { dispatch ->
                        DelayedManualDispatchCard(
                            dispatch = dispatch,
                            onCloseGuard = {
                                if (DelayedTransferManager.closeManualGuard(context, dispatch.id)) {
                                    Toast.makeText(context, "تم إغلاق الحماية اليدوية للرقم ${dispatch.phone}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }

    pendingAllowAlert?.let { alert ->
        AlKamelConfirmDialog(
            title = "تأكيد السماح بصرف كرت ثاني",
            message = "هل أنت متأكد أن إشعار ${alert.senderLabel} بمبلغ ${ArabicTextFormat.riyal(alert.amount)} للرقم ${alert.phone} هو حوالة جديدة منفصلة وليست الإشعار المتأخر للكرت السابق (${alert.manualCard})؟",
            confirmLabel = "نعم، سماح وإرسال كرت",
            dismissLabel = "إلغاء",
            onConfirm = {
                pendingAllowAlert = null
                val outcome = DelayedTransferManager.allowSecondCard(context, alert.id)
                Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
                stockRefresh++
                onDataChanged()
            },
            onDismiss = { pendingAllowAlert = null }
        )
    }
}

@Composable
private fun SimChoicePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = AlKamelTheme.colors
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) {
            if (ext.isDark) AlkamelColors.BrandBlue.copy(alpha = 0.22f) else AlkamelColors.BrandBlueSoft
        } else ext.surfaceElevated,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) ext.brandBlue else if (ext.isDark) ext.cardBorder else ext.cardBorderStrong
        ),
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = AlKamelIcons.SimCard,
                contentDescription = null,
                tint = if (selected) ext.brandBlue else ext.textMuted,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.size(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.ExtraBold,
                color = if (selected) {
                    if (ext.isDark) ext.brandBlue else AlkamelColors.BrandBlueDeep
                } else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun DelayedAlertItemCard(
    alert: DelayedTransferAlert,
    onReject: () -> Unit,
    onRequestAllow: () -> Unit
) {
    val ext = AlKamelTheme.colors
    val tone = when (alert.decision) {
        DelayedAlertDecision.PENDING_DECISION -> BadgeTone.DANGER
        DelayedAlertDecision.REJECTED -> BadgeTone.INFO
        DelayedAlertDecision.ALLOWED_SENDING -> BadgeTone.WARNING
        DelayedAlertDecision.ALLOWED_SENT -> BadgeTone.SUCCESS
        DelayedAlertDecision.ALLOWED_FAILED -> BadgeTone.DANGER
    }
    val elapsed = remember(alert.id, alert.delayMillis) {
        DelayedTransferManager.formatElapsedArabic(alert.delayMillis)
    }

    AlKamelCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("delayed_alert_card_${alert.id}")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${ArabicTextFormat.ltr(alert.phone)} • ${ArabicTextFormat.riyal(alert.amount)}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${alert.senderLabel} • ${SimRouting.label(alert.sim)} • متأخر $elapsed",
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.textMuted
                    )
                }
                AlKamelBadge(label = alert.decision.arabicLabel, tone = tone)
            }

            Text(
                text = "الكرت المصروف يدوياً مسبقاً: ${ArabicTextFormat.ltr(alert.manualCard)} (${ArabicTextFormat.riyal(alert.manualAmount)}) • ${ArabicTextFormat.ltr(DelayedTransferManager.formatTimestamp(alert.manualDispatchedAtMillis))}",
                style = MaterialTheme.typography.labelSmall,
                color = ext.brandBlue
            )
            Text(
                text = "وقت وصول الإشعار المتأخر: ${ArabicTextFormat.ltr(DelayedTransferManager.formatTimestamp(alert.receivedAtMillis))}",
                style = MaterialTheme.typography.labelSmall,
                color = ext.textMuted
            )

            if (alert.secondCard.isNotBlank()) {
                Text(
                    text = "الكرت الثاني المصروف بالسماح: ${ArabicTextFormat.ltr(alert.secondCard)}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = ext.success
                )
            }

            if (alert.decisionNote.isNotBlank()) {
                Text(
                    text = alert.decisionNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.textMuted
                )
            }

            if (alert.decision == DelayedAlertDecision.PENDING_DECISION) {
                HorizontalDivider(color = ext.cardBorder)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AlKamelDangerButton(
                        text = "رفض إرسال كرت ثاني",
                        icon = AlKamelIcons.Clear,
                        onClick = onReject,
                        modifier = Modifier.weight(1f),
                        tag = "delayed_card_reject_${alert.id}"
                    )
                    AlKamelOutlinedButton(
                        text = "سماح",
                        icon = AlKamelIcons.Send,
                        onClick = onRequestAllow,
                        modifier = Modifier.weight(0.75f),
                        tag = "delayed_card_allow_${alert.id}"
                    )
                }
            }
        }
    }
}

@Composable
private fun DelayedManualDispatchCard(
    dispatch: DelayedManualDispatch,
    onCloseGuard: () -> Unit
) {
    val ext = AlKamelTheme.colors
    val guardActive = dispatch.isGuardActive()
    val guardTone = when {
        guardActive -> BadgeTone.WARNING
        dispatch.guardStatus == DelayedGuardStatus.MATCHED_REJECTED ||
            dispatch.guardStatus == DelayedGuardStatus.MATCHED_ALLOWED -> BadgeTone.SUCCESS
        else -> BadgeTone.NEUTRAL
    }
    val sendTone = when (dispatch.sendStatus) {
        DelayedSendStatus.SENT -> BadgeTone.SUCCESS
        DelayedSendStatus.SENDING -> BadgeTone.INFO
        DelayedSendStatus.FAILED -> BadgeTone.DANGER
    }

    AlKamelCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("delayed_dispatch_card_${dispatch.id}")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${ArabicTextFormat.ltr(dispatch.phone)} • ${ArabicTextFormat.riyal(dispatch.amount)}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onSurface
                )
                AlKamelBadge(label = dispatch.sendStatus.arabicLabel, tone = sendTone)
            }
            Text(
                text = "الكرت: ${ArabicTextFormat.ltr(dispatch.card)} • ${SimRouting.label(dispatch.sim)} • ${ArabicTextFormat.ltr(DelayedTransferManager.formatTimestamp(dispatch.dispatchedAtMillis))}",
                style = MaterialTheme.typography.bodySmall,
                color = ext.textMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (dispatch.note.isNotBlank()) {
                Text(
                    text = "ملاحظة: ${dispatch.note}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AlKamelBadge(
                    label = if (guardActive) dispatch.guardStatus.arabicLabel else if (dispatch.guardStatus == DelayedGuardStatus.ACTIVE) "انتهت مدة الحماية" else dispatch.guardStatus.arabicLabel,
                    tone = guardTone
                )
                if (guardActive) {
                    AlKamelSecondaryButton(
                        text = "إغلاق الحماية",
                        onClick = onCloseGuard,
                        tag = "delayed_close_guard_${dispatch.id}"
                    )
                }
            }
        }
    }
}
