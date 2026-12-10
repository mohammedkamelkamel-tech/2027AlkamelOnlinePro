# الكامل اونلاين برو (Alkamel Online Pro)

تطبيق أندرويد مستقل ومُعاد تصميمه بالكامل بـ **Kotlin + Jetpack Compose + Material 3** لإدارة ومراقبة مبيعات كروت الشبكة التلقائية عبر محافظ **Jawali** و **Jaib**، مع الحفاظ الكامل على منطق العمل الأصلي (`v1.21.0`) وعزل 100% للبيانات والهوية عن أي إصدار سابق.

---

## 1. هوية التطبيق ومعلومات الإصدار

| البند | القيمة |
| :--- | :--- |
| **اسم التطبيق** | الكامل اونلاين برو |
| **اسم المشروع** | `AlkamelOnlinePro` |
| **Application ID (Package Name)** | `ye.alkamel.sales` |
| **Namespace الداخلي** | `ye.alkamel.cardsender` *(للحفاظ على استقرار استيراد الموارد دون مشاركة الحزمة)* |
| **Version Name** | `1.0.0` |
| **Version Code** | `1` |
| **الحد الأدنى لنظام أندرويد** | Android 7.0 (`minSdk = 24`) |
| **الإصدار المستهدف** | Android 15 (`targetSdk = 35`, `compileSdk = 35`) |
| **اللغة والاتجاه** | العربية الكاملة مع فرض `RTL` وعزل الأرقام والهواتف `LTR` |

> **الاستقلال الكامل**: التطبيق مستقل تمامًا عن `ye.alkamel.cardsender`؛ يمكن تثبيت التطبيقين معًا على نفس الهاتف دون أي تعارض في قواعد البيانات أو الملفات أو الإعدادات أو قنوات الإشعارات أو مهام `WorkManager` (جميعها معزولة داخل `StorageConstants.kt` ببادئة `alkamel_sales_*` و`ye.alkamel.sales`).

---

## 2. بنية المشروع وتنظيم الملفات

```text
app/src/main/java/ye/alkamel/cardsender/
├── MainActivity.kt                  # نقطة الدخول، فرض RTL، بوابة التفعيل، جدولة WorkManager
├── SmsArchiveActivity.kt            # شاشة أرشيف SMS المستقلة (قراءة فقط + Dispatchers.IO)
├── StorageConstants.kt              # جميع أسماء الملفات وقواعد البيانات وSharedPreferences المعزولة
├── CardStore.kt                     # مخزون الكروت (SIM1/SIM2)، الفئات، المبيعات، منع التكرار
├── PendingQueue.kt                  # طابور الحوالات المعلقة، وضع الصيانة، الحفظ الذري
├── CardQueueProcessor.kt            # معالج الطابور المتسلسل ومنع الإرسال المزدوج
├── OperationLog.kt                  # سجل العمليات المباشر (PROCESSING / REVIEW / SENT / FAILED)
├── SmsReceiver.kt / SmsSentReceiver.kt / CardSmsSender.kt
├── LoanManager.kt / LoanSmsSentReceiver.kt / SaleCounter.kt
├── RewardManager.kt / RewardGiftSender.kt / RewardGiftSentReceiver.kt
├── UnavailableCardManager.kt / UnavailableNoticeSender.kt / UnavailableNoticeSentReceiver.kt
├── ContactMap.kt / SimRouting.kt / SmsDedup.kt / ServiceControl.kt
├── StockNotification.kt / BackupManager.kt / BackupWorker.kt / BootReceiver.kt
├── BackgroundHelper.kt / LicenseManager.kt / SmsArchive.kt
└── ui/
    ├── theme/                       # نظام التصميم (Colors, Typography, Shapes, Spacing, Motion, Icons, Theme)
    ├── components/                  # المكونات الموحدة (Buttons, Cards, Inputs, Feedback, TopBar, SimSelector)
    ├── navigation/                  # AppRoute (@Serializable), AlKamelNavHost, AlKamelNavigationDrawer
    ├── viewmodel/                   # DashboardViewModel (تحميل غير متزامن + refreshOnResume)
    └── screens/                     # 22 شاشة Jetpack Compose متكاملة (الرئيسية + 4 تبويبات + 17 شاشة فرعية)
```

---

## 3. طريقة البناء والاختبار محليًا

> يتطلب المشروع **JDK 17** و **Android SDK 35** و **Gradle 8.9+**.

```bash
# تشغيل جميع اختبارات ضمان الجودة (36 اختبار Robolectric للوظائف والواجهات والبيانات والترحيل والأداء)
gradle :app:testDebugUnitTest

# بناء نظيف لإنتاج Debug APK
gradle clean :app:assembleDebug

# بناء Release APK (مع تفعيل R8 وتقليص الموارد)
gradle :app:assembleRelease
```

مسارات المخرجات:
- **Debug APK**: `app/build/outputs/apk/debug/app-debug.apk`
- **Release APK**: `app/build/outputs/apk/release/app-release.apk`

---

## 4. إصدار تحديث مستقبلي بأمان (بدون فقدان البيانات)

لضمان قبول Android لتثبيت التحديث مباشرة فوق الإصدار السابق دون إزالة التطبيق أو فقدان أي بيانات:

1. **لا تغيّر أبدًا `applicationId`** — يجب أن يبقى دائمًا `"ye.alkamel.sales"` في `app/build.gradle.kts`.
2. **لا تغيّر أبدًا مفتاح التوقيع (Signing Keystore)** — أي تغيير في الشهادة سيمنع التحديث المباشر.
3. **ارفع `versionCode`** بمقدار `+1` على الأقل في كل إصدار جديد (`1 → 2 → 3 ...`).
4. **حدّث `versionName`** وفق الترقيم الدلالي (مثال: `1.0.0 → 1.0.1` أو `1.1.0`).
5. **لا تغيّر أي ثابت داخل `StorageConstants.kt`** حتى تظل الملفات وقواعد البيانات والتفضيلات متطابقة بين الإصدارات.

---

## 5. إدارة وحماية مفتاح التوقيع (Signing Key)

يدعم `app/build.gradle.kts` التوقيع الآمن عبر متغيرات البيئة (دون حفظ أي أسرار في الكود أو المستودع):

- `ALKAMEL_SALES_KEYSTORE_PATH`: المسار المحلي لملف `.jks` أو `.keystore`
- `ALKAMEL_SALES_STORE_PASSWORD`: كلمة مرور مخزن المفاتيح
- `ALKAMEL_SALES_KEY_ALIAS`: الاسم المستعار للمفتاح
- `ALKAMEL_SALES_KEY_PASSWORD`: كلمة مرور المفتاح

### قواعد الأمان الإلزامية
1. **لا تضع أبدًا** ملف `.jks` أو كلمات المرور داخل مجلد المشروع أو في ملفات ZIP أو على GitHub (ملف `.gitignore` يحظر `*.jks` و`*.keystore` و`signing.properties` تلقائيًا).
2. **احفظ نسختين احتياطيتين مشفرتين** من ملف Keystore مع كلمة المرور والـ Alias في مكانين آمنين منفصلين (مثل مدير كلمات مرور + وحدة تخزين خارجية مشفرة).
3. **في البناء السحابي (GitHub Actions)**: أضف الأسرار الأربعة في `Settings → Secrets and variables → Actions`:
   - `ALKAMEL_SALES_KEYSTORE_BASE64` (المحتوى المشفر بـ `base64` لملف `.jks`)
   - `ALKAMEL_SALES_STORE_PASSWORD`
   - `ALKAMEL_SALES_KEY_ALIAS`
   - `ALKAMEL_SALES_KEY_PASSWORD`
   يقوم سير العمل `.github/workflows/build.yml` بفك تشفير المفتاح مؤقتًا داخل `$RUNNER_TEMP` ثم حذفه تلقائيًا فور انتهاء البناء.
4. **تنبيه حرج**: فقدان مفتاح التوقيع يعني استحالة تثبيت تحديثات فوق النسخة المثبتة مسبقًا لدى المستخدمين.

---

## 6. سياسة الترحيل (Migration) والنسخ الاحتياطي

### قواعد ترحيل قاعدة البيانات والملفات
- قاعدة أرشيف الرسائل (`alkamel_sales_sms_archive.db`) تستخدم ترحيلًا **غير هدام** (`onUpgrade`)؛ يُمنع تمامًا استخدام `DROP TABLE` أو مسح ملفات المستخدم عند رفع رقم الإصدار.
- أي أعمدة جديدة مستقبلًا تُضاف عبر `ALTER TABLE ... ADD COLUMN ...` داخل `onUpgrade` مع الحفاظ على جميع السجلات.
- ملف الطابور (`alkamel_sales_pending.queue`) يدعم الكتابة الذرية (`.tmp → renameTo`) وقراءة السجلات الأقدم بتوافق رجعي.

### النسخ الاحتياطي والاستعادة
- **النسخ الكامل (ZIP)**: عبر `BackupManager` (يدويًا أو تلقائيًا كل 12 ساعة عبر `BackupWorker`) ويشمل المخزون والمبيعات والروابط والإعدادات، مع **استثناء حماية الترخيص (`PREF_LICENSE`)** عند الاستعادة ليبقى التفعيل مرتبطًا بالجهاز.
- **نسخ أرشيف SMS**: عبر `SmsArchiveBackup` مع `PRAGMA wal_checkpoint(FULL)` والتحقق الآلي بـ `PRAGMA quick_check` قبل اعتماد الملف، واستعادة ذرية آمنة مع ملف رجوع `.previous`.

---

## 7. إضافة شاشات أو ميزات مستقبلية بأمان

1. أضف المسار الجديد كـ `@Serializable` داخل `ui/navigation/AppRoute.kt` واربطه في `AlKamelNavHost.kt`.
2. أنشئ الشاشة داخل `ui/screens/` باستخدام مكونات `ui/components/` ورموز `AlKamelTheme` فقط (دون ألوان ثابتة).
3. حافظ على فصل منطق العمل في الكلاسات الأساسية، واستدعِ `onDataChanged()` بعد أي تعديل لتحديث المؤشرات تلقائيًا.
4. أضف اختبارات Robolectric في `app/src/test/` وتحقق بنجاح `gradle :app:testDebugUnitTest` قبل أي إصدار.
