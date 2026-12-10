package ye.alkamel.cardsender

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.util.Base64
import android.util.Xml
import androidx.documentfile.provider.DocumentFile
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object BackupManager {

    private const val LEGACY_SMS_ARCHIVE_DB = "alkamel_sms_archive_v121.db"
    private const val LEGACY_SMS_ARCHIVE_BACKUP_DIR = "sms-archive-backups"

    private val legacyToNewFiles: Map<String, String> = mapOf(
        "cards" to StorageConstants.CARDS_ROOT_DIR,
        "operations.log" to StorageConstants.OPERATIONS_LOG_FILE,
        "pending_sales.queue" to StorageConstants.PENDING_QUEUE_FILE,
        "loans_v121.csv" to StorageConstants.LOANS_LEDGER_FILE
    )

    private val nativeManagedFiles: Set<String> = setOf(
        StorageConstants.CARDS_ROOT_DIR,
        StorageConstants.OPERATIONS_LOG_FILE,
        StorageConstants.PENDING_QUEUE_FILE,
        StorageConstants.LOANS_LEDGER_FILE,
        StorageConstants.CREDITS_LEDGER_FILE,
        StorageConstants.CONTEST_DATA_FILE
    )

    private val legacyToNewPrefs: Map<String, String> = mapOf(
        "card_categories" to StorageConstants.PREF_CARD_CATEGORIES,
        "card_allocations_ledger" to StorageConstants.PREF_ALLOCATIONS_LEDGER,
        "confirmed_sale_counts" to StorageConstants.PREF_CONFIRMED_SALE_COUNTS,
        "processed_sms" to StorageConstants.PREF_PROCESSED_SMS,
        "service_control" to StorageConstants.PREF_SERVICE_CONTROL,
        "message_settings" to StorageConstants.PREF_MESSAGE_SETTINGS,
        "alternate_numbers" to StorageConstants.PREF_ALTERNATE_NUMBERS,
        "alternate_numbers_notes_sim1" to "${StorageConstants.PREF_ALTERNATE_NOTES_PREFIX}1",
        "alternate_numbers_notes_sim2" to "${StorageConstants.PREF_ALTERNATE_NOTES_PREFIX}2",
        "stock_alert_settings" to StorageConstants.PREF_STOCK_ALERTS,
        "card_category_prefixes_sim1" to StorageConstants.PREF_CATEGORY_PREFIXES_SIM1,
        "card_category_prefixes_sim2" to StorageConstants.PREF_CATEGORY_PREFIXES_SIM2,
        "card_category_prefixes" to StorageConstants.PREF_CATEGORY_PREFIXES_SIM1,
        "salfni_service_settings" to StorageConstants.PREF_SALFNI_SETTINGS,
        "collect_win_service" to StorageConstants.PREF_COLLECT_WIN,
        "unavailable_card_service" to StorageConstants.PREF_UNAVAILABLE_CARD,
        "custom_wallet_sms" to StorageConstants.PREF_CUSTOM_WALLET_SMS,
        "settings" to StorageConstants.PREF_SETTINGS,
        "sms_sent_parts" to StorageConstants.PREF_SMS_SENT_PARTS,
        "reward_sms_parts" to StorageConstants.PREF_REWARD_SMS_PARTS,
        "unavailable_sms_parts" to StorageConstants.PREF_UNAVAILABLE_SMS_PARTS,
        "sms_archive_sync_v121" to StorageConstants.PREF_SMS_ARCHIVE_SYNC,
        "sms_archive_status_v121" to StorageConstants.PREF_SMS_ARCHIVE_STATUS,
        "background_notice" to StorageConstants.PREF_BACKGROUND_NOTICE
    )

    /** All operational SharedPreferences owned by «الكامل-مبيعات» (excluding local device-bound license). */
    private val nativeOperationalPrefs: Set<String> = setOf(
        StorageConstants.PREF_CARD_CATEGORIES,
        StorageConstants.PREF_ALLOCATIONS_LEDGER,
        StorageConstants.PREF_CONFIRMED_SALE_COUNTS,
        StorageConstants.PREF_PROCESSED_SMS,
        StorageConstants.PREF_SERVICE_CONTROL,
        StorageConstants.PREF_MESSAGE_SETTINGS,
        StorageConstants.PREF_ALTERNATE_NUMBERS,
        "${StorageConstants.PREF_ALTERNATE_NOTES_PREFIX}1",
        "${StorageConstants.PREF_ALTERNATE_NOTES_PREFIX}2",
        StorageConstants.PREF_STOCK_ALERTS,
        StorageConstants.PREF_CATEGORY_PREFIXES_SIM1,
        StorageConstants.PREF_CATEGORY_PREFIXES_SIM2,
        StorageConstants.PREF_SALFNI_SETTINGS,
        StorageConstants.PREF_COLLECT_WIN,
        StorageConstants.PREF_UNAVAILABLE_CARD,
        StorageConstants.PREF_CUSTOM_WALLET_SMS,
        StorageConstants.PREF_SETTINGS,
        StorageConstants.PREF_SMS_SENT_PARTS,
        StorageConstants.PREF_REWARD_SMS_PARTS,
        StorageConstants.PREF_UNAVAILABLE_SMS_PARTS,
        StorageConstants.PREF_WALLET_SMS_PARTS,
        StorageConstants.PREF_CONTEST_SMS_PARTS,
        StorageConstants.PREF_WALLET_CARD_LOCKS,
        StorageConstants.PREF_SMS_ARCHIVE_SYNC,
        StorageConstants.PREF_SMS_ARCHIVE_STATUS,
        StorageConstants.PREF_BACKGROUND_NOTICE
    )

    /**
     * ينشئ نسخة احتياطية كاملة داخل المجلد المحدد ويتحقق من قابليتها للقراءة قبل الاعتماد.
     */
    fun createBackup(context: Context): String? {
        val prefs = context.getSharedPreferences(StorageConstants.PREF_SETTINGS, Context.MODE_PRIVATE)
        return try {
            val name = StorageConstants.FULL_BACKUP_PREFIX +
                SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date()) + ".zip"
            val selectedTree = prefs.getString("backup_tree_uri", null)
                ?: throw IllegalStateException("حدد مجلد النسخ الاحتياطية أولًا: الكامل اونلاين برو/نسخ-احتياطية")
            if (selectedTree.isBlank()) {
                throw IllegalStateException("حدد مجلد النسخ الاحتياطية أولًا: الكامل اونلاين برو/نسخ-احتياطية")
            }
            val treeUri = Uri.parse(selectedTree)
            val tree = DocumentFile.fromTreeUri(context, treeUri)
                ?: throw IllegalStateException("مسار النسخ الاحتياطي غير متاح؛ أعد تحديد المجلد")
            if (!tree.canWrite()) {
                throw IllegalStateException("لا توجد صلاحية للكتابة في المجلد المحدد؛ أعد تحديد مسار النسخ الاحتياطي")
            }
            val file = tree.createFile("application/zip", name)
                ?: throw IllegalStateException("تعذر إنشاء ملف داخل المجلد المحدد")
            val savedLocation = tree.name ?: selectedTree
            try {
                val output = context.contentResolver.openOutputStream(file.uri, "w")
                    ?: throw IllegalStateException("تعذر فتح ملف النسخة للكتابة")
                output.use { stream ->
                    ZipOutputStream(BufferedOutputStream(stream)).use { zip -> writeZip(context, zip) }
                }
                if (file.length() <= 0L) throw IllegalStateException("تم إنشاء ملف النسخة لكنه فارغ")
                val hasEntries = context.contentResolver.openInputStream(file.uri)?.use { input ->
                    ZipInputStream(BufferedInputStream(input)).use { zip ->
                        var entryCount = 0
                        var entry = zip.nextEntry
                        val buf = ByteArray(8192)
                        while (entry != null) {
                            while (zip.read(buf) != -1) { /* verify stream readability */ }
                            entryCount++
                            zip.closeEntry()
                            entry = zip.nextEntry
                        }
                        entryCount > 0
                    }
                } ?: false
                if (!hasEntries) throw IllegalStateException("فشل التحقق من ملف النسخة الاحتياطية")
            } catch (e: Exception) {
                file.delete()
                throw e
            }

            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            prefs.edit()
                .putString("last_backup", stamp)
                .putString("last_backup_path", savedLocation)
                .remove("last_backup_error")
                .commit()
            name
        } catch (e: Exception) {
            prefs.edit().putString("last_backup_error", e.localizedMessage ?: e.javaClass.simpleName).commit()
            null
        }
    }

    /** Creates a verified standalone backup ZIP directly into a target File (used by tests & internal tools). */
    internal fun createBackupToFile(context: Context, destination: File): File {
        destination.parentFile?.mkdirs()
        ZipOutputStream(BufferedOutputStream(destination.outputStream())).use { zip ->
            writeZip(context, zip)
        }
        return destination
    }

    fun createNumberMapBackup(context: Context): String? {
        val prefs = context.getSharedPreferences(StorageConstants.PREF_SETTINGS, Context.MODE_PRIVATE)
        return try {
            val selectedTree = prefs.getString("backup_tree_uri", null)
                ?: throw IllegalStateException("حدد مسار النسخ الاحتياطية أولاً")
            val tree = DocumentFile.fromTreeUri(context, Uri.parse(selectedTree))
                ?: throw IllegalStateException("مسار النسخ الاحتياطية غير متاح")
            if (!tree.canWrite()) throw IllegalStateException("لا توجد صلاحية للكتابة في مسار النسخ الاحتياطية")
            val fileName = StorageConstants.NUMBER_MAP_BACKUP_FILE
            val file = tree.findFile(fileName)
                ?: tree.createFile("text/plain", fileName)
                ?: throw IllegalStateException("تعذر إنشاء ملف نسخة ربط الأرقام")
            val sim1Mappings = ContactMap.all(context, 1)
            val sim2Mappings = ContactMap.all(context, 2)
            val text = buildString {
                if (sim2Mappings.isEmpty()) {
                    append("NUMBER_JAIB_BACKUP_V1\n")
                    sim1Mappings.forEach { (alternate, phone) ->
                        append(Base64.encodeToString(alternate.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                        append("|")
                        append(Base64.encodeToString(phone.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                        append("\n")
                    }
                } else {
                    append("NUMBER_JAIB_BACKUP_V2\n")
                    sim1Mappings.forEach { (alternate, phone) ->
                        append("1|")
                        append(Base64.encodeToString(alternate.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                        append("|")
                        append(Base64.encodeToString(phone.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                        append("\n")
                    }
                    sim2Mappings.forEach { (alternate, phone) ->
                        append("2|")
                        append(Base64.encodeToString(alternate.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                        append("|")
                        append(Base64.encodeToString(phone.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                        append("\n")
                    }
                }
            }
            context.contentResolver.openOutputStream(file.uri, "w")?.use {
                it.write(text.toByteArray(Charsets.UTF_8))
            } ?: throw IllegalStateException("تعذر فتح ملف النسخة")
            fileName
        } catch (e: Exception) {
            prefs.edit().putString("last_number_map_backup_error", e.localizedMessage ?: e.javaClass.simpleName).commit()
            null
        }
    }

    fun restoreNumberMapBackup(context: Context, uri: Uri): Boolean {
        return try {
            val sim1Mappings = mutableMapOf<String, String>()
            val sim2Mappings = mutableMapOf<String, String>()
            var isV2 = false
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                val header = reader.readLine()?.trim()
                when (header) {
                    "NUMBER_JAIB_BACKUP_V1" -> {
                        reader.forEachLine { line ->
                            if (line.isBlank()) return@forEachLine
                            val parts = line.split("|", limit = 2)
                            if (parts.size != 2) throw IllegalArgumentException("ملف ربط الأرقام غير صالح")
                            val alternate = String(Base64.decode(parts[0], Base64.DEFAULT), Charsets.UTF_8).trim()
                            val phone = String(Base64.decode(parts[1], Base64.DEFAULT), Charsets.UTF_8).trim()
                            if (alternate.isBlank() || phone.isBlank()) throw IllegalArgumentException("بيانات ربط غير صالحة")
                            sim1Mappings[alternate] = phone
                        }
                    }
                    "NUMBER_JAIB_BACKUP_V2" -> {
                        isV2 = true
                        reader.forEachLine { line ->
                            if (line.isBlank()) return@forEachLine
                            val parts = line.split("|", limit = 3)
                            if (parts.size != 3) throw IllegalArgumentException("ملف ربط الأرقام غير صالح")
                            val sim = if (parts[0].trim() == "2") 2 else 1
                            val alternate = String(Base64.decode(parts[1], Base64.DEFAULT), Charsets.UTF_8).trim()
                            val phone = String(Base64.decode(parts[2], Base64.DEFAULT), Charsets.UTF_8).trim()
                            if (alternate.isBlank() || phone.isBlank()) throw IllegalArgumentException("بيانات ربط غير صالحة")
                            if (sim == 2) sim2Mappings[alternate] = phone else sim1Mappings[alternate] = phone
                        }
                    }
                    else -> return false
                }
            } ?: return false

            val shared = context.getSharedPreferences(StorageConstants.PREF_ALTERNATE_NUMBERS, Context.MODE_PRIVATE)
            val editor = shared.edit()
            if (isV2) {
                shared.all.keys.filter { it.startsWith("map_") }.forEach { editor.remove(it) }
                sim1Mappings.forEach { (alternate, phone) -> editor.putString("map_sim1_$alternate", phone) }
                sim2Mappings.forEach { (alternate, phone) -> editor.putString("map_sim2_$alternate", phone) }
            } else {
                // V1 contains SIM1 mappings only; preserve existing SIM2 mappings cleanly.
                shared.all.keys.filter { it.startsWith("map_") && !it.startsWith("map_sim2_") }.forEach { editor.remove(it) }
                sim1Mappings.forEach { (alternate, phone) -> editor.putString("map_sim1_$alternate", phone) }
            }
            editor.commit()
        } catch (_: Exception) {
            false
        }
    }

    private fun resolverInsert(context: Context, collection: Uri, values: ContentValues): Uri? =
        context.contentResolver.insert(collection, values)

    /**
     * يستعيد النسخة الاحتياطية فعلياً (سواء أُنشئت من تطبيق الكامل-مبيعات أو من النسخة السابقة v1.21.0)
     * مع تحويل المسارات وملفات SharedPreferences وقاعدة بيانات الأرشيف تلقائياً إلى المخازن المستقلة،
     * ثم يتحقق فعلياً من وجود البيانات المستعادة في التخزين الحي قبل إرجاع نتيجة النجاح.
     */
    fun restoreBackup(context: Context, uri: Uri): Result {
        val tempRoot = File(context.cacheDir, "restore_" + System.currentTimeMillis())
        return try {
            tempRoot.deleteRecursively()
            tempRoot.mkdirs()
            val tempCards = File(tempRoot, "cards").apply { mkdirs() }
            var hasCardFile = false
            var hasSales = false
            var hasOperations = false
            var hasAppSettings = false
            var hasAppData = false
            val thresholdsSim1 = mutableMapOf<Int, Int>()
            val thresholdsSim2 = mutableMapOf<Int, Int>()
            val alternateMappingsSim1 = mutableMapOf<String, String>()
            val alternateMappingsSim2 = mutableMapOf<String, String>()
            var messageTemplateSim1: String? = null
            var messageTemplateSim2: String? = null

            context.contentResolver.openInputStream(uri)?.use { input ->
                ZipInputStream(BufferedInputStream(input)).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        if (entry.isDirectory) {
                            zip.closeEntry()
                            entry = zip.nextEntry
                            continue
                        }

                        val name = entry.name.replace('\\', '/')
                        if (name.contains("..") || name.startsWith("/") || name.contains(":")) {
                            throw IllegalArgumentException("ملف النسخة الاحتياطية غير صالح")
                        }

                        when {
                            name.startsWith("appdata/") -> {
                                val relative = name.removePrefix("appdata/")
                                val base = File(tempRoot, "appdata").canonicalFile
                                val target = File(base, relative).canonicalFile
                                if (!target.path.startsWith(base.path + File.separator)) {
                                    throw IllegalArgumentException("مسار بيانات غير صالح داخل النسخة الاحتياطية")
                                }
                                target.parentFile?.mkdirs()
                                BufferedOutputStream(target.outputStream()).use { zip.copyTo(it) }
                                hasAppData = true
                            }
                            name.startsWith("cards/") && (name.endsWith(".txt") || name.endsWith(".csv")) -> {
                                val relative = name.removePrefix("cards/")
                                val parts = relative.split("/")
                                val sim = if (parts.size >= 2 && (parts[0] == "sim1" || parts[0] == "sim2")) parts[0] else "sim1"
                                val fileName = if (parts.size >= 2) parts.last() else parts[0]
                                val targetDir = File(tempCards, sim).apply { mkdirs() }
                                if (fileName.endsWith(".txt")) {
                                    val amount = fileName.removeSuffix(".txt").toIntOrNull()
                                        ?: throw IllegalArgumentException("فئة كرت غير صالحة")
                                    if (amount <= 0) throw IllegalArgumentException("فئة كرت غير صالحة")
                                    val out = File(targetDir, "$amount.txt")
                                    BufferedOutputStream(out.outputStream()).use { zip.copyTo(it) }
                                    hasCardFile = true
                                } else {
                                    val out = File(targetDir, "sales.csv")
                                    BufferedOutputStream(out.outputStream()).use { zip.copyTo(it) }
                                    hasSales = true
                                }
                            }
                            name == "sales.csv" -> {
                                val out = File(tempCards, "sim1/sales.csv")
                                out.parentFile?.mkdirs()
                                BufferedOutputStream(out.outputStream()).use { zip.copyTo(it) }
                                hasSales = true
                            }
                            name == "operations.log" || name == StorageConstants.OPERATIONS_LOG_FILE -> {
                                val out = File(tempRoot, "operations.log")
                                BufferedOutputStream(out.outputStream()).use { zip.copyTo(it) }
                                hasOperations = true
                            }
                            name == "app_settings.txt" -> {
                                val text = zip.readBytes().toString(Charsets.UTF_8)
                                text.lineSequence().forEach { line ->
                                    when {
                                        line.startsWith("template_b64=") -> {
                                            runCatching {
                                                messageTemplateSim1 = String(
                                                    Base64.decode(line.removePrefix("template_b64="), Base64.DEFAULT),
                                                    Charsets.UTF_8
                                                )
                                            }
                                        }
                                        line.startsWith("template_sim2_b64=") -> {
                                            runCatching {
                                                messageTemplateSim2 = String(
                                                    Base64.decode(line.removePrefix("template_sim2_b64="), Base64.DEFAULT),
                                                    Charsets.UTF_8
                                                )
                                            }
                                        }
                                        line.startsWith("map_b64=") -> {
                                            val parts = line.removePrefix("map_b64=").split("|", limit = 2)
                                            if (parts.size == 2) {
                                                runCatching {
                                                    val a = String(Base64.decode(parts[0], Base64.DEFAULT), Charsets.UTF_8)
                                                    val p = String(Base64.decode(parts[1], Base64.DEFAULT), Charsets.UTF_8)
                                                    if (a.isNotBlank() && p.isNotBlank()) alternateMappingsSim1[a] = p
                                                }
                                            }
                                        }
                                        line.startsWith("map_sim2_b64=") -> {
                                            val parts = line.removePrefix("map_sim2_b64=").split("|", limit = 2)
                                            if (parts.size == 2) {
                                                runCatching {
                                                    val a = String(Base64.decode(parts[0], Base64.DEFAULT), Charsets.UTF_8)
                                                    val p = String(Base64.decode(parts[1], Base64.DEFAULT), Charsets.UTF_8)
                                                    if (a.isNotBlank() && p.isNotBlank()) alternateMappingsSim2[a] = p
                                                }
                                            }
                                        }
                                    }
                                }
                                hasAppSettings = true
                            }
                            name == "settings.txt" -> {
                                val text = zip.readBytes().toString(Charsets.UTF_8)
                                text.lineSequence().forEach { line ->
                                    val prefixSim2 = "stock_alert_threshold_sim2_"
                                    val prefixSim1 = "stock_alert_threshold_"
                                    when {
                                        line.startsWith(prefixSim2) -> {
                                            val p = line.substring(prefixSim2.length).split("=", limit = 2)
                                            val amount = p.getOrNull(0)?.toIntOrNull()
                                            val value = p.getOrNull(1)?.toIntOrNull()
                                            if (amount != null && value != null && amount > 0 && value >= 0) {
                                                thresholdsSim2[amount] = value
                                            }
                                        }
                                        line.startsWith(prefixSim1) -> {
                                            val p = line.substring(prefixSim1.length).split("=", limit = 2)
                                            val amount = p.getOrNull(0)?.toIntOrNull()
                                            val value = p.getOrNull(1)?.toIntOrNull()
                                            if (amount != null && value != null && amount > 0 && value >= 0) {
                                                thresholdsSim1[amount] = value
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                }
            } ?: throw IllegalArgumentException("تعذر قراءة ملف النسخة الاحتياطية")

            val tempAppData = File(tempRoot, "appdata")
            val appDataHasRecognizablePayload = hasRecognizableAppData(tempAppData)

            if (!hasCardFile && !hasSales && !hasOperations && !hasAppSettings && !appDataHasRecognizablePayload) {
                throw IllegalArgumentException("ملف النسخة الاحتياطية لا يحتوي على بيانات صالحة لتطبيق الكامل")
            }

            // Compute expected card & sales counts from extracted ZIP BEFORE touching live storage.
            val expectedCardsInZip = countCardsInExtractedBackup(tempCards, tempAppData)
            val expectedSalesInZip = countSalesInExtractedBackup(tempCards, tempAppData)

            // Step 1: Restore complete appdata FIRST (with full legacy v1.21.0 -> AlKamel-Sales mapping).
            // Never overwrite restored files afterwards!
            val appDataReport = restoreCompleteAppData(context, tempAppData)

            // Step 2: Apply top-level cards / sales / operations if appdata/files did not restore them.
            val liveCards = File(context.filesDir, StorageConstants.CARDS_ROOT_DIR).apply { mkdirs() }
            if (!appDataReport.restoredCardsDir && (hasCardFile || hasSales)) {
                liveCards.listFiles()?.forEach { it.deleteRecursively() }
                tempCards.listFiles()?.filter { it.isDirectory }?.forEach { source ->
                    source.copyRecursively(File(liveCards, source.name), overwrite = true)
                }
            }
            if (hasSales && !appDataReport.restoredCardsDir) {
                for (sim in listOf("sim1", "sim2")) {
                    val source = File(tempCards, "$sim/sales.csv")
                    if (source.exists()) {
                        val dest = File(liveCards, "$sim/sales.csv")
                        dest.parentFile?.mkdirs()
                        source.copyTo(dest, overwrite = true)
                    }
                }
            }
            if (hasOperations && !appDataReport.restoredOperationsFile) {
                val opSource = File(tempRoot, "operations.log")
                if (opSource.exists()) {
                    opSource.copyTo(OperationLog.backupFile(context), overwrite = true)
                }
            }

            // Normalize any stray top-level <amount>.txt directly under liveCards into liveCards/sim1/
            normalizeLegacyCardLayout(liveCards)

            // Step 3: Synchronize per-SIM categories (SIM1 & SIM2) from actual restored card files + prefs.
            synchronizeCategoriesAfterRestore(
                context = context,
                liveCards = liveCards,
                prefsWereRestored = StorageConstants.PREF_CARD_CATEGORIES in appDataReport.restoredPrefTargets
            )

            // Step 4: Apply top-level settings fallbacks when not already restored from appdata/shared_prefs.
            if (hasAppSettings) {
                if (StorageConstants.PREF_MESSAGE_SETTINGS !in appDataReport.restoredPrefTargets) {
                    val msgEditor = context.getSharedPreferences(StorageConstants.PREF_MESSAGE_SETTINGS, Context.MODE_PRIVATE).edit()
                    var changed = false
                    if (!messageTemplateSim1.isNullOrBlank()) {
                        msgEditor.putString("template", messageTemplateSim1)
                        msgEditor.putString("template_sim1", messageTemplateSim1)
                        changed = true
                    }
                    if (!messageTemplateSim2.isNullOrBlank()) {
                        msgEditor.putString("template_sim2", messageTemplateSim2)
                        changed = true
                    }
                    if (changed) msgEditor.commit()
                }
                if (StorageConstants.PREF_ALTERNATE_NUMBERS !in appDataReport.restoredPrefTargets &&
                    (alternateMappingsSim1.isNotEmpty() || alternateMappingsSim2.isNotEmpty())
                ) {
                    val contactPrefs = context.getSharedPreferences(StorageConstants.PREF_ALTERNATE_NUMBERS, Context.MODE_PRIVATE)
                    val editor = contactPrefs.edit()
                    contactPrefs.all.keys.filter { it.startsWith("map_") }.forEach { editor.remove(it) }
                    alternateMappingsSim1.forEach { (alt, phone) -> editor.putString("map_sim1_${alt.trim()}", phone.trim()) }
                    alternateMappingsSim2.forEach { (alt, phone) -> editor.putString("map_sim2_${alt.trim()}", phone.trim()) }
                    editor.commit()
                }
            }

            if (StorageConstants.PREF_STOCK_ALERTS !in appDataReport.restoredPrefTargets &&
                (thresholdsSim1.isNotEmpty() || thresholdsSim2.isNotEmpty())
            ) {
                val stockEditor = context.getSharedPreferences(StorageConstants.PREF_STOCK_ALERTS, Context.MODE_PRIVATE).edit()
                thresholdsSim1.forEach { (amount, threshold) ->
                    stockEditor.putInt("threshold_sim1_$amount", threshold.coerceIn(0, 9999))
                }
                thresholdsSim2.forEach { (amount, threshold) ->
                    stockEditor.putInt("threshold_sim2_$amount", threshold.coerceIn(0, 9999))
                }
                stockEditor.commit()
            }

            CardStore.initializeFiles(context)
            LoanManager.notifyExternalChange()
            SubscriberCreditManager.notifyExternalChange()
            SalafniMessageTemplates.notifyExternalChange()
            ContestManager.notifyExternalChange()
            runCatching { ContestManager.scheduleBackgroundSettlement(context) }

            // Step 5: Live post-restore verification — read back directly from live app storage!
            val liveSim1Cats = CardStore.categories(context, 1)
            val liveSim2Cats = CardStore.categories(context, 2)
            val liveCategoriesCount = (liveSim1Cats + liveSim2Cats).distinct().size
            val liveCardsCount = liveSim1Cats.sumOf { CardStore.count(context, it, 1) } +
                liveSim2Cats.sumOf { CardStore.count(context, it, 2) }
            val liveSalesCount = CardStore.salesCount(context)
            val liveContactsCount = ContactMap.all(context, 1).size + ContactMap.all(context, 2).size
            val liveLoansCount = LoanManager.records(context).size
            val liveOperationsCount = OperationLog.recent(context, limit = 1000).size
            val liveContestsCount = ContestManager.questions(context).size

            if (expectedCardsInZip > 0 && liveCardsCount == 0) {
                throw IllegalStateException("فشل التحقق بعد الاستعادة: لم يتم استرجاع الكروت ($expectedCardsInZip) إلى المخزون الفعلي")
            }
            if (expectedSalesInZip > 0 && liveSalesCount == 0) {
                throw IllegalStateException("فشل التحقق بعد الاستعادة: لم يتم استرجاع سجل المبيعات ($expectedSalesInZip) إلى التخزين الفعلي")
            }
            if (liveCategoriesCount == 0 && liveCardsCount == 0 && liveSalesCount == 0 &&
                liveContactsCount == 0 && liveLoansCount == 0 && liveOperationsCount == 0 &&
                liveContestsCount == 0 &&
                appDataReport.restoredPrefTargets.isEmpty() && !appDataReport.restoredSmsArchiveDb
            ) {
                throw IllegalStateException("لم يتم العثور على أي بيانات فعلية قابلة للاستعادة داخل الملف")
            }

            val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            val summaryText = buildString {
                append("$liveCategoriesCount فئة • $liveCardsCount كرت • $liveSalesCount مبيعة")
                if (liveContactsCount > 0) append(" • $liveContactsCount رقم بديل")
                if (liveLoansCount > 0) append(" • $liveLoansCount سلفة")
                if (liveContestsCount > 0) append(" • $liveContestsCount مسابقة")
                if (appDataReport.migratedFromLegacy) append(" (ترحيل تلقائي من نسخة سابقة)")
            }
            context.getSharedPreferences(StorageConstants.PREF_SETTINGS, Context.MODE_PRIVATE).edit()
                .putString("last_restore", now)
                .putString("last_restore_summary", summaryText)
                .remove("last_backup_error")
                .commit()

            Result.Success(
                categories = liveCategoriesCount,
                cardsCount = liveCardsCount,
                salesCount = liveSalesCount,
                contactsCount = liveContactsCount,
                loansCount = liveLoansCount,
                operationsCount = liveOperationsCount,
                migratedFromLegacy = appDataReport.migratedFromLegacy
            )
        } catch (e: Exception) {
            Result.Error(e.message ?: "تعذر استعادة النسخة الاحتياطية")
        } finally {
            runCatching { tempRoot.deleteRecursively() }
        }
    }

    sealed class Result {
        data class Success(
            val categories: Int,
            val cardsCount: Int = 0,
            val salesCount: Int = 0,
            val contactsCount: Int = 0,
            val loansCount: Int = 0,
            val operationsCount: Int = 0,
            val migratedFromLegacy: Boolean = false
        ) : Result()

        data class Error(val message: String) : Result()
    }

    private data class AppDataRestoreReport(
        val restoredCardsDir: Boolean = false,
        val restoredOperationsFile: Boolean = false,
        val restoredSmsArchiveDb: Boolean = false,
        val restoredPrefTargets: Set<String> = emptySet(),
        val migratedFromLegacy: Boolean = false
    )

    private fun hasRecognizableAppData(appDataRoot: File): Boolean {
        if (!appDataRoot.isDirectory) return false
        val filesDir = File(appDataRoot, "files")
        if (filesDir.isDirectory) {
            val names = filesDir.listFiles()?.map { it.name }?.toSet().orEmpty()
            if (names.any { it in nativeManagedFiles || it in legacyToNewFiles.keys }) return true
        }
        val prefsDir = File(appDataRoot, "shared_prefs")
        if (prefsDir.isDirectory) {
            val prefNames = prefsDir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".xml") }
                ?.map { it.name.removeSuffix(".xml") }
                .orEmpty()
            if (prefNames.any { it in nativeOperationalPrefs || it in legacyToNewPrefs.keys }) return true
        }
        val dbDir = File(appDataRoot, "databases")
        if (dbDir.isDirectory) {
            val dbNames = dbDir.listFiles()?.map { it.name }?.toSet().orEmpty()
            if (StorageConstants.SMS_ARCHIVE_DB_NAME in dbNames ||
                LEGACY_SMS_ARCHIVE_DB in dbNames ||
                StorageConstants.AUTO_WALLET_DB_NAME in dbNames
            ) return true
        }
        return false
    }

    private fun countCardsInExtractedBackup(tempCards: File, tempAppData: File): Int {
        val appDataFiles = File(tempAppData, "files")
        val candidateCardsDir = when {
            File(appDataFiles, StorageConstants.CARDS_ROOT_DIR).isDirectory ->
                File(appDataFiles, StorageConstants.CARDS_ROOT_DIR)
            File(appDataFiles, "cards").isDirectory ->
                File(appDataFiles, "cards")
            else -> tempCards
        }
        if (!candidateCardsDir.isDirectory) return 0
        return candidateCardsDir.walkTopDown()
            .filter { it.isFile && it.extension == "txt" && it.nameWithoutExtension.toIntOrNull() != null }
            .sumOf { file -> file.readLines().count { it.trim().isNotEmpty() } }
    }

    private fun countSalesInExtractedBackup(tempCards: File, tempAppData: File): Int {
        val appDataFiles = File(tempAppData, "files")
        val candidateCardsDir = when {
            File(appDataFiles, StorageConstants.CARDS_ROOT_DIR).isDirectory ->
                File(appDataFiles, StorageConstants.CARDS_ROOT_DIR)
            File(appDataFiles, "cards").isDirectory ->
                File(appDataFiles, "cards")
            else -> tempCards
        }
        if (!candidateCardsDir.isDirectory) return 0
        return candidateCardsDir.walkTopDown()
            .filter { it.isFile && it.name == "sales.csv" }
            .sumOf { file ->
                file.readLines().drop(1).count { line -> line.split(",", limit = 5).size >= 4 }
            }
    }

    private fun normalizeLegacyCardLayout(liveCards: File) {
        val sim1 = File(liveCards, "sim1").apply { mkdirs() }
        liveCards.listFiles()
            ?.filter { it.isFile && it.extension == "txt" && it.nameWithoutExtension.toIntOrNull() != null }
            ?.forEach { legacyTxt ->
                val target = File(sim1, legacyTxt.name)
                if (!target.exists()) {
                    legacyTxt.copyTo(target, overwrite = true)
                }
                legacyTxt.delete()
            }
    }

    private fun synchronizeCategoriesAfterRestore(
        context: Context,
        liveCards: File,
        prefsWereRestored: Boolean
    ) {
        val sim1FromFiles = File(liveCards, "sim1")
            .listFiles()
            ?.filter { it.isFile && it.extension == "txt" }
            ?.mapNotNull { it.nameWithoutExtension.toIntOrNull() }
            ?.filter { it > 0 }
            ?.distinct()
            ?.sorted()
            .orEmpty()
        val sim2FromFiles = File(liveCards, "sim2")
            .listFiles()
            ?.filter { it.isFile && it.extension == "txt" }
            ?.mapNotNull { it.nameWithoutExtension.toIntOrNull() }
            ?.filter { it > 0 }
            ?.distinct()
            ?.sorted()
            .orEmpty()

        val catPrefs = context.getSharedPreferences(StorageConstants.PREF_CARD_CATEGORIES, Context.MODE_PRIVATE)
        val editor = catPrefs.edit()

        if (prefsWereRestored) {
            val existingSim1 = (catPrefs.getStringSet("categories_sim1", null)
                ?: catPrefs.getStringSet("categories", null))
                ?.mapNotNull { it.toIntOrNull() }
                ?.filter { it > 0 }
                .orEmpty()
            val mergedSim1 = (existingSim1 + sim1FromFiles).distinct().sorted()
            if (mergedSim1.isNotEmpty()) {
                val set1 = mergedSim1.map { it.toString() }.toSet()
                editor.putStringSet("categories_sim1", set1)
                editor.putStringSet("categories", set1)
            }

            val existingSim2 = catPrefs.getStringSet("categories_sim2", null)
                ?.mapNotNull { it.toIntOrNull() }
                ?.filter { it > 0 }
                .orEmpty()
            val mergedSim2 = (existingSim2 + sim2FromFiles).distinct().sorted()
            if (mergedSim2.isNotEmpty()) {
                editor.putStringSet("categories_sim2", mergedSim2.map { it.toString() }.toSet())
            }
        } else {
            // Top-level-only ZIP restore: replace stale categories with exact categories present in the backup.
            if (sim1FromFiles.isNotEmpty()) {
                val set1 = sim1FromFiles.map { it.toString() }.toSet()
                editor.putStringSet("categories_sim1", set1)
                editor.putStringSet("categories", set1)
            }
            if (sim2FromFiles.isNotEmpty()) {
                editor.putStringSet("categories_sim2", sim2FromFiles.map { it.toString() }.toSet())
            }
        }
        editor.commit()
    }

    private fun writeZip(context: Context, zip: ZipOutputStream) {
        CardStore.backupFiles(context).forEach { file ->
            if (file.exists()) {
                val parent = file.parentFile?.name
                val relative = when {
                    file.name == StorageConstants.OPERATIONS_LOG_FILE || file.name == "operations.log" -> "operations.log"
                    parent == "sim1" || parent == "sim2" -> "cards/$parent/${file.name}"
                    else -> "cards/${file.name}"
                }
                zip.putNextEntry(ZipEntry(relative))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }

        zip.putNextEntry(ZipEntry("settings.txt"))
        val settings = buildString {
            append("app=${StorageConstants.APP_DISPLAY_NAME}\n")
            append("version=${BuildConfig.VERSION_NAME}\n")
            CardStore.categories(context, 1).forEach { amount ->
                append("stock_alert_threshold_$amount=${StockNotification.getThreshold(context, amount, 1)}\n")
            }
            CardStore.categories(context, 2).forEach { amount ->
                append("stock_alert_threshold_sim2_$amount=${StockNotification.getThreshold(context, amount, 2)}\n")
            }
        }
        zip.write(settings.toByteArray(Charsets.UTF_8))
        zip.closeEntry()

        zip.putNextEntry(ZipEntry("app_settings.txt"))
        val msgPrefs = context.getSharedPreferences(StorageConstants.PREF_MESSAGE_SETTINGS, Context.MODE_PRIVATE)
        val templateSim1 = msgPrefs.getString("template_sim1", null)?.takeIf { it.isNotBlank() }
            ?: msgPrefs.getString("template", null)?.takeIf { it.isNotBlank() }
        val templateSim2 = msgPrefs.getString("template_sim2", null)?.takeIf { it.isNotBlank() }
        val appSettings = buildString {
            if (templateSim1 != null) {
                append("template_b64=")
                append(Base64.encodeToString(templateSim1.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                append("\n")
            }
            if (templateSim2 != null) {
                append("template_sim2_b64=")
                append(Base64.encodeToString(templateSim2.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                append("\n")
            }
            ContactMap.all(context, 1).forEach { (alternate, phone) ->
                append("map_b64=")
                append(Base64.encodeToString(alternate.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                append("|")
                append(Base64.encodeToString(phone.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                append("\n")
            }
            ContactMap.all(context, 2).forEach { (alternate, phone) ->
                append("map_sim2_b64=")
                append(Base64.encodeToString(alternate.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                append("|")
                append(Base64.encodeToString(phone.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                append("\n")
            }
        }
        zip.write(appSettings.toByteArray(Charsets.UTF_8))
        zip.closeEntry()

        writeCompleteAppData(context, zip)
    }

    private fun writeCompleteAppData(context: Context, zip: ZipOutputStream) {
        // 1. Managed operational internal files
        nativeManagedFiles.forEach { fileName ->
            val target = File(context.filesDir, fileName)
            when {
                target.isDirectory -> addTreeToZip(target, "appdata/files/$fileName/", zip)
                target.isFile -> {
                    zip.putNextEntry(ZipEntry("appdata/files/$fileName"))
                    target.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }

        // 2. Live operational SharedPreferences serialized directly via XmlSerializer
        // (avoids async apply() disk flush races and never exports PREF_LICENSE).
        val writtenPrefs = mutableSetOf<String>()
        nativeOperationalPrefs.forEach { prefName ->
            val entries = context.getSharedPreferences(prefName, Context.MODE_PRIVATE).all
            if (entries.isNotEmpty()) {
                val xmlBytes = serializePrefsToXml(entries)
                zip.putNextEntry(ZipEntry("appdata/shared_prefs/$prefName.xml"))
                zip.write(xmlBytes)
                zip.closeEntry()
                writtenPrefs.add(prefName)
            }
        }
        // Also capture any other alkamel_sales_*.xml files on disk not already serialized (excluding license).
        File(context.applicationInfo.dataDir, "shared_prefs")
            .listFiles()
            ?.filter { it.isFile && it.name.endsWith(".xml") }
            ?.forEach { file ->
                val prefName = file.name.removeSuffix(".xml")
                if (prefName.startsWith("alkamel_sales_") &&
                    prefName != StorageConstants.PREF_LICENSE &&
                    prefName !in writtenPrefs
                ) {
                    zip.putNextEntry(ZipEntry("appdata/shared_prefs/${file.name}"))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }

        // 3. Isolated SMS Archive SQLite database (pruned to latest 5 matching outgoing card/loan SMS & compacted)
        synchronized(SmsArchiveGate.lock) {
            val archiveDb = context.getDatabasePath(StorageConstants.SMS_ARCHIVE_DB_NAME)
            if (archiveDb.isFile && archiveDb.length() > 0L) {
                runCatching {
                    SmsArchiveDb(context).use { it.pruneAndCompact() }
                }
                zip.putNextEntry(ZipEntry("appdata/databases/${StorageConstants.SMS_ARCHIVE_DB_NAME}"))
                archiveDb.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }

        // 3b. Independent Auto Wallets SQLite database (wallets, subscribers, operations, dedup)
        synchronized(AutoWalletGate.lock) {
            val autoWalletDb = context.getDatabasePath(StorageConstants.AUTO_WALLET_DB_NAME)
            if (autoWalletDb.isFile && autoWalletDb.length() > 0L) {
                runCatching {
                    AutoWalletDb(context).use { it.checkpointForBackup() }
                }
                zip.putNextEntry(ZipEntry("appdata/databases/${StorageConstants.AUTO_WALLET_DB_NAME}"))
                autoWalletDb.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }

        // 4. Isolated external SMS archive backup snapshots (if present)
        context.getExternalFilesDir(null)?.let { extRoot ->
            val smsBackupsDir = File(extRoot, StorageConstants.SMS_ARCHIVE_BACKUP_DIR)
            if (smsBackupsDir.isDirectory) {
                addTreeToZip(smsBackupsDir, "appdata/external_files/${StorageConstants.SMS_ARCHIVE_BACKUP_DIR}/", zip)
            }
        }
    }

    private fun serializePrefsToXml(entries: Map<String, *>): ByteArray {
        val out = ByteArrayOutputStream()
        val serializer = Xml.newSerializer()
        serializer.setOutput(out, "UTF-8")
        serializer.startDocument("UTF-8", true)
        serializer.startTag(null, "map")
        entries.forEach { (key, value) ->
            when (value) {
                is String -> {
                    serializer.startTag(null, "string")
                    serializer.attribute(null, "name", key)
                    serializer.text(value)
                    serializer.endTag(null, "string")
                }
                is Int -> {
                    serializer.startTag(null, "int")
                    serializer.attribute(null, "name", key)
                    serializer.attribute(null, "value", value.toString())
                    serializer.endTag(null, "int")
                }
                is Long -> {
                    serializer.startTag(null, "long")
                    serializer.attribute(null, "name", key)
                    serializer.attribute(null, "value", value.toString())
                    serializer.endTag(null, "long")
                }
                is Float -> {
                    serializer.startTag(null, "float")
                    serializer.attribute(null, "name", key)
                    serializer.attribute(null, "value", value.toString())
                    serializer.endTag(null, "float")
                }
                is Boolean -> {
                    serializer.startTag(null, "boolean")
                    serializer.attribute(null, "name", key)
                    serializer.attribute(null, "value", value.toString())
                    serializer.endTag(null, "boolean")
                }
                is Set<*> -> {
                    serializer.startTag(null, "set")
                    serializer.attribute(null, "name", key)
                    value.filterIsInstance<String>().forEach { item ->
                        serializer.startTag(null, "string")
                        serializer.text(item)
                        serializer.endTag(null, "string")
                    }
                    serializer.endTag(null, "set")
                }
            }
        }
        serializer.endTag(null, "map")
        serializer.endDocument()
        serializer.flush()
        return out.toByteArray()
    }

    private fun addTreeToZip(root: File, prefix: String, zip: ZipOutputStream) {
        if (!root.isDirectory) return
        root.walkTopDown().filter { it.isFile }.forEach { file ->
            val relative = file.relativeTo(root).invariantSeparatorsPath
            if (relative.isNotBlank() && !relative.startsWith("../")) {
                zip.putNextEntry(ZipEntry(prefix + relative))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    private fun restoreCompleteAppData(context: Context, root: File): AppDataRestoreReport {
        if (!root.isDirectory) return AppDataRestoreReport()

        var restoredCardsDir = false
        var restoredOperationsFile = false
        var restoredSmsArchiveDb = false
        var migratedFromLegacy = false
        val restoredPrefTargets = mutableSetOf<String>()

        // 1. Restore managed internal files (mapping legacy v1.21.0 filenames -> StorageConstants names).
        val filesBackup = File(root, "files")
        if (filesBackup.isDirectory) {
            val entries = filesBackup.listFiles().orEmpty()
            val plannedCopies = linkedMapOf<String, File>() // targetName -> sourceFile
            // First map legacy filenames
            entries.forEach { src ->
                val mapped = legacyToNewFiles[src.name]
                if (mapped != null) {
                    plannedCopies[mapped] = src
                    migratedFromLegacy = true
                }
            }
            // Native filenames take precedence over legacy if both appear
            entries.forEach { src ->
                if (src.name in nativeManagedFiles) {
                    plannedCopies[src.name] = src
                }
            }

            if (plannedCopies.isNotEmpty()) {
                // Clean existing managed files (and any stray legacy files) before copying.
                (nativeManagedFiles + legacyToNewFiles.keys).forEach { managedName ->
                    File(context.filesDir, managedName).deleteRecursively()
                }
                plannedCopies.forEach { (targetName, source) ->
                    val dest = File(context.filesDir, targetName)
                    if (source.isDirectory) {
                        dest.mkdirs()
                        source.copyRecursively(dest, overwrite = true)
                    } else {
                        dest.parentFile?.mkdirs()
                        source.copyTo(dest, overwrite = true)
                    }
                    if (targetName == StorageConstants.CARDS_ROOT_DIR) restoredCardsDir = true
                    if (targetName == StorageConstants.OPERATIONS_LOG_FILE) restoredOperationsFile = true
                }
            }
        }

        // 2. Restore isolated app SQLite DBs (SMS archive + Auto Wallets; never touch WorkManager DB).
        val dbSource = File(root, "databases")
        if (dbSource.isDirectory) {
            val nativeDb = File(dbSource, StorageConstants.SMS_ARCHIVE_DB_NAME)
            val legacyDb = File(dbSource, LEGACY_SMS_ARCHIVE_DB)
            val chosenDb = when {
                nativeDb.isFile && nativeDb.length() > 0L -> nativeDb
                legacyDb.isFile && legacyDb.length() > 0L -> {
                    migratedFromLegacy = true
                    legacyDb
                }
                else -> null
            }
            if (chosenDb != null) {
                restoredSmsArchiveDb = restoreSmsArchiveDbSafely(context, chosenDb)
            }
            val autoWalletSrc = File(dbSource, StorageConstants.AUTO_WALLET_DB_NAME)
            if (autoWalletSrc.isFile && autoWalletSrc.length() > 0L) {
                if (restoreAutoWalletDbSafely(context, autoWalletSrc)) {
                    restoredSmsArchiveDb = true
                }
            }
        }

        // 3. Restore operational SharedPreferences with exact legacy -> native mapping,
        // preserving local device license & local backup folder path.
        val settingsBefore = context.getSharedPreferences(StorageConstants.PREF_SETTINGS, Context.MODE_PRIVATE)
        val treeUri = settingsBefore.getString("backup_tree_uri", null)
        val lastBackup = settingsBefore.getString("last_backup", null)
        val lastPath = settingsBefore.getString("last_backup_path", null)
        val lastAuto = settingsBefore.getString("last_auto_backup", null)
        val lastManual = settingsBefore.getString("last_manual_backup", null)

        val prefsSource = File(root, "shared_prefs")
        if (prefsSource.isDirectory) {
            val xmlFiles = prefsSource.listFiles()?.filter { it.isFile && it.name.endsWith(".xml") }.orEmpty()
            val plannedPrefs = linkedMapOf<String, File>() // targetPrefName -> xmlFile

            // Check if card_category_prefixes_sim1.xml exists so older card_category_prefixes.xml doesn't override it
            val hasExplicitSim1Prefixes = xmlFiles.any {
                val n = it.name.removeSuffix(".xml")
                n == "card_category_prefixes_sim1" || n == StorageConstants.PREF_CATEGORY_PREFIXES_SIM1
            }

            // First plan legacy XML files -> new StorageConstants pref names
            xmlFiles.forEach { xml ->
                val rawName = xml.name.removeSuffix(".xml")
                if (rawName == "license" || rawName == StorageConstants.PREF_LICENSE) return@forEach
                if (rawName == "card_category_prefixes" && hasExplicitSim1Prefixes) return@forEach
                val mapped = legacyToNewPrefs[rawName]
                if (mapped != null) {
                    plannedPrefs[mapped] = xml
                    migratedFromLegacy = true
                }
            }
            // Native XML files take precedence over legacy names
            xmlFiles.forEach { xml ->
                val rawName = xml.name.removeSuffix(".xml")
                if (rawName == "license" || rawName == StorageConstants.PREF_LICENSE) return@forEach
                if (rawName in nativeOperationalPrefs) {
                    plannedPrefs[rawName] = xml
                }
            }

            if (plannedPrefs.isNotEmpty()) {
                // Clear operational prefs that are NOT present in the backup (never touch PREF_LICENSE!)
                nativeOperationalPrefs.forEach { prefName ->
                    if (prefName !in plannedPrefs.keys) {
                        context.getSharedPreferences(prefName, Context.MODE_PRIVATE).edit().clear().commit()
                    }
                }
                // Apply each mapped XML into its live StorageConstants SharedPreferences synchronously
                plannedPrefs.forEach { (targetPrefName, xmlFile) ->
                    applyPrefsXml(context, xmlFile, targetPrefName)
                    restoredPrefTargets.add(targetPrefName)
                }
                // Restore local device-specific backup folder URI & timestamps
                val e = context.getSharedPreferences(StorageConstants.PREF_SETTINGS, Context.MODE_PRIVATE).edit()
                if (treeUri != null) e.putString("backup_tree_uri", treeUri)
                if (lastBackup != null) e.putString("last_backup", lastBackup)
                if (lastPath != null) e.putString("last_backup_path", lastPath)
                if (lastAuto != null) e.putString("last_auto_backup", lastAuto)
                if (lastManual != null) e.putString("last_manual_backup", lastManual)
                if (!e.commit()) throw IllegalStateException("تعذر حفظ إعدادات النسخة المستعادة لهذا الجهاز")
            }
        }

        // Keep AutoWalletCardLock synchronized with authoritative SQLite reservations after restore.
        val restoredAutoWalletDb = context.getDatabasePath(StorageConstants.AUTO_WALLET_DB_NAME)
        if (restoredAutoWalletDb.isFile && restoredAutoWalletDb.length() > 0L) {
            runCatching {
                val locked = AutoWalletDb(context).use { it.getAllLockedCardNumbers() }
                AutoWalletCardLock.syncFromDb(context, locked)
            }
        }

        // 4. Restore external SMS archive backups directory (mapping legacy dir name -> new dir name)
        val extSource = File(root, "external_files")
        val extTarget = context.getExternalFilesDir(null)
        if (extSource.isDirectory && extTarget != null) {
            val chosenBackupDir = when {
                File(extSource, StorageConstants.SMS_ARCHIVE_BACKUP_DIR).isDirectory ->
                    File(extSource, StorageConstants.SMS_ARCHIVE_BACKUP_DIR)
                File(extSource, LEGACY_SMS_ARCHIVE_BACKUP_DIR).isDirectory -> {
                    migratedFromLegacy = true
                    File(extSource, LEGACY_SMS_ARCHIVE_BACKUP_DIR)
                }
                else -> null
            }
            if (chosenBackupDir != null) {
                val targetDir = File(extTarget, StorageConstants.SMS_ARCHIVE_BACKUP_DIR)
                targetDir.deleteRecursively()
                targetDir.mkdirs()
                chosenBackupDir.copyRecursively(targetDir, overwrite = true)
            }
        }

        LoanManager.notifyExternalChange()
        SubscriberCreditManager.notifyExternalChange()

        return AppDataRestoreReport(
            restoredCardsDir = restoredCardsDir,
            restoredOperationsFile = restoredOperationsFile,
            restoredSmsArchiveDb = restoredSmsArchiveDb,
            restoredPrefTargets = restoredPrefTargets,
            migratedFromLegacy = migratedFromLegacy
        )
    }

    private fun restoreSmsArchiveDbSafely(context: Context, sourceDb: File): Boolean = synchronized(SmsArchiveGate.lock) {
        val tempCopy = File(context.cacheDir, "verify_sms_db_${System.currentTimeMillis()}.db")
        try {
            sourceDb.copyTo(tempCopy, overwrite = true)
            // Copy matching -wal/-shm if present beside sourceDb so SQLite can verify uncommitted pages
            val srcWal = File(sourceDb.path + "-wal")
            val srcShm = File(sourceDb.path + "-shm")
            val tmpWal = File(tempCopy.path + "-wal")
            val tmpShm = File(tempCopy.path + "-shm")
            if (srcWal.isFile) srcWal.copyTo(tmpWal, overwrite = true)
            if (srcShm.isFile) srcShm.copyTo(tmpShm, overwrite = true)

            val check = SQLiteDatabase.openDatabase(
                tempCopy.absolutePath, null, SQLiteDatabase.OPEN_READWRITE
            )
            try {
                check.rawQuery("PRAGMA wal_checkpoint(FULL)", null).use { while (it.moveToNext()) { } }
                check.rawQuery("PRAGMA quick_check", null).use { c ->
                    if (!c.moveToFirst() || c.getString(0) != "ok") return@synchronized false
                }
            } finally {
                check.close()
            }

            val targetDb = context.getDatabasePath(StorageConstants.SMS_ARCHIVE_DB_NAME)
            targetDb.parentFile?.mkdirs()
            File(targetDb.path + "-wal").delete()
            File(targetDb.path + "-shm").delete()
            File(targetDb.path + "-journal").delete()
            tempCopy.copyTo(targetDb, overwrite = true)
            runCatching {
                SmsArchiveDb(context).use { it.pruneAndCompact() }
            }
            true
        } catch (_: Exception) {
            false
        } finally {
            tempCopy.delete()
            File(tempCopy.path + "-wal").delete()
            File(tempCopy.path + "-shm").delete()
            File(tempCopy.path + "-journal").delete()
        }
    }

    private fun restoreAutoWalletDbSafely(context: Context, sourceDb: File): Boolean = synchronized(AutoWalletGate.lock) {
        val tempCopy = File(context.cacheDir, "verify_wallet_db_${System.currentTimeMillis()}.db")
        try {
            sourceDb.copyTo(tempCopy, overwrite = true)
            val srcWal = File(sourceDb.path + "-wal")
            val srcShm = File(sourceDb.path + "-shm")
            if (srcWal.isFile) srcWal.copyTo(File(tempCopy.path + "-wal"), overwrite = true)
            if (srcShm.isFile) srcShm.copyTo(File(tempCopy.path + "-shm"), overwrite = true)

            val check = SQLiteDatabase.openDatabase(
                tempCopy.absolutePath, null, SQLiteDatabase.OPEN_READWRITE
            )
            try {
                check.rawQuery("PRAGMA wal_checkpoint(FULL)", null).use { while (it.moveToNext()) { } }
                check.rawQuery("PRAGMA quick_check", null).use { c ->
                    if (!c.moveToFirst() || c.getString(0) != "ok") return@synchronized false
                }
            } finally {
                check.close()
            }

            val targetDb = context.getDatabasePath(StorageConstants.AUTO_WALLET_DB_NAME)
            targetDb.parentFile?.mkdirs()
            File(targetDb.path + "-wal").delete()
            File(targetDb.path + "-shm").delete()
            File(targetDb.path + "-journal").delete()
            tempCopy.copyTo(targetDb, overwrite = true)
            true
        } catch (_: Exception) {
            false
        } finally {
            tempCopy.delete()
            File(tempCopy.path + "-wal").delete()
            File(tempCopy.path + "-shm").delete()
            File(tempCopy.path + "-journal").delete()
        }
    }

    private fun applyPrefsXml(context: Context, xml: File, targetPrefName: String) {
        // Never restore the license preference file from a backup: its device binding is local.
        if (targetPrefName == StorageConstants.PREF_LICENSE || targetPrefName == "license") return
        val parser = Xml.newPullParser()
        xml.inputStream().use { input ->
            parser.setInput(input, "UTF-8")
            val editor = context.getSharedPreferences(targetPrefName, Context.MODE_PRIVATE).edit().clear()
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "string" -> {
                            val k = parser.getAttributeValue(null, "name")
                            val v = parser.nextText()
                            if (k != null) editor.putString(k, v)
                        }
                        "int" -> {
                            val k = parser.getAttributeValue(null, "name")
                            val v = parser.getAttributeValue(null, "value")?.toIntOrNull()
                            if (k != null && v != null) editor.putInt(k, v)
                        }
                        "long" -> {
                            val k = parser.getAttributeValue(null, "name")
                            val v = parser.getAttributeValue(null, "value")?.toLongOrNull()
                            if (k != null && v != null) editor.putLong(k, v)
                        }
                        "float" -> {
                            val k = parser.getAttributeValue(null, "name")
                            val v = parser.getAttributeValue(null, "value")?.toFloatOrNull()
                            if (k != null && v != null) editor.putFloat(k, v)
                        }
                        "boolean" -> {
                            val k = parser.getAttributeValue(null, "name")
                            val v = parser.getAttributeValue(null, "value")?.toBooleanStrictOrNull()
                            if (k != null && v != null) editor.putBoolean(k, v)
                        }
                        "set" -> {
                            val k = parser.getAttributeValue(null, "name")
                            val values = linkedSetOf<String>()
                            var nested = parser.next()
                            while (!(nested == XmlPullParser.END_TAG && parser.name == "set") &&
                                nested != XmlPullParser.END_DOCUMENT
                            ) {
                                if (nested == XmlPullParser.START_TAG && parser.name == "string") {
                                    values.add(parser.nextText())
                                }
                                nested = parser.next()
                            }
                            if (k != null) editor.putStringSet(k, values)
                        }
                    }
                }
                event = parser.next()
            }
            if (!editor.commit()) {
                throw IllegalStateException("تعذر حفظ إعدادات النسخة المستعادة: $targetPrefName")
            }
        }
    }
}
