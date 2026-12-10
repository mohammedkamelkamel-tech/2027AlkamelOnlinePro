package ye.alkamel.cardsender

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelConfirmDialog
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelIconActionButton
import ye.alkamel.cardsender.ui.components.AlKamelLoadingIndicator
import ye.alkamel.cardsender.ui.components.AlKamelOutlinedButton
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelSearchBar
import ye.alkamel.cardsender.ui.components.AlKamelSecondaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTopBar
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.components.PremiumScreenBackground
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelRadius
import ye.alkamel.cardsender.ui.theme.AlKamelSalesTheme
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipInputStream

class SmsArchiveActivity : ComponentActivity() {
    private lateinit var db: SmsArchiveDb

    override fun attachBaseContext(newBase: Context) {
        val locale = Locale("ar")
        Locale.setDefault(locale)
        val config = Configuration(newBase.resources.configuration).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val initialDark = ye.alkamel.cardsender.ui.theme.ThemePreference.isDarkMode(this)
        val barStyle = if (initialDark) {
            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
        super.onCreate(savedInstanceState)
        db = SmsArchiveDb(this)
        setContent {
            var isDark by remember { mutableStateOf(initialDark) }
            AlKamelSalesTheme(
                darkTheme = isDark,
                onToggleTheme = { dark ->
                    isDark = dark
                    ye.alkamel.cardsender.ui.theme.ThemePreference.setDarkMode(this@SmsArchiveActivity, dark)
                }
            ) {
                SmsArchiveComposeApp()
            }
        }
    }

    override fun onDestroy() {
        runCatching { db.close() }
        super.onDestroy()
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun SmsArchiveComposeApp() {
        val scope = rememberCoroutineScope()
        val ext = AlKamelTheme.colors

        var refreshKey by remember { mutableIntStateOf(0) }
        var searchQuery by rememberSaveable { mutableStateOf("") }
        var expandedRecipientKey by rememberSaveable { mutableStateOf<String?>(null) }
        var busyMessage by remember { mutableStateOf<String?>(null) }
        var showRestoreConfirm by remember { mutableStateOf(false) }

        var allMessages by remember { mutableStateOf<List<ArchivedSms>>(emptyList()) }
        var totalArchivedCount by remember { mutableIntStateOf(0) }
        var totalRecipientsCount by remember { mutableIntStateOf(0) }
        var contactNames by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
        var loadingMessages by remember { mutableStateOf(true) }

        fun triggerSync(forceFull: Boolean, showToast: Boolean) {
            if (ContextCompat.checkSelfPermission(
                    this@SmsArchiveActivity, Manifest.permission.READ_SMS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                if (showToast) {
                    Toast.makeText(this@SmsArchiveActivity, "اسمح للتطبيق بقراءة SMS لمزامنة أحدث 5 رسائل لكل شخص", Toast.LENGTH_LONG).show()
                }
                return
            }
            if (showToast) busyMessage = "جارٍ مزامنة أحدث 5 رسائل كروت صادرة لكل شخص…"
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching { SmsArchiveSync.run(this@SmsArchiveActivity, forceFullScan = forceFull) }
                }
                if (showToast) busyMessage = null
                res.onSuccess {
                    getSharedPreferences(StorageConstants.PREF_SMS_ARCHIVE_STATUS, MODE_PRIVATE).edit()
                        .putString("sync_status", "ok")
                        .putLong("last_sync_time", System.currentTimeMillis())
                        .apply()
                    refreshKey++
                    if (showToast) {
                        Toast.makeText(this@SmsArchiveActivity, "تم تحديث أرشيف الرسائل (أحدث 5 لكل شخص) بنجاح", Toast.LENGTH_SHORT).show()
                    }
                }.onFailure { e ->
                    if (showToast) {
                        Toast.makeText(this@SmsArchiveActivity, e.message ?: "تعذرت المزامنة", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        val permLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions()
        ) {
            triggerSync(forceFull = true, showToast = false)
            refreshKey++
        }

        val restoreLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            busyMessage = "جارٍ التحقق من قاعدة البيانات واستعادة أرشيف أحدث 5 رسائل لكل شخص…"
            scope.launch {
                val failure = withContext(Dispatchers.IO) {
                    try {
                        db.close()
                        restoreArchiveFile(uri)
                        db = SmsArchiveDb(this@SmsArchiveActivity)
                        db.pruneAndCompact()
                        null
                    } catch (e: Exception) {
                        db = SmsArchiveDb(this@SmsArchiveActivity)
                        e
                    }
                }
                busyMessage = null
                expandedRecipientKey = null
                refreshKey++
                if (failure == null) {
                    Toast.makeText(this@SmsArchiveActivity, "تمت استعادة أرشيف أحدث 5 رسائل لكل شخص بنجاح", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this@SmsArchiveActivity, failure.message ?: "فشلت الاستعادة", Toast.LENGTH_LONG).show()
                }
            }
        }

        LaunchedEffect(Unit) {
            val missing = mutableListOf<String>()
            if (ContextCompat.checkSelfPermission(this@SmsArchiveActivity, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.READ_SMS)
            }
            if (ContextCompat.checkSelfPermission(this@SmsArchiveActivity, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.READ_CONTACTS)
            }
            if (missing.isNotEmpty()) {
                permLauncher.launch(missing.toTypedArray())
            } else {
                triggerSync(forceFull = false, showToast = false)
            }
        }

        LaunchedEffect(refreshKey) {
            loadingMessages = true
            val (loaded, names, totalMsgs, totalRecipients) = withContext(Dispatchers.IO) {
                val list = runCatching { db.latestMessages("") }.getOrDefault(emptyList())
                val countAll = runCatching { db.count() }.getOrDefault(list.size)
                val recipientsAll = runCatching { db.recipientCount() }.getOrDefault(
                    list.map { it.effectiveRecipientKey }.distinct().size
                )
                val resolved = mutableMapOf<String, String>()
                list.asSequence().map { it.address }.distinct().forEach { addr ->
                    contactName(addr)?.let { resolved[addr] = it }
                }
                ArchiveLoadResult(list, resolved, countAll, recipientsAll)
            }
            allMessages = loaded
            contactNames = names
            totalArchivedCount = totalMsgs
            totalRecipientsCount = totalRecipients
            loadingMessages = false
        }

        val statusPrefs = remember(refreshKey) {
            getSharedPreferences(StorageConstants.PREF_SMS_ARCHIVE_STATUS, MODE_PRIVATE)
        }
        val syncStatus = statusPrefs.getString("sync_status", "never")
        val lastSync = statusPrefs.getLong("last_sync_time", 0L)
        val lastBackup = statusPrefs.getLong("last_backup_time", 0L)
        val syncLine = when (syncStatus) {
            "ok" -> "آخر مزامنة ناجحة: ${ArabicTextFormat.ltr(formatDate(lastSync))}"
            "permission_denied" -> "اسمح للتطبيق بقراءة SMS لتفعيل الأرشيف"
            "error" -> "تعذرت المزامنة الأخيرة؛ ستُعاد المحاولة لاحقاً"
            else -> "المزامنة التلقائية تقرأ رسائل الكروت والسلف الصادرة فقط"
        }
        val backupLine = if (lastBackup > 0L) {
            "آخر نسخة للأرشيف: ${ArabicTextFormat.ltr(formatDate(lastBackup))}"
        } else {
            "النسخ الاحتياطي للأرشيف يحفظ أحدث ${SmsArchiveDb.MAX_ARCHIVED_MESSAGES_PER_RECIPIENT} رسائل لكل شخص لتقليل الحجم"
        }
        val hasReadSms = ContextCompat.checkSelfPermission(
            this@SmsArchiveActivity, Manifest.permission.READ_SMS
        ) == PackageManager.PERMISSION_GRANTED

        fun copyText(label: String, text: String) {
            val clip = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            clip.setPrimaryClip(ClipData.newPlainText(label, text))
            Toast.makeText(this@SmsArchiveActivity, "تم نسخ $label", Toast.LENGTH_SHORT).show()
        }

        PremiumScreenBackground(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                AlKamelTopBar(
                    title = "أرشيف رسائل الكروت",
                    subtitle = "أحدث ${SmsArchiveDb.MAX_ARCHIVED_MESSAGES_PER_RECIPIENT} رسائل لكل شخص • لا يحذف من الهاتف",
                    onBack = { finish() }
                )

                val recipientGroups = remember(allMessages, contactNames, searchQuery) {
                    val q = searchQuery.trim()
                    val grouped = allMessages
                        .groupBy { it.effectiveRecipientKey }
                        .map { (key, list) ->
                            val sortedMsgs = list
                                .sortedWith(compareByDescending<ArchivedSms> { it.date }.thenByDescending { it.id })
                                .take(SmsArchiveDb.MAX_ARCHIVED_MESSAGES_PER_RECIPIENT)
                            val latest = sortedMsgs.first()
                            val resolvedName = sortedMsgs.firstNotNullOfOrNull { contactNames[it.address] }
                            RecipientArchiveGroup(
                                recipientKey = key,
                                displayAddress = latest.address.ifBlank { key },
                                contactName = resolvedName,
                                messages = sortedMsgs,
                                latestDate = latest.date
                            )
                        }
                        .sortedWith(compareByDescending<RecipientArchiveGroup> { it.latestDate }.thenBy { it.recipientKey })

                    if (q.isEmpty()) {
                        grouped
                    } else {
                        grouped.mapNotNull { group ->
                            val subscriberMatches =
                                group.contactName?.contains(q, ignoreCase = true) == true ||
                                    group.displayAddress.contains(q, ignoreCase = true) ||
                                    group.recipientKey.contains(q, ignoreCase = true)
                            if (subscriberMatches) {
                                group
                            } else {
                                val matchingMsgs = group.messages.filter { msg ->
                                    msg.address.contains(q, ignoreCase = true) ||
                                        msg.effectiveRecipientKey.contains(q, ignoreCase = true) ||
                                        msg.cardNumber.contains(q, ignoreCase = true) ||
                                        msg.amount.toString().contains(q) ||
                                        msg.body.contains(q, ignoreCase = true) ||
                                        msg.typeLabelAr.contains(q, ignoreCase = true)
                                }
                                if (matchingMsgs.isEmpty()) null else group.copy(messages = matchingMsgs)
                            }
                        }
                    }
                }
                val shownMessagesCount = remember(recipientGroups) { recipientGroups.sumOf { it.messages.size } }
                val shownRecipientsCount = recipientGroups.size

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 760.dp)
                        .testTag("archive_list"),
                    contentPadding = PaddingValues(
                        horizontal = AlKamelSpacing.screenHorizontal,
                        vertical = AlKamelSpacing.sm
                    ),
                    verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
                ) {
                    busyMessage?.let { msg ->
                        item { AlKamelLoadingIndicator(message = msg) }
                    }

                    item {
                        AlKamelCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "أحدث ${SmsArchiveDb.MAX_ARCHIVED_MESSAGES_PER_RECIPIENT} رسائل لكل شخص",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                AlKamelBadge(
                                    label = "${ArabicTextFormat.number(totalArchivedCount)} رسالة • ${ArabicTextFormat.number(totalRecipientsCount)} مستلم",
                                    tone = BadgeTone.INFO,
                                    showDot = false
                                )
                            }
                            Spacer(modifier = Modifier.height(AlKamelSpacing.xxs))
                            Text(
                                text = syncLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = backupLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "عند وصول رسالة جديدة لشخص معيّن تُحذف الرسالة الأقدم الخاصة به فقط إذا تجاوزت ${SmsArchiveDb.MAX_ARCHIVED_MESSAGES_PER_RECIPIENT} رسائل، دون حذف رسائل الآخرين ودون المساس برسائل الهاتف.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
                            AlKamelPrimaryButton(
                                text = "مزامنة أحدث ${SmsArchiveDb.MAX_ARCHIVED_MESSAGES_PER_RECIPIENT} رسائل لكل شخص",
                                icon = AlKamelIcons.Refresh,
                                enabled = busyMessage == null,
                                modifier = Modifier.fillMaxWidth(),
                                tag = "archive_sync_now_btn",
                                onClick = { triggerSync(forceFull = true, showToast = true) }
                            )
                            Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
                            ) {
                                AlKamelSecondaryButton(
                                    text = "نسخة احتياطية",
                                    icon = AlKamelIcons.Backup,
                                    enabled = busyMessage == null,
                                    modifier = Modifier.weight(1f),
                                    tag = "archive_backup_btn",
                                    onClick = {
                                        busyMessage = "جارٍ إنشاء نسخة مصغّرة للأرشيف…"
                                        scope.launch {
                                            val res = withContext(Dispatchers.IO) {
                                                runCatching { SmsArchiveBackup.create(this@SmsArchiveActivity) }
                                            }
                                            busyMessage = null
                                            res.onSuccess { file ->
                                                getSharedPreferences(StorageConstants.PREF_SMS_ARCHIVE_STATUS, MODE_PRIVATE).edit()
                                                    .putString("backup_status", "ok")
                                                    .putLong("last_backup_time", System.currentTimeMillis())
                                                    .apply()
                                                refreshKey++
                                                Toast.makeText(
                                                    this@SmsArchiveActivity,
                                                    "تم حفظ نسخة الأرشيف المصغّرة: ${file.name}",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }.onFailure { e ->
                                                Toast.makeText(this@SmsArchiveActivity, e.message ?: "فشل النسخ", Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    }
                                )
                                AlKamelOutlinedButton(
                                    text = "استعادة الأرشيف",
                                    icon = AlKamelIcons.Restore,
                                    enabled = busyMessage == null,
                                    modifier = Modifier.weight(1f),
                                    tag = "archive_restore_btn",
                                    onClick = { showRestoreConfirm = true }
                                )
                            }
                        }
                    }

                    item {
                        AlKamelSearchBar(
                            query = searchQuery,
                            onQueryChange = { searchQuery = it },
                            placeholder = "ابحث باسم المشترك أو رقمه أو رقم الكرت أو الفئة (كرت/سلفة)…",
                            tag = "archive_global_search"
                        )
                    }

                    item {
                        SectionHeader(
                            title = "المشتركون في الأرشيف (${ArabicTextFormat.number(shownRecipientsCount)} مشترك • ${ArabicTextFormat.number(shownMessagesCount)} رسالة • اضغط على المشترك لعرض أحدث ${SmsArchiveDb.MAX_ARCHIVED_MESSAGES_PER_RECIPIENT} رسائل)"
                        )
                    }

                    if (loadingMessages && recipientGroups.isEmpty()) {
                        item { AlKamelLoadingIndicator(message = "جارٍ تحميل أرشيف أحدث 5 رسائل لكل شخص…") }
                    } else if (recipientGroups.isEmpty()) {
                        item {
                            AlKamelEmptyState(
                                icon = AlKamelIcons.SmsArchive,
                                title = if (hasReadSms) "لا توجد رسائل كروت مطابقة محفوظة بعد" else "يلزم إذن قراءة رسائل SMS",
                                description = if (hasReadSms) {
                                    "يحفظ هذا الأرشيف أحدث ${SmsArchiveDb.MAX_ARCHIVED_MESSAGES_PER_RECIPIENT} رسائل صادرة لكل شخص تطابق صيغة كرت أو سلفة شبكة الكامل فقط."
                                } else {
                                    "اسمح للتطبيق بقراءة الرسائل لعرض أحدث ${SmsArchiveDb.MAX_ARCHIVED_MESSAGES_PER_RECIPIENT} رسائل كروت صادرة لكل شخص."
                                },
                                actionLabel = if (hasReadSms) "مزامنة الآن" else null,
                                onAction = if (hasReadSms) ({ triggerSync(forceFull = true, showToast = true) }) else null
                            )
                        }
                    } else {
                        items(recipientGroups, key = { it.recipientKey }) { group ->
                            val isExpanded = expandedRecipientKey == group.recipientKey
                            val latestMsg = group.messages.first()
                            val primaryTitle = group.contactName?.takeIf { it.isNotBlank() }
                                ?: ArabicTextFormat.ltr(group.displayAddress)

                            AlKamelCard(
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                // Entire subscriber header + collapsed preview is clickable (min 52dp touch target)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .clip(RoundedCornerShape(AlKamelRadius.sm))
                                        .clickable {
                                            expandedRecipientKey = if (isExpanded) null else group.recipientKey
                                        }
                                        .testTag("archive_recipient_card_${group.recipientKey}")
                                        .padding(vertical = 2.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primaryContainer),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Person,
                                                contentDescription = "مشترك",
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }

                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = primaryTitle,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (!group.contactName.isNullOrBlank()) {
                                                Text(
                                                    text = ArabicTextFormat.ltr(group.displayAddress),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Text(
                                                text = "آخر رسالة: ${ArabicTextFormat.ltr(formatDate(group.latestDate))}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }

                                        Column(
                                            horizontalAlignment = Alignment.End,
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            AlKamelBadge(
                                                label = "${ArabicTextFormat.number(group.messages.size)} / ${SmsArchiveDb.MAX_ARCHIVED_MESSAGES_PER_RECIPIENT}",
                                                tone = BadgeTone.INFO,
                                                showDot = false
                                            )
                                            Icon(
                                                imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                                contentDescription = if (isExpanded) "إخفاء رسائل المشترك" else "عرض أحدث 5 رسائل للمشترك",
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }

                                    if (!isExpanded) {
                                        Spacer(modifier = Modifier.height(AlKamelSpacing.xxs))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                AlKamelBadge(
                                                    label = latestMsg.typeLabelAr,
                                                    tone = if (latestMsg.isLoan) BadgeTone.WARNING else BadgeTone.SUCCESS
                                                )
                                                AlKamelBadge(
                                                    label = ArabicTextFormat.riyal(latestMsg.amount),
                                                    tone = BadgeTone.NEUTRAL,
                                                    showDot = false
                                                )
                                                Text(
                                                    text = ArabicTextFormat.ltr(latestMsg.cardNumber),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            Text(
                                                text = "اضغط للعرض",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = ext.info
                                            )
                                        }
                                    }
                                }

                                if (isExpanded) {
                                    Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                                    Text(
                                        text = "أحدث ${ArabicTextFormat.number(group.messages.size)} رسائل لهذا المشترك (اضغط مطولاً على الرسالة لنسخ النص)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.height(AlKamelSpacing.xs))

                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
                                    ) {
                                        group.messages.forEach { msg ->
                                            Surface(
                                                shape = RoundedCornerShape(AlKamelRadius.md),
                                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("archive_msg_card_${msg.id}")
                                                    .combinedClickable(
                                                        onClick = {},
                                                        onLongClick = { copyText("نص الرسالة", msg.body) }
                                                    )
                                            ) {
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(AlKamelSpacing.sm)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Row(
                                                            horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs),
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            AlKamelBadge(
                                                                label = msg.typeLabelAr,
                                                                tone = if (msg.isLoan) BadgeTone.WARNING else BadgeTone.SUCCESS
                                                            )
                                                            AlKamelBadge(
                                                                label = ArabicTextFormat.riyal(msg.amount),
                                                                tone = BadgeTone.INFO,
                                                                showDot = false
                                                            )
                                                        }
                                                        Text(
                                                            text = ArabicTextFormat.ltr(formatDate(msg.date)),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }

                                                    Spacer(modifier = Modifier.height(AlKamelSpacing.xs))

                                                    Surface(
                                                        shape = RoundedCornerShape(AlKamelRadius.sm),
                                                        color = MaterialTheme.colorScheme.surface,
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Row(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .padding(horizontal = AlKamelSpacing.sm, vertical = AlKamelSpacing.xs),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            Column(modifier = Modifier.weight(1f)) {
                                                                Text(
                                                                    text = "رقم الكرت",
                                                                    style = MaterialTheme.typography.labelSmall,
                                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                                )
                                                                Text(
                                                                    text = ArabicTextFormat.ltr(msg.cardNumber),
                                                                    style = MaterialTheme.typography.titleMedium,
                                                                    color = MaterialTheme.colorScheme.primary
                                                                )
                                                            }
                                                            AlKamelIconActionButton(
                                                                icon = AlKamelIcons.Copy,
                                                                contentDescription = "نسخ رقم الكرت",
                                                                onClick = { copyText("رقم الكرت", msg.cardNumber) }
                                                            )
                                                        }
                                                    }

                                                    Spacer(modifier = Modifier.height(AlKamelSpacing.xs))

                                                    Text(
                                                        text = msg.body,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
                }
            }
        }

        if (showRestoreConfirm) {
            AlKamelConfirmDialog(
                title = "استعادة أرشيف رسائل الكروت",
                message = "سيتم التحقق من سلامة قاعدة البيانات واستعادة أحدث ${SmsArchiveDb.MAX_ARCHIVED_MESSAGES_PER_RECIPIENT} رسائل مطابقة لكل شخص فقط دون المساس بالمخزون أو المبيعات أو رسائل الهاتف.",
                confirmLabel = "اختيار ملف ZIP",
                isDestructive = true,
                onConfirm = {
                    showRestoreConfirm = false
                    restoreLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                },
                onDismiss = { showRestoreConfirm = false }
            )
        }
    }

    private fun restoreArchiveFile(uri: Uri) = synchronized(SmsArchiveGate.lock) {
        val temp = File(cacheDir, "sms-restore-${System.currentTimeMillis()}.db")
        var found = false
        val allowedDbNames = setOf(
            StorageConstants.SMS_ARCHIVE_DB_NAME,
            "alkamel_sms_archive_v121.db"
        )
        contentResolver.openInputStream(uri)?.use { raw ->
            ZipInputStream(raw).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val cleanName = entry.name.replace('\\', '/').substringAfterLast('/')
                    require(cleanName in allowedDbNames && !found) {
                        "ملف النسخة الاحتياطية يحتوي على عناصر غير متوقعة"
                    }
                    FileOutputStream(temp).use { out ->
                        val buffer = ByteArray(8192)
                        var total = 0L
                        while (true) {
                            val n = zip.read(buffer)
                            if (n < 0) break
                            if (n == 0) continue
                            total += n
                            require(total <= 250L * 1024L * 1024L) { "ملف الأرشيف أكبر من الحد المسموح" }
                            out.write(buffer, 0, n)
                        }
                    }
                    found = true
                    zip.closeEntry()
                }
            }
        } ?: error("تعذر قراءة ملف النسخة الاحتياطية")
        require(found && temp.length() > 0) { "الملف لا يحتوي على أرشيف SMS صالح" }
        val check = SQLiteDatabase.openDatabase(
            temp.absolutePath, null, SQLiteDatabase.OPEN_READONLY
        )
        try {
            check.rawQuery("PRAGMA quick_check", null).use { c ->
                require(c.moveToFirst() && c.getString(0) == "ok") { "قاعدة بيانات النسخة تالفة" }
            }
            check.rawQuery("PRAGMA table_info(sms_archive)", null).use { c ->
                val columns = mutableSetOf<String>()
                val nameColumn = c.getColumnIndexOrThrow("name")
                while (c.moveToNext()) columns.add(c.getString(nameColumn))
                require(columns.containsAll(setOf("id", "thread_id", "address", "body", "date", "type"))) {
                    "بنية قاعدة بيانات الأرشيف غير متوافقة"
                }
            }
        } finally {
            check.close()
        }
        val target = getDatabasePath(StorageConstants.SMS_ARCHIVE_DB_NAME)
        val old = File(target.parentFile, target.name + ".previous")
        val wal = File(target.path + "-wal")
        val shm = File(target.path + "-shm")
        if (old.exists() && !old.delete()) error("تعذر حذف ملف الاستعادة السابق")
        if (target.exists() && !target.renameTo(old)) error("تعذر تجهيز قاعدة البيانات الحالية للاستعادة")
        wal.delete(); shm.delete()
        if (!temp.renameTo(target)) {
            if (old.exists() && !old.renameTo(target)) {
                error("تعذر تثبيت قاعدة البيانات المستعادة، والنسخة السابقة محفوظة باسم ${old.name}")
            }
            error("تعذر تثبيت قاعدة البيانات المستعادة")
        }
        old.delete()
    }

    private fun contactName(number: String): String? {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        return try {
            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI.buildUpon().appendPath(number).build(),
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME), null, null, null
            )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } catch (_: Exception) {
            null
        }
    }

    private fun formatDate(time: Long): String =
        SimpleDateFormat("yyyy/MM/dd  hh:mm a", Locale.US).format(Date(time))

    private data class ArchiveLoadResult(
        val messages: List<ArchivedSms>,
        val contactNames: Map<String, String>,
        val totalMessages: Int,
        val totalRecipients: Int
    )

    private data class RecipientArchiveGroup(
        val recipientKey: String,
        val displayAddress: String,
        val contactName: String?,
        val messages: List<ArchivedSms>,
        val latestDate: Long
    )
}
