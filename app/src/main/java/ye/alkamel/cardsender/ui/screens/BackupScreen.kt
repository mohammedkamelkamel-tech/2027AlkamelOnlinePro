package ye.alkamel.cardsender.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ye.alkamel.cardsender.BackupManager
import ye.alkamel.cardsender.StorageConstants
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelConfirmDialog
import ye.alkamel.cardsender.ui.components.AlKamelErrorState
import ye.alkamel.cardsender.ui.components.AlKamelListItem
import ye.alkamel.cardsender.ui.components.AlKamelLoadingIndicator
import ye.alkamel.cardsender.ui.components.AlKamelOutlinedButton
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelSecondaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTopBar
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BackupScreen(
    onBack: () -> Unit,
    onDataChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ext = AlKamelTheme.colors
    val settings = remember { context.getSharedPreferences(StorageConstants.PREF_SETTINGS, Context.MODE_PRIVATE) }

    var refreshKey by remember { mutableIntStateOf(0) }
    var busyMessage by remember { mutableStateOf<String?>(null) }
    var showRestoreConfirm by remember { mutableStateOf(false) }
    var lastRestoreResult by remember { mutableStateOf<BackupManager.Result.Success?>(null) }

    val lastBackup = remember(refreshKey) { settings.getString("last_backup", "لم يتم إنشاء نسخة بعد").orEmpty() }
    val lastAuto = remember(refreshKey) { settings.getString("last_auto_backup", "لم تنجح نسخة تلقائية بعد").orEmpty() }
    val lastManual = remember(refreshKey) { settings.getString("last_manual_backup", "لم يتم إنشاء نسخة يدوية بعد").orEmpty() }
    val lastRestore = remember(refreshKey) { settings.getString("last_restore", "لم تتم استعادة نسخة بعد").orEmpty() }
    val lastRestoreSummary = remember(refreshKey) { settings.getString("last_restore_summary", "").orEmpty() }
    val lastPath = remember(refreshKey) { settings.getString("last_backup_path", "").orEmpty() }
    val lastError = remember(refreshKey) { settings.getString("last_backup_error", "").orEmpty() }
    val folderName = remember(refreshKey) {
        settings.getString("backup_tree_uri", null)?.let { uriStr ->
            runCatching { DocumentFile.fromTreeUri(context, Uri.parse(uriStr))?.name }.getOrNull()
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, flags)
            settings.edit().putString("backup_tree_uri", uri.toString()).commit()
            refreshKey++
            Toast.makeText(context, "تم اعتماد مسار النسخ الاحتياطية بنجاح", Toast.LENGTH_LONG).show()
        }.onFailure {
            Toast.makeText(context, "تعذر حفظ صلاحية المجلد المحدد", Toast.LENGTH_LONG).show()
        }
    }

    val restoreZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busyMessage = "جارٍ استعادة النسخة الاحتياطية والتحقق من البيانات…"
        scope.launch {
            val res = withContext(Dispatchers.IO) { BackupManager.restoreBackup(context, uri) }
            busyMessage = null
            when (res) {
                is BackupManager.Result.Success -> {
                    lastRestoreResult = res
                    refreshKey++
                    onDataChanged()
                    val summary = "تمت الاستعادة بنجاح: ${res.categories} فئة، ${res.cardsCount} كرت، ${res.salesCount} مبيعة، ${res.contactsCount} رابط"
                    Toast.makeText(context, summary, Toast.LENGTH_LONG).show()
                }
                is BackupManager.Result.Error -> {
                    lastRestoreResult = null
                    Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val restoreMapLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busyMessage = "جارٍ استعادة روابط الأرقام البديلة…"
        scope.launch {
            val ok = withContext(Dispatchers.IO) { BackupManager.restoreNumberMapBackup(context, uri) }
            busyMessage = null
            if (ok) {
                refreshKey++
                onDataChanged()
                Toast.makeText(context, "تمت استعادة روابط الأرقام البديلة بنجاح", Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(context, "ملف روابط الأرقام غير صالح", Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = "النسخ الاحتياطي والاستعادة",
            subtitle = "مجلد مستقل + نسخ تلقائي كل 12 ساعة + حماية الترخيص",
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
            busyMessage?.let { msg ->
                item { AlKamelLoadingIndicator(message = msg) }
            }

            lastRestoreResult?.let { restored ->
                item {
                    AlKamelCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("تمت استعادة البيانات والتحقق منها", style = MaterialTheme.typography.titleMedium)
                            AlKamelBadge(
                                label = if (restored.migratedFromLegacy) "ترحيل تلقائي" else "متطابق",
                                tone = BadgeTone.SUCCESS
                            )
                        }
                        Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                        Text(
                            text = "الفئات: ${ArabicTextFormat.number(restored.categories)} • " +
                                "الكروت المتاحة: ${ArabicTextFormat.number(restored.cardsCount)} • " +
                                "المبيعات: ${ArabicTextFormat.number(restored.salesCount)} • " +
                                "الأرقام البديلة: ${ArabicTextFormat.number(restored.contactsCount)} • " +
                                "السلف: ${ArabicTextFormat.number(restored.loansCount)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
                        AlKamelPrimaryButton(
                            text = "عرض البيانات المستعادة الآن",
                            icon = AlKamelIcons.Success,
                            modifier = Modifier.fillMaxWidth(),
                            tag = "backup_open_restored_data_btn",
                            onClick = {
                                onDataChanged()
                                onBack()
                            }
                        )
                    }
                }
            }

            if (lastError.isNotBlank()) {
                item {
                    AlKamelErrorState(
                        title = "آخر تنبيه في النسخ الاحتياطي",
                        message = lastError,
                        retryLabel = null
                    )
                }
            }

            item {
                AlKamelCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("مسار مجلد النسخ المستقل", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (folderName != null) "المجلد المحدد: $folderName"
                                else "لم يتم تحديد مجلد بعد — اختر مجلداً مستقلاً خاصاً بتطبيق الكامل اونلاين برو.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        AlKamelBadge(
                            label = if (folderName != null) "مضبوط" else "غير محدد",
                            tone = if (folderName != null) BadgeTone.SUCCESS else BadgeTone.WARNING
                        )
                    }
                    Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
                    AlKamelSecondaryButton(
                        text = "تحديد / تغيير مجلد النسخ الاحتياطية",
                        icon = AlKamelIcons.AttachFile,
                        modifier = Modifier.fillMaxWidth(),
                        tag = "backup_pick_folder_btn",
                        onClick = { folderPickerLauncher.launch(null) }
                    )
                }
            }

            item { SectionHeader(title = "النسخ الاحتياطي الشامل (ZIP)") }

            item {
                AlKamelCard {
                    Text(
                        text = "تشمل النسخة الشاملة: المخزون، المبيعات، السلف، المكافآت، الأرقام البديلة، البادئات، الإعدادات، وسجل العمليات — مع حماية كاملة لملف الترخيص عند الاستعادة.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
                    AlKamelPrimaryButton(
                        text = "إنشاء نسخة احتياطية الآن",
                        icon = AlKamelIcons.Backup,
                        enabled = busyMessage == null,
                        modifier = Modifier.fillMaxWidth(),
                        tag = "backup_create_now_btn",
                        onClick = {
                            busyMessage = "جارٍ إنشاء النسخة الاحتياطية الشاملة…"
                            scope.launch {
                                val name = withContext(Dispatchers.IO) { BackupManager.createBackup(context) }
                                if (name != null) {
                                    val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                                    settings.edit().putString("last_manual_backup", now).commit()
                                }
                                busyMessage = null
                                refreshKey++
                                val toastMsg = if (name != null) {
                                    "تم حفظ النسخة بنجاح: $name"
                                } else {
                                    "فشل إنشاء النسخة: ${settings.getString("last_backup_error", "حدد مجلد النسخ أولاً")}"
                                }
                                Toast.makeText(context, toastMsg, Toast.LENGTH_LONG).show()
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                    AlKamelOutlinedButton(
                        text = "استعادة نسخة احتياطية (ZIP)",
                        icon = AlKamelIcons.Restore,
                        enabled = busyMessage == null,
                        modifier = Modifier.fillMaxWidth(),
                        tag = "backup_restore_zip_btn",
                        onClick = { showRestoreConfirm = true }
                    )
                }
            }

            item { SectionHeader(title = "نسخ روابط الأرقام البديلة (Jaib)") }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
                ) {
                    AlKamelSecondaryButton(
                        text = "نسخ الروابط",
                        icon = AlKamelIcons.AlternateNumbers,
                        enabled = busyMessage == null,
                        modifier = Modifier.weight(1f),
                        tag = "backup_number_map_btn",
                        onClick = {
                            busyMessage = "جارٍ نسخ روابط الأرقام البديلة…"
                            scope.launch {
                                val name = withContext(Dispatchers.IO) { BackupManager.createNumberMapBackup(context) }
                                busyMessage = null
                                refreshKey++
                                Toast.makeText(
                                    context,
                                    if (name != null) "تم حفظ ملف الروابط: $name" else "تعذر حفظ الروابط — حدد مجلد النسخ أولاً",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    )
                    AlKamelOutlinedButton(
                        text = "استعادة الروابط",
                        icon = AlKamelIcons.Restore,
                        enabled = busyMessage == null,
                        modifier = Modifier.weight(1f),
                        tag = "restore_number_map_btn",
                        onClick = { restoreMapLauncher.launch(arrayOf("text/plain", "*/*")) }
                    )
                }
            }

            item { SectionHeader(title = "سجل التواريخ والمسار") }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)) {
                    AlKamelListItem("آخر نسخة ناجحة", ArabicTextFormat.ltr(lastBackup), leadingIcon = AlKamelIcons.Backup, accentColor = ext.success)
                    AlKamelListItem("آخر نسخة تلقائية (كل 12 ساعة)", ArabicTextFormat.ltr(lastAuto), leadingIcon = AlKamelIcons.Refresh, accentColor = ext.info)
                    AlKamelListItem("آخر نسخة يدوية", ArabicTextFormat.ltr(lastManual), leadingIcon = AlKamelIcons.Success, accentColor = MaterialTheme.colorScheme.primary)
                    AlKamelListItem(
                        title = "آخر استعادة ناجحة",
                        subtitle = if (lastRestoreSummary.isNotBlank()) "${ArabicTextFormat.ltr(lastRestore)} • $lastRestoreSummary"
                        else ArabicTextFormat.ltr(lastRestore),
                        leadingIcon = AlKamelIcons.Restore,
                        accentColor = ext.gold
                    )
                    if (lastPath.isNotBlank()) {
                        AlKamelListItem("مسار آخر ملف محفوظ", ArabicTextFormat.ltr(lastPath), leadingIcon = AlKamelIcons.AttachFile)
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
        }
    }

    if (showRestoreConfirm) {
        AlKamelConfirmDialog(
            title = "استعادة نسخة احتياطية",
            message = "سيتم استبدال المخزون الحالي والمبيعات والإعدادات بالبيانات الموجودة في ملف النسخة (مع بقاء ترخيص التطبيق محمياً). هل تريد اختيار ملف النسخة الآن؟",
            confirmLabel = "اختيار ملف ZIP",
            isDestructive = true,
            onConfirm = {
                showRestoreConfirm = false
                restoreZipLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
            },
            onDismiss = { showRestoreConfirm = false }
        )
    }
}
