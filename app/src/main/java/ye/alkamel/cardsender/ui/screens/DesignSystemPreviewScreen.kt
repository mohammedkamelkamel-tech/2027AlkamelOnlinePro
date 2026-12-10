package ye.alkamel.cardsender.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.alkamel.sales.ui.graphics.RadialMetricRing
import com.alkamel.sales.ui.graphics.SalesSmoothAreaChart
import com.alkamel.sales.ui.graphics3d.Interactive3DBentoCard
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelBottomSheet
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelChoiceChipsRow
import ye.alkamel.cardsender.ui.components.AlKamelConfirmDialog
import ye.alkamel.cardsender.ui.components.AlKamelDangerButton
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelErrorState
import ye.alkamel.cardsender.ui.components.AlKamelHeroCard
import ye.alkamel.cardsender.ui.components.AlKamelIconActionButton
import ye.alkamel.cardsender.ui.components.AlKamelInfoDialog
import ye.alkamel.cardsender.ui.components.AlKamelListItem
import ye.alkamel.cardsender.ui.components.AlKamelLoadingIndicator
import ye.alkamel.cardsender.ui.components.AlKamelOutlinedButton
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelSearchBar
import ye.alkamel.cardsender.ui.components.AlKamelSecondaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTextField
import ye.alkamel.cardsender.ui.components.AlKamelTopBar
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.components.KpiStatCard
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.components.SimSelectorBar
import ye.alkamel.cardsender.ui.theme.AlKamelAnimatedReveal
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelMotion
import ye.alkamel.cardsender.ui.theme.AlKamelRadius
import ye.alkamel.cardsender.ui.theme.AlKamelSalesTheme
import ye.alkamel.cardsender.ui.theme.AlKamelSizes
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

/**
 * Phase 5 Interactive Design System Preview for «الكامل-مبيعات».
 * Showcases all color tokens, typography scale, BiDi formatting, buttons, cards,
 * inputs, search, chips, list items, badges, states, dialogs, bottom sheets, icons, and motion.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesignSystemPreviewScreen(onBack: () -> Unit) {
    var darkPreview by remember { mutableStateOf(true) }

    var searchQuery by remember { mutableStateOf("") }
    var phoneInput by remember { mutableStateOf("772072056") }
    var invalidInput by remember { mutableStateOf("12") }
    var selectedSim by remember { mutableIntStateOf(1) }
    var selectedFilter by remember { mutableStateOf("today") }
    var isPrimaryLoading by remember { mutableStateOf(false) }
    var revealMotionSample by remember { mutableStateOf(true) }

    var showInfoDialog by remember { mutableStateOf(false) }
    var showConfirmDialog by remember { mutableStateOf(false) }
    var showBottomSheet by remember { mutableStateOf(false) }

    AlKamelSalesTheme(darkTheme = darkPreview) {
        val colors = MaterialTheme.colorScheme
        val ext = AlKamelTheme.colors

        ye.alkamel.cardsender.ui.components.PremiumScreenBackground {
            Column(modifier = Modifier.fillMaxSize()) {
                AlKamelTopBar(
                    title = "نظام التصميم والهوية",
                    subtitle = "معاينة حية • الكامل اونلاين برو",
                    onBack = onBack,
                    actions = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(end = AlKamelSpacing.xs)
                        ) {
                            Text(
                                text = if (darkPreview) "داكن" else "فاتح",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(AlKamelSpacing.xxs))
                            Switch(
                                checked = darkPreview,
                                onCheckedChange = { darkPreview = it },
                                modifier = Modifier.testTag("ds_theme_switch")
                            )
                        }
                    }
                )

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        horizontal = AlKamelSpacing.screenHorizontal,
                        vertical = AlKamelSpacing.screenVertical
                    ),
                    verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
                ) {
                    // 1. Hero & Visual Identity
                    item {
                        AlKamelHeroCard(brush = ye.alkamel.cardsender.ui.theme.AlkamelColors.ExecutiveHeroGradient) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "الكامل اونلاين برو",
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = Color.White
                                    )
                                    Text(
                                        text = "الهوية الثلاثية 3D • أحمر قرمزي + برتقالي حيوي + أزرق ملكي",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.88f)
                                    )
                                }
                                AlKamelBadge(
                                    label = "3D Pro",
                                    tone = BadgeTone.GOLD,
                                    showDot = true
                                )
                            }
                            Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
                            Row(horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)) {
                                AlKamelBadge(label = "RTL متكامل", tone = BadgeTone.SUCCESS)
                                AlKamelBadge(label = ArabicTextFormat.simLabel(1), tone = BadgeTone.SIM1, showDot = false)
                                AlKamelBadge(label = ArabicTextFormat.simLabel(2), tone = BadgeTone.SIM2, showDot = false)
                            }
                        }
                    }

                    // 2. Color System
                    item { SectionHeader(title = "1. نظام الألوان الثلاثي 3D المعتمد") }
                    item {
                        AlKamelCard {
                            val swatches = listOf(
                                "البرتقالي الحيوي (ون كاش)" to ye.alkamel.cardsender.ui.theme.AlkamelColors.BrandOrangeBright,
                                "الأزرق الملكي (جوالي)" to ye.alkamel.cardsender.ui.theme.AlkamelColors.BrandBlueBright,
                                "الأحمر القرمزي (جيب)" to ye.alkamel.cardsender.ui.theme.AlkamelColors.BrandRed,
                                "النجاح" to ext.success,
                                "التحذير" to ext.warning,
                                "الخطر" to ext.danger,
                                "معلومة" to ext.info,
                                ArabicTextFormat.simLabel(1) to ext.sim1,
                                ArabicTextFormat.simLabel(2) to ext.sim2
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs),
                                verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
                            ) {
                                swatches.forEach { (label, swatchColor) ->
                                    ColorSwatchChip(label = label, color = swatchColor)
                                }
                            }
                        }
                    }

                    // 2B. Reference 3D Bento & Graphics Modules Showcase
                    item { SectionHeader(title = "بطاقة 3D التفاعلية والرسوم البيانية") }
                    item {
                        Interactive3DBentoCard(
                            modifier = Modifier.fillMaxWidth(),
                            darkTheme = darkPreview
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "حركة المبيعات والتوفر ثلاثي الأبعاد",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = colors.onSurface
                                        )
                                        Text(
                                            text = ArabicTextFormat.simStockSummary(458, 120),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = colors.onSurfaceVariant
                                        )
                                    }
                                    RadialMetricRing(
                                        progress = 0.84f,
                                        accentColor = ye.alkamel.cardsender.ui.theme.AlkamelColors.BrandBlueBright,
                                        trackColor = ext.cardBorder
                                    ) {
                                        Text(
                                            text = "84%",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = colors.onSurface
                                        )
                                    }
                                }
                                SalesSmoothAreaChart(
                                    values = listOf(18f, 34f, 29f, 52f, 48f, 71f, 84f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(92.dp)
                                )
                            }
                        }
                    }

                    // 3. Typography & Arabic BiDi
                    item { SectionHeader(title = "2. الخطوط وتنسيق العربية والأرقام") }
                    item {
                        AlKamelCard {
                            Column(verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)) {
                                Text("عنوان بارز — Cairo Bold (22sp)", style = MaterialTheme.typography.headlineSmall)
                                Text("عنوان قسم — Cairo SemiBold (17sp)", style = MaterialTheme.typography.titleMedium)
                                Text("نص أساسي — IBM Plex Sans Arabic (14sp) لراحة القراءة في الشاشات التجارية.", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = "تنسيق مختلط RTL/LTR: العميل ${ArabicTextFormat.ltr("772072056")} • الفئة ${ArabicTextFormat.riyal(250)} • ${ArabicTextFormat.simLabel(2)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // 4. Buttons
                    item { SectionHeader(title = "3. الأزرار الموحدة وتأثير الضغط") }
                    item {
                        AlKamelCard {
                            Column(verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)) {
                                AlKamelPrimaryButton(
                                    text = if (isPrimaryLoading) "جارٍ الحفظ…" else "زر رئيسي (اضغط لتجربة التحميل)",
                                    icon = AlKamelIcons.AddCard,
                                    loading = isPrimaryLoading,
                                    onClick = { isPrimaryLoading = !isPrimaryLoading },
                                    modifier = Modifier.fillMaxWidth(),
                                    tag = "ds_btn_primary"
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
                                ) {
                                    AlKamelSecondaryButton(
                                        text = "ثانوي",
                                        icon = AlKamelIcons.Backup,
                                        onClick = {},
                                        modifier = Modifier.weight(1f),
                                        tag = "ds_btn_secondary"
                                    )
                                    AlKamelOutlinedButton(
                                        text = "محدد",
                                        icon = AlKamelIcons.Edit,
                                        onClick = {},
                                        modifier = Modifier.weight(1f),
                                        tag = "ds_btn_outlined"
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AlKamelDangerButton(
                                        text = "إجراء خطير / حذف",
                                        icon = AlKamelIcons.Delete,
                                        onClick = { showConfirmDialog = true },
                                        modifier = Modifier.weight(1f),
                                        tag = "ds_btn_danger"
                                    )
                                    AlKamelIconActionButton(
                                        icon = AlKamelIcons.Refresh,
                                        contentDescription = "تحديث",
                                        onClick = {},
                                        tag = "ds_btn_icon"
                                    )
                                }
                            }
                        }
                    }

                    // 5. KPI Cards
                    item { SectionHeader(title = "4. بطاقات المؤشرات والبيانات") }
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
                        ) {
                            KpiStatCard(
                                title = "المخزون النشط",
                                value = ArabicTextFormat.number(1240),
                                subtitle = "${ArabicTextFormat.simLabel(1)} • ${ArabicTextFormat.simLabel(2)}",
                                icon = AlKamelIcons.Card,
                                accentColor = colors.primary,
                                modifier = Modifier.weight(1f),
                                onClick = {}
                            )
                            KpiStatCard(
                                title = "مبيعات اليوم",
                                value = ArabicTextFormat.riyal(48500),
                                subtitle = "معدل مستقر",
                                icon = AlKamelIcons.Sales,
                                accentColor = ext.success,
                                modifier = Modifier.weight(1f),
                                onClick = {}
                            )
                        }
                    }

                    // 6. Inputs, Search & Chips
                    item { SectionHeader(title = "5. الحقول وشريط البحث والشرائح") }
                    item {
                        AlKamelCard {
                            Column(verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)) {
                                AlKamelSearchBar(
                                    query = searchQuery,
                                    onQueryChange = { searchQuery = it },
                                    placeholder = "ابحث برقم الكرت أو الهاتف…",
                                    tag = "ds_search_bar"
                                )
                                AlKamelTextField(
                                    value = phoneInput,
                                    onValueChange = { phoneInput = it },
                                    label = "رقم العميل (إدخال LTR معزول)",
                                    leadingIcon = AlKamelIcons.AlternateNumbers,
                                    supportingText = "مثال إدخال رقمي نظيف دون انقلاب الاتجاه",
                                    forceLtrContent = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    tag = "ds_phone_input"
                                )
                                AlKamelTextField(
                                    value = invalidInput,
                                    onValueChange = { invalidInput = it },
                                    label = "حقل بحالة خطأ تحقق",
                                    errorText = "الرجاء إدخال 9 أرقام صحيحة",
                                    forceLtrContent = true,
                                    tag = "ds_error_input"
                                )
                                SimSelectorBar(
                                    selectedSim = selectedSim,
                                    onSelect = { selectedSim = it },
                                    includeAll = true
                                )
                                AlKamelChoiceChipsRow(
                                    items = listOf(
                                        "today" to "اليوم",
                                        "week" to "هذا الأسبوع",
                                        "month" to "هذا الشهر",
                                        "all" to "الكل"
                                    ),
                                    selected = selectedFilter,
                                    onSelect = { selectedFilter = it }
                                )
                            }
                        }
                    }

                    // 7. List Items & Badges
                    item { SectionHeader(title = "6. عناصر القوائم والشارات") }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)) {
                            AlKamelListItem(
                                title = "فئة ${ArabicTextFormat.riyal(250)} — ${ArabicTextFormat.ltr("772072056")}",
                                subtitle = "كرت ${ArabicTextFormat.ltr("4920184729")} • تم الإرسال بنجاح",
                                meta = "${ArabicTextFormat.ltr("2026-11-28 14:20")} • ${ArabicTextFormat.simLabel(1)}",
                                leadingIcon = AlKamelIcons.Sales,
                                accentColor = ext.success,
                                trailingBadgeLabel = "مؤكد",
                                trailingBadgeTone = BadgeTone.SUCCESS,
                                showChevron = true,
                                onClick = {},
                                tag = "ds_list_item_1"
                            )
                            AlKamelListItem(
                                title = "سلفة نشطة — ${ArabicTextFormat.ltr("772072056")}",
                                subtitle = "المبلغ المستحق ${ArabicTextFormat.riyal(500)} (تحصيل تلقائي)",
                                leadingIcon = AlKamelIcons.Loans,
                                accentColor = ext.warning,
                                trailingBadgeLabel = "قيد التحصيل",
                                trailingBadgeTone = BadgeTone.WARNING,
                                showChevron = true,
                                onClick = {},
                                tag = "ds_list_item_2"
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs),
                                verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
                            ) {
                                AlKamelBadge("نجاح", BadgeTone.SUCCESS)
                                AlKamelBadge("تحذير", BadgeTone.WARNING)
                                AlKamelBadge("خطأ", BadgeTone.DANGER)
                                AlKamelBadge("معلومة", BadgeTone.INFO)
                                AlKamelBadge("مكافأة", BadgeTone.GOLD)
                                AlKamelBadge(ArabicTextFormat.simLabel(1), BadgeTone.SIM1)
                                AlKamelBadge(ArabicTextFormat.simLabel(2), BadgeTone.SIM2)
                                AlKamelBadge("محايد", BadgeTone.NEUTRAL)
                            }
                        }
                    }

                    // 8. States & Overlays (Loading / Empty / Error / Dialog / Sheet)
                    item { SectionHeader(title = "7. الحالات والنوافذ التفاعلية") }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
                            ) {
                                AlKamelSecondaryButton(
                                    text = "نافذة تنبيه",
                                    onClick = { showInfoDialog = true },
                                    modifier = Modifier.weight(1f),
                                    tag = "ds_open_info_dialog"
                                )
                                AlKamelOutlinedButton(
                                    text = "نافذة تأكيد",
                                    onClick = { showConfirmDialog = true },
                                    modifier = Modifier.weight(1f),
                                    tag = "ds_open_confirm_dialog"
                                )
                                AlKamelPrimaryButton(
                                    text = "لوحة سفلية",
                                    onClick = { showBottomSheet = true },
                                    modifier = Modifier.weight(1f),
                                    tag = "ds_open_bottom_sheet"
                                )
                            }
                            AlKamelLoadingIndicator(message = "جارٍ مزامنة طابور الإرسال…")
                            AlKamelEmptyState(
                                icon = AlKamelIcons.SmsArchive,
                                title = "لا توجد رسائل مطابقة",
                                description = "سيتم عرض النتائج هنا فور توفر بيانات مطابقة للبحث.",
                                actionLabel = "تحديث",
                                onAction = {}
                            )
                            AlKamelErrorState(
                                title = "تعذر إكمال العملية",
                                message = "تحقق من أذونات الرسائل SMS أو إعدادات الشريحة ثم أعد المحاولة.",
                                onRetry = {}
                            )
                        }
                    }

                    // 9. Cohesive Iconography Family
                    item { SectionHeader(title = "8. عائلة الأيقونات الموحدة (Material Rounded)") }
                    item {
                        val iconSamples: List<Pair<String, ImageVector>> = listOf(
                            "الرئيسية" to AlKamelIcons.NavDashboardActive,
                            "المخزون" to AlKamelIcons.NavInventoryActive,
                            "المبيعات" to AlKamelIcons.NavSalesActive,
                            "العمليات" to AlKamelIcons.NavOperationsActive,
                            "الخدمات" to AlKamelIcons.NavServicesActive,
                            "سلفني" to AlKamelIcons.Loans,
                            "المكافآت" to AlKamelIcons.Rewards,
                            "النسخ" to AlKamelIcons.Backup,
                            "الأرشيف" to AlKamelIcons.SmsArchive,
                            "الترخيص" to AlKamelIcons.License,
                            "الشريحة" to AlKamelIcons.SimCard,
                            "التنبيهات" to AlKamelIcons.StockAlert
                        )
                        AlKamelCard {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm),
                                verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
                            ) {
                                iconSamples.forEach { (name, icon) ->
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.width(64.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(42.dp)
                                                .clip(RoundedCornerShape(AlKamelRadius.sm))
                                                .background(colors.primaryContainer),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = icon,
                                                contentDescription = name,
                                                tint = colors.primary,
                                                modifier = Modifier.size(AlKamelSizes.iconMedium)
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = name,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 10. Motion System
                    item { SectionHeader(title = "9. نظام الحركة والانتقالات (< 300ms)") }
                    item {
                        AlKamelCard {
                            Column(verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)) {
                                Text(
                                    text = "المدد: فوري ${AlKamelMotion.DURATION_INSTANT}ms • سريع ${AlKamelMotion.DURATION_FAST}ms • قياسي ${AlKamelMotion.DURATION_STANDARD}ms • بارز ${AlKamelMotion.DURATION_EMPHASIZED}ms",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant
                                )
                                AlKamelSecondaryButton(
                                    text = if (revealMotionSample) "إخفاء عنصر الحركة" else "إظهار عنصر الحركة",
                                    onClick = { revealMotionSample = !revealMotionSample },
                                    tag = "ds_toggle_motion"
                                )
                                AlKamelAnimatedReveal(visible = revealMotionSample) {
                                    Surface(
                                        shape = RoundedCornerShape(AlKamelRadius.sm),
                                        color = colors.primaryContainer,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "ظهور ناعم ومنضبط (220ms FastOutSlowIn) دون تشتيت.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.onPrimaryContainer,
                                            modifier = Modifier.padding(AlKamelSpacing.sm)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item { Spacer(modifier = Modifier.height(AlKamelSpacing.xl)) }
                }
            }

            if (showInfoDialog) {
                AlKamelInfoDialog(
                    title = "معاينة نافذة المعلومات",
                    message = "تُستخدم هذه النافذة للتنبيهات الإرشادية ونتائج العمليات الناجحة بنفس أسلوب الهوية البصرية.",
                    onDismiss = { showInfoDialog = false }
                )
            }

            if (showConfirmDialog) {
                AlKamelConfirmDialog(
                    title = "تأكيد إجراء حساس",
                    message = "هل أنت متأكد من تنفيذ هذا الإجراء؟ جميع العمليات الحساسة محمية بنافذة تأكيد واضحة.",
                    confirmLabel = "تأكيد التنفيذ",
                    isDestructive = true,
                    onConfirm = { showConfirmDialog = false },
                    onDismiss = { showConfirmDialog = false }
                )
            }

            if (showBottomSheet) {
                AlKamelBottomSheet(
                    title = "لوحة خيارات سريعة",
                    subtitle = "تُستخدم للنماذج السريعة وتصفية السجلات واختيار الشرائح.",
                    onDismiss = { showBottomSheet = false }
                ) {
                    AlKamelListItem(
                        title = "إضافة كروت جديدة",
                        subtitle = "استيراد ملف PDF أو نصي أو إدخال يدوي",
                        leadingIcon = AlKamelIcons.AddCard,
                        onClick = { showBottomSheet = false }
                    )
                    AlKamelListItem(
                        title = "نسخ احتياطي فوري",
                        subtitle = "حفظ نسخة مستقلة في مجلد الكامل اونلاين برو",
                        leadingIcon = AlKamelIcons.Backup,
                        accentColor = ext.success,
                        onClick = { showBottomSheet = false }
                    )
                }
            }
        }
    }
}

@Composable
private fun ColorSwatchChip(label: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(AlKamelRadius.sm),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, AlKamelTheme.colors.cardBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(color)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
