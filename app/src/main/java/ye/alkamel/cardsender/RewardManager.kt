package ye.alkamel.cardsender

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Purchase-count rewards («برنامج اجمع واربح»).
 * Counts advance only after a normal sale SMS is confirmed.
 * Supports multiple independent rule types per denomination:
 *  - [RuleType.CUSTOM_CATEGORY]: buy N of X -> receive a free card of custom denomination Y.
 *  - [RuleType.SAME_CATEGORY]: buy N of X -> automatically receive a free card of the same denomination X.
 * Each rule has its own independent [Rule.enabled] toggle and independent progress counter so the
 * user can enable either type alone or both simultaneously.
 */
object RewardManager {
    private const val PREFS = StorageConstants.PREF_COLLECT_WIN
    private const val KEY_ENABLED = "enabled"
    private const val KEY_RULES = "rules"
    private const val KEY_COUNTS = "counts"
    private const val KEY_PENDING = "pending_gifts"
    private const val KEY_HISTORY = "gift_history"
    private const val KEY_LAST_ROUTE = "last_route"

    enum class RuleType(val storageKey: String, val labelAr: String) {
        CUSTOM_CATEGORY("CUSTOM", "مكافأة بفئة مخصصة"),
        SAME_CATEGORY("SAME", "مكافأة من نفس الفئة");

        companion object {
            fun fromKey(raw: String?): RuleType =
                if (raw.equals(SAME_CATEGORY.storageKey, ignoreCase = true)) SAME_CATEGORY else CUSTOM_CATEGORY
        }
    }

    data class Rule(
        val id: String,
        val purchaseAmount: Int,
        val requiredCount: Int,
        val giftAmount: Int,
        val enabled: Boolean = true,
        val ruleType: RuleType = RuleType.CUSTOM_CATEGORY
    )

    data class Gift(
        val id: String,
        val phone: String,
        val purchaseAmount: Int,
        val giftAmount: Int,
        val card: String,
        val sim: Int,
        val subscriptionId: Int,
        val ruleId: String
    )

    data class History(
        val phone: String,
        val purchaseAmount: Int,
        val giftAmount: Int,
        val card: String,
        val sim: Int,
        val time: String
    )

    fun isEnabled(context: Context) = prefs(context).getBoolean(KEY_ENABLED, false)
    fun setEnabled(context: Context, value: Boolean) { prefs(context).edit().putBoolean(KEY_ENABLED, value).commit() }

    fun ruleIdFor(purchaseAmount: Int, ruleType: RuleType = RuleType.CUSTOM_CATEGORY): String =
        if (ruleType == RuleType.SAME_CATEGORY) "R-SAME-$purchaseAmount" else "R-$purchaseAmount"

    fun rules(context: Context): List<Rule> {
        val a = try { JSONArray(prefs(context).getString(KEY_RULES, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id")
            val purchase = o.optInt("purchase")
            val required = o.optInt("required")
            val type = if (o.has("type")) {
                RuleType.fromKey(o.optString("type"))
            } else if (id.startsWith("R-SAME-")) {
                RuleType.SAME_CATEGORY
            } else {
                RuleType.CUSTOM_CATEGORY
            }
            val gift = if (type == RuleType.SAME_CATEGORY) purchase else o.optInt("gift")
            Rule(id, purchase, required, gift, o.optBoolean("enabled", true), type)
        }
    }

    @Synchronized
    fun saveRule(
        context: Context,
        purchaseAmount: Int,
        requiredCount: Int,
        giftAmount: Int = purchaseAmount,
        ruleType: RuleType = RuleType.CUSTOM_CATEGORY
    ): Boolean {
        val resolvedGift = if (ruleType == RuleType.SAME_CATEGORY) purchaseAmount else giftAmount
        if (purchaseAmount <= 0 || requiredCount <= 0 || resolvedGift <= 0) return false
        val id = ruleIdFor(purchaseAmount, ruleType)
        val rows = rules(context).filterNot { it.id == id }.toMutableList()
        rows.add(Rule(id, purchaseAmount, requiredCount, resolvedGift, enabled = true, ruleType = ruleType))
        return writeRules(context, rows)
    }

    @Synchronized
    fun setRuleEnabled(context: Context, id: String, enabled: Boolean): Boolean {
        val existing = rules(context)
        if (existing.none { it.id == id }) return false
        val updated = existing.map { if (it.id == id) it.copy(enabled = enabled) else it }
        return writeRules(context, updated)
    }

    @Synchronized
    fun deleteRule(context: Context, id: String) {
        val remaining = rules(context).filterNot { it.id == id }
        writeRules(context, remaining)
    }

    fun count(context: Context, phoneRaw: String, purchaseAmount: Int): Int {
        val key = countKey(phoneRaw, purchaseAmount)
        return readCounts(context).optInt(key, 0)
    }

    fun countForRule(context: Context, phoneRaw: String, rule: Rule): Int {
        val key = ruleCountKey(phoneRaw, rule.id, rule.purchaseAmount)
        return readCounts(context).optInt(key, 0)
    }

    /**
     * Called once from the successful sale callback; evaluates ALL enabled rules matching
     * [purchaseAmount] independently and reserves/returns every eligible gift.
     */
    @Synchronized
    fun recordPurchaseAll(
        context: Context,
        phoneRaw: String,
        purchaseAmount: Int,
        sim: Int,
        subscriptionId: Int
    ): List<Gift> {
        if (!isEnabled(context)) return emptyList()
        val phone = LoanManager.normalizePhone(phoneRaw)
        if (phone.length != 9) return emptyList()
        val matchingRules = rules(context).filter { it.enabled && it.purchaseAmount == purchaseAmount }
        if (matchingRules.isEmpty()) return emptyList()

        val counts = readCounts(context)
        val routes = readRoutes(context)
        val pending = readPending(context)
        val normalizedSim = SimRouting.normalizeSim(sim)
        val created = mutableListOf<Gift>()

        for (rule in matchingRules) {
            val key = ruleCountKey(phone, rule.id, rule.purchaseAmount)
            val next = counts.optInt(key, 0) + 1
            counts.put(key, next)
            routes.put(key, JSONObject().put("sim", normalizedSim).put("sub", subscriptionId))
            if (next < rule.requiredCount) continue
            if (pending.values.any { it.phone == phone && it.ruleId == rule.id }) continue
            // Gift stock is taken from the same SIM that delivered the qualifying purchase.
            val card = CardStore.takeFirstCard(context, rule.giftAmount, normalizedSim) ?: continue
            val id = "GW-${System.currentTimeMillis()}-${System.nanoTime().toString().takeLast(6)}"
            val gift = Gift(id, phone, purchaseAmount, rule.giftAmount, card, normalizedSim, subscriptionId, rule.id)
            pending[id] = gift
            created.add(gift)
        }

        writeCounts(context, counts)
        writeRoutes(context, routes)
        if (created.isNotEmpty()) writePending(context, pending)
        return created
    }

    /** Backward-compatible single-gift entry point; delegates to [recordPurchaseAll]. */
    @Synchronized
    fun recordPurchase(context: Context, phoneRaw: String, purchaseAmount: Int, sim: Int, subscriptionId: Int): Gift? {
        return recordPurchaseAll(context, phoneRaw, purchaseAmount, sim, subscriptionId).firstOrNull()
    }

    /** Retry only threshold-reached customers after stock is replenished; never duplicates a pending gift. */
    @Synchronized
    fun processEligible(context: Context): List<Gift> {
        if (!isEnabled(context)) return emptyList()
        val counts = readCounts(context)
        val routes = readRoutes(context)
        val pending = readPending(context)
        val created = mutableListOf<Gift>()
        val countKeys = counts.keys().asSequence().toList()
        for (rule in rules(context).filter { it.enabled }) {
            val suffix = if (rule.ruleType == RuleType.SAME_CATEGORY || rule.id.startsWith("R-SAME-")) {
                "_${rule.id}"
            } else {
                "_${rule.purchaseAmount}"
            }
            val keys = countKeys.filter { it.endsWith(suffix) }
            for (key in keys) {
                val phone = key.removeSuffix(suffix)
                if (phone.contains("_") || phone.length != 9) continue
                if (counts.optInt(key, 0) < rule.requiredCount || pending.values.any { it.phone == phone && it.ruleId == rule.id }) continue
                val route = routes.optJSONObject(key)
                val savedSub = route?.optInt("sub", android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID)
                    ?: android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID
                val resolvedRoute = SimRouting.resolveForSending(context, SimRouting.DEFAULT_SIM, savedSub)
                val sim = resolvedRoute.sim
                val sub = resolvedRoute.subscriptionId
                val card = CardStore.takeFirstCard(context, rule.giftAmount, sim) ?: continue
                val id = "GW-${System.currentTimeMillis()}-${System.nanoTime().toString().takeLast(6)}"
                val gift = Gift(id, phone, rule.purchaseAmount, rule.giftAmount, card, sim, sub, rule.id)
                pending[id] = gift
                created.add(gift)
            }
        }
        if (created.isNotEmpty()) writePending(context, pending)
        return created
    }

    @Synchronized
    fun cancelGiftSubmission(context: Context, id: String) {
        val pending = readPending(context)
        val gift = pending.remove(id) ?: return
        writePending(context, pending)
        CardStore.returnCard(context, gift.giftAmount, gift.card, gift.sim)
    }

    @Synchronized
    fun finishGift(context: Context, id: String, success: Boolean) {
        val pending = readPending(context)
        val gift = pending.remove(id) ?: return
        if (success) {
            if (gift.card.isNotBlank()) {
                CardStore.deleteCard(context, gift.giftAmount, gift.card, gift.sim)
                CardStore.markCardPermanentlyConsumed(context, gift.card)
            }
            val counts = readCounts(context)
            counts.put(ruleCountKey(gift.phone, gift.ruleId, gift.purchaseAmount), 0)
            writeCounts(context, counts)
            val history = JSONArray(prefs(context).getString(KEY_HISTORY, "[]") ?: "[]")
            history.put(
                JSONObject()
                    .put("phone", gift.phone)
                    .put("purchase", gift.purchaseAmount)
                    .put("gift", gift.giftAmount)
                    .put("card", gift.card)
                    .put("sim", SimRouting.normalizeSim(gift.sim))
                    .put("time", now())
            )
            prefs(context).edit().putString(KEY_HISTORY, history.toString()).commit()
        } else {
            // Ambiguous carrier result: keep the card reserved and mark REVIEW; never auto-send twice.
            pending[id] = gift
        }
        writePending(context, pending)
    }

    fun history(context: Context): List<History> {
        val a = try { JSONArray(prefs(context).getString(KEY_HISTORY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            History(o.optString("phone"), o.optInt("purchase"), o.optInt("gift"), o.optString("card"), o.optInt("sim", 1), o.optString("time"))
        }.reversed()
    }

    fun pending(context: Context): List<Gift> = readPending(context).values.toList()

    /** Deletes only displayed gift-history rows for selected phone numbers. Counters and pending gifts stay intact. */
    @Synchronized
    fun deleteHistoryPhones(context: Context, phones: Set<String>): Int {
        val selected = phones.map { LoanManager.normalizePhone(it) }.toSet()
        val old = try { JSONArray(prefs(context).getString(KEY_HISTORY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val kept = JSONArray(); var removed = 0
        for (i in 0 until old.length()) {
            val row = old.optJSONObject(i) ?: continue
            if (LoanManager.normalizePhone(row.optString("phone")) in selected) removed++ else kept.put(row)
        }
        if (removed > 0) prefs(context).edit().putString(KEY_HISTORY, kept.toString()).commit()
        return removed
    }

    private fun writeRules(context: Context, rows: List<Rule>): Boolean {
        val a = JSONArray()
        rows.sortedWith(compareBy<Rule> { it.purchaseAmount }.thenBy { it.ruleType.ordinal }).forEach {
            a.put(
                JSONObject()
                    .put("id", it.id)
                    .put("purchase", it.purchaseAmount)
                    .put("required", it.requiredCount)
                    .put("gift", it.giftAmount)
                    .put("enabled", it.enabled)
                    .put("type", it.ruleType.storageKey)
            )
        }
        return prefs(context).edit().putString(KEY_RULES, a.toString()).commit()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun countKey(phone: String, amount: Int) = "${LoanManager.normalizePhone(phone)}_$amount"
    private fun ruleCountKey(phone: String, ruleId: String, purchaseAmount: Int): String {
        val normalized = LoanManager.normalizePhone(phone)
        return if (ruleId.startsWith("R-SAME-")) "${normalized}_$ruleId" else "${normalized}_$purchaseAmount"
    }
    private fun readCounts(context: Context) = try { JSONObject(prefs(context).getString(KEY_COUNTS, "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
    private fun writeCounts(context: Context, o: JSONObject) { prefs(context).edit().putString(KEY_COUNTS, o.toString()).commit() }
    private fun readRoutes(context: Context) = try { JSONObject(prefs(context).getString(KEY_LAST_ROUTE, "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
    private fun writeRoutes(context: Context, o: JSONObject) { prefs(context).edit().putString(KEY_LAST_ROUTE, o.toString()).commit() }
    private fun readPending(context: Context): MutableMap<String, Gift> {
        val a = try { JSONArray(prefs(context).getString(KEY_PENDING, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val result = linkedMapOf<String, Gift>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isNotBlank()) result[id] = Gift(id, o.optString("phone"), o.optInt("purchase"), o.optInt("gift"), o.optString("card"), o.optInt("sim", 1), o.optInt("sub"), o.optString("rule"))
        }
        return result
    }
    private fun writePending(context: Context, values: Map<String, Gift>) {
        val a = JSONArray()
        values.values.forEach {
            a.put(
                JSONObject()
                    .put("id", it.id)
                    .put("phone", it.phone)
                    .put("purchase", it.purchaseAmount)
                    .put("gift", it.giftAmount)
                    .put("card", it.card)
                    .put("sim", it.sim)
                    .put("sub", it.subscriptionId)
                    .put("rule", it.ruleId)
            )
        }
        prefs(context).edit().putString(KEY_PENDING, a.toString()).commit()
    }
    private fun now() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
}
