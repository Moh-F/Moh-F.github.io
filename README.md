# Mofaro Store · متجر التطبيقات

متجر بشكل Google Play لكل تطبيقاتي، مع رابط قصير برقم لكل تطبيق يحمّل آخر إصدار مباشرة.

| الرقم | التطبيق | الرابط | رقم Downloader |
|---|---|---|---|
| 1 | FA IPTV (Android / Fire TV) | `moh-f.github.io/1` | `9463687` |
| 2 | Mawaqit Home (Android / Fire TV) | `moh-f.github.io/2` | `2854950` |
| 3 | Device Agent | `moh-f.github.io/3` | `6253470` |
| 4 | مواقيت الأذان | `moh-f.github.io/4` | `5697087` |
| 5 | FA IPTV لتلفاز Samsung (.wgt) | `moh-f.github.io/5` | `8412004` |
| 6 | Mawaqit Home لتلفاز Samsung (.wgt) | `moh-f.github.io/6` | `1599126` |

على Fire TV: ثبّت تطبيق **Downloader** واكتب فيه `moh-f.github.io/1` مثلاً.

## تطبيق المتجر
`android/`: تطبيق للجوال والتابلت و Android TV و Google TV و Fire TV يعرض كل التطبيقات، ويكشف المثبّت منها، ويثبّتها ويحدّثها ويزيلها. رابطه `moh-f.github.io/0` بعد أول إصدار.
يقرأ `catalog.json` الذي يكتبه بناء الموقع، فأي تطبيق يُضاف إلى `apps.json` يظهر فيه وحده. تفاصيله في `android/README.md`.

## كيف يعمل
- `apps.json` هو الملف الوحيد الذي تعدّله: كل تطبيق له رقم ثابت (`n`)، المستودع، نمط الوسم (`tag`) ونمط الملف (`asset`)، والاسم والوصف بالعربية والإنجليزية والألمانية.
- `scripts/build.mjs` يقرأ آخر إصدار لكل تطبيق من GitHub Releases ويكتب في `_site/`:
  الصفحة الرئيسية، صفحة لكل تطبيق (`/apps/<slug>/`)، صفحة تحويل لكل رقم (`/<n>/`)، و `links.json`.
- `.github/workflows/pages.yml` يبني وينشر على GitHub Pages عند كل تغيير، **كل 10 دقائق**، وعند التشغيل اليدوي.
  فالإصدار الجديد لأي تطبيق يظهر خلال 10 دقائق بدون أي تعديل هنا.

## إضافة تطبيق جديد: تلقائية
كل ساعة يفحص الـ workflow كل مستودعاتك العامة. أي مستودع (ليس fork ولا مؤرشف ولا في قائمة `exclude`) فيه إصدار يحمل ملف `.apk` أو `.wgt`
يُضاف للمتجر تلقائياً **برقم جديد** (الرقم التالي)، ويُحفظ في `apps.json` حتى لا يتغيّر أبداً. الاسم والوصف من اسم المستودع ووصفه، والأيقونة حرف ملوّن.
لتحسينه لاحقاً (اسم عربي، وصف، أيقونة في `icons/`) عدّل عنصره في `apps.json`. لإخفاء مستودع أضفه إلى `exclude`.

لا تغيّر أرقام التطبيقات الموجودة أبداً، فقد تكون مطبوعة أو محفوظة.

حقل اختياري `dl`: رقم Downloader من AFTVnews لهذا التطبيق، يظهر بجانب الرابط مع زر نسخ.

حقل اختياري `stores` يضيف أزرار المتاجر الرسمية، مثل:
`"stores": { "Google Play": "https://play.google.com/store/apps/details?id=...", "Amazon": "https://www.amazon.com/dp/..." }`

## الميزات وسجل الإصدارات
- **الميزات:** `content/<slug>.json` → `features` (أيقونة + عنوان وسطر بالعربية والإنجليزية والألمانية). أول 4 ظاهرة والباقي خلف «عرض كل الميزات».
- **سجل الإصدارات:** تلقائي. ملاحظات كل إصدار من GitHub Releases (ar --- en --- de)، والإصدارات بلا ملاحظات تُكمَّل من `CHANGELOG.md` في مستودع التطبيق (حقل `changelog`). أحدث إصدار مفتوح، و5 ظاهرة، والباقي خلف «كل الإصدارات».
- تطبيق بلا إصدارات مرقّمة (مثل Mawaqit Home: release `latest`) يكتب سجله في `content/<slug>.json` → `history`.

## شارة «تحديث» / «جديد» على الأيقونة
`assets/news.js`: «تحديث» لمدة 7 أيام بعد كل إصدار، و«جديد» لأول 14 يوماً من عمر التطبيق. تختفي بعد أن يفتح الزائر صفحة التطبيق وتعود مع الإصدار التالي.
يقرأ المتصفح آخر إصدار مباشرة من GitHub (كل 15 دقيقة كحد أقصى)، فلا تنتظر الشارة إعادة بناء الموقع، ويتحدّث معها الرقم وزر التثبيت.

## شروحات الاستخدام
- مصدر واحد لكل تطبيق: `content/guides/<slug>.json` (ar/en/de). منه تُبنى الصفحة `/apps/<slug>/guide/` والملف `/guides/<slug>.json` لشاشة «شرح الاستخدام» داخل التطبيق (`scripts/update-guide.mjs` في مستودع التطبيق ينسخه؛ موجودة في FA IPTV).
- كل موضوع: `id` ثابت (رابط مباشر مثل `/apps/fa-iptv/guide/#kids`)، عنوان، 1 إلى 6 خطوات قصيرة، و`note` اختياري. خطوة تخص جهازاً واحداً: `"on": "tv"` أو `"on": "phone"`.
- أسماء الأزرار تُكتب `[[مفتاح]]` وتُؤخذ من كود التطبيق نفسه. الأمر يكتبها، ومع `--check` يقول أي زر تغيّر اسمه أو حُذف:
  ```
  node scripts/guide-labels.mjs fa-iptv              ../FA-IPTV/app/src/main/res
  node scripts/guide-labels.mjs fa-iptv-samsung      ../FA-IPTV/tizen/js/strings.js
  node scripts/guide-labels.mjs device-agent         ../Device-Agent-app/app/src/main/java ../Device-Agent-app/app/src/main/assets/panel.html
  node scripts/guide-labels.mjs mawaqit-alathan      ../Mawaqit-Alathan/app/src/main/java
  node scripts/guide-labels.mjs mawaqit-home         ../Mawaqit-Home/app/src/main/java
  node scripts/guide-labels.mjs mawaqit-home-samsung ../Mawaqit-Home/tizen/js
  ```
- شكل المفتاح: اسم النص في `strings.xml` أو `strings.js`؛ وفي Kotlin `Names.copyLink` و`f.<مفتاح الإعداد>` و`section.<القسم>`؛ وفي صفحة تحكم Device Agent `page.<المفتاح>`.
- تطبيق واجهته عربية فقط (Mawaqit Home): `"ui": "ar"`، والأسماء تُكتب يدوياً: العربي كما في التطبيق حرفياً، و`en`/`de` = الترجمة ثم النص العربي. الأمر يتأكد أن النص العربي ما زال في الكود.
- عند تغيير ميزة: عدّل خطوتها، شغّل الأمر، وارفع `checked` إلى إصدار التطبيق. البناء يرفض شرحاً ناقص اللغة أو الأسماء.
- لا تُكتب إلا الميزات المنشورة، وبلا لقطات شاشة (تتقادم بسرعة).

## صفحات إضافية
- `/help/`: دليل التثبيت للمبتدئ (Fire TV، Google TV، الجوال، Samsung).
- `/apps/<slug>/privacy/`: من `content/privacy/<slug>.md` إن وُجد، وإلا `PRIVACY.md` من مستودع التطبيق.
- لقطات الشاشة: ضع الصور في `screens/<slug>/` (ترتيب حسب الاسم) وتظهر تلقائياً.
- `tvAsset`: نسخة أصغر للتلفاز (مثلاً `armeabi-v7a`)، يختارها الرابط القصير وزر التثبيت تلقائياً على Fire TV و Google TV.

## اختبار محلي
```
node --test                       # بدون إنترنت (scripts/fixture.json)
OFFLINE=1 node scripts/build.mjs  # يبني _site من البيانات المحفوظة
node scripts/build.mjs            # من GitHub مباشرة (GITHUB_TOKEN اختياري)
```

`scripts/qrcode.js`: Kazuhiko Arase, MIT.
