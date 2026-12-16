# PIIP Android (Mobile + Android TV)

نسخه اندروید (گوشی، تبلت و Android TV) با پشتیبانی کامل از پروتکل‌های **Xtream Codes**، **Stalker / Ministra (MAG250)**، **M3U / M3U8**، **EPG (Xtream / Stalker / XMLTV)**، **IPTV-org** و **زیرنویس آنلاین (OpenSubtitles + SubDL)**.

## ساخت خودکار فایل APK با GitHub Actions

1. یک مخزن (Repository) جدید در GitHub بسازید (مثلاً `piip-android`).
2. تمام فایل‌های داخل این پروژه را داخل مخزن آپلود یا Push کنید (به‌ویژه پوشه `.github/workflows/build-apk.yml`).
3. در گیت‌هاب وارد تب **Actions** شوید.
4. ورک‌فلو **Build PIIP Android APK** به‌صورت خودکار اجرا می‌شود (یا می‌توانید دکمه **Run workflow** را بزنید).
5. پس از اتمام بیلد (حدود ۲ تا ۳ دقیقه)، از پایین صفحه همان اجرا، بخش **Artifacts** فایل **`PIIP-Android-APK`** را دانلود و روی گوشی یا Android TV نصب کنید.
