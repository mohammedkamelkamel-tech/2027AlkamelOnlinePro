package ye.alkamel.cardsender.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import ye.alkamel.cardsender.AutoWallet
import ye.alkamel.cardsender.WalletMessageParser
import ye.alkamel.cardsender.WalletOperation
import ye.alkamel.cardsender.WalletOperationStatus
import ye.alkamel.cardsender.WalletSubscriber
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelConfirmDialog
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelFilterChip
import ye.alkamel.cardsender.ui.components.AlKamelHeroCard
import ye.alkamel.cardsender.ui.components.AlKamelIconActionButton
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelSearchBar
import ye.alkamel.cardsender.ui.components.AlKamelSecondaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTopBar
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelRadius
import ye.alkamel.cardsender.ui.theme.AlKamelSizes
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat
import ye.alkamel.cardsender.ui.viewmodel.AutoWalletsViewModel
import ye.alkamel.cardsender.ui.viewmodel.WalletSubSection
import java.util.Locale

@Composable
fun AutoWalletsScreen(
    onBack: () -> Unit,
    onDataChanged: () -> Unit = {},
    viewModel: AutoWalletsViewModel = viewModel()
) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var showWalletEditor by remember { mutableStateOf(false) }
    var editingWallet by remember { mutableStateOf<AutoWallet?>(null) }
    var pendingDeleteWallet by remember { mutableStateOf<AutoWallet?>(null) }

    var showSubscriberEditor by remember { mutableStateOf(false) }
    var editingSubscriber by remember { mutableStateOf<WalletSubscriber?>(null) }
    var pendingDeleteSubscriber by remember { mutableStateOf<WalletSubscriber?>(null) }
    var pendingResendOperation by remember { mutableStateOf<WalletOperation?>(null) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = "إدارة المحافظ والتحويلات التلقائية",
            subtitle = "${ArabicTextFormat.number(state.wallets.size)} محفظة • ${ArabicTextFormat.number(state.totalSubscribers)} مشترك",
            onBack = onBack,
            actions = {
                IconButton(
                    onClick = { viewModel.refresh() },
                    modifier = Modifier.testTag("auto_wallets_refresh_btn")
                ) {
                    Icon(AlKamelIcons.Refresh, contentDescription = "تحديث")
                }
            }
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
            // 1. Luxury Hero Balance Summary & Amber-Gold Add Wallet CTA
            item {
                val formattedTotalBalance = String.format(Locale.US, "%,.2f ر.ي", state.totalBalance)
                AlKamelHeroCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "إجمالي رصيد المحافظ المرصود",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.80f)
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = formattedTotalBalance,
                                style = MaterialTheme.typography.headlineLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "${ArabicTextFormat.number(state.activeWalletsCount)} من ${ArabicTextFormat.number(state.wallets.size)} محفظة نشطة • ${ArabicTextFormat.number(state.totalSubscribers)} مشترك",
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.amberGlow
                            )
                        }
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(AlKamelRadius.md))
                                    .background(Color.White.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = AlKamelIcons.Loans,
                                    contentDescription = null,
                                    tint = ext.amberGlow,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            AlKamelBadge(
                                label = "${ArabicTextFormat.number(state.successfulOperationsCount)} ناجحة",
                                tone = BadgeTone.SUCCESS,
                                showDot = false
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
                    Text(
                        text = "أضف محافظك واستخرج أسماء المشتركين تلقائياً من رسائل الحوالات. لا يُحذف أي كرت من المخزون إلا بعد تأكيد إرسال SMS.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.82f)
                    )
                    Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
                    AlKamelPrimaryButton(
                        text = "إضافة محفظة جديدة",
                        icon = AlKamelIcons.AddCard,
                        modifier = Modifier.fillMaxWidth(),
                        tag = "auto_wallets_add_wallet_btn",
                        onClick = {
                            editingWallet = null
                            showWalletEditor = true
                        }
                    )
                }
            }

            // 2. Independent Tabs Bar: one tab per wallet + Operations Log tab
            item {
                WalletTabsRow(
                    wallets = state.wallets,
                    subscriberCounts = state.subscriberCounts,
                    selectedTabId = state.selectedTabId,
                    operationsCount = state.allOperations.size,
                    onSelectTab = viewModel::selectTab
                )
            }

            // 3. Selected Tab Workspace
            val activeWallet = state.selectedWallet
            if (state.selectedTabId == AutoWalletsViewModel.TAB_OPERATIONS) {
                item {
                    SectionHeader(title = "سجل عمليات المحافظ (${ArabicTextFormat.number(state.visibleOperations.size)})")
                }
                item {
                    OperationStatusFilterRow(
                        selectedStatus = state.operationStatusFilter,
                        onSelectStatus = viewModel::setOperationStatusFilter
                    )
                }
                if (state.visibleOperations.isEmpty()) {
                    item {
                        AlKamelEmptyState(
                            icon = AlKamelIcons.Queue,
                            title = "لا توجد عمليات مسجلة بعد",
                            description = "ستظهر هنا جميع عمليات التحويل التلقائي الناجحة والفاشلة وحالات عدم توفر الكرت فور وصول رسائل المحافظ."
                        )
                    }
                } else {
                    items(state.visibleOperations, key = { it.operationUid }) { op ->
                        WalletOperationCard(
                            op = op,
                            onCopyCard = { card -> copyToClipboard(context, card) },
                            onResend = { pendingResendOperation = op }
                        )
                    }
                }
            } else if (activeWallet == null) {
                item {
                    AlKamelEmptyState(
                        icon = AlKamelIcons.Loans,
                        title = "لا توجد محافظ مضافة بعد",
                        description = "اضغط على «إضافة محفظة جديدة» لإدخال اسم المحفظة ورقم المرسل وصيغة رسالة الحوالة، وسيتم إنشاء تبويب مستقل لها.",
                        actionLabel = "إضافة محفظة جديدة",
                        onAction = {
                            editingWallet = null
                            showWalletEditor = true
                        }
                    )
                }
            } else {
                // Selected Wallet Header & Controls Card
                item {
                    WalletDetailHeaderCard(
                        wallet = activeWallet,
                        subscribersCount = state.currentSubscribers.size,
                        latestBalance = state.latestBalancesByWallet[activeWallet.id],
                        onToggleEnabled = { newEnabled ->
                            viewModel.toggleWalletEnabled(activeWallet.id, newEnabled) { outcome ->
                                Toast.makeText(context, outcome.message, Toast.LENGTH_SHORT).show()
                                onDataChanged()
                            }
                        },
                        onEdit = {
                            editingWallet = activeWallet
                            showWalletEditor = true
                        },
                        onDelete = { pendingDeleteWallet = activeWallet }
                    )
                }

                // Inner Switch: Subscribers vs This Wallet's Operations
                item {
                    val walletOpsCount = state.allOperations.count { it.walletId == activeWallet.id }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
                    ) {
                        AlKamelFilterChip(
                            label = "المشتركون (${ArabicTextFormat.number(state.currentSubscribers.size)})",
                            selected = state.walletSubSection == WalletSubSection.SUBSCRIBERS,
                            onClick = { viewModel.selectWalletSubSection(WalletSubSection.SUBSCRIBERS) },
                            modifier = Modifier.weight(1f),
                            tag = "wallet_subtab_subscribers"
                        )
                        AlKamelFilterChip(
                            label = "سجل هذه المحفظة (${ArabicTextFormat.number(walletOpsCount)})",
                            selected = state.walletSubSection == WalletSubSection.OPERATIONS,
                            onClick = { viewModel.selectWalletSubSection(WalletSubSection.OPERATIONS) },
                            modifier = Modifier.weight(1f),
                            tag = "wallet_subtab_operations"
                        )
                    }
                }

                if (state.walletSubSection == WalletSubSection.SUBSCRIBERS) {
                    item {
                        AlKamelPrimaryButton(
                            text = "إضافة مشترك",
                            icon = AlKamelIcons.AddCard,
                            modifier = Modifier.fillMaxWidth(),
                            tag = "wallet_add_subscriber_btn",
                            onClick = {
                                editingSubscriber = null
                                showSubscriberEditor = true
                            }
                        )
                    }

                    if (state.currentSubscribers.isNotEmpty()) {
                        item {
                            AlKamelSearchBar(
                                query = state.subscriberSearchQuery,
                                onQueryChange = viewModel::setSubscriberSearchQuery,
                                placeholder = "ابحث باسم المشترك أو رقم الجوال…",
                                tag = "wallet_subscriber_search"
                            )
                        }
                    }

                    if (state.filteredSubscribers.isEmpty()) {
                        item {
                            AlKamelEmptyState(
                                icon = AlKamelIcons.AlternateNumbers,
                                title = if (state.currentSubscribers.isEmpty()) "لا يوجد مشتركون في هذه المحفظة بعد"
                                else "لا توجد نتائج مطابقة للبحث",
                                description = if (state.currentSubscribers.isEmpty()) {
                                    "اضغط «إضافة مشترك» وألصق رسالة حوالة من «${activeWallet.name}» لاستخراج الاسم تلقائياً وربطه برقم الجوال."
                                } else {
                                    "جرّب البحث باسم آخر أو رقم جوال مختلف."
                                }
                            )
                        }
                    } else {
                        items(state.filteredSubscribers, key = { it.id }) { sub ->
                            SubscriberRowCard(
                                subscriber = sub,
                                onEdit = {
                                    editingSubscriber = sub
                                    showSubscriberEditor = true
                                },
                                onDelete = { pendingDeleteSubscriber = sub }
                            )
                        }
                    }
                } else {
                    item {
                        OperationStatusFilterRow(
                            selectedStatus = state.operationStatusFilter,
                            onSelectStatus = viewModel::setOperationStatusFilter
                        )
                    }
                    if (state.visibleOperations.isEmpty()) {
                        item {
                            AlKamelEmptyState(
                                icon = AlKamelIcons.Queue,
                                title = "لا توجد عمليات لهذه المحفظة بعد",
                                description = "عند وصول رسالة حوالة مطابقة من «${activeWallet.senderAddress}» سيتم تسجيلها هنا تلقائياً."
                            )
                        }
                    } else {
                        items(state.visibleOperations, key = { it.operationUid }) { op ->
                            WalletOperationCard(
                                op = op,
                                onCopyCard = { card -> copyToClipboard(context, card) },
                                onResend = { pendingResendOperation = op }
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
        }
    }

    // Add / Edit Wallet Sheet
    if (showWalletEditor) {
        WalletEditorSheet(
            editingWallet = editingWallet,
            onDismiss = { showWalletEditor = false },
            onSave = { name, sender, sample, enabled ->
                viewModel.saveWallet(
                    editingId = editingWallet?.id,
                    name = name,
                    senderAddress = sender,
                    sampleMessage = sample,
                    enabled = enabled
                ) { outcome ->
                    Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
                    if (outcome.success) {
                        showWalletEditor = false
                        onDataChanged()
                    }
                }
            }
        )
    }

    // Add / Edit Subscriber Sheet
    val walletForSub = state.selectedWallet
    if (showSubscriberEditor && walletForSub != null) {
        SubscriberEditorSheet(
            wallet = walletForSub,
            editingSubscriber = editingSubscriber,
            onDismiss = { showSubscriberEditor = false },
            onSave = { pastedMessage, phone, fallbackContactName ->
                viewModel.saveSubscriber(
                    wallet = walletForSub,
                    editingId = editingSubscriber?.id,
                    pastedMessage = pastedMessage,
                    phone = phone,
                    fallbackName = fallbackContactName
                ) { outcome ->
                    Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
                    if (outcome.success) {
                        showSubscriberEditor = false
                        onDataChanged()
                    }
                }
            }
        )
    }

    // Delete Wallet Confirmation
    pendingDeleteWallet?.let { target ->
        AlKamelConfirmDialog(
            title = "حذف المحفظة",
            message = "هل تريد حذف محفظة «${target.name}» وجميع المشتركين المرتبطين بها؟ سيبقى سجل العمليات السابقة محفوظاً.",
            confirmLabel = "حذف المحفظة",
            isDestructive = true,
            onConfirm = {
                pendingDeleteWallet = null
                viewModel.deleteWallet(target.id) { outcome ->
                    Toast.makeText(context, outcome.message, Toast.LENGTH_SHORT).show()
                    onDataChanged()
                }
            },
            onDismiss = { pendingDeleteWallet = null }
        )
    }

    // Delete Subscriber Confirmation
    pendingDeleteSubscriber?.let { target ->
        AlKamelConfirmDialog(
            title = "حذف المشترك",
            message = "هل تريد حذف المشترك «${target.extractedName}» (${target.phone}) من هذه المحفظة؟",
            confirmLabel = "حذف",
            isDestructive = true,
            onConfirm = {
                pendingDeleteSubscriber = null
                viewModel.deleteSubscriber(target.walletId, target.id) { outcome ->
                    Toast.makeText(context, outcome.message, Toast.LENGTH_SHORT).show()
                    onDataChanged()
                }
            },
            onDismiss = { pendingDeleteSubscriber = null }
        )
    }

    // Instant SMS Resend Confirmation
    pendingResendOperation?.let { target ->
        val cardNote = if (target.cardNumber.isNotBlank()) {
            "سيتم إعادة إرسال نفس رقم الكرت المصروف (${ArabicTextFormat.ltr(target.cardNumber)}) إلى ${ArabicTextFormat.ltr(target.subscriberPhone)} دون سحب كرت جديد من المخزون."
        } else {
            "سيتم تخصيص كرت من فئة ${target.cardCategory} ريال وإرساله فوراً عبر SMS إلى ${ArabicTextFormat.ltr(target.subscriberPhone)}."
        }
        AlKamelConfirmDialog(
            title = "إعادة إرسال الكرت عبر SMS",
            message = cardNote,
            confirmLabel = "إرسال الآن",
            onConfirm = {
                pendingResendOperation = null
                viewModel.resendOperation(target.operationUid) { outcome ->
                    Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
                    onDataChanged()
                }
            },
            onDismiss = { pendingResendOperation = null }
        )
    }
}

@Composable
private fun WalletTabsRow(
    wallets: List<AutoWallet>,
    subscriberCounts: Map<Long, Int>,
    selectedTabId: Long,
    operationsCount: Int,
    onSelectTab: (Long) -> Unit
) {
    val ext = AlKamelTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
    ) {
        wallets.forEachIndexed { index, wallet ->
            val selected = selectedTabId == wallet.id
            val count = subscriberCounts[wallet.id] ?: 0
            val walletColor = ye.alkamel.cardsender.ui.theme.AlkamelColors.walletAccent(wallet.name, index, isDark = ext.isDark)
            Surface(
                onClick = { onSelectTab(wallet.id) },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("wallet_tab_${wallet.id}"),
                shape = RoundedCornerShape(AlKamelRadius.pill),
                color = if (selected) walletColor else MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    if (selected) walletColor else walletColor.copy(alpha = if (ext.isDark) 0.35f else 0.55f)
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    wallet.enabled && selected -> Color.White
                                    wallet.enabled -> ext.success
                                    selected -> Color.White.copy(alpha = 0.55f)
                                    else -> ext.danger
                                }
                            )
                    )
                    Text(
                        text = "${wallet.name} (${ArabicTextFormat.number(count)})",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Global Operations Log Tab
        val opsSelected = selectedTabId == AutoWalletsViewModel.TAB_OPERATIONS
        Surface(
            onClick = { onSelectTab(AutoWalletsViewModel.TAB_OPERATIONS) },
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("wallet_tab_operations"),
            shape = RoundedCornerShape(AlKamelRadius.pill),
            color = if (opsSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
            border = BorderStroke(
                1.dp,
                if (opsSelected) MaterialTheme.colorScheme.primary else ext.cardBorder
            )
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = AlKamelIcons.Queue,
                    contentDescription = null,
                    tint = if (opsSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "سجل العمليات (${ArabicTextFormat.number(operationsCount)})",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (opsSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun WalletDetailHeaderCard(
    wallet: AutoWallet,
    subscribersCount: Int,
    latestBalance: Double?,
    onToggleEnabled: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val ext = AlKamelTheme.colors
    val parsedSample = remember(wallet.sampleMessage) {
        WalletMessageParser.analyzeTemplate(wallet.sampleMessage)
    }
    val avatarColor = remember(wallet.name, wallet.id, ext.isDark) {
        ye.alkamel.cardsender.ui.theme.AlkamelColors.walletAccent(wallet.name, wallet.id.toInt(), isDark = ext.isDark)
    }
    val avatarGradient = remember(wallet.name, wallet.id) {
        ye.alkamel.cardsender.ui.theme.AlkamelColors.walletGradient(wallet.name, wallet.id.toInt())
    }
    val monogram = remember(wallet.name) {
        wallet.name.trim().take(2).ifBlank { "م" }
    }

    AlKamelCard(accentColor = avatarColor) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(avatarGradient),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = monogram,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = wallet.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        AlKamelBadge(
                            label = if (wallet.enabled) "متصل" else "متوقف",
                            tone = if (wallet.enabled) BadgeTone.SUCCESS else BadgeTone.DANGER
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "المرسل: ${ArabicTextFormat.ltr(wallet.senderAddress)} • ${ArabicTextFormat.number(subscribersCount)} مشترك",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (latestBalance != null) {
                        Text(
                            text = "آخر رصيد مرصود: ${String.format(Locale.US, "%,.2f ر.ي", latestBalance)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.amberGlow
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                AlKamelIconActionButton(
                    icon = AlKamelIcons.Edit,
                    contentDescription = "تعديل المحفظة",
                    tag = "wallet_edit_btn",
                    onClick = onEdit
                )
                AlKamelIconActionButton(
                    icon = AlKamelIcons.Delete,
                    contentDescription = "حذف المحفظة",
                    tint = ext.danger,
                    containerColor = ext.dangerContainer,
                    tag = "wallet_delete_btn",
                    onClick = onDelete
                )
            }
        }

        Spacer(modifier = Modifier.height(AlKamelSpacing.sm))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(AlKamelRadius.md))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                .padding(horizontal = AlKamelSpacing.sm, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (wallet.enabled) "التحويل والإرسال التلقائي مفعّل" else "التحويل التلقائي لهذه المحفظة متوقف",
                style = MaterialTheme.typography.labelLarge,
                color = if (wallet.enabled) ext.success else ext.danger
            )
            Switch(
                checked = wallet.enabled,
                onCheckedChange = onToggleEnabled,
                modifier = Modifier.testTag("wallet_enable_switch")
            )
        }

        Spacer(modifier = Modifier.height(AlKamelSpacing.sm))

        Text(
            text = "صيغة رسالة الحوالة المعتمدة:",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(4.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(AlKamelRadius.sm),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            border = BorderStroke(1.dp, ext.cardBorder)
        ) {
            Column(
                modifier = Modifier.padding(AlKamelSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = wallet.sampleMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (parsedSample.isValid) {
                    Text(
                        text = "المُعرّف تلقائياً: مبلغ (${ArabicTextFormat.ltr(parsedSample.sampleAmountText)}) • محوّل (${parsedSample.sampleSenderName})" +
                            (if (!parsedSample.sampleRemainingBalance.isNullOrBlank()) {
                                " • رصيد (${ArabicTextFormat.ltr(parsedSample.sampleRemainingBalance)})"
                            } else ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.info
                    )
                }
            }
        }
    }
}

@Composable
private fun SubscriberRowCard(
    subscriber: WalletSubscriber,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val ext = AlKamelTheme.colors
    AlKamelCard(tag = "subscriber_card_${subscriber.id}") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = subscriber.extractedName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "رقم الجوال: ${ArabicTextFormat.ltr(subscriber.phone)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                AlKamelIconActionButton(
                    icon = AlKamelIcons.Edit,
                    contentDescription = "تعديل المشترك",
                    onClick = onEdit
                )
                AlKamelIconActionButton(
                    icon = AlKamelIcons.Delete,
                    contentDescription = "حذف المشترك",
                    tint = ext.danger,
                    containerColor = ext.dangerContainer,
                    onClick = onDelete
                )
            }
        }
    }
}

@Composable
private fun OperationStatusFilterRow(
    selectedStatus: WalletOperationStatus?,
    onSelectStatus: (WalletOperationStatus?) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
    ) {
        AlKamelFilterChip(
            label = "الكل",
            selected = selectedStatus == null,
            onClick = { onSelectStatus(null) },
            tag = "op_filter_all"
        )
        AlKamelFilterChip(
            label = "ناجحة",
            selected = selectedStatus == WalletOperationStatus.SUCCESS,
            onClick = { onSelectStatus(WalletOperationStatus.SUCCESS) },
            tag = "op_filter_success"
        )
        AlKamelFilterChip(
            label = "فاشلة",
            selected = selectedStatus == WalletOperationStatus.FAILED,
            onClick = { onSelectStatus(WalletOperationStatus.FAILED) },
            tag = "op_filter_failed"
        )
        AlKamelFilterChip(
            label = "لا يوجد كرت",
            selected = selectedStatus == WalletOperationStatus.NO_CARD_FOUND,
            onClick = { onSelectStatus(WalletOperationStatus.NO_CARD_FOUND) },
            tag = "op_filter_no_card"
        )
        AlKamelFilterChip(
            label = "غير مؤكد",
            selected = selectedStatus == WalletOperationStatus.UNCONFIRMED,
            onClick = { onSelectStatus(WalletOperationStatus.UNCONFIRMED) },
            tag = "op_filter_unconfirmed"
        )
    }
}

@Composable
private fun WalletOperationCard(
    op: WalletOperation,
    onCopyCard: (String) -> Unit,
    onResend: () -> Unit = {}
) {
    val ext = AlKamelTheme.colors
    val tone = when (op.status) {
        WalletOperationStatus.SUCCESS -> BadgeTone.SUCCESS
        WalletOperationStatus.FAILED -> BadgeTone.DANGER
        WalletOperationStatus.NO_CARD_FOUND -> BadgeTone.WARNING
        WalletOperationStatus.UNCONFIRMED -> BadgeTone.WARNING
        WalletOperationStatus.PENDING -> BadgeTone.INFO
    }

    val amountLabel = if (op.transferAmount % 1.0 == 0.0) {
        "${op.transferAmount.toInt()} ريال"
    } else {
        "${String.format(Locale.US, "%.2f", op.transferAmount)} ريال"
    }

    val walletAccent = ye.alkamel.cardsender.ui.theme.AlkamelColors.walletAccent(op.walletName, op.walletId.toInt(), isDark = ext.isDark)
    val canResend = (op.status == WalletOperationStatus.FAILED ||
        op.status == WalletOperationStatus.UNCONFIRMED ||
        op.status == WalletOperationStatus.NO_CARD_FOUND) &&
        op.subscriberPhone.isNotBlank() &&
        (op.cardNumber.isNotBlank() || op.cardCategory > 0)

    AlKamelCard(
        accentColor = walletAccent,
        tag = "wallet_op_card_${op.id}"
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = op.walletName,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = walletAccent
                )
                Text(
                    text = op.subscriberName.ifBlank { "مشترك غير معروف" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            AlKamelBadge(label = op.status.labelAr, tone = tone)
        }

        Spacer(modifier = Modifier.height(AlKamelSpacing.xs))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "مبلغ الحوالة: $amountLabel",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (op.cardCategory > 0) "فئة الكرت: ${op.cardCategory} ريال" else "فئة الكرت: غير مطابقة",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "الجوال: ${if (op.subscriberPhone.isNotBlank()) ArabicTextFormat.ltr(op.subscriberPhone) else "غير مسجل"} • ${ArabicTextFormat.simLabel(op.sim)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = ArabicTextFormat.ltr(op.formattedTime()),
                style = MaterialTheme.typography.labelSmall,
                color = ext.textMuted
            )
        }

        if (op.cardNumber.isNotBlank()) {
            Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(AlKamelRadius.sm),
                color = ext.successContainer.copy(alpha = 0.7f),
                border = BorderStroke(1.dp, ext.successStroke)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AlKamelSpacing.sm, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "رقم الكرت: ${ArabicTextFormat.ltr(op.cardNumber)}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = ext.success
                    )
                    IconButton(
                        onClick = { onCopyCard(op.cardNumber) },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = AlKamelIcons.Copy,
                            contentDescription = "نسخ رقم الكرت",
                            tint = ext.success,
                            modifier = Modifier.size(AlKamelSizes.iconSmall)
                        )
                    }
                }
            }
        }

        if (op.failureReason.isNotBlank()) {
            Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
            val isRetrying = op.status == WalletOperationStatus.PENDING
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(AlKamelRadius.sm),
                color = if (isRetrying) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else ext.dangerContainer,
                border = BorderStroke(1.dp, if (isRetrying) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else ext.dangerStroke)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AlKamelSpacing.sm, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (isRetrying) AlKamelIcons.Refresh else AlKamelIcons.Warning,
                        contentDescription = null,
                        tint = if (isRetrying) MaterialTheme.colorScheme.primary else ext.danger,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (isRetrying) op.failureReason else "السبب: ${op.failureReason}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isRetrying) MaterialTheme.colorScheme.onPrimaryContainer else ext.danger
                    )
                }
            }
        }

        if (canResend) {
            Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
            AlKamelSecondaryButton(
                text = if (op.cardNumber.isNotBlank()) "إعادة إرسال SMS الآن" else "إرسال كرت الآن",
                icon = AlKamelIcons.Refresh,
                modifier = Modifier.fillMaxWidth(),
                tag = "wallet_op_resend_${op.id}",
                onClick = onResend
            )
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("card_number", text))
    Toast.makeText(context, "تم نسخ رقم الكرت", Toast.LENGTH_SHORT).show()
}
