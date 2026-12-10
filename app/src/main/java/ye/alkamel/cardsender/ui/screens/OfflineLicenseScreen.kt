package ye.alkamel.cardsender.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ye.alkamel.cardsender.BuildConfig
import ye.alkamel.cardsender.R
import ye.alkamel.cardsender.licensing.Ed25519LicenseVerifier
import ye.alkamel.cardsender.licensing.LicenseActivationResult
import ye.alkamel.cardsender.licensing.LicenseState
import ye.alkamel.cardsender.licensing.LicenseType
import ye.alkamel.cardsender.licensing.OfflineLicenseManager
import ye.alkamel.cardsender.licensing.WhatsAppActivationHelper
import ye.alkamel.cardsender.licensing.WhatsAppLaunchResult
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelHeroCard
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelSecondaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTextField
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.components.PremiumScreenBackground
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

/**
 * Offline Device-Bound Licensing Gate Screen for «الكامل-مبيعات».
 * Displays current license state, deterministic copyable Device ID,
 * WhatsApp activation request button (with LIFETIME / EXPIRING selector),
 * and Ed25519 signed activation code verification completely offline.
 */
@Composable
fun OfflineLicenseScreen(
    licenseState: LicenseState,
    onActivated: (LicenseState.Active) -> Unit
) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    val deviceId = remember(licenseState) {
        when (licenseState) {
            is LicenseState.Unlicensed -> licenseState.deviceId
            is LicenseState.Active -> licenseState.deviceId
            is LicenseState.Expired -> licenseState.deviceId
            is LicenseState.DeviceMismatch -> licenseState.currentDeviceId
            is LicenseState.ClockTampered -> licenseState.deviceId
        }
    }

    var code by rememberSaveable { mutableStateOf("") }
    var requestedType by rememberSaveable { mutableStateOf(LicenseType.LIFETIME) }
    var copiedDeviceId by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val statusPill: Pair<String, BadgeTone> = remember(licenseState) {
        when (licenseState) {
            is LicenseState.Unlicensed -> "الحالة: غير مفعّل" to BadgeTone.WARNING
            is LicenseState.Expired -> {
                val d = Ed25519LicenseVerifier.formatDisplayDate(licenseState.expiryDateCompact)
                "الحالة: منتهي الصلاحية ($d)" to BadgeTone.DANGER
            }
            is LicenseState.ClockTampered -> "الحالة: يرجى ضبط وقت الجهاز" to BadgeTone.DANGER
            is LicenseState.DeviceMismatch -> "الحالة: غير مطابق للجهاز" to BadgeTone.DANGER
            is LicenseState.Active -> when (licenseState.type) {
                LicenseType.LIFETIME -> "الحالة: مفعّل مدى الحياة" to BadgeTone.SUCCESS
                LicenseType.EXPIRING -> {
                    val d = licenseState.expiryDateCompact?.let { Ed25519LicenseVerifier.formatDisplayDate(it) }
                    (if (d != null) "الحالة: مفعّل حتى $d" else "الحالة: مفعّل") to BadgeTone.GOLD
                }
            }
        }
    }

    val statusBanner: Pair<String, BadgeTone>? = remember(licenseState) {
        when (licenseState) {
            is LicenseState.Expired -> {
                val dateLabel = Ed25519LicenseVerifier.formatDisplayDate(licenseState.expiryDateCompact)
                "انتهت صلاحية الترخيص بتاريخ $dateLabel — اطلب تجديد التفعيل عبر واتساب أو أدخل كود التفعيل الجديد لمتابعة العمل" to BadgeTone.WARNING
            }
            is LicenseState.ClockTampered -> {
                "تم اكتشاف تراجع غير معتاد في تاريخ ووقت الجهاز — اضبط الساعة تلقائياً أو أدخل كود تفعيل جديد" to BadgeTone.DANGER
            }
            is LicenseState.DeviceMismatch -> {
                "الترخيص المحفوظ غير مطابق لمعرّف هذا الجهاز — أدخل كود التفعيل الخاص بجهازك" to BadgeTone.DANGER
            }
            is LicenseState.Unlicensed, is LicenseState.Active -> null
        }
    }

    fun copyDeviceIdToClipboard() {
        copyTextToClipboard(context, "Device ID", deviceId)
        copiedDeviceId = true
        Toast.makeText(context, context.getString(R.string.license_copied_device_id), Toast.LENGTH_SHORT).show()
    }

    fun pasteCodeFromClipboard() {
        val pasted = readTextFromClipboard(context)
        if (pasted.isNullOrBlank()) {
            Toast.makeText(context, "الحافظة فارغة", Toast.LENGTH_SHORT).show()
        } else {
            code = pasted.trim()
            errorMessage = null
        }
    }

    fun requestActivationViaWhatsApp() {
        val outcome = WhatsAppActivationHelper.launchActivationRequest(
            context = context,
            deviceId = deviceId,
            requestedType = requestedType
        )
        if (outcome is WhatsAppLaunchResult.CopiedToClipboardOnly ||
            outcome is WhatsAppLaunchResult.FallbackShareSheet
        ) {
            Toast.makeText(
                context,
                context.getString(R.string.license_whatsapp_fallback_copied),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    fun submitCode() {
        errorMessage = null
        when (val result = OfflineLicenseManager.activate(context, code)) {
            is LicenseActivationResult.Success -> onActivated(result.state)
            is LicenseActivationResult.Failure -> errorMessage = result.message
        }
    }

    PremiumScreenBackground {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding()
                .padding(horizontal = AlKamelSpacing.lg),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 500.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = AlKamelSpacing.xl)
                    .testTag("offline_license_screen"),
                verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.md)
            ) {
                // Branded Hero Header with Current License Status Badge
                AlKamelHeroCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = AlKamelIcons.License,
                            contentDescription = stringResource(R.string.license_screen_title),
                            tint = Color.White,
                            modifier = Modifier.size(40.dp)
                        )
                        AlKamelBadge(
                            label = "v${ArabicTextFormat.ltr(BuildConfig.VERSION_NAME)}",
                            tone = BadgeTone.GOLD,
                            showDot = false
                        )
                    }
                    Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Black,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.license_screen_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.88f)
                    )
                    Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
                    AlKamelBadge(
                        label = statusPill.first,
                        tone = statusPill.second,
                        modifier = Modifier.testTag("license_status_badge")
                    )
                }

                if (statusBanner != null) {
                    val (bannerText, tone) = statusBanner
                    val containerColor = if (tone == BadgeTone.DANGER) ext.dangerContainer else ext.warningContainer
                    val strokeColor = if (tone == BadgeTone.DANGER) ext.dangerStroke else ext.warningStroke
                    val contentColor = if (tone == BadgeTone.DANGER) ext.danger else ext.warning
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("license_status_banner"),
                        shape = RoundedCornerShape(16.dp),
                        color = containerColor,
                        border = BorderStroke(1.2.dp, strokeColor)
                    ) {
                        Row(
                            modifier = Modifier.padding(AlKamelSpacing.md),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (tone == BadgeTone.DANGER) AlKamelIcons.Error else AlKamelIcons.Warning,
                                contentDescription = null,
                                tint = contentColor,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = bannerText,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = contentColor
                            )
                        }
                    }
                }

                // Device ID Card + WhatsApp Activation Request
                AlKamelCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.license_device_id_label),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        AlKamelBadge(
                            label = "مرتبط بالجهاز",
                            tone = BadgeTone.INFO,
                            showDot = false
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.license_device_id_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.textMuted
                    )
                    Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
                    DeviceIdDisplayBox(
                        deviceId = deviceId,
                        valueTag = "license_device_id_value"
                    )
                    Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
                    AlKamelSecondaryButton(
                        text = if (copiedDeviceId) "تم نسخ معرّف الجهاز ✓" else stringResource(R.string.license_copy_device_id),
                        icon = if (copiedDeviceId) AlKamelIcons.Success else AlKamelIcons.Copy,
                        modifier = Modifier.fillMaxWidth(),
                        tag = "license_copy_device_id_button",
                        onClick = ::copyDeviceIdToClipboard
                    )
                    Spacer(modifier = Modifier.height(AlKamelSpacing.md))
                    Text(
                        text = stringResource(R.string.license_request_type_label),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    LicenseRequestTypeSelector(
                        selectedType = requestedType,
                        onSelectType = { requestedType = it },
                        lifetimeTag = "license_request_type_lifetime",
                        expiringTag = "license_request_type_expiring"
                    )
                    Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
                    WhatsAppActivationButton(
                        text = stringResource(R.string.license_whatsapp_request_action),
                        tag = "license_whatsapp_request_button",
                        onClick = ::requestActivationViaWhatsApp
                    )
                }

                // Ed25519 Signed Activation Code Entry Card
                AlKamelCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.license_code_label),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        TextButton(
                            onClick = ::pasteCodeFromClipboard,
                            modifier = Modifier.testTag("license_paste_code_button")
                        ) {
                            Icon(
                                imageVector = AlKamelIcons.Copy,
                                contentDescription = stringResource(R.string.license_paste_code),
                                tint = ext.brandBlue,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.license_paste_code),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = ext.brandBlue
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    AlKamelTextField(
                        value = code,
                        onValueChange = {
                            code = it
                            errorMessage = null
                        },
                        label = stringResource(R.string.license_code_label),
                        placeholder = stringResource(R.string.license_code_hint),
                        leadingIcon = AlKamelIcons.Key,
                        errorText = errorMessage,
                        singleLine = false,
                        maxLines = 4,
                        forceLtrContent = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submitCode() }),
                        tag = "license_code_input"
                    )
                    Spacer(modifier = Modifier.height(AlKamelSpacing.md))
                    AlKamelPrimaryButton(
                        text = stringResource(R.string.license_activate_action),
                        icon = AlKamelIcons.License,
                        modifier = Modifier.fillMaxWidth(),
                        tag = "license_activate_button",
                        onClick = ::submitCode
                    )
                }

                // Supported License Types Card
                AlKamelCard {
                    Text(
                        text = stringResource(R.string.license_types_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = ext.brandBlue
                    )
                    Spacer(modifier = Modifier.height(AlKamelSpacing.xxs))
                    Text(
                        text = stringResource(R.string.license_types_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.textMuted
                    )
                }
            }
        }
    }
}

/**
 * In-app Settings modal sheet allowing users to view current license status
 * (مفعّل مدى الحياة / مفعّل حتى تاريخ محدد / منتهي / غير مفعّل), copy their Device ID,
 * request renewal/upgrade via WhatsApp, or apply a new Ed25519 code offline.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicenseDetailsBottomSheet(
    onDismiss: () -> Unit,
    onLicenseUpdated: () -> Unit
) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var refreshKey by remember { mutableIntStateOf(0) }
    val state = remember(refreshKey) { OfflineLicenseManager.getLicenseState(context) }
    val summary = remember(refreshKey) { OfflineLicenseManager.statusSummary(context) }
    val deviceId = remember { OfflineLicenseManager.getDeviceId(context) }

    var renewalCode by rememberSaveable { mutableStateOf("") }
    var requestedType by rememberSaveable { mutableStateOf(LicenseType.LIFETIME) }
    var copied by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AlKamelSpacing.lg)
                .padding(bottom = AlKamelSpacing.xl)
                .testTag("license_details_sheet"),
            verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.md)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "الترخيص ومعرّف الجهاز",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onSurface
                )
                AlKamelBadge(
                    label = when (state) {
                        is LicenseState.Active -> if (state.type == LicenseType.LIFETIME) "مفعّل مدى الحياة" else "مدة محددة"
                        is LicenseState.Expired -> "منتهي الصلاحية"
                        else -> "غير مفعّل"
                    },
                    tone = when (state) {
                        is LicenseState.Active -> if (state.type == LicenseType.LIFETIME) BadgeTone.SUCCESS else BadgeTone.GOLD
                        else -> BadgeTone.DANGER
                    },
                    modifier = Modifier.testTag("sheet_license_status_badge")
                )
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = ext.recessedSurface,
                border = BorderStroke(1.dp, ext.cardBorderStrong)
            ) {
                Column(
                    modifier = Modifier.padding(AlKamelSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.license_status_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = ext.textMuted
                    )
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("sheet_license_status_summary")
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.license_device_id_label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                DeviceIdDisplayBox(
                    deviceId = deviceId,
                    valueTag = "sheet_device_id_value"
                )
                AlKamelSecondaryButton(
                    text = if (copied) "تم نسخ معرّف الجهاز ✓" else stringResource(R.string.license_copy_device_id),
                    icon = if (copied) AlKamelIcons.Success else AlKamelIcons.Copy,
                    modifier = Modifier.fillMaxWidth(),
                    tag = "sheet_copy_device_id_button",
                    onClick = {
                        copyTextToClipboard(context, "Device ID", deviceId)
                        copied = true
                        Toast.makeText(context, context.getString(R.string.license_copied_device_id), Toast.LENGTH_SHORT).show()
                    }
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "طلب تجديد أو ترقية عبر واتساب",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                LicenseRequestTypeSelector(
                    selectedType = requestedType,
                    onSelectType = { requestedType = it },
                    lifetimeTag = "sheet_request_type_lifetime",
                    expiringTag = "sheet_request_type_expiring"
                )
                WhatsAppActivationButton(
                    text = stringResource(R.string.license_whatsapp_request_action),
                    tag = "sheet_whatsapp_request_button",
                    onClick = {
                        val outcome = WhatsAppActivationHelper.launchActivationRequest(
                            context = context,
                            deviceId = deviceId,
                            requestedType = requestedType
                        )
                        if (outcome is WhatsAppLaunchResult.CopiedToClipboardOnly ||
                            outcome is WhatsAppLaunchResult.FallbackShareSheet
                        ) {
                            Toast.makeText(
                                context,
                                context.getString(R.string.license_whatsapp_fallback_copied),
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)) {
                Text(
                    text = "تجديد أو ترقية الترخيص",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                AlKamelTextField(
                    value = renewalCode,
                    onValueChange = {
                        renewalCode = it
                        errorMessage = null
                    },
                    label = "كود تفعيل جديد",
                    placeholder = stringResource(R.string.license_code_hint),
                    leadingIcon = AlKamelIcons.Key,
                    errorText = errorMessage,
                    singleLine = false,
                    maxLines = 4,
                    forceLtrContent = true,
                    tag = "sheet_license_code_input"
                )
                AlKamelPrimaryButton(
                    text = "تحديث الترخيص",
                    icon = AlKamelIcons.License,
                    modifier = Modifier.fillMaxWidth(),
                    tag = "sheet_license_activate_button",
                    onClick = {
                        when (val res = OfflineLicenseManager.activate(context, renewalCode)) {
                            is LicenseActivationResult.Success -> {
                                renewalCode = ""
                                errorMessage = null
                                refreshKey++
                                onLicenseUpdated()
                                Toast.makeText(
                                    context,
                                    "تم تحديث الترخيص بنجاح",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            is LicenseActivationResult.Failure -> {
                                errorMessage = res.message
                            }
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun LicenseRequestTypeSelector(
    selectedType: LicenseType,
    onSelectType: (LicenseType) -> Unit,
    lifetimeTag: String,
    expiringTag: String
) {
    val ext = AlKamelTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LicenseTypeChip(
            label = "مدى الحياة (LIFETIME)",
            selected = selectedType == LicenseType.LIFETIME,
            accent = ext.brandBlue,
            tag = lifetimeTag,
            onClick = { onSelectType(LicenseType.LIFETIME) },
            modifier = Modifier.weight(1f)
        )
        LicenseTypeChip(
            label = "مدة محددة (EXPIRING)",
            selected = selectedType == LicenseType.EXPIRING,
            accent = ext.brandOrange,
            tag = expiringTag,
            onClick = { onSelectType(LicenseType.EXPIRING) },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun LicenseTypeChip(
    label: String,
    selected: Boolean,
    accent: Color,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = AlKamelTheme.colors
    val containerColor = if (selected) accent else ext.recessedSurface
    val contentColor = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
    val borderColor = if (selected) accent else ext.cardBorderStrong

    Surface(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(tag),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun WhatsAppActivationButton(
    text: String,
    tag: String,
    onClick: () -> Unit
) {
    val ext = AlKamelTheme.colors
    // High-contrast WhatsApp green meeting WCAG AA+ with white text in both Dark and Light themes
    val buttonContainer = if (ext.isDark) Color(0xFF15803D) else Color(0xFF047857)
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .testTag(tag),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = buttonContainer,
            contentColor = Color.White
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Icon(
            imageVector = AlKamelIcons.Send,
            contentDescription = text,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DeviceIdDisplayBox(
    deviceId: String,
    valueTag: String
) {
    val ext = AlKamelTheme.colors
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = ext.recessedSurface,
        border = BorderStroke(1.2.dp, ext.cardBorderStrong)
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            SelectionContainer {
                Text(
                    text = deviceId,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(PaddingValues(horizontal = 16.dp, vertical = 14.dp))
                        .testTag(valueTag),
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 1.6.sp,
                        fontWeight = FontWeight.ExtraBold
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

private fun copyTextToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun readTextFromClipboard(context: Context): String? {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    return clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
}
