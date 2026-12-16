package ye.alkamel.cardsender.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ye.alkamel.cardsender.AutoWalletDb
import ye.alkamel.cardsender.BackgroundHelper
import ye.alkamel.cardsender.BuildConfig
import ye.alkamel.cardsender.ContactMap
import ye.alkamel.cardsender.ContestManager
import ye.alkamel.cardsender.ContestQuestionStatus
import ye.alkamel.cardsender.DelayedTransferManager
import ye.alkamel.cardsender.licensing.LicenseState
import ye.alkamel.cardsender.licensing.LicenseType
import ye.alkamel.cardsender.licensing.OfflineLicenseManager
import ye.alkamel.cardsender.LoanManager
import ye.alkamel.cardsender.R
import ye.alkamel.cardsender.RewardManager
import ye.alkamel.cardsender.SmsArchiveActivity
import ye.alkamel.cardsender.StorageConstants
import ye.alkamel.cardsender.SubscriberCreditManager
import ye.alkamel.cardsender.UnavailableCardManager
import ye.alkamel.cardsender.ui.components.AlKamelBrandedHeader
import ye.alkamel.cardsender.ui.components.FeatureActionCard
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.components.Surface3D
import ye.alkamel.cardsender.ui.components.ThemeModeSegmentedToggle
import ye.alkamel.cardsender.ui.navigation.AppRoute
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelColors
import ye.alkamel.cardsender.ui.theme.AlkamelDimens
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

@Composable
fun ServicesHubScreen(
    onOpenDrawer: () -> Unit,
    onNavigateSubRoute: (AppRoute) -> Unit,
    onDataChanged: () -> Unit = {},
    dataVersion: Int = 0,
    alertBadgeCount: Int = 0,
    onOpenQuickSend: () -> Unit = {}
) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    var refreshKey by remember { mutableIntStateOf(0) }
    var showLicenseSheet by remember { mutableStateOf(false) }
    val reloadToken = refreshKey + dataVersion

    val walletStats = remember(reloadToken) {
        runCatching {
            AutoWalletDb(context).use { db ->
                val list = db.getAllWallets()
                Triple(list.size, list.count { it.enabled }, db.getTotalSubscribersCount())
            }
        }.getOrDefault(Triple(0, 0, 0))
    }
    val activeLoans = remember(reloadToken) { LoanManager.activeLoans(context).size }
    val loanEnabled = remember(reloadToken) { LoanManager.isServiceEnabled(context) }
    val rewardEnabled = remember(reloadToken) { RewardManager.isEnabled(context) }
    val rewardRules = remember(reloadToken) { RewardManager.rules(context).count { it.enabled } }
    val contestStats = remember(reloadToken) {
        val qs = ContestManager.questions(context)
        val active = qs.count { it.status == ContestQuestionStatus.ACTIVE }
        val scheduled = qs.count { it.status == ContestQuestionStatus.SCHEDULED }
        val awarded = qs.sumOf { it.awardedCount }
        listOf(qs.size, active, awarded, scheduled)
    }
    val delayedVersion by DelayedTransferManager.changes.collectAsStateWithLifecycle()
    val delayedPendingAlerts = remember(reloadToken, delayedVersion) { DelayedTransferManager.pendingAlertsCount(context) }
    val delayedActiveGuards = remember(reloadToken, delayedVersion) { DelayedTransferManager.activeGuardsCount(context) }
    val creditVersion by SubscriberCreditManager.changes.collectAsStateWithLifecycle()
    val subscriberCreditStats = remember(reloadToken, creditVersion) {
        val positive = SubscriberCreditManager.allPositive(context)
        positive.size to positive.sumOf { it.balance }
    }
    val unavailableEnabled = remember(reloadToken) { UnavailableCardManager.isEnabled(context) }
    val mappedCount = remember(reloadToken) { ContactMap.all(context).size }
    val bgEnabled = remember(reloadToken) { BackgroundHelper.isIgnoringBatteryOptimizations(context) }
    val lastBackup = remember(reloadToken) {
        context.getSharedPreferences(StorageConstants.PREF_SETTINGS, Context.MODE_PRIVATE)
            .getString("last_backup", null)
    }
    val licenseState = remember(reloadToken) { OfflineLicenseManager.getLicenseState(context) }
    val licenseText = remember(reloadToken) { OfflineLicenseManager.statusSummary(context) }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelBrandedHeader(
            title = "الخدمات والإعدادات",
            subtitle = "v${BuildConfig.VERSION_NAME} • $licenseText",
            badgeCount = alertBadgeCount,
            drawerTag = "services_drawer_button",
            themeToggleTag = "services_theme_toggle_button",
            notificationsTag = "services_notifications_button",
            quickSendTag = "services_quick_send_button",
            onOpenDrawer = onOpenDrawer,
            onQuickSend = onOpenQuickSend,
            onOpenNotifications = { onNavigateSubRoute(AppRoute.Notifications) }
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(
                horizontal = AlkamelDimens.ScreenPadding,
                vertical = AlKamelSpacing.xs
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Compact 3D Profile & License Card matching HTML Screen 5 (keeps Loans card cleanly visible above fold)
            item {
                Surface3D(
                    cornerRadius = 20.dp,
                    enableTilt = true,
                    maxTiltAngle = 9f,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    onClick = { showLicenseSheet = true },
                    tag = "services_license_profile_card"
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .shadow(8.dp, CircleShape, ambientColor = AlkamelColors.BrandBlue.copy(alpha = 0.4f))
                                .clip(CircleShape)
                                .background(AlkamelColors.ProfileAvatar3DGradient),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "ك",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Black,
                                color = Color.White
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "الكامل اونلاين برو",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "الإصدار الاحترافي v${BuildConfig.VERSION_NAME} • $licenseText",
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val activeBadgeLabel = when (licenseState) {
                            is LicenseState.Active -> if (licenseState.type == LicenseType.LIFETIME) "مدى الحياة" else "مفعّل"
                            else -> "غير مفعّل"
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ext.brandOrange.copy(alpha = if (ext.isDark) 0.16f else 0.12f),
                            border = BorderStroke(1.dp, ext.brandOrange.copy(alpha = if (ext.isDark) 0.36f else 0.48f))
                        ) {
                            Text(
                                text = activeBadgeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = ext.brandOrange,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            // 3D Dark / Light Mode Segmented Toggle
            item {
                ThemeModeSegmentedToggle(
                    modifier = Modifier.fillMaxWidth(),
                    tag = "services_theme_mode_toggle"
                )
            }

            item { SectionHeader(title = "خدمات العملاء التلقائية") }

            item {
                val (totalWallets, activeWallets, totalSubs) = walletStats
                FeatureActionCard(
                    title = "إدارة المحافظ والتحويلات التلقائية",
                    subtitle = if (totalWallets > 0) {
                        "${ArabicTextFormat.number(activeWallets)} محفظة نشطة • ${ArabicTextFormat.number(totalSubs)} مشترك • مرتبطة بالمخزون"
                    } else {
                        "إضافة محافظ بتبويبات مستقلة واستخراج المشتركين وإرسال الكروت تلقائياً"
                    },
                    icon = AlKamelIcons.Loans,
                    badgeText = if (totalWallets > 0) "${ArabicTextFormat.number(totalWallets)} محفظة" else "جديد",
                    accentColor = ext.brandOrange,
                    onClick = { onNavigateSubRoute(AppRoute.AutoWallets) },
                    tag = "services_auto_wallets_card"
                )
            }

            item {
                FeatureActionCard(
                    title = "سلفني والمتسلفون",
                    subtitle = if (loanEnabled) "صرف السلف مفعّل • التحصيل التلقائي نشط"
                    else "صرف السلف الجديدة متوقف • التحصيل مستمر",
                    icon = AlKamelIcons.Collection,
                    badgeText = "${ArabicTextFormat.number(activeLoans)} نشطة",
                    accentColor = ext.brandBlue,
                    onClick = { onNavigateSubRoute(AppRoute.Loans) },
                    tag = "services_loans_card"
                )
            }

            item {
                val (creditSubsCount, creditTotal) = subscriberCreditStats
                FeatureActionCard(
                    title = "رصيد المشتركين",
                    subtitle = if (creditSubsCount > 0) {
                        "${ArabicTextFormat.number(creditSubsCount)} مشترك • إجمالي ${ArabicTextFormat.riyal(creditTotal)} • استيفاء تلقائي عبر الشريحة 1"
                    } else {
                        "عرض وإدارة الأرصدة الدائنة للمشتركين وسجل الحركات والتسوية اليدوية"
                    },
                    icon = AlKamelIcons.Subscribers,
                    badgeText = if (creditSubsCount > 0) "${ArabicTextFormat.number(creditSubsCount)} مشترك" else "مستقل",
                    accentColor = ext.success,
                    onClick = { onNavigateSubRoute(AppRoute.SubscriberCredits) },
                    tag = "services_subscriber_credits_card"
                )
            }

            item {
                FeatureActionCard(
                    title = "برنامج اجمع واربح",
                    subtitle = if (rewardEnabled) "مفعّل • ${ArabicTextFormat.number(rewardRules)} قاعدة مكافآت"
                    else "متوقف حالياً • ${ArabicTextFormat.number(rewardRules)} قاعدة محفوظة",
                    icon = AlKamelIcons.Rewards,
                    badgeText = if (rewardEnabled) "مفعّل" else "متوقف",
                    accentColor = ext.brandOrange,
                    onClick = { onNavigateSubRoute(AppRoute.CollectAndWin) },
                    tag = "services_rewards_card"
                )
            }

            item {
                val totalContests = contestStats[0]
                val activeContests = contestStats[1]
                val totalWinners = contestStats[2]
                val scheduledContests = contestStats[3]
                FeatureActionCard(
                    title = "المسابقة والجوائز",
                    subtitle = if (totalContests > 0) {
                        val schedPart = if (scheduledContests > 0) " • ${ArabicTextFormat.number(scheduledContests)} مجدول" else ""
                        "${ArabicTextFormat.number(activeContests)} نشط$schedPart • ${ArabicTextFormat.number(totalWinners)} فائز تم صرف جائزته • فرز تلقائي"
                    } else {
                        "إدارة أسئلة المسابقة والمؤهلين (10 كروت تحويل) والجدولة وصرف الجوائز تلقائياً"
                    },
                    icon = AlKamelIcons.Contest,
                    badgeText = when {
                        activeContests > 0 -> "${ArabicTextFormat.number(activeContests)} نشط"
                        scheduledContests > 0 -> "${ArabicTextFormat.number(scheduledContests)} مجدول"
                        else -> "جديد"
                    },
                    accentColor = ext.brandOrange,
                    onClick = { onNavigateSubRoute(AppRoute.Contests) },
                    tag = "services_contests_card"
                )
            }

            item {
                FeatureActionCard(
                    title = "الحوالات المتأخرة",
                    subtitle = when {
                        delayedPendingAlerts > 0 -> "⚠️ ${ArabicTextFormat.number(delayedPendingAlerts)} إشعار متأخر بانتظار قرارك (سماح / رفض)"
                        delayedActiveGuards > 0 -> "${ArabicTextFormat.number(delayedActiveGuards)} حماية نشطة ضد تكرار إشعار المحفظة المتأخر"
                        else -> "صرف يدوي فوري وتنبيه تلقائي بالخلفية لمنع إرسال كرت ثاني عند تأخر الإشعار"
                    },
                    icon = AlKamelIcons.Warning,
                    badgeText = when {
                        delayedPendingAlerts > 0 -> "${ArabicTextFormat.number(delayedPendingAlerts)} تنبيه"
                        delayedActiveGuards > 0 -> "${ArabicTextFormat.number(delayedActiveGuards)} محمي"
                        else -> "جديد"
                    },
                    accentColor = if (delayedPendingAlerts > 0) ext.brandRed else ext.brandOrange,
                    onClick = { onNavigateSubRoute(AppRoute.DelayedTransfers) },
                    tag = "services_delayed_transfers_card"
                )
            }

            item {
                FeatureActionCard(
                    title = "الكروت غير المتوفرة",
                    subtitle = if (unavailableEnabled) "إشعار الاعتذار التلقائي (< 500 ريال) مفعّل"
                    else "إشعار عدم التوفر متوقف حالياً",
                    icon = AlKamelIcons.Unavailable,
                    badgeText = if (unavailableEnabled) "مفعّل" else "متوقف",
                    accentColor = ext.brandRed,
                    onClick = { onNavigateSubRoute(AppRoute.UnavailableCards) },
                    tag = "services_unavailable_card"
                )
            }

            item {
                FeatureActionCard(
                    title = "ربط الأرقام البديلة (جيب)",
                    subtitle = "تحويل أرقام المحفظة تلقائياً لأرقام العملاء مع الملاحظات ونسخ الروابط",
                    icon = AlKamelIcons.AlternateNumbers,
                    badgeText = ArabicTextFormat.number(mappedCount),
                    accentColor = ext.brandRed,
                    onClick = { onNavigateSubRoute(AppRoute.AlternateNumbers) },
                    tag = "services_contacts_card"
                )
            }

            item { SectionHeader(title = "إعدادات الرسائل والمخزون") }

            item {
                FeatureActionCard(
                    title = "إعدادات نص رسالة الكرت",
                    subtitle = "تخصيص قالب رسالة إرسال الكرت بحد أقصى 44 حرفاً",
                    icon = AlKamelIcons.SmsTemplate,
                    accentColor = AlkamelColors.BrandOrangeBright,
                    onClick = { onNavigateSubRoute(AppRoute.MessageSettings) },
                    tag = "services_messages_card"
                )
            }

            item {
                FeatureActionCard(
                    title = "صيغ رسائل المحافظ المخصصة",
                    subtitle = "إدارة وحفظ صيغ المحافظ المخصصة على الجهاز",
                    icon = AlKamelIcons.CustomFormats,
                    accentColor = AlkamelColors.BrandBlueBright,
                    onClick = { onNavigateSubRoute(AppRoute.CustomWalletFormats) },
                    tag = "services_formats_card"
                )
            }

            item {
                FeatureActionCard(
                    title = "تنبيهات انخفاض المخزون",
                    subtitle = "تحديد الحد الأدنى للتنبيه لكل فئة في المخزون",
                    icon = AlKamelIcons.StockAlert,
                    accentColor = AlkamelColors.BrandRed,
                    onClick = { onNavigateSubRoute(AppRoute.StockAlerts) },
                    tag = "services_alerts_card"
                )
            }

            item {
                FeatureActionCard(
                    title = "بادئات فئات الكروت",
                    subtitle = "حماية إضافة الكروت وفق بادئة كل فئة في المخزون",
                    icon = AlKamelIcons.Prefixes,
                    accentColor = AlkamelColors.BrandBlueBright,
                    onClick = { onNavigateSubRoute(AppRoute.CategoryPrefixes) },
                    tag = "services_prefixes_card"
                )
            }

            item { SectionHeader(title = "النسخ الاحتياطي والنظام") }

            item {
                FeatureActionCard(
                    title = "النسخ الاحتياطي والاستعادة المستقلة",
                    subtitle = if (!lastBackup.isNullOrBlank()) "آخر نسخة: ${ArabicTextFormat.ltr(lastBackup)}"
                    else "مسار مستقل + نسخ كل 12 ساعة + نسخ ربط الأرقام",
                    icon = AlKamelIcons.Backup,
                    accentColor = AlkamelColors.BrandBlueBright,
                    onClick = { onNavigateSubRoute(AppRoute.Backup) },
                    tag = "services_backup_card"
                )
            }

            item {
                FeatureActionCard(
                    title = stringResource(R.string.action_open_sms_archive),
                    subtitle = "أرشيف أحدث 5 رسائل صادرة لكل شخص مطابقة لصيغة إرسال الكروت",
                    icon = AlKamelIcons.SmsArchive,
                    accentColor = AlkamelColors.BrandOrangeBright,
                    onClick = { context.startActivity(Intent(context, SmsArchiveActivity::class.java)) },
                    tag = "services_sms_archive_card"
                )
            }

            item {
                FeatureActionCard(
                    title = "تحسين العمل في الخلفية",
                    subtitle = if (bgEnabled) "التطبيق مستثنى من قيود البطارية بنجاح"
                    else "اضغط للاستثناء وضمان عمل الاستقبال الخلفي",
                    icon = AlKamelIcons.Battery,
                    badgeText = if (bgEnabled) "مفعّل" else "مطلوب",
                    accentColor = if (bgEnabled) ext.success else AlkamelColors.BrandOrangeBright,
                    onClick = { BackgroundHelper.openBatteryOptimizationSettings(context) },
                    tag = "services_battery_card"
                )
            }

            item {
                val licenseBadge = when (licenseState) {
                    is LicenseState.Active -> if (licenseState.type == LicenseType.LIFETIME) "مدى الحياة" else "مدة محددة"
                    is LicenseState.Expired -> "منتهي"
                    else -> "غير مفعّل"
                }
                FeatureActionCard(
                    title = "حالة الترخيص والتفعيل الأوفلاين",
                    subtitle = licenseText,
                    icon = AlKamelIcons.License,
                    badgeText = licenseBadge,
                    accentColor = when (licenseState) {
                        is LicenseState.Active -> ext.success
                        else -> ext.brandOrange
                    },
                    onClick = { showLicenseSheet = true },
                    tag = "services_license_status_card"
                )
            }

            item {
                FeatureActionCard(
                    title = "معاينة نظام التصميم 3D والهوية",
                    subtitle = "الألوان الثلاثية والبطاقات ثلاثية الأبعاد والوضع الداكن والفاتح",
                    icon = AlKamelIcons.DesignSystem,
                    accentColor = AlkamelColors.BrandRed,
                    onClick = { onNavigateSubRoute(AppRoute.DesignSystemPreview) },
                    tag = "services_design_system_card"
                )
            }

            item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
        }
    }

    if (showLicenseSheet) {
        LicenseDetailsBottomSheet(
            onDismiss = { showLicenseSheet = false },
            onLicenseUpdated = {
                refreshKey++
                onDataChanged()
            }
        )
    }
}
