# Video Downloader (Android - Kotlin + Jetpack Compose)

শিক্ষার উদ্দেশ্যে তৈরি একটি আধুনিক **Android Video Downloader** অ্যাপ। এখানে **Kotlin**, **Jetpack Compose (Material 3)**, **Foreground Service**, **Notification Progress**, **Scoped Storage / FileProvider**, এবং **`youtubedl-android` (`yt-dlp` + `FFmpeg`)** ব্যবহার করা হয়েছে।

## ফিচারসমূহ

1. **কোয়ালিটি ও ফরম্যাট বাছাই**: `Best Video`, `1080p`, `720p`, `480p`, `360p`, এবং `Audio Only (MP3)`।
2. **ভিডিও প্রিভিউ**: ডাউনলোডের আগে থাম্বনেইল, টাইটেল, চ্যানেল/আপলোডার ও সময় দেখানো।
3. **ব্যাকগ্রাউন্ড ডাউনলোড ও নোটিফিকেশন**: `Foreground Service` (`dataSync`) ব্যবহার করে প্রোগ্রেস বার, ETA ও **Cancel** বাটন।
4. **ডাউনলোড হিস্ট্রি ও ফাইল ম্যানেজার**:
   - সক্রিয় ডাউনলোডগুলোর লাইভ প্রোগ্রেস
   - সম্পন্ন ফাইল **Open / Play**, **Share**, বা **Delete** (শুধু লিস্ট থেকে অথবা ডিভাইস থেকেও)
   - হিস্ট্রি JSON ফাইলে সংরক্ষিত থাকে (`filesDir/download_history.json`)
5. **ইন-অ্যাপ `yt-dlp` আপডেট**: উপরের অ্যাপ বারের আপডেট আইকনে ক্লিক করে `yt-dlp` আপডেট করা যায়।

## প্রজেক্ট স্ট্রাকচার

```text
app/src/main/java/com/learning/videodownloader/
├── VideoDownloaderApp.kt          # NotificationChannel, yt-dlp ও FFmpeg ইনিশিয়ালাইজেশন
├── MainActivity.kt                # Notification Permission, TopBar ও Bottom Navigation
├── data/
│   ├── Models.kt                  # DownloadQuality, VideoMetadata, DownloadRecord, ActiveDownload
│   └── HistoryStore.kt            # JSON-backed reactive StateFlow হিস্ট্রি স্টোর
├── download/
│   └── DownloadService.kt         # Foreground Service + Notification + Cancel লজিক
├── util/
│   └── FileUtils.kt               # Downloads/VideoDownloader ফোল্ডার, MediaScanner, FileProvider
└── ui/
    ├── MainViewModel.kt           # MVVM ViewModel (StateFlow + Coroutines)
    ├── theme/Theme.kt             # Material 3 + Dynamic Color থিম
    └── screens/
        ├── DownloadScreen.kt      # লিংক ইনপুট, প্রিভিউ ও কোয়ালিটি সিলেকশন UI
        └── HistoryScreen.kt       # সক্রিয় ডাউনলোড ও হিস্ট্রি লিস্ট UI
```

## এই প্রজেক্ট থেকে কী কী শিখবে?

- **Jetpack Compose & Material 3**: `Scaffold`, `NavigationBar`, `FilterChip`, `ElevatedCard`, `AlertDialog`, `StateFlow` দিয়ে রিঅ্যাক্টিভ UI।
- **MVVM Architecture**: `MainViewModel`-এ UI স্টেট এবং ব্যাকগ্রাউন্ড লজিক আলাদা রাখা।
- **Coroutines**: `viewModelScope` ও `Dispatchers.IO` ব্যবহার করে মেইন থ্রেড ব্লক না করে নেটওয়ার্ক/ডিস্ক কাজ।
- **Foreground Service (Android 14+)**: `FOREGROUND_SERVICE_DATA_SYNC` পারমিশন এবং লাইভ প্রোগ্রেস নোটিফিকেশন।
- **Scoped Storage & FileProvider**: `Downloads/VideoDownloader` ফোল্ডারে নিরাপদে ফাইল সেভ, `MediaScannerConnection` দিয়ে গ্যালারি/ফাইলস অ্যাপে দেখানো, এবং অন্য অ্যাপে ওপেন/শেয়ার করা।
- **Native Binary Integration**: `youtubedl-android` ও `useLegacyPackaging = true` সেটআপ।

## কীভাবে চালাবে?

1. **Android Studio** (Ladybug বা নতুন) খুলে `VideoDownloader` ফোল্ডারটি ওপেন করো।
2. Gradle Sync শেষ হলে একটি Android ডিভাইস বা এমুলেটরে **Run** করো।
   - টার্মিনাল থেকে বিল্ড করতে:
     ```bash
     gradle assembleDebug
     ```
3. অ্যাপ ওপেন করে **POST_NOTIFICATIONS** পারমিশন Allow করো।
4. প্রথমবার চালুর সময় ইঞ্জিন (`yt-dlp` ও `FFmpeg`) প্রস্তুত হতে কয়েক সেকেন্ড সময় নেবে। এরপর ভিডিও লিংক পেস্ট করে **Fetch Info** বা সরাসরি **Download** চাপো।

> **নোট:** এই অ্যাপটি শিক্ষার জন্য তৈরি। Play Store নীতিমালার কারণে YouTube ডাউনলোডার অ্যাপ সাধারণত ব্যক্তিগত ব্যবহারে বা APK/GitHub Releases হিসেবে বিতরণ করা হয়। সর্বদা কপিরাইট ও সংশ্লিষ্ট প্ল্যাটফর্মের শর্তাবলি মেনে ব্যবহার করবে।

## পরবর্তী ধাপে কী যোগ করতে পারো?

- Android **Share Sheet** (`ACTION_SEND`) থেকে সরাসরি লিংক রিসিভ করা
- `HistoryStore`-এর বদলে **Room Database (SQLite)** ব্যবহার করা
- **Playlist Download** ও Subtitle ডাউনলোড সাপোর্ট
- **Hilt** দিয়ে Dependency Injection যোগ করা
