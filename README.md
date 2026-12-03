# المستند الذكي (Smart Document)

تطبيق Android لتحويل المستندات المصوّرة وملفات PDF إلى محتوى رقمي قابل للتحرير، مع معالجة OCR وتصدير المستندات.

## المتطلبات

- Android Studio حديث مع Android SDK المتوافق مع API 36.
- JDK 21.
- Gradle 9.3.1 (يمكن استخدام Gradle Wrapper عند إضافته للمشروع).
- إعداد Firebase صالح للتشغيل الفعلي، بما في ذلك ملف `app/google-services.json` وإعدادات Firebase AI Logic وApp Check المطلوبة في مشروع Firebase.

> لا تضع مفاتيح الإنتاج أو ملفات الاعتماد السرية في Git. ملف Google Services الوهمي الذي ينشئه CI مخصص للترجمة والاختبارات فقط؛ لا يتيح تسجيل الدخول أو خدمات Firebase الفعلية.

## البناء محلياً

1. استنسخ المستودع وافتح مجلد المشروع في Android Studio.
2. أضف إعداد Firebase الحقيقي إلى `app/google-services.json` محلياً، وفق إعدادات مشروعك.
3. أنشئ ملف `debug.keystore` في جذر المشروع أو عدّل إعداد توقيع Debug محلياً بما يتوافق مع بيئتك.
4. نفّذ:

```bash
gradle --no-daemon testDebugUnitTest
gradle --no-daemon assembleDebug
```

ينتج APK التجريبي عادةً في:

```
app/build/outputs/apk/debug/
```

## التكامل المستمر وتنزيل APK

يعمل سير GitHub Actions المسمى **Android CI** عند الدفع إلى `main` أو الفروع المطابقة لـ `fix/**`، وكذلك عند فتح Pull Request باتجاه `main`.

يقوم السير بالآتي:
- إعداد JDK 21 وGradle 9.3.1.
- إنشاء إعداد Google Services وهمي للاختبارات والبناء فقط.
- إنشاء مفتاح Debug مؤقت داخل مساحة عمل CI.
- تشغيل اختبارات الوحدة والقبول.
- بناء APK من نوع Debug ورفعه كـ Artifact باسم `smart-document-debug-apk`.

للتنزيل: افتح تبويب **Actions** في GitHub، واختر تشغيل Android CI ناجحاً، ثم نزّل Artifact باسم `smart-document-debug-apk` واستخرج ملف APK من ZIP.

**تنبيه:** نسخة Debug مخصصة للتجربة وليست إصدار Release موقّعاً للنشر على Google Play.

## بناء إصدار Release موقّع عبر GitHub Actions

أُضيف سير **Android Release** ليعمل يدوياً فقط، ولا يبدأ تلقائياً عند كل تحديث. قبل تشغيله، افتح إعدادات المستودع **Settings → Secrets and variables → Actions** وأضف الأسرار التالية:

| اسم السر | المحتوى |
|---|---|
| `KEYSTORE_BASE64` | ملف رفع Android keystore بصيغة Base64 |
| `STORE_PASSWORD` | كلمة مرور keystore |
| `KEY_PASSWORD` | كلمة مرور المفتاح |
| `GOOGLE_SERVICES_JSON_BASE64` | محتوى ملف Firebase الحقيقي `app/google-services.json` بعد ترميزه Base64 |

يجب أن يحتوي ملف keystore على alias باسم `upload`، لأن إعداد توقيع Release في Gradle يستخدم هذا الاسم. احتفظ بنسخة احتياطية آمنة من ملف keystore وكلمات المرور؛ فقدان مفتاح الرفع قد يعقّد تحديث التطبيق المنشور. لا تضع هذه القيم في ملفات المستودع أو في رسائل Actions.

لإنشاء قيمة Base64 محلياً دون تعديل الملف الأصلي:

- Linux/macOS: `base64 -w 0 my-upload-key.jks` (قد يختلف الخيار على macOS؛ يمكن استخدام `base64 my-upload-key.jks | tr -d '\\n'`).
- PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("my-upload-key.jks"))`.

كرر الأمر لملف `google-services.json`، ثم أضف القيم الناتجة كأسرار في GitHub. بعد ذلك افتح **Actions → Android Release → Run workflow**. يتحقق السير من الأسرار وalias، ويشغّل الاختبارات، ثم يبني APK موقّعاً ويرفعه باسم `smart-document-release-apk`.

لا يمكن تشغيل إصدار Release بنجاح قبل توفير أسرار Firebase والتوقيع الصحيحة. نجاح سير البناء وحده لا يغني عن اختبار التطبيق على أجهزة فعلية أو استكمال متطلبات النشر وسياسات Google Play.

## اختبارات المعالجة والتصدير

تتضمن اختبارات القبول الحالية حالات للتحقق من:
- عدم توليد نص OCR وهمي عند فشل خدمة الرؤية.
- التعامل الآمن مع الصور والصفحات الكبيرة وحالات الصفحات الفارغة.
- منع التصدير عند فقدان الصفحات أو تكرارها أو بقاء صفحات في حالات معالجة غير مكتملة.
- تمييز معرّفات الصور داخل DOCX.
- تقسيم جداول PPTX الطويلة إلى شرائح متابعة دون إسقاط الصفوف.

## المساهمة

تُنفذ التعديلات عبر فروع وطلبات دمج مستقلة. لا تدمج التغييرات إلى `main` قبل مراجعتها والموافقة عليها.
