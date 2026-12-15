# بارگذاری Shina Android 2.0.0 در مخزن موجود shina-android

## قبل از شروع
- مخزن `shina-android` باید Private باشد.
- از پوشهٔ فعلی نسخهٔ ۱.۳.۰ نسخهٔ پشتیبان داشته باشید.
- کلید Hibana، رمز حساب، Tailscale Node Key، Debug Token یا هر رمز دیگری را در GitHub یا فایل ZIP قرار ندهید.

## بارگذاری

۱. فایل `Shina_Android_2.0.0_FAST_READY.zip` را در ویندوز دانلود و Extract کنید.
۲. در GitHub مخزن `shina-android` را باز کنید.
۳. از ریشهٔ مخزن روی **Add file → Upload files** بزنید.
۴. محتویات ZIP را با همان ساختار پوشه‌ها انتخاب و بارگذاری کنید. در ریشهٔ مخزن باید دو مورد مهم دیده شود:
   - `.github/workflows/main.yml`
   - `Shina_Android_1.3.0_Tailscale_Hibana_READY/`
۵. پوشهٔ پروژهٔ اندروید را باز نکنید و فایل‌های داخل آن را مستقیماً در ریشهٔ مخزن نریزید.
۶. اگر GitHub پرسید فایل همنام را جایگزین کند، جایگزینی فایل‌های سورس نسخهٔ قبلی را تأیید کنید.
۷. روی **Commit changes** بزنید و `Commit directly to the main branch` را انتخاب کنید.

## ساخت APK

۱. وارد **Actions** شوید.
۲. اجرای `Build Shina Android 2.0.0 Debug APK` را باز کنید.
۳. منتظر علامت سبز بمانید. اگر قرمز شد، اولین خطای واقعی بالاتر از `BUILD FAILED` را باز کنید.
۴. در اجرای سبز، از قسمت Artifacts فایل `Shina-Android-APK` را دانلود کنید.
۵. ZIP را استخراج کنید و `app-debug.apk` را پیدا کنید.

## نکتهٔ مهم ساخت

پوشهٔ داخلی عمداً با نام قدیمی `Shina_Android_1.3.0_Tailscale_Hibana_READY` نگه داشته شده تا workflow فعلی مخزن همچنان همان مسیر را پیدا کند. نسخهٔ واقعی برنامه ۲.۰.۰ است و در `app/build.gradle.kts` ثبت شده است.
