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

# WorkManager Workers instantiated via reflection
-keep public class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep public class * extends androidx.work.Worker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Preserve Dual-SIM SMS routing, incoming receivers, dispatch engine, and SQLite stores
-keep class ye.alkamel.cardsender.SimRouting { *; }
-keep class ye.alkamel.cardsender.SimResolutionResult { *; }
-keep class ye.alkamel.cardsender.ActiveSimSlotInfo { *; }
-keep class ye.alkamel.cardsender.SmsReceiver { *; }
-keep class ye.alkamel.cardsender.SmsDispatchEngine { *; }
-keep class ye.alkamel.cardsender.AutoWalletDb { *; }
-keep class ye.alkamel.cardsender.SmsArchiveDb { *; }

# Keep Telephony / SubscriptionManager reflective or OEM-accessed signatures intact
-keepclassmembers class android.telephony.SubscriptionManager { *; }
-keepclassmembers class android.telephony.SmsManager { *; }

# Room compatibility rules (preserves Room DB/DAO/Entity reflection if/when used)
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-dontwarn androidx.room.**

# Offline Ed25519 Licensing & BouncyCastle cryptographic primitives
-keep class ye.alkamel.cardsender.licensing.** { *; }
-keep class org.bouncycastle.crypto.signers.Ed25519Signer { *; }
-keep class org.bouncycastle.crypto.params.Ed25519PublicKeyParameters { *; }
-keep class org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters { *; }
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

# PDFBox Android (used for card PDF import / document handling)
-keep class com.tom_roush.pdfbox.** { *; }
-dontwarn com.tom_roush.pdfbox.**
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
