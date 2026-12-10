package ye.alkamel.cardsender.ui.screens

import android.content.Context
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ye.alkamel.cardsender.BackupManager
import ye.alkamel.cardsender.ContactMap
import ye.alkamel.cardsender.StorageConstants
import ye.alkamel.cardsender.ui.components.AlKamelBottomSheet
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelConfirmDialog
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelIconActionButton
import ye.alkamel.cardsender.ui.components.AlKamelOutlinedButton
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelSearchBar
import ye.alkamel.cardsender.ui.components.AlKamelSecondaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTextField
import ye.alkamel.cardsender.ui.components.AlKamelTopBar
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.components.SimSelectorBar
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

private data class MappedEntry(val alternate: String, val phone: String, val note: String)

@Composable
fun AlternateNumbersScreen(
    onBack: () -> Unit,
    onDataChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    var refreshKey by remember { mutableIntStateOf(0) }
    var selectedSim by rememberSaveable { mutableIntStateOf(1) }
    var query by rememberSaveable { mutableStateOf("") }

    var editingEntry by remember { mutableStateOf<MappedEntry?>(null) }
    var showEditorSheet by remember { mutableStateOf(false) }
    var draftAlt by remember { mutableStateOf("") }
    var draftPhone by remember { mutableStateOf("") }
    var draftNote by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<MappedEntry?>(null) }

    val notesPrefs = remember(selectedSim) {
        context.getSharedPreferences("${StorageConstants.PREF_ALTERNATE_NOTES_PREFIX}$selectedSim", Context.MODE_PRIVATE)
    }

    val entries = remember(selectedSim, refreshKey) {
        ContactMap.all(context, selectedSim).entries
            .map { (alt, phone) ->
                MappedEntry(alt, phone, notesPrefs.getString(alt, "").orEmpty())
            }
            .sortedBy { it.alternate }
    }

    val filtered = remember(entries, query) {
        val q = query.trim()
        if (q.isEmpty()) entries else entries.filter {
            it.alternate.contains(q, true) || it.phone.contains(q, true) || it.note.contains(q, true)
        }
    }

    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val restoreMapLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                BackupManager.restoreNumberMapBackup(context, uri)
            }
            if (ok) {
                refreshKey++
                onDataChanged()
                val totalCount = ContactMap.all(context, 1).size + ContactMap.all(context, 2).size
                Toast.makeText(context, "تمت استعادة روابط الأرقام البديلة بنجاح ($totalCount رابط)", Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(context, "ملف النسخة غير صالح أو تعذر قراءته", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun openAddEditor() {
        editingEntry = null
        draftAlt = ""
        draftPhone = ""
        draftNote = ""
        showEditorSheet = true
    }

    fun openEditEditor(entry: MappedEntry) {
        editingEntry = entry
        draftAlt = entry.alternate
        draftPhone = entry.phone
        draftNote = entry.note
        showEditorSheet = true
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = "ربط الأرقام البديلة (Jaib)",
            subtitle = "تحويل أرقام المحفظة لأرقام العملاء الحقيقية (${ArabicTextFormat.number(entries.size)} رابط)",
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
                SimSelectorBar(selectedSim = selectedSim, onSelect = { selectedSim = it })
            }

            item {
                AlKamelPrimaryButton(
                    text = "إضافة ربط رقم جديد (${ArabicTextFormat.simLabel(selectedSim)})",
                    icon = AlKamelIcons.AddCard,
                    modifier = Modifier.fillMaxWidth(),
                    tag = "alt_add_btn",
                    onClick = ::openAddEditor
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
                ) {
                    AlKamelSecondaryButton(
                        text = "نسخ احتياطي للروابط",
                        icon = AlKamelIcons.Backup,
                        modifier = Modifier.weight(1f),
                        tag = "alt_backup_btn",
                        onClick = {
                            scope.launch {
                                val name = withContext(Dispatchers.IO) { BackupManager.createNumberMapBackup(context) }
                                Toast.makeText(
                                    context,
                                    if (name != null) "تم حفظ نسخة الروابط: $name" else "تعذر حفظ النسخة؛ حدد مجلد النسخ أولاً",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    )
                    AlKamelOutlinedButton(
                        text = "استعادة الروابط",
                        icon = AlKamelIcons.Restore,
                        modifier = Modifier.weight(1f),
                        tag = "alt_restore_btn",
                        onClick = { restoreMapLauncher.launch(arrayOf("text/plain", "*/*")) }
                    )
                }
            }

            item {
                AlKamelSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = "ابحث بالرقم البديل أو رقم العميل أو الاسم/الملاحظة…",
                    tag = "alt_search_bar"
                )
            }

            item {
                SectionHeader(title = "الروابط المسجلة — ${ArabicTextFormat.simLabel(selectedSim)} (${ArabicTextFormat.number(filtered.size)})")
            }

            if (filtered.isEmpty()) {
                item {
                    AlKamelEmptyState(
                        icon = AlKamelIcons.AlternateNumbers,
                        title = "لا توجد أرقام مربوطة",
                        description = "أضف رقم المحفظة البديل مع رقم هاتف العميل ليصل الكرت للرقم الصحيح تلقائياً."
                    )
                }
            } else {
                items(filtered, key = { "${selectedSim}_${it.alternate}" }) { entry ->
                    AlKamelCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${ArabicTextFormat.ltr(entry.alternate)}  ←  ${ArabicTextFormat.ltr(entry.phone)}",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                if (entry.note.isNotBlank()) {
                                    Text(
                                        text = entry.note,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                AlKamelIconActionButton(
                                    icon = AlKamelIcons.Edit,
                                    contentDescription = "تعديل الرابط",
                                    onClick = { openEditEditor(entry) }
                                )
                                AlKamelIconActionButton(
                                    icon = AlKamelIcons.Delete,
                                    contentDescription = "حذف الرابط",
                                    tint = ext.danger,
                                    containerColor = ext.dangerContainer,
                                    onClick = { pendingDelete = entry }
                                )
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
        }
    }

    if (showEditorSheet) {
        AlKamelBottomSheet(
            title = if (editingEntry == null) "إضافة ربط رقم بديل" else "تعديل ربط الرقم",
            subtitle = "الشريحة المحددة: ${ArabicTextFormat.simLabel(selectedSim)}",
            onDismiss = { showEditorSheet = false }
        ) {
            AlKamelTextField(
                value = draftAlt,
                onValueChange = { draftAlt = it.filter(Char::isDigit) },
                label = "الرقم البديل (المعرّف في محفظة جيب)",
                placeholder = "مثال: 123456",
                forceLtrContent = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                tag = "alt_draft_alternate"
            )
            AlKamelTextField(
                value = draftPhone,
                onValueChange = { draftPhone = it.filter(Char::isDigit) },
                label = "رقم هاتف العميل (9 أرقام يبدأ بـ 7)",
                placeholder = "77XXXXXXX",
                forceLtrContent = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                tag = "alt_draft_phone"
            )
            AlKamelTextField(
                value = draftNote,
                onValueChange = { draftNote = it },
                label = "اسم العميل أو ملاحظة (اختياري)",
                placeholder = "مثال: بقالة الأمل",
                tag = "alt_draft_note"
            )
            AlKamelPrimaryButton(
                text = "حفظ الرابط",
                icon = AlKamelIcons.Success,
                modifier = Modifier.fillMaxWidth(),
                tag = "alt_save_btn",
                onClick = {
                    val alt = draftAlt.trim()
                    val phone = draftPhone.trim()
                    if (alt.length < 4 || phone.length < 9) {
                        Toast.makeText(context, "أدخل الرقم البديل ورقم العميل الصحيح (9 أرقام)", Toast.LENGTH_LONG).show()
                        return@AlKamelPrimaryButton
                    }
                    editingEntry?.let { old ->
                        if (old.alternate != alt) {
                            ContactMap.remove(context, old.alternate, selectedSim)
                            notesPrefs.edit().remove(old.alternate).apply()
                        }
                    }
                    ContactMap.setPhone(context, alt, phone, selectedSim)
                    if (draftNote.isNotBlank()) {
                        notesPrefs.edit().putString(alt, draftNote.trim()).apply()
                    } else {
                        notesPrefs.edit().remove(alt).apply()
                    }
                    showEditorSheet = false
                    refreshKey++
                    onDataChanged()
                    Toast.makeText(context, "تم حفظ ربط الرقم بنجاح", Toast.LENGTH_SHORT).show()
                }
            )
        }
    }

    pendingDelete?.let { entry ->
        AlKamelConfirmDialog(
            title = "حذف ربط الرقم البديل",
            message = "هل تريد حذف ربط الرقم ${ArabicTextFormat.ltr(entry.alternate)} (${ArabicTextFormat.ltr(entry.phone)})؟",
            confirmLabel = "حذف",
            isDestructive = true,
            onConfirm = {
                ContactMap.remove(context, entry.alternate, selectedSim)
                notesPrefs.edit().remove(entry.alternate).apply()
                pendingDelete = null
                refreshKey++
                onDataChanged()
                Toast.makeText(context, "تم حذف الرابط", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { pendingDelete = null }
        )
    }
}
