package ye.alkamel.cardsender

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Single question definition belonging to a [ContestQuestionGroup].
 * Each item is materialized as its own scheduled [ContestQuestion] on its assigned day
 * inside the group's daily time window.
 */
data class ContestGroupQuestionItem(
    val id: String,
    val questionText: String,
    val correctAnswer: String,
    val prizeCategory: Int,
    val orderIndex: Int = 0
)

/** Input draft used when creating or updating questions inside a [ContestQuestionGroup]. */
data class ContestGroupQuestionDraft(
    val id: String? = null,
    val questionText: String,
    val correctAnswerRaw: String,
    val prizeCategory: Int
)

/**
 * Independent group of contest questions with its own daily schedule
 * (daily start time, daily end time, and start date).
 * Multiple groups coexist independently without overwriting or cancelling one another.
 */
data class ContestQuestionGroup(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val startDateKey: String, // yyyy-MM-dd (local calendar date)
    val dailyStartMinuteOfDay: Int, // 0..1439
    val dailyEndMinuteOfDay: Int, // 0..1439 (if <= dailyStartMinuteOfDay, spans past midnight)
    val createdAtMillis: Long,
    val items: List<ContestGroupQuestionItem> = emptyList()
) {
    val isOvernightWindow: Boolean
        get() = dailyEndMinuteOfDay <= dailyStartMinuteOfDay

    val dailyDurationMinutes: Int
        get() = if (dailyEndMinuteOfDay > dailyStartMinuteOfDay) {
            dailyEndMinuteOfDay - dailyStartMinuteOfDay
        } else {
            (24 * 60 - dailyStartMinuteOfDay) + dailyEndMinuteOfDay
        }

    fun formattedStartTime(): String = ContestGroupManager.formatMinuteOfDay(dailyStartMinuteOfDay)
    fun formattedEndTime(): String = ContestGroupManager.formatMinuteOfDay(dailyEndMinuteOfDay)

    fun formattedDailyWindow(): String =
        ContestGroupManager.formatDailyWindow(dailyStartMinuteOfDay, dailyEndMinuteOfDay)
}

/**
 * Posts a one-time local Android notification when a contest question (group or scheduled)
 * actually activates at its start time. Deduplicated persistently via [ContestQuestion.startNotificationSent].
 */
object ContestStartNotification {
    private const val TAG = "AlKamelContestNotify"
    private const val CHANNEL_ID = StorageConstants.CHANNEL_CONTEST_START

    /** Optional test hook invoked whenever a start notification is dispatched. */
    @Volatile
    internal var notifierHook: ((ContestQuestion) -> Unit)? = null

    fun notifyQuestionStarted(context: Context, question: ContestQuestion) {
        val app = context.applicationContext
        runCatching { notifierHook?.invoke(question) }

        if (Build.VERSION.SDK_INT >= 33 &&
            app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.i(TAG, "Skipped OS contest start notification (POST_NOTIFICATIONS not granted) for ${question.id}")
            return
        }

        runCatching {
            val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "بدء أسئلة المسابقة",
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply {
                        description = "تنبيه محلي تلقائي مرة واحدة عند بدء سؤال المسابقة المجدول"
                    }
                )
            }

            val launchIntent = Intent(app, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_contest_question_id", question.id)
            }
            val contentIntent = PendingIntent.getActivity(
                app,
                ("contest_start_open:${question.id}").hashCode(),
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val title = if (question.groupName.isNotBlank()) {
                "بدأ سؤال المسابقة • ${question.groupName}"
            } else {
                "بدأ سؤال المسابقة الآن"
            }
            val body = "${question.questionText.take(80)} • الجائزة: ${question.prizeCategory} ريال • ينتهي ${question.formattedEndsTime()}"

            val notification = NotificationCompat.Builder(app, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(contentIntent)
                .setAutoCancel(true)
                .build()

            val notificationId = ("contest_start:${question.id}").hashCode() and 0x7fffffff
            NotificationManagerCompat.from(app).notify(notificationId, notification)
            Log.i(TAG, "Local start notification posted for contest question ${question.id} (group=${question.groupId})")
        }.onFailure { err ->
            Log.w(TAG, "Unable to post contest start notification for ${question.id}: ${err.message}")
        }
    }
}

/**
 * Manages multiple independent contest question groups («مجموعات الأسئلة»), each holding
 * 1..N questions with its own daily start/end schedule.
 *
 * - Groups are stored independently in [StorageConstants.CONTEST_GROUPS_FILE] and included in backups.
 * - Creating, editing, pausing, or deleting one group NEVER deletes or affects other groups
 *   or standalone manual/scheduled questions.
 * - Each question in an enabled group materializes as a scheduled [ContestQuestion] linked via
 *   [ContestQuestion.groupId] and [ContestQuestion.groupItemId], inheriting all core rules:
 *   SIM 1-only prize SMS, exact congratulation template, first-answer-only per phone per question,
 *   1-prize-per-day cap across all groups, and review logging on stock shortage/send failure.
 */
object ContestGroupManager {
    private const val TAG = "AlKamelContestGroups"
    private val lock = ReentrantLock()
    private val _changes = MutableStateFlow(0L)
    val changes: StateFlow<Long> = _changes.asStateFlow()

    fun notifyExternalChange() {
        _changes.update { it + 1L }
    }

    fun groups(context: Context): List<ContestQuestionGroup> = lock.withLock {
        readAll(context)
    }

    fun getGroup(context: Context, groupId: String): ContestQuestionGroup? = lock.withLock {
        readAll(context).firstOrNull { it.id == groupId }
    }

    fun formatMinuteOfDay(minuteOfDay: Int): String {
        val clamped = ((minuteOfDay % (24 * 60)) + (24 * 60)) % (24 * 60)
        val h = clamped / 60
        val m = clamped % 60
        return String.format(Locale.US, "%02d:%02d", h, m)
    }

    fun formatDailyWindow(startMinuteOfDay: Int, endMinuteOfDay: Int): String {
        val base = "${formatMinuteOfDay(startMinuteOfDay)} - ${formatMinuteOfDay(endMinuteOfDay)}"
        return if (endMinuteOfDay <= startMinuteOfDay) "$base (اليوم التالي)" else base
    }

    /**
     * Returns today's date key (`yyyy-MM-dd`) if today's daily window has not already ended,
     * otherwise returns tomorrow's date key so newly created groups start cleanly on the next run.
     */
    fun defaultStartDateKey(
        dailyStartMinuteOfDay: Int,
        dailyEndMinuteOfDay: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val todayKey = ContestManager.localDayKey(nowMillis)
        val todayWindow = computeItemWindowMillis(todayKey, 0, dailyStartMinuteOfDay, dailyEndMinuteOfDay)
        if (todayWindow != null && nowMillis < todayWindow.second) {
            return todayKey
        }
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            add(Calendar.DAY_OF_MONTH, 1)
        }
        return ContestManager.localDayKey(cal.timeInMillis)
    }

    /**
     * Computes exact local [startsAtMillis, endsAtMillis] for the question at [dayOffset]
     * (0 = startDateKey, 1 = startDateKey + 1 day, ...).
     * Supports both same-day windows (e.g. 10:00-11:00) and overnight windows (e.g. 23:00-01:00).
     */
    fun computeItemWindowMillis(
        startDateKey: String,
        dayOffset: Int,
        dailyStartMinuteOfDay: Int,
        dailyEndMinuteOfDay: Int
    ): Pair<Long, Long>? {
        val parts = startDateKey.trim().split("-")
        if (parts.size != 3) return null
        val year = parts[0].toIntOrNull() ?: return null
        val month = parts[1].toIntOrNull() ?: return null
        val day = parts[2].toIntOrNull() ?: return null
        if (month !in 1..12 || day !in 1..31) return null
        if (dailyStartMinuteOfDay !in 0..1439 || dailyEndMinuteOfDay !in 0..1439) return null
        if (dailyStartMinuteOfDay == dailyEndMinuteOfDay) return null

        val startCal = Calendar.getInstance().apply {
            clear()
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            add(Calendar.DAY_OF_MONTH, dayOffset.coerceAtLeast(0))
            set(Calendar.HOUR_OF_DAY, dailyStartMinuteOfDay / 60)
            set(Calendar.MINUTE, dailyStartMinuteOfDay % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startsAt = startCal.timeInMillis

        val endCal = (startCal.clone() as Calendar).apply {
            if (dailyEndMinuteOfDay <= dailyStartMinuteOfDay) {
                add(Calendar.DAY_OF_MONTH, 1)
            }
            set(Calendar.HOUR_OF_DAY, dailyEndMinuteOfDay / 60)
            set(Calendar.MINUTE, dailyEndMinuteOfDay % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val endsAt = endCal.timeInMillis
        if (endsAt <= startsAt) return null
        return startsAt to endsAt
    }

    /** Formats the assigned local date (`yyyy-MM-dd`) for an item at [dayOffset] from [startDateKey]. */
    fun itemDateKey(startDateKey: String, dayOffset: Int): String {
        val parts = startDateKey.trim().split("-")
        if (parts.size != 3) return startDateKey
        val year = parts[0].toIntOrNull() ?: return startDateKey
        val month = parts[1].toIntOrNull() ?: return startDateKey
        val day = parts[2].toIntOrNull() ?: return startDateKey
        val cal = Calendar.getInstance().apply {
            clear()
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            add(Calendar.DAY_OF_MONTH, dayOffset.coerceAtLeast(0))
        }
        return ContestManager.localDayKey(cal.timeInMillis)
    }

    /**
     * Creates a new independent question group with its own daily schedule and materializes
     * all of its questions into [ContestManager] without touching any existing groups or questions.
     */
    fun createGroup(
        context: Context,
        name: String,
        startDateKey: String,
        dailyStartMinuteOfDay: Int,
        dailyEndMinuteOfDay: Int,
        drafts: List<ContestGroupQuestionDraft>,
        enabled: Boolean = true,
        nowMillis: Long = System.currentTimeMillis()
    ): ContestQuestionGroup? {
        val cleanName = name.trim()
        if (cleanName.isBlank()) return null
        if (dailyStartMinuteOfDay !in 0..1439 || dailyEndMinuteOfDay !in 0..1439) return null
        if (dailyStartMinuteOfDay == dailyEndMinuteOfDay) return null
        val effectiveStartDate = startDateKey.trim().ifBlank {
            defaultStartDateKey(dailyStartMinuteOfDay, dailyEndMinuteOfDay, nowMillis)
        }
        if (computeItemWindowMillis(effectiveStartDate, 0, dailyStartMinuteOfDay, dailyEndMinuteOfDay) == null) {
            return null
        }

        val normalizedItems = buildValidatedItems(drafts, nowMillis)
        if (normalizedItems.isEmpty()) return null

        val group = ContestQuestionGroup(
            id = "CG-$nowMillis-${System.nanoTime().toString().takeLast(5)}",
            name = cleanName,
            enabled = enabled,
            startDateKey = effectiveStartDate,
            dailyStartMinuteOfDay = dailyStartMinuteOfDay,
            dailyEndMinuteOfDay = dailyEndMinuteOfDay,
            createdAtMillis = nowMillis,
            items = normalizedItems
        )

        lock.withLock {
            val all = readAll(context).toMutableList()
            all.add(0, group)
            writeAll(context, all)
        }

        ContestManager.syncGroupQuestions(context, group, nowMillis)
        Log.i(TAG, "Created contest group id=${group.id} name='${group.name}' items=${group.items.size} daily=${group.formattedDailyWindow()}")
        return group
    }

    /**
     * Updates an existing group's name, daily start/end schedule, start date, enabled state,
     * and question list. Updates scheduled/active questions of this group cleanly while
     * preserving historical settled questions and leaving all other groups untouched.
     */
    fun updateGroup(
        context: Context,
        groupId: String,
        name: String,
        startDateKey: String,
        dailyStartMinuteOfDay: Int,
        dailyEndMinuteOfDay: Int,
        drafts: List<ContestGroupQuestionDraft>,
        enabled: Boolean = true,
        nowMillis: Long = System.currentTimeMillis()
    ): ContestQuestionGroup? {
        val cleanName = name.trim()
        if (cleanName.isBlank()) return null
        if (dailyStartMinuteOfDay !in 0..1439 || dailyEndMinuteOfDay !in 0..1439) return null
        if (dailyStartMinuteOfDay == dailyEndMinuteOfDay) return null
        val effectiveStartDate = startDateKey.trim()
        if (computeItemWindowMillis(effectiveStartDate, 0, dailyStartMinuteOfDay, dailyEndMinuteOfDay) == null) {
            return null
        }
        val normalizedItems = buildValidatedItems(drafts, nowMillis)
        if (normalizedItems.isEmpty()) return null

        var updatedGroup: ContestQuestionGroup? = null
        lock.withLock {
            val all = readAll(context)
            val next = all.map { existing ->
                if (existing.id != groupId) {
                    existing
                } else {
                    existing.copy(
                        name = cleanName,
                        enabled = enabled,
                        startDateKey = effectiveStartDate,
                        dailyStartMinuteOfDay = dailyStartMinuteOfDay,
                        dailyEndMinuteOfDay = dailyEndMinuteOfDay,
                        items = normalizedItems
                    ).also { updatedGroup = it }
                }
            }
            if (updatedGroup != null) {
                writeAll(context, next)
            }
        }

        val saved = updatedGroup ?: return null
        ContestManager.syncGroupQuestions(context, saved, nowMillis)
        Log.i(TAG, "Updated contest group id=${saved.id} name='${saved.name}' items=${saved.items.size} daily=${saved.formattedDailyWindow()}")
        return saved
    }

    /** Enables or pauses a group's daily schedule without affecting any other group. */
    fun setGroupEnabled(
        context: Context,
        groupId: String,
        enabled: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): ContestQuestionGroup? {
        var updatedGroup: ContestQuestionGroup? = null
        lock.withLock {
            val all = readAll(context)
            val next = all.map { existing ->
                if (existing.id != groupId) existing
                else existing.copy(enabled = enabled).also { updatedGroup = it }
            }
            if (updatedGroup != null) {
                writeAll(context, next)
            }
        }
        val saved = updatedGroup ?: return null
        ContestManager.syncGroupQuestions(context, saved, nowMillis)
        return saved
    }

    /**
     * Deletes a single group by [groupId] and removes its unstarted SCHEDULED questions
     * (preserving settled history and NEVER touching any other group).
     */
    fun deleteGroup(
        context: Context,
        groupId: String,
        removeUnstartedQuestions: Boolean = true,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val removed = lock.withLock {
            val all = readAll(context)
            val filtered = all.filterNot { it.id == groupId }
            if (filtered.size == all.size) return false
            writeAll(context, filtered)
            true
        }
        if (removed && removeUnstartedQuestions) {
            ContestManager.removeUnstartedGroupQuestions(context, groupId, nowMillis)
        }
        return removed
    }

    private fun buildValidatedItems(
        drafts: List<ContestGroupQuestionDraft>,
        nowMillis: Long
    ): List<ContestGroupQuestionItem> {
        val result = mutableListOf<ContestGroupQuestionItem>()
        drafts.forEachIndexed { idx, draft ->
            val cleanText = draft.questionText.trim()
            val normalizedAnswer = ContestManager.normalizeCorrectAnswer(draft.correctAnswerRaw)
            if (cleanText.isBlank() || normalizedAnswer == null || draft.prizeCategory <= 0) {
                return emptyList()
            }
            val itemId = draft.id?.trim()?.takeIf { it.isNotBlank() }
                ?: "CGQ-$nowMillis-$idx-${System.nanoTime().toString().takeLast(4)}"
            result.add(
                ContestGroupQuestionItem(
                    id = itemId,
                    questionText = cleanText,
                    correctAnswer = normalizedAnswer,
                    prizeCategory = draft.prizeCategory,
                    orderIndex = idx
                )
            )
        }
        return result
    }

    private fun dataFile(context: Context): File =
        File(context.applicationContext.filesDir, StorageConstants.CONTEST_GROUPS_FILE)

    private fun readAll(context: Context): List<ContestQuestionGroup> {
        val f = dataFile(context)
        if (!f.exists()) return emptyList()
        return try {
            val raw = f.readText(Charsets.UTF_8)
            if (raw.isBlank()) return emptyList()
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { idx ->
                arr.optJSONObject(idx)?.let(::parseGroup)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed reading contest groups", e)
            emptyList()
        }
    }

    private fun writeAll(context: Context, items: List<ContestQuestionGroup>) {
        val f = dataFile(context)
        f.parentFile?.mkdirs()
        val arr = JSONArray()
        items.forEach { g -> arr.put(serializeGroup(g)) }
        val tmp = File(f.parentFile, "${f.name}.tmp")
        tmp.writeText(arr.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(f)) {
            f.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
            tmp.delete()
        }
        notifyExternalChange()
    }

    private fun parseGroup(obj: JSONObject): ContestQuestionGroup? {
        val id = obj.optString("id").trim()
        val name = obj.optString("name").trim()
        val startDateKey = obj.optString("startDateKey").trim()
        if (id.isBlank() || name.isBlank() || startDateKey.isBlank()) return null
        val itemsArr = obj.optJSONArray("items") ?: JSONArray()
        val items = (0 until itemsArr.length()).mapNotNull { i ->
            itemsArr.optJSONObject(i)?.let(::parseItem)
        }
        return ContestQuestionGroup(
            id = id,
            name = name,
            enabled = obj.optBoolean("enabled", true),
            startDateKey = startDateKey,
            dailyStartMinuteOfDay = obj.optInt("dailyStartMinuteOfDay", 10 * 60).coerceIn(0, 1439),
            dailyEndMinuteOfDay = obj.optInt("dailyEndMinuteOfDay", 11 * 60).coerceIn(0, 1439),
            createdAtMillis = obj.optLong("createdAtMillis", 0L),
            items = items
        )
    }

    private fun parseItem(obj: JSONObject): ContestGroupQuestionItem? {
        val id = obj.optString("id").trim()
        val text = obj.optString("questionText").trim()
        val answer = obj.optString("correctAnswer").trim()
        val prize = obj.optInt("prizeCategory", 0)
        if (id.isBlank() || text.isBlank() || answer.isBlank() || prize <= 0) return null
        return ContestGroupQuestionItem(
            id = id,
            questionText = text,
            correctAnswer = answer,
            prizeCategory = prize,
            orderIndex = obj.optInt("orderIndex", 0)
        )
    }

    private fun serializeGroup(g: ContestQuestionGroup): JSONObject {
        val itemsArr = JSONArray()
        g.items.forEachIndexed { idx, item ->
            itemsArr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("questionText", item.questionText)
                    .put("correctAnswer", item.correctAnswer)
                    .put("prizeCategory", item.prizeCategory)
                    .put("orderIndex", idx)
            )
        }
        return JSONObject()
            .put("id", g.id)
            .put("name", g.name)
            .put("enabled", g.enabled)
            .put("startDateKey", g.startDateKey)
            .put("dailyStartMinuteOfDay", g.dailyStartMinuteOfDay)
            .put("dailyEndMinuteOfDay", g.dailyEndMinuteOfDay)
            .put("createdAtMillis", g.createdAtMillis)
            .put("items", itemsArr)
    }
}
