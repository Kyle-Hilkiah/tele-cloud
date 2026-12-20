# Tele Cloud

A local-first native Android app (**Kotlin + Jetpack Compose**) that automatically backs up your **photos, videos, and documents** (up to **2 GB** per file, or **4 GB** with Telegram Premium) to your own private Telegram channel **only on the trusted Wi-Fi networks of your choice** — never touching your mobile data.

---

## App logo

The [original Tele Cloud logo](docs/tele-cloud-logos/tele-cloud.png) is the reference for new artwork. The [shared vector paths](app/src/main/res/values/tele_cloud_paths.xml) define the cloud on Home, the launcher, notifications and the Quick Settings tile.

## Screenshots

| Home | Queue | Folders | Setup |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/home.jpg" width="190" alt="Home screen" /> | <img src="docs/screenshots/queue.jpg" width="190" alt="Backup Queue" /> | <img src="docs/screenshots/folders.jpg" width="190" alt="Watched Folders" /> | <img src="docs/screenshots/setup.jpg" width="190" alt="Setup & Settings" /> |

---

## Key Features

- **Any Trusted Wi-Fi of Your Choice:** Add one or multiple trusted Wi-Fi networks (home, work, café, campus, hotspot — any network you choose). Uploads start automatically whenever you connect to a trusted Wi-Fi, stop immediately if you disconnect or remove a network from your trusted list, and support a 1-tap **Trust & Upload Now** or one-time upload option right from Home.
- **Smart Media Previews:** Standard viewable photos (`.jpg`, `.png`, `.webp` ≤ 10 MB) and streamable `.mp4`/`.mov` videos upload inline so you can view and play them immediately inside Telegram, while PDFs, ZIPs, RAW/HEIC images, ultra-tall screenshots, and large files upload as clean file attachments. Prefer raw uncompressed files for everything? Flip **Always Send as Uncompressed File** in Setup.
- **Direct TDLib / MTProto Uploads (Zero Third-Party Servers):** Uses `dev.g000sha256:tdl-coroutines` to connect directly from your phone to Telegram's official servers — no backend servers, no analytics, no tracking, and no 50 MB Bot API limit.
- **Play-Store-Safe Folder Watching & Automatic Grouping:**
  - Uses Android's official **Storage Access Framework (SAF)** with fast single-cursor bulk scanning (no `MANAGE_EXTERNAL_STORAGE` required).
  - 1-tap presets for **Download**, **Camera**, **Screenshots**, **Pictures**, **Documents**, and **Movies**.
  - Multiple subfolders inside **Download** (or any shared parent directory) automatically collapse under one clean grouped row so your Folders screen stays clutter-free.
- **Share to Tele Cloud & Visual Backup Library:**
  - Share single or multiple files directly from **Files**, **Gallery**, or **Chrome** via Android's Share Sheet.
  - Browse **Pending**, **Uploaded**, and **Failed** items in List or 3×3 Photo Grid view with search, pre-flight `> 2 GB` badges, long-press multi-select, and a 16:9 File Inspector sheet.
- **Duplicate Prevention:** Fingerprints every file by `filename|size|lastModified` in Room so already-uploaded or skipped files are never re-uploaded.
- **Editorial Daylight & Obsidian OLED Dark Themes:** Supports System, Daylight, and OLED Obsidian Dark mode, bundled offline typography (`Plus Jakarta Sans` + `JetBrains Mono`), live transfer telemetry (`MB/s`), captive-portal & `FLOOD_WAIT` handling, foreground notifications with inline **Pause sync** / **Open queue** actions, and an Android Quick Settings Tile.

---

## Tech Stack

- **Language & UI:** Kotlin, Jetpack Compose, Material 3 (`compileSdk 35`, `minSdk 26`, `targetSdk 35`)
- **Telegram Engine:** TDLib via `dev.g000sha256:tdl-coroutines`
- **Persistence & Background Work:** Room (`upload_items`, `watched_folders`), Preferences DataStore, WorkManager (`FOREGROUND_SERVICE_DATA_SYNC`), `TileService`

---

## Setup & Build Guide

### 1. Get Your Free Telegram Client API Keys
1. Sign in at [https://my.telegram.org](https://my.telegram.org) with your phone number.
2. Open **API development tools** and create an Android app entry.
3. Copy your numeric **`api_id`** and **`api_hash`**.

### 2. Build from Source
- **Debug APK:**
  ```bash
  ./gradlew :app:assembleDebug
  ```
- **Signed Release APK & Play Store `.aab` Bundle:**
  1. Create a local `keystore.properties` in the project root pointing to your upload `.jks` keystore (excluded from Git via `.gitignore`).
  2. Run:
     ```bash
     ./gradlew :app:assembleRelease :app:bundleRelease
     ```

### 3. Configure Inside the App
1. **Trusted Wi-Fi (Setup → Step 1):** Connect to any Wi-Fi network you want to use for backups and tap **Add Current** (or type any SSID and tap **+ Add**). You can add as many trusted Wi-Fi networks as you like and remove any of them at any time.
2. **Telegram Account (Setup → Step 2):** Tap **Connect**, enter your `api_id` and `api_hash`, then verify with your phone number, Telegram login code, and optional 2FA password.
3. **Target Channel (Setup → Step 3):** Tap **Pick Channel** to choose your own private Telegram channel (Main or Archived, with posting-permission verification) and tap **Send Test** to confirm delivery.
4. **Watched Folders (Folders tab):** Tap any preset (**Download**, **Camera**, **Screenshots**, **Documents**, **Pictures**, **Movies**) or **Choose Folder to Auto-Back Up** to grant folder access.
5. **Permissions (Home tab):** Grant **Location** (used strictly on-device to read your Wi-Fi network name; set to **Allow all the time** for silent background detection) and **Notifications** (Android 13+).

---

## Battery Optimization Tip

On phones with aggressive background power management (such as Infinix XOS, Xiaomi MIUI/HyperOS, Oppo/Realme ColorOS, or Samsung One UI), allow unrestricted background battery for reliable automatic Wi-Fi backups:

- **Android Settings → Apps → Tele Cloud → Battery → Unrestricted**

---

## Privacy & Disclaimer

- **Privacy Policy:** Included in [playstore_assets/privacy-policy.html](playstore_assets/privacy-policy.html) and readable in-app under **Setup → About & Privacy**. Tele Cloud runs 100% on-device with zero developer servers.
- **Disclaimer:** Tele Cloud is an independent, unofficial Telegram-powered backup client built on TDLib and is not affiliated with or endorsed by Telegram FZ-LLC.
