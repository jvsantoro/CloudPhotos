# Cloud Photos

A personal Google Photos–style Android app (Android 11 or newer) that backs up your phone's
photos and videos to **your own free Backblaze B2 cloud storage**.

## What it does
- **On phone** tab: your photos and videos by month. A cloud tick shows which are backed up.
  - **Back up now** uploads everything not yet in the cloud (keeps running in the background).
  - **Free up space** deletes from the phone only items that are confirmed backed up
    (same name and size in the cloud). It asks you first, then Android asks once more.
  - Long-press to select specific items to back up or free up.
- **Cloud** tab: everything backed up, by month. Pull down to refresh.
  - Tap to open full screen: swipe between photos, double-tap to zoom, play videos.
  - **Share**: send the photo itself to any app, or share a link that works for 7 days.
  - **Download**: saves a copy to `Pictures/Cloud Photos` on the phone.
  - **Delete**: permanently removes it from the cloud, after you confirm.
  - Long-press to select several items to share, download or delete together.
- **Settings**: storage used out of the 10 GB free, automatic backup (optionally Wi-Fi only), disconnect.

## Why Backblaze B2
- First **10 GB free**, no credit card needed to sign up.
- Simple key-based access: no Google Cloud project or app registration to set up.
- After 10 GB it costs about $6 per TB per month, so you only pay if you go over.
- Your photos stay private: the bucket is private and only your key can read it.

## One-time cloud setup (about 5 minutes)
1. Sign up at https://www.backblaze.com/sign-up/cloud-storage
2. **Buckets → Create a Bucket**: give it a unique name (e.g. `myname-photos-2026`), keep it **Private**.
3. **Application Keys → Add a New Application Key**: allow access to that bucket, **Read and Write**.
4. Copy the **keyID** and **applicationKey** (shown only once) into the app's first screen with your bucket name.

## Building the APK
### Option A — GitHub builds it for you (no computer needed)
1. Put this folder in a GitHub repository (it includes `.github/workflows/build.yml`).
2. Every push builds the app. Open the repo's **Actions** tab → latest run → download **CloudPhotos-apk**.
3. Unzip it on your phone and open `app-release.apk`. Allow "install unknown apps" when asked.

### Option B — Android Studio
Open this folder in Android Studio, then **Build → Build APK(s)**, or run `./gradlew assembleRelease`.
The APK is at `app/build/outputs/apk/release/app-release.apk`.

The APK is signed with the included `app/cloudphotos.jks`, so new builds install over old ones.
It's fine for a personal app. Use your own private key if you ever publish it.

## Cloud layout
```
photos/2026/12/<taken-time>_IMG_1234.jpg      original, full quality
thumbs/2026/12/<taken-time>_IMG_1234.jpg.jpg  small preview for fast browsing
```
