package ye.alkamel.cardsender.ui.screens

import android.content.Context
import android.widget.Toast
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import ye.alkamel.cardsender.StorageConstants
import ye.alkamel.cardsender.ui.components.AlKamelBottomSheet
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelConfirmDialog
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelIconActionButton
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTextField
import ye.alkamel.cardsender.ui.components.AlKamelTopBar
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

private data class WalletFormatItem(val name: String, val sender: String, val sample: String)

@Composable
fun CustomWalletFormatsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    val prefs = remember { context.getSharedPreferences(StorageConstants.PREF_CUSTOM_WALLET_SMS, Context.MODE_PRIVATE) }
    var refreshKey by remember { mutableIntStateOf(0) }

    var editingIndex by remember { mutableStateOf<Int?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var draftName by remember { mutableStateOf("") }
    var draftSender by remember { mutableStateOf("") }
    var draftSample by remember { mutableStateOf("") }
    var pendingDeleteIndex by remember { mutableStateOf<Int?>(null) }

    val wallets = remember(refreshKey) {
        val raw = prefs.getString("wallets", "[]") ?: "[]"
        runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { idx ->
                val o = arr.getJSONObject(idx)
                WalletFormatItem(
                    name = o.optString("name"),
                    sender = o.optString("sender"),
                    sample = o.optString("sample")
                )
            }
        }.getOrDefault(emptyList())
    }

    fun persist(list: List<WalletFormatItem>) {
        val arr = JSONArray()
        list.forEach { w ->
            arr.put(JSONObject().put("name", w.name).put("sender", w.sender).put("sample", w.sample))
        }
        prefs.edit().putString("wallets", arr.toString()).apply()
        refreshKey++
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = "صيغ رسائل المحافظ المخصصة",
            subtitle = "حفظ وتنظيم صيغ المحافظ على هذا الجهاز",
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
                AlKamelCard {
                    Text(
                        text = "ملاحظة الأمان في الإرسال التلقائي",
                        style = MaterialTheme.typography.titleSmall,
                        color = ext.info
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "يدعم التطبيق الإرسال التلقائي عبر نظام المحافظ الذكية (ون كاش، جوالي، جيب والمحافظ المضافة)، بينما تتيح لك هذه الشاشة حفظ وتنظيم صيغ المحافظ المخصصة محلياً.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                AlKamelPrimaryButton(
                    text = "إضافة صيغة محفظة جديدة",
                    icon = AlKamelIcons.AddCard,
                    modifier = Modifier.fillMaxWidth(),
                    tag = "wallet_add_btn",
                    onClick = {
                        editingIndex = null
                        draftName = ""
                        draftSender = ""
                        draftSample = ""
                        showEditor = true
                    }
                )
            }

            item { SectionHeader(title = "الصيغ المحفوظة (${ArabicTextFormat.number(wallets.size)})") }

            if (wallets.isEmpty()) {
                item {
                    AlKamelEmptyState(
                        icon = AlKamelIcons.CustomFormats,
                        title = "لا توجد صيغ مخصصة بعد",
                        description = "أضف اسم المحفظة ومعرّف المرسل ونموذج الرسالة لحفظها في هذا الجهاز."
                    )
                }
            } else {
                itemsIndexed(wallets) { index, item ->
                    AlKamelCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "المرسل: ${ArabicTextFormat.ltr(item.sender)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                AlKamelIconActionButton(
                                    icon = AlKamelIcons.Edit,
                                    contentDescription = "تعديل الصيغة",
                                    onClick = {
                                        editingIndex = index
                                        draftName = item.name
                                        draftSender = item.sender
                                        draftSample = item.sample
                                        showEditor = true
                                    }
                                )
                                AlKamelIconActionButton(
                                    icon = AlKamelIcons.Delete,
                                    contentDescription = "حذف الصيغة",
                                    tint = ext.danger,
                                    containerColor = ext.dangerContainer,
                                    onClick = { pendingDeleteIndex = index }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                        Text(
                            text = item.sample,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
        }
    }

    if (showEditor) {
        AlKamelBottomSheet(
            title = if (editingIndex == null) "إضافة صيغة محفظة" else "تعديل صيغة محفظة",
            onDismiss = { showEditor = false }
        ) {
            AlKamelTextField(
                value = draftName,
                onValueChange = { draftName = it },
                label = "اسم المحفظة",
                placeholder = "مثال: محفظة كاش",
                tag = "wallet_name_input"
            )
            AlKamelTextField(
                value = draftSender,
                onValueChange = { draftSender = it },
                label = "معرّف المرسل (Sender ID)",
                placeholder = "مثال: CashWallet",
                forceLtrContent = true,
                tag = "wallet_sender_input"
            )
            AlKamelTextField(
                value = draftSample,
                onValueChange = { draftSample = it },
                label = "نموذج صيغة رسالة التحويل",
                singleLine = false,
                minLines = 3,
                maxLines = 6,
                tag = "wallet_sample_input"
            )
            AlKamelPrimaryButton(
                text = "حفظ الصيغة",
                icon = AlKamelIcons.Success,
                modifier = Modifier.fillMaxWidth(),
                tag = "wallet_save_btn",
                onClick = {
                    val n = draftName.trim()
                    val s = draftSender.trim()
                    val sample = draftSample.trim()
                    if (n.isBlank() || s.isBlank() || sample.isBlank()) {
                        Toast.makeText(context, "أكمل اسم المحفظة ومعرّف المرسل وصيغة الرسالة", Toast.LENGTH_LONG).show()
                        return@AlKamelPrimaryButton
                    }
                    val updated = wallets.toMutableList()
                    val entry = WalletFormatItem(n, s, sample)
                    val idx = editingIndex
                    if (idx != null && idx in updated.indices) updated[idx] = entry else updated.add(entry)
                    persist(updated)
                    showEditor = false
                    Toast.makeText(context, "تم حفظ صيغة المحفظة على هذا الجهاز", Toast.LENGTH_SHORT).show()
                }
            )
        }
    }

    pendingDeleteIndex?.let { idx ->
        val target = wallets.getOrNull(idx)
        AlKamelConfirmDialog(
            title = "حذف صيغة المحفظة",
            message = "هل تريد حذف صيغة «${target?.name.orEmpty()}» نهائياً؟",
            confirmLabel = "حذف",
            isDestructive = true,
            onConfirm = {
                val updated = wallets.filterIndexed { i, _ -> i != idx }
                persist(updated)
                pendingDeleteIndex = null
                Toast.makeText(context, "تم حذف الصيغة", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { pendingDeleteIndex = null }
        )
    }
}
