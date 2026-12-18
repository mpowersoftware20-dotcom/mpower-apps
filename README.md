# M Power POS — التطبيقات (APK + EXE)

غلاف تطبيقات **M Power POS** من **M Power Software**.

- 📱 `android/` — تطبيق أندرويد (APK) بيفتح البرنامج من `mpower-pos`، وداتاه متخزنة جواه.
- 💻 `desktop/` — برنامج ويندوز (EXE) بيفتح البرنامج من `mpower-pos-pc`، ونسخة لويندوز 7.

## تحديث البرنامج (الديزاين والمميزات)
ارفع `index.html` على `mpower-pos` و `mpower-pos-pc` زي العادة — كل التطبيقات بتتحدّث لوحدها.

## بناء نسخة جديدة من التطبيقات نفسها (نادراً)
**Actions ← بناء تطبيقات M Power ← Run workflow**
والملفات بتنزل في **Releases**:
- `MPowerPOS.apk` — أندرويد
- `MPowerPOS-Setup.exe` — ويندوز 10 / 11
- `MPowerPOS-Win7-Setup.exe` — ويندوز 7 / 8

لينكات التنزيل الثابتة:
- https://github.com/mpowersoftware20-dotcom/mpower-apps/releases/latest/download/MPowerPOS.apk
- https://github.com/mpowersoftware20-dotcom/mpower-apps/releases/latest/download/MPowerPOS-Setup.exe
- https://github.com/mpowersoftware20-dotcom/mpower-apps/releases/latest/download/MPowerPOS-Win7-Setup.exe

## مطلوب مرة واحدة
Secret اسمه `ANDROID_KEYSTORE` (مفتاح توقيع الأندرويد) — **احتفظ بنسخة منه في مكان أمين**.
