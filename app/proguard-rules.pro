# ==============================================================================
# Alkamel Online Pro (ye.alkamel.sales / ye.alkamel.cardsender)
# Production R8 / ProGuard Rules (isMinifyEnabled = true, isShrinkResources = true)
# ==============================================================================

# Keep Android core components (Activities, Services, BroadcastReceivers, Providers, Application)
-keep public class * extends android.app.Application { public <init>(); }
-keep public class * extends android.app.Activity { public <init>(); }
-keep public class * extends android.content.BroadcastReceiver { public <init>(); }
-keep public class * extends android.app.Service { public <init>(); }
-keep public class * extends android.content.ContentProvider { public <init>(); }
-keepclassmembers class * implements android.os.Parcelable { public static ** CREATOR; }
-keepclassmembers class * implements java.io.Serializable { static final long serialVersionUID; }

# WorkManager Workers instantiated via reflection (BackupWorker, CardQueueFlushWorker, ContestSettlementWorker, etc.)
-keep public class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep public class * extends androidx.work.Worker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Preserve Default-SIM SMS routing, incoming receivers, card dispensing, anti-duplication,
# 69-char message templates, loans, surplus credit, delayed transfers, rewards, contests, and backup stores
-keep class ye.alkamel.cardsender.SimRouting { *; }
-keep class ye.alkamel.cardsender.SimResolutionResult { *; }
-keep class ye.alkamel.cardsender.SmsReceiver { *; }
-keep class ye.alkamel.cardsender.SmsDispatchEngine { *; }
-keep class ye.alkamel.cardsender.SmsDedup { *; }
-keep class ye.alkamel.cardsender.IncomingSmsReconciler { *; }
-keep class ye.alkamel.cardsender.CardStore { *; }
-keep class ye.alkamel.cardsender.CardQueueProcessor { *; }
-keep class ye.alkamel.cardsender.CardSmsSender { *; }
-keep class ye.alkamel.cardsender.CardMessageTemplates { *; }
-keep class ye.alkamel.cardsender.SalafniMessageTemplates { *; }
-keep class ye.alkamel.cardsender.SalafniMessageTemplateKey { *; }
-keep class ye.alkamel.cardsender.PendingQueue { *; }
-keep class ye.alkamel.cardsender.OperationLog { *; }
-keep class ye.alkamel.cardsender.SaleCounter { *; }
-keep class ye.alkamel.cardsender.AutoWalletDb { *; }
-keep class ye.alkamel.cardsender.AutoWalletCardLock { *; }
-keep class ye.alkamel.cardsender.WalletTransferEngine { *; }
-keep class ye.alkamel.cardsender.WalletMessageParser { *; }
-keep class ye.alkamel.cardsender.WalletSmsSender { *; }
-keep class ye.alkamel.cardsender.DelayedTransferManager { *; }
-keep class ye.alkamel.cardsender.DelayedTransferSmsSender { *; }
-keep class ye.alkamel.cardsender.LoanManager { *; }
-keep class ye.alkamel.cardsender.SubscriberCreditManager { *; }
-keep class ye.alkamel.cardsender.RewardManager { *; }
-keep class ye.alkamel.cardsender.ContestManager { *; }
-keep class ye.alkamel.cardsender.UnavailableCardManager { *; }
-keep class ye.alkamel.cardsender.BackupManager { *; }
-keep class ye.alkamel.cardsender.SmsArchiveDb { *; }
-keep class ye.alkamel.cardsender.ContactMap { *; }

# Keep Telephony / SubscriptionManager reflective or OEM-accessed signatures intact
-keepclassmembers class android.telephony.SubscriptionManager { *; }
-keepclassmembers class android.telephony.SmsManager { *; }

# Room & Biometric compatibility rules (preserves reflective classes/callbacks if referenced)
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-dontwarn androidx.room.**
-keep class androidx.biometric.** { *; }
-dontwarn androidx.biometric.**

# Offline Ed25519 Licensing & BouncyCastle cryptographic primitives (tree-shakes unused BC algorithms)
-keep class ye.alkamel.cardsender.licensing.** { *; }
-keep class org.bouncycastle.crypto.signers.Ed25519Signer { *; }
-keep class org.bouncycastle.crypto.params.Ed25519PublicKeyParameters { *; }
-keep class org.bouncycastle.math.ec.rfc8032.** { *; }
-dontwarn org.bouncycastle.**

# Kotlinx Serialization & Type-Safe Navigation Compose Routes
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-keep class ye.alkamel.cardsender.ui.navigation.AppRoute { *; }
-keep class ye.alkamel.cardsender.ui.navigation.AppRoute$** { *; }
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
-keep,includedescriptorclasses class **$serializer { *; }
-keepclassmembers class * {
    *** Companion;
}
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}

# PDFBox Android: keep only text-extraction & font/filter entry points used by AddCardsScreen
# so R8 can safely strip unused PDF rendering, creation, signing, and graphics classes.
-keep class com.tom_roush.pdfbox.android.PDFBoxResourceLoader { *; }
-keep class com.tom_roush.pdfbox.pdmodel.PDDocument { *; }
-keep class com.tom_roush.pdfbox.text.PDFTextStripper { *; }
-keep class com.tom_roush.pdfbox.pdmodel.font.encoding.** { *; }
-keep class com.tom_roush.pdfbox.filter.** { *; }
-keep class com.tom_roush.fontbox.cmap.** { *; }
-dontwarn com.tom_roush.pdfbox.**
-dontwarn com.tom_roush.fontbox.**
-dontwarn com.gemalto.jp2.**
-dontwarn org.apache.commons.logging.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**

# Strip verbose/debug/info logs in release builds while retaining warnings and errors
-assumenosideeffects class android.util.Log {
    public static *** d(...);
    public static *** v(...);
    public static *** i(...);
}
