package ye.alkamel.cardsender.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ye.alkamel.cardsender.AutoWallet
import ye.alkamel.cardsender.AutoWalletDb
import ye.alkamel.cardsender.WalletMessageParser
import ye.alkamel.cardsender.WalletOperation
import ye.alkamel.cardsender.WalletOperationStatus
import ye.alkamel.cardsender.WalletSubscriber
import ye.alkamel.cardsender.WalletTransferEngine

enum class WalletSubSection { SUBSCRIBERS, OPERATIONS }

data class AutoWalletsUiState(
    val isLoading: Boolean = true,
    val wallets: List<AutoWallet> = emptyList(),
    val subscriberCounts: Map<Long, Int> = emptyMap(),
    val latestBalancesByWallet: Map<Long, Double> = emptyMap(),
    val totalSubscribers: Int = 0,
    val selectedTabId: Long = AutoWalletsViewModel.TAB_OPERATIONS,
    val walletSubSection: WalletSubSection = WalletSubSection.SUBSCRIBERS,
    val currentSubscribers: List<WalletSubscriber> = emptyList(),
    val allOperations: List<WalletOperation> = emptyList(),
    val operationStatusFilter: WalletOperationStatus? = null,
    val subscriberSearchQuery: String = ""
) {
    val selectedWallet: AutoWallet?
        get() = wallets.firstOrNull { it.id == selectedTabId }

    val activeWalletsCount: Int
        get() = wallets.count { it.enabled }

    val totalBalance: Double
        get() = latestBalancesByWallet.values.sum()

    val successfulOperationsCount: Int
        get() = allOperations.count { it.status == WalletOperationStatus.SUCCESS }

    val filteredSubscribers: List<WalletSubscriber>
        get() {
            val q = subscriberSearchQuery.trim()
            if (q.isBlank()) return currentSubscribers
            val normQ = WalletMessageParser.normalizeArabicName(q)
            val digitQ = WalletMessageParser.normalizeDigits(q)
            return currentSubscribers.filter { sub ->
                sub.extractedName.contains(q, ignoreCase = true) ||
                    (normQ.isNotBlank() && sub.normalizedName.contains(normQ)) ||
                    sub.phone.contains(digitQ)
            }
        }

    val visibleOperations: List<WalletOperation>
        get() {
            val base = if (selectedTabId == AutoWalletsViewModel.TAB_OPERATIONS) {
                allOperations
            } else {
                allOperations.filter { it.walletId == selectedTabId }
            }
            val filter = operationStatusFilter ?: return base
            return base.filter { it.status == filter }
        }
}

data class ActionOutcome(val success: Boolean, val message: String)

class AutoWalletsViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        const val TAB_OPERATIONS = -1L
    }

    private val _uiState = MutableStateFlow(AutoWalletsUiState())
    val uiState: StateFlow<AutoWalletsUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh(preferredWalletId: Long? = null) {
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                loadSnapshot(preferredWalletId)
            }
            _uiState.value = snapshot
        }
    }

    fun selectTab(tabId: Long) {
        viewModelScope.launch {
            val subs = if (tabId == TAB_OPERATIONS) {
                emptyList()
            } else {
                withContext(Dispatchers.IO) {
                    AutoWalletDb(getApplication()).use { it.getSubscribers(tabId) }
                }
            }
            _uiState.update { state ->
                state.copy(
                    selectedTabId = tabId,
                    currentSubscribers = subs,
                    subscriberSearchQuery = ""
                )
            }
        }
    }

    fun selectWalletSubSection(section: WalletSubSection) {
        _uiState.update { it.copy(walletSubSection = section) }
    }

    fun setOperationStatusFilter(status: WalletOperationStatus?) {
        _uiState.update { it.copy(operationStatusFilter = status) }
    }

    fun setSubscriberSearchQuery(query: String) {
        _uiState.update { it.copy(subscriberSearchQuery = query) }
    }

    fun saveWallet(
        editingId: Long?,
        name: String,
        senderAddress: String,
        sampleMessage: String,
        enabled: Boolean,
        onDone: (ActionOutcome) -> Unit
    ) {
        val cleanName = name.trim()
        val cleanSender = senderAddress.trim()
        val cleanSample = sampleMessage.trim()

        if (cleanName.isBlank()) {
            onDone(ActionOutcome(false, "أدخل اسم المحفظة"))
            return
        }
        if (WalletMessageParser.normalizeSenderAddress(cleanSender).isBlank()) {
            onDone(ActionOutcome(false, "أدخل رقم أو معرّف المرسل الذي تصل منه رسائل الحوالات"))
            return
        }
        val analysis = WalletMessageParser.analyzeTemplate(cleanSample)
        if (!analysis.isValid) {
            onDone(ActionOutcome(false, analysis.errorReason.ifBlank { "صيغة رسالة الحوالة غير صالحة" }))
            return
        }

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                AutoWalletDb(getApplication()).use { db ->
                    if (db.hasSenderConflict(cleanSender, excludeWalletId = editingId)) {
                        return@use Pair<Long?, ActionOutcome>(
                            null,
                            ActionOutcome(false, "رقم/معرّف المرسل مسجل بالفعل لمحفظة أخرى")
                        )
                    }
                    if (editingId == null) {
                        val newId = db.insertWallet(cleanName, cleanSender, cleanSample, enabled)
                        newId to ActionOutcome(true, "تمت إضافة محفظة «$cleanName» وإنشاء تبويب مستقل لها")
                    } else {
                        db.updateWallet(editingId, cleanName, cleanSender, cleanSample, enabled)
                        editingId to ActionOutcome(true, "تم تحديث بيانات محفظة «$cleanName»")
                    }
                }
            }
            val (targetWalletId, outcome) = result
            if (outcome.success && targetWalletId != null) {
                val snapshot = withContext(Dispatchers.IO) { loadSnapshot(preferredWalletId = targetWalletId) }
                _uiState.value = snapshot.copy(walletSubSection = WalletSubSection.SUBSCRIBERS)
            }
            onDone(outcome)
        }
    }

    fun toggleWalletEnabled(walletId: Long, enabled: Boolean, onDone: (ActionOutcome) -> Unit) {
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                AutoWalletDb(getApplication()).use { db -> db.setWalletEnabled(walletId, enabled) }
            }
            if (updated) {
                val snapshot = withContext(Dispatchers.IO) { loadSnapshot(preferredWalletId = walletId) }
                _uiState.value = snapshot
                onDone(
                    ActionOutcome(
                        true,
                        if (enabled) "تم تفعيل التحويل التلقائي لهذه المحفظة" else "تم تعطيل هذه المحفظة مؤقتاً"
                    )
                )
            } else {
                onDone(ActionOutcome(false, "تعذر تحديث حالة المحفظة"))
            }
        }
    }

    fun deleteWallet(walletId: Long, onDone: (ActionOutcome) -> Unit) {
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) {
                AutoWalletDb(getApplication()).use { db -> db.deleteWallet(walletId) }
            }
            if (deleted) {
                val snapshot = withContext(Dispatchers.IO) { loadSnapshot(preferredWalletId = null) }
                _uiState.value = snapshot
                onDone(ActionOutcome(true, "تم حذف المحفظة ومشتركيها مع الاحتفاظ بسجل العمليات"))
            } else {
                onDone(ActionOutcome(false, "تعذر حذف المحفظة"))
            }
        }
    }

    fun saveSubscriber(
        wallet: AutoWallet,
        editingId: Long?,
        pastedMessage: String,
        phone: String,
        fallbackName: String = "",
        onDone: (ActionOutcome) -> Unit
    ) {
        val parsed = if (pastedMessage.isNotBlank()) {
            WalletMessageParser.extractSubscriberFromMessage(wallet.sampleMessage, pastedMessage)
        } else {
            null
        }
        val effectiveName: String
        val effectiveNormalizedName: String
        if (parsed != null) {
            effectiveName = parsed.senderName
            effectiveNormalizedName = parsed.normalizedName
        } else if (pastedMessage.isBlank() && fallbackName.isNotBlank()) {
            val cleaned = WalletMessageParser.cleanDisplayName(fallbackName)
            val normalized = WalletMessageParser.normalizeArabicName(cleaned)
            if (normalized.isBlank()) {
                onDone(ActionOutcome(false, "تعذر قراءة اسم المشترك؛ ألصق رسالة حوالة كاملة مطابقة لصيغة المحفظة"))
                return
            }
            effectiveName = cleaned
            effectiveNormalizedName = normalized
        } else {
            onDone(
                ActionOutcome(
                    false,
                    "تعذر استخراج اسم المشترك من الرسالة؛ ألصق رسالة حوالة كاملة مطابقة لصيغة المحفظة"
                )
            )
            return
        }
        val cleanPhone = WalletMessageParser.normalizePhone(phone)
        if (cleanPhone.length < 7) {
            onDone(ActionOutcome(false, "أدخل رقم جوال صحيح للمشترك (7 أرقام على الأقل)"))
            return
        }

        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                AutoWalletDb(getApplication()).use { db ->
                    if (db.hasSubscriberNameConflict(wallet.id, effectiveNormalizedName, excludeSubscriberId = editingId)) {
                        return@use ActionOutcome(
                            false,
                            "المشترك «$effectiveName» مسجل مسبقاً في هذه المحفظة"
                        )
                    }
                    if (editingId == null) {
                        db.insertSubscriber(
                            walletId = wallet.id,
                            extractedName = effectiveName,
                            phone = cleanPhone,
                            sourceMessage = pastedMessage
                        )
                        ActionOutcome(true, "تم حفظ المشترك «$effectiveName» بنجاح")
                    } else {
                        db.updateSubscriber(
                            subscriberId = editingId,
                            extractedName = effectiveName,
                            phone = cleanPhone,
                            sourceMessage = pastedMessage
                        )
                        ActionOutcome(true, "تم تحديث بيانات المشترك «$effectiveName»")
                    }
                }
            }
            if (outcome.success) {
                val snapshot = withContext(Dispatchers.IO) { loadSnapshot(preferredWalletId = wallet.id) }
                _uiState.value = snapshot
            }
            onDone(outcome)
        }
    }

    fun deleteSubscriber(walletId: Long, subscriberId: Long, onDone: (ActionOutcome) -> Unit) {
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) {
                AutoWalletDb(getApplication()).use { db -> db.deleteSubscriber(subscriberId) }
            }
            if (deleted) {
                val snapshot = withContext(Dispatchers.IO) { loadSnapshot(preferredWalletId = walletId) }
                _uiState.value = snapshot
                onDone(ActionOutcome(true, "تم حذف المشترك"))
            } else {
                onDone(ActionOutcome(false, "تعذر حذف المشترك"))
            }
        }
    }

    fun resendOperation(operationUid: String, onDone: (ActionOutcome) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                WalletTransferEngine.resendOperation(getApplication(), operationUid)
            }
            val snapshot = withContext(Dispatchers.IO) { loadSnapshot(preferredWalletId = null) }
            _uiState.value = snapshot
            if (result.success) {
                onDone(ActionOutcome(true, "تم إرسال أمر إعادة إرسال الكرت عبر SMS بنجاح"))
            } else {
                onDone(ActionOutcome(false, result.error.ifBlank { "تعذر إعادة إرسال رسالة الكرت" }))
            }
        }
    }

    private fun loadSnapshot(preferredWalletId: Long?): AutoWalletsUiState {
        val current = _uiState.value
        runCatching {
            WalletTransferEngine.reconcileInterruptedOperations(getApplication(), forceAll = false)
        }
        return AutoWalletDb(getApplication()).use { db ->
            val wallets = db.getAllWallets()
            val counts = db.getSubscriberCountsByWallet()
            val balances = db.getLatestBalancesByWallet()
            val totalSubs = db.getTotalSubscribersCount()
            val operations = db.getOperations(limit = 500)

            val resolvedTab = when {
                preferredWalletId != null && wallets.any { it.id == preferredWalletId } -> preferredWalletId
                current.selectedTabId == TAB_OPERATIONS && wallets.isNotEmpty() && current.isLoading ->
                    wallets.first().id
                current.selectedTabId != TAB_OPERATIONS && wallets.any { it.id == current.selectedTabId } ->
                    current.selectedTabId
                current.selectedTabId == TAB_OPERATIONS -> TAB_OPERATIONS
                wallets.isNotEmpty() -> wallets.first().id
                else -> TAB_OPERATIONS
            }

            val subs = if (resolvedTab != TAB_OPERATIONS) db.getSubscribers(resolvedTab) else emptyList()

            current.copy(
                isLoading = false,
                wallets = wallets,
                subscriberCounts = counts,
                latestBalancesByWallet = balances,
                totalSubscribers = totalSubs,
                selectedTabId = resolvedTab,
                currentSubscribers = subs,
                allOperations = operations
            )
        }
    }
}
