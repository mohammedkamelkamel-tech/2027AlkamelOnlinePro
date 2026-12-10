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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ye.alkamel.cardsender.CardQueueProcessor
import ye.alkamel.cardsender.CardStore
import ye.alkamel.cardsender.SimRouting
import ye.alkamel.cardsender.StorageConstants
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelChoiceChipsRow
import ye.alkamel.cardsender.ui.components.AlKamelConfirmDialog
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelInfoDialog
import ye.alkamel.cardsender.ui.components.AlKamelLoadingIndicator
import ye.alkamel.cardsender.ui.components.AlKamelOutlinedButton
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelSecondaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTextField
import ye.alkamel.cardsender.ui.components.AlKamelTopBar
import ye.alkamel.cardsender.ui.components.KpiStatCard
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.components.SimSelectorBar
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

private data class ImportPreviewSummary(
    val totalLines: Int,
    val uniqueCards: List<String>,
    val duplicateCount: Int,
    val invalidLines: Int
)

@Composable
fun AddCardsScreen(
    onBack: () -> Unit,
    onOpenCategories: () -> Unit,
    onOpenMoveCards: () -> Unit,
    onDataChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ext = AlKamelTheme.colors

    var refreshKey by remember { mutableIntStateOf(0) }
    var selectedSim by rememberSaveable { mutableIntStateOf(1) }
    var selectedCategory by rememberSaveable { mutableIntStateOf(-1) }
    var cardsInput by rememberSaveable { mutableStateOf("") }
    var isImportingFile by remember { mutableStateOf(false) }

    var importPreview by remember { mutableStateOf<ImportPreviewSummary?>(null) }
    var alertDialogState by remember { mutableStateOf<Pair<String, String>?>(null) }

    val categories = remember(selectedSim, refreshKey) { CardStore.categories(context, selectedSim) }
    val activeCategory = remember(categories, selectedCategory) {
        if (selectedCategory in categories) selectedCategory else categories.firstOrNull() ?: -1
    }
    val stockSim1 = remember(refreshKey) { CardStore.categories(context, 1).sumOf { CardStore.count(context, it, 1) } }
    val stockSim2 = remember(refreshKey) { CardStore.categories(context, 2).sumOf { CardStore.count(context, it, 2) } }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        isImportingFile = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val mime = context.contentResolver.getType(uri).orEmpty()
                    val extracted = context.contentResolver.openInputStream(uri)?.use { stream ->
                        if (mime == "application/pdf" || uri.toString().lowercase().endsWith(".pdf")) {
                            PDFBoxResourceLoader.init(context.applicationContext)
                            PDDocument.load(stream).use { PDFTextStripper().getText(it) }
                        } else {
                            stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                        }
                    }.orEmpty()
                    extracted
                }
            }
            isImportingFile = false
            result.onFailure {
                alertDialogState = "تعذر قراءة الملف" to "لم يتم حفظ أي كرت. جرّب ملف TXT أو PDF آخر."
            }.onSuccess { extracted ->
                if (extracted.isBlank()) {
                    alertDialogState = "الملف لا يحتوي على نص مقروء" to "تأكد أن ملف TXT صحيح أو أن ملف PDF يحتوي على نص قابل للاستخراج."
                    return@onSuccess
                }
                val lines = extracted.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
                val cardNumberPattern = Regex("(?<!\\d)\\d(?:[ \t-]?\\d){7,19}(?!\\d)")
                val numeric = lines.flatMap { line ->
                    cardNumberPattern.findAll(line).map { m ->
                        m.value.replace(" ", "").replace("\t", "").replace("-", "")
                    }.toList()
                }
                val unique = numeric.distinct()
                val duplicates = numeric.size - unique.size
                val invalid = lines.count { line -> cardNumberPattern.find(line) == null }
                importPreview = ImportPreviewSummary(lines.size, unique, duplicates, invalid)
            }
        }
    }

    fun validateAndSave() {
        if (activeCategory <= 0) {
            Toast.makeText(context, "اختر فئة صالحة أولاً", Toast.LENGTH_SHORT).show()
            return
        }
        val pastedCards = cardsInput.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (pastedCards.isEmpty()) {
            Toast.makeText(context, "أدخل أرقام الكروت أو أرفق ملفاً أولاً", Toast.LENGTH_SHORT).show()
            return
        }

        val prefName = if (selectedSim == 2) {
            StorageConstants.PREF_CATEGORY_PREFIXES_SIM2
        } else {
            StorageConstants.PREF_CATEGORY_PREFIXES_SIM1
        }
        val prefixPrefs = context.getSharedPreferences(prefName, Context.MODE_PRIVATE)
        val configuredPrefixes = categories.mapNotNull { cat ->
            val p = prefixPrefs.getString(cat.toString(), "")?.trim().orEmpty()
            if (p.isEmpty()) null else cat to p
        }

        // Longest matching prefix owns the card (preserves v1.21.0 protection)
        val wrongOwner = pastedCards.firstNotNullOfOrNull { cardNumber ->
            configuredPrefixes
                .filter { (_, prefix) -> cardNumber.startsWith(prefix) }
                .maxByOrNull { (_, prefix) -> prefix.length }
                ?.takeIf { (ownerCategory, _) -> ownerCategory != activeCategory }
                ?.let { owner -> Triple(cardNumber, owner.first, owner.second) }
        }
        if (wrongOwner != null) {
            alertDialogState = "بادئة الكروت تخص فئة أخرى" to
                "لم تتم إضافة أي كرت. الرقم ${ArabicTextFormat.ltr(wrongOwner.first)} يبدأ بالبادئة ${ArabicTextFormat.ltr(wrongOwner.third)} المخصصة لفئة ${ArabicTextFormat.riyal(wrongOwner.second)} وليست فئة ${ArabicTextFormat.riyal(activeCategory)}."
            return
        }

        val expectedPrefix = prefixPrefs.getString(activeCategory.toString(), "")?.trim().orEmpty()
        if (expectedPrefix.isNotEmpty()) {
            val invalid = pastedCards.firstOrNull { !it.startsWith(expectedPrefix) }
            if (invalid != null) {
                alertDialogState = "بادئة غير مطابقة للفئة" to
                    "لم تتم إضافة أي كرت. فئة ${ArabicTextFormat.riyal(activeCategory)} يجب أن تبدأ بالبادئة ${ArabicTextFormat.ltr(expectedPrefix)}، لكن الرقم ${ArabicTextFormat.ltr(invalid)} لا يطابقها."
                return
            }
        }

        val added = CardStore.addCards(context, activeCategory, cardsInput, selectedSim)
        if (added > 0) {
            cardsInput = ""
            refreshKey++
            CardQueueProcessor.process(context)
            onDataChanged()
            Toast.makeText(
                context,
                "تم حفظ $added كرت في ${SimRouting.label(selectedSim)} لفئة $activeCategory ريال",
                Toast.LENGTH_LONG
            ).show()
        } else {
            Toast.makeText(
                context,
                "لم تُضف كروت جديدة (تحقق من صحة الأرقام أو عدم تكرارها مسبقاً)",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = "إضافة الكروت للمخزون",
            subtitle = "استيراد PDF / TXT أو لصق مباشر مع حماية التكرار والبادئة",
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
                ) {
                    KpiStatCard(
                        title = ArabicTextFormat.simLabel(1),
                        value = ArabicTextFormat.number(stockSim1),
                        subtitle = "كرت متاح",
                        icon = AlKamelIcons.SimCard,
                        accentColor = ext.sim1,
                        modifier = Modifier.weight(1f)
                    )
                    KpiStatCard(
                        title = ArabicTextFormat.simLabel(2),
                        value = ArabicTextFormat.number(stockSim2),
                        subtitle = "كرت متاح",
                        icon = AlKamelIcons.SimCard,
                        accentColor = ext.sim2,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                SimSelectorBar(selectedSim = selectedSim, onSelect = { selectedSim = it })
            }

            if (categories.isEmpty()) {
                item {
                    AlKamelEmptyState(
                        icon = AlKamelIcons.Categories,
                        title = "لا توجد فئات للكروت بعد",
                        description = "أنشئ فئة أولاً ثم ارجع لإضافة أرقام الكروت.",
                        actionLabel = "إدارة الفئات",
                        onAction = onOpenCategories
                    )
                }
            } else {
                item {
                    SectionHeader(title = "اختر الفئة المستهدفة")
                    AlKamelChoiceChipsRow(
                        items = categories.map { amount ->
                            amount to "${ArabicTextFormat.number(amount)} ريال (${ArabicTextFormat.number(CardStore.count(context, amount, selectedSim))})"
                        },
                        selected = activeCategory,
                        onSelect = { selectedCategory = it }
                    )
                }

                if (isImportingFile) {
                    item { AlKamelLoadingIndicator(message = "جارٍ استخراج الأرقام من الملف…") }
                }

                item {
                    AlKamelCard {
                        Text("أرقام الكروت (رقم واحد في كل سطر)", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                        AlKamelTextField(
                            value = cardsInput,
                            onValueChange = { cardsInput = it },
                            label = "الصق أرقام الكروت هنا",
                            placeholder = "18466933\n10356433",
                            singleLine = false,
                            minLines = 6,
                            maxLines = 12,
                            forceLtrContent = true,
                            tag = "add_cards_multiline_input"
                        )
                        Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
                        AlKamelSecondaryButton(
                            text = "إرفاق ملف كروت (PDF / TXT)",
                            icon = AlKamelIcons.AttachFile,
                            modifier = Modifier.fillMaxWidth(),
                            tag = "add_cards_import_file_btn",
                            onClick = {
                                filePickerLauncher.launch(
                                    arrayOf("text/plain", "application/pdf", "application/octet-stream")
                                )
                            }
                        )
                        Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                        AlKamelPrimaryButton(
                            text = "حفظ الكروت في فئة ${ArabicTextFormat.riyal(activeCategory)}",
                            icon = AlKamelIcons.AddCard,
                            modifier = Modifier.fillMaxWidth(),
                            tag = "add_cards_save_btn",
                            onClick = ::validateAndSave
                        )
                    }
                }

                item {
                    AlKamelOutlinedButton(
                        text = "تصحيح الفئة أو نقل الكروت بين الشرائح",
                        icon = AlKamelIcons.MoveCards,
                        modifier = Modifier.fillMaxWidth(),
                        tag = "add_cards_open_move_btn",
                        onClick = onOpenMoveCards
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
        }
    }

    importPreview?.let { summary ->
        val details = buildString {
            appendLine("الفئة المستهدفة: ${ArabicTextFormat.riyal(activeCategory)} (${ArabicTextFormat.simLabel(selectedSim)})")
            appendLine("إجمالي الأسطر: ${summary.totalLines}")
            appendLine("أرقام صحيحة وفريدة: ${summary.uniqueCards.size}")
            appendLine("مكررة داخل الملف: ${summary.duplicateCount}")
            appendLine("أسطر غير صالحة: ${summary.invalidLines}")
            append("\nسيتم تجهيز الأرقام في الخانة؛ اضغط «حفظ الكروت» لإتمام الإضافة مع تطبيق حماية البادئة ومنع التكرار.")
        }
        AlKamelConfirmDialog(
            title = "مراجعة ملف الكروت المستخرج",
            message = details,
            confirmLabel = "تجهيز الأرقام",
            onConfirm = {
                cardsInput = summary.uniqueCards.joinToString("\n")
                importPreview = null
                Toast.makeText(context, "تم تجهيز ${summary.uniqueCards.size} كرت — راجعها ثم اضغط حفظ", Toast.LENGTH_LONG).show()
            },
            onDismiss = { importPreview = null }
        )
    }

    alertDialogState?.let { (title, message) ->
        AlKamelInfoDialog(
            title = title,
            message = message,
            icon = AlKamelIcons.Warning,
            onDismiss = { alertDialogState = null }
        )
    }
}
