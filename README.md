# PataScan

মোবাইলের ক্যামেরা দিয়ে কাগজপত্র স্ক্যান করার অ্যান্ড্রয়েড অ্যাপ। পুরোটাই অফলাইনে চলে: অ্যাপের ইন্টারনেট
ব্যবহারের অনুমতিই নেই, আর সব স্ক্যান শুধু ফোনেই থাকে।

*An offline Android document scanner. Everything below runs on the phone; the app does not hold the
internet permission and takes no part in cloud backups.*

## যা যা করা যায়

- **স্ক্যান:** কাগজের কিনারা নিজে খুঁজে নেয়, সোজা করে, ছায়া মুছে পরিষ্কার করে। একবারে অনেক পাতা তোলা যায়।
- **বিশেষ মোড:** আইডি কার্ড (দুই পিঠ এক A4 পাতায়), বই, স্লাইড, হোয়াইটবোর্ড, তারিখ-সময়সহ ছবি, পাসপোর্ট সাইজ ছবি, QR ও বারকোড।
- **লেখা পড়া (OCR):** বাংলা ও ইংরেজি, ইন্টারনেট ছাড়াই।
- **ফাইল তৈরি:** PDF, লেখা খোঁজা যায় এমন PDF, পাসওয়ার্ড দেওয়া PDF, ছোট আকারের PDF, Word, Excel, PowerPoint, TXT, JPG।
- **PDF-এর কাজ:** জোড়া লাগানো, পাতা আলাদা করা, পাতার ক্রম বদলানো, স্বাক্ষর, জলছাপ, লেখা বা কলমের দাগ মোছা, প্রিন্ট।
- **গোছানো:** ফোল্ডার, নাম ও লেখার ভেতরে খোঁজা, Recently deleted, ব্যাকআপ ফাইল তৈরি ও ফেরত আনা।
- **চেহারা:** সাদা ও ডার্ক মোড। কত MB জমা আছে শুধু সেটাই দেখায়।

## তৈরি করা (Build)

লাগবে JDK 17 বা তার পরের সংস্করণ এবং Android SDK 36।

```sh
./gradlew :app:assembleRelease                       # app/build/outputs/apk/release/app-release.apk
./gradlew :core:test :app:testDebugUnitTest          # পরীক্ষা; পর্দার ছবি জমা হয় app/build/screens ফোল্ডারে
```

অ্যান্ড্রয়েড ৭.০ (API 24) থেকে পরের সব সংস্করণে চলে।

### `private/` ফোল্ডার

ডেভেলপারের পরিচয় আর সই করার চাবি এই রিপোজিটরিতে নেই। এগুলো `private/` ফোল্ডারে থাকে, যা git-এ যায় না:

| ফাইল | কাজ |
| --- | --- |
| `credits.properties` | Credits পাতার লেখা: `heading`, `name`, `contact` |
| `credit_photo.jpg` | Credits পাতার ছবি |
| `signing.properties` | `storeFile`, `storePassword`, `keyAlias`, `keyPassword` |
| keystore ফাইল | `storeFile`-এ যে নাম দেওয়া আছে |

ফোল্ডারটা না থাকলেও অ্যাপ তৈরি হয়। তখন Credits পাতায় সাধারণ একটা নাম ও ছবি বসে, আর debug চাবি দিয়ে সই হয়।
আগে বসানো অ্যাপের ওপর নতুন সংস্করণ বসাতে হলে একই keystore লাগবে।

## কোড কোথায় কী

- `core/` – অ্যান্ড্রয়েড ছাড়াই চলে এমন অংশ: কাগজ খোঁজা, ফিল্টার, টেবিল পড়া, PDF ও Office ফাইল লেখা।
- `app/` – অ্যাপ: ক্যামেরা, স্ক্যান রাখা, আর সব পর্দা (Jetpack Compose)।
- `tools/make_scenes.py` – কাগজ খোঁজার পরীক্ষার জন্য নমুনা ছবি বানায়।

## যাদের কাজ ব্যবহার করা হয়েছে

[Tesseract](https://github.com/tesseract-ocr/tesseract) ও তার
[tessdata_fast](https://github.com/tesseract-ocr/tessdata_fast) ভাষার ফাইল,
[Tesseract4Android](https://github.com/adaptech-cz/Tesseract4Android),
[ZXing](https://github.com/zxing/zxing), [Reorderable](https://github.com/Calvin-LL/Reorderable),
AndroidX ও Jetpack Compose (Apache License 2.0) এবং [Leptonica](https://github.com/DanBloomberg/leptonica)
(BSD 2-Clause)। অ্যাপের ভেতরে About পাতাতেও তালিকাটা আছে।
