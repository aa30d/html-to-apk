# Folio · HTML to APK

A small, original Android home for local HTML projects, with a responsive browser preview.
English and Persian (RTL), expressive rounded surfaces, and Android 12+ wallpaper-derived Material You colors.

**Original code and artwork: CC0-1.0 public-domain dedication.** No code or assets from breakout71 were used; that project was not downloaded or inspected. Dependencies keep their own licenses; see [THIRD_PARTY_NOTICES.txt](THIRD_PARTY_NOTICES.txt).

## Two things, done locally

### 1. Turn an HTML project into an APK

1. Import an HTML file, or a folder containing HTML, CSS, JavaScript, images, and subfolders.
2. Choose an entry page, app name, package name, version name/code, and PNG/JPG icon.
3. Choose whether the standalone app gets Android's `INTERNET` permission (off by default).
4. Folio copies an original, precompiled WebView runtime, replaces its binary manifest and icon, bundles your project, rebuilds the ZIP, and **signs and verifies it on-device** with Android's `apksig` library.
5. Save the signed APK with Android's document picker. Open the saved APK to install it using Android's normal installer.

No compiler, resource compiler, server account, uploaded content, or network service is needed on the phone. A first development build needs the Android SDK and npm/Gradle dependencies.

The binary Android manifest is written by [`BinaryManifest.kt`](android/app/src/main/java/dev/folio/app/BinaryManifest.kt). The existing compiled resource table is retained; its actual icon resource ID is read, not guessed. `resources.arsc` is stored uncompressed and 4-byte aligned. Signing uses APK Signature Scheme v1/v2/v3 — v1 keeps exported APKs installable down to **Android 4.0.3 (API 15)**; verification runs before a result is offered for export.

A new RSA-3072 signing identity is generated per Folio installation. The app-private key is encrypted; **back up your signing key in Settings before uninstalling or clearing Folio's storage**. Backups use PBKDF2-HMAC-SHA256 (210,000 iterations), a random salt, and AES-256-GCM. Restoring a key changes the identity used for future builds. APK updates require the same package/signing key and a higher version code. Backups have a `.folio-key` extension; they are not raw JKS files.

### 2. A metadata-first localhost library

- Import with Android's system document/folder picker; folder hierarchy and relative assets are copied into app-private storage.
- Cards show each HTML document's `<title>` and `<meta name="description">`, rather than file sizes and timestamps. A missing title falls back to the filename without its extension; a missing description gets a short placeholder.
- Search titles/descriptions, sort by title or import order, and browse folder collections.
- Open pages on `127.0.0.1` with a random port and an unguessable capability path. The server is **not exposed on Wi-Fi/LAN**. Long-press the address in the native viewer to copy its localhost URL; it works while that viewer is alive.
- Control network access and read-only CORS bypass per entry page. Network access is off by default. Disabling network also disables CORS bypass.
- Pin a page to the Android home screen using its permission menu. Shortcuts reopen that library page, not a stale port. Launcher support and approval are required.

Each open library entry gets its own server/origin and policy. A top-level link to another imported HTML page opens it with its own permissions. Other local HTML documents cannot be silently embedded/fetched under the first page's policy. Shared CSS/JS/images remain accessible. Changed permissions are reapplied when a viewer resumes.

## Browser preview

```sh
npm ci
npm run dev
```

The server binds `0.0.0.0:5173` by default and accepts Arena preview hosts. The browser preview starts with six example pages in a clearly marked browser preview, **only in the browser**; a new Android installation starts empty.

Working preview features: file/folder import, IndexedDB asset storage, title/description extraction, library cards, search/filter/sort, folder browsing, saved permissions, icon upload and app preview, bilingual/RTL settings, and sandboxed HTML previews.

**The browser does not create fake APKs.** Signing/export, Android document access, the real localhost server, dynamic system colors, CORS proxy, and pinned shortcuts require the Android app. Preview imports are capped at 30 MB; relative links, CSS dependencies, modules, and fetch-based local assets are only partially supported inside the browser's sandbox. The Android app's native library and viewer are the intended full experience.

## Build Android

Requirements: **JDK 17**, Android SDK platform/build tools 35, Node.js **22.12+** and npm. The Folio app itself requires **8.0 / API 26**; the APKs it exports support **4.0.3 / API 15** and later; compile/target: API 35.

```sh
npm ci
npm run build:android
# Set ANDROID_HOME, or put sdk.dir=/path/to/Android/Sdk in android/local.properties
cd android
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease
```

Outputs: `android/app/build/outputs/apk/debug/app-debug.apk` and `android/app/build/outputs/apk/release/app-release-unsigned.apk` (or `app-release.apk` when release signing is configured).

`npm run build:android` type-checks and builds the browser preview bundle (the Android app ships its own native interface). The app's Gradle build first assembles `:runtime:assembleRelease` and bundles its unsigned template automatically. No prebuilt APK or signing key is checked into Git. Building directly in Android Studio requires running the npm step first; then open `android/`.

The development/debug Folio APK is signed with the standard local Android debug key. **Exported HTML APKs use the independent on-device Folio identity, not that debug key.** Configure your own release signing before distributing Folio itself.

[CI](.github/workflows/build.yml) installs the SDK, runs web/JVM tests, assembles debug and release builds plus the instrumented test APK, uploads **both** `folio-debug-apk` and `folio-release-apk` artifacts, and runs APK export/parser checks on an API-35 emulator. A second job exports a fresh APK on API 35 and installs and launches it on an **API-18 emulator**, proving the API-15 floor (v1 signature, manifest, and DEX) end to end. APKs are uploaded before emulator tests, so they remain available if a later test fails.

### Optional release signing

Without signing configuration, the release artifact is explicitly **unsigned** and must be signed before installation/distribution. No temporary or shared release key is created. Configure these repository Actions secrets in GitHub settings for signed release artifacts:

| Secret                  | Purpose                                    |
| ----------------------- | ------------------------------------------ |
| `FOLIO_KEYSTORE_BASE64` | Base64-encoded release JKS/PKCS12 keystore |
| `FOLIO_STORE_PASSWORD`  | Keystore password                          |
| `FOLIO_KEY_ALIAS`       | Signing key alias                          |
| `FOLIO_KEY_PASSWORD`    | Key password                               |

Keep the original keystore safe; the same key is required for updates. Never put credentials in source files, issues, PR comments, or chat. CI decodes the key into runner-temporary storage and removes it after the job. Fork PRs do not receive these secrets and produce an unsigned release instead. For local builds, set `FOLIO_KEYSTORE_PATH` to your keystore file and the same three password/alias environment variables.

## Testing

```sh
npm test                    # 27 model/UI tests
npm run build               # TypeScript checks + production web bundle
cd android
./gradlew :app:testDebugUnitTest
./gradlew :app:connectedDebugAndroidTest  # connected emulator/device required
```

The 75 native-core assertions can also run without the Android SDK, using Kotlin/JVM and Java 17:

```sh
kotlinc android/shared/src/main/java/dev/folio/shared/LocalServer.kt \
  android/app/src/main/java/dev/folio/app/BinaryManifest.kt \
  android/app/src/main/java/dev/folio/app/SigningCrypto.kt \
  android/app/src/main/java/dev/folio/app/TemplateIcon.kt \
  tests/native/CoreChecks.kt -include-runtime -d /tmp/folio-checks.jar
java -jar /tmp/folio-checks.jar
```

Core checks cover manifest chunks/Unicode/permission omission and the generated `minSdkVersion` of 15, certificate generation and key round-trip, encrypted backup authentication, traversal protection, host validation, capability paths, per-entry HTML isolation, HEAD requests, UTF-8 byte lengths, and disabled/private-network proxy requests. JVM unit tests exercise apksig v1/v2/v3 signing and verification at minSdk 15 plus resource-table alignment. Instrumented checks exercise actual template packaging/signing and Android's APK parser, requested permissions, icon/resource table alignment, labels, and bundled assets.

**Validation:** [the full Actions run](https://github.com/aa30d/html-to-apk/actions/runs/49026491150) passed web tests, CI-tool regression tests, production web build, Android debug/release/test APK assembly, 72 JVM-core assertions, and API-35 emulator APK-export checks (including custom icons and Android package parsing). Consult the latest PR check for subsequent changes. Physical-device testing has not been performed.

## Security boundaries & intentional limits

- Imported HTML is **untrusted executable code**. It runs in a separate, bridge-free WebView. The trusted app UI never loads imported scripts. Do not enable networking/CORS for content you do not trust.
- Offline library pages use CSP and WebView request/navigation restrictions. These are application-level controls, **not a separate Android UID/firewall for each file**. Keep Android System WebView updated. A generated offline APK has the stronger boundary of no `INTERNET` permission at all.
- Android's `INTERNET` permission also gates loopback sockets. Standalone APKs therefore use intercepted local HTTPS assets (`https://app.folio.invalid/content/`) instead of a socket, whether or not networking is enabled. Library viewers use the loopback server. All standalone apps use a stable synthetic origin so their Web Storage survives app launches and APK updates. When network access is explicitly enabled, HTTP mixed content is also allowed. The standalone APK network permission applies to its entire bundled project; library per-file policies are not exported as an Android permission system.
- The CORS option is an opt-in **GET/HEAD response proxy** for `fetch`/XHR. It does not disable WebView security globally. POST/PUT/DELETE, streaming, WebSockets, cookie/credential forwarding, arbitrary request headers, and authenticated APIs are not supported. Upstream CSP, website authentication, and other browser protections are not generally bypassed. CORS bypass is not included in standalone exports.
- The proxy rejects non-HTTP(S), credential-bearing URLs, and private/loopback/link-local/multicast destinations, including redirect targets. DNS is checked before connections, but this is not a hardened SSRF gateway or protection against adversarial DNS rebinding. Only enable it for trusted pages/public endpoints. Responses are capped at 8 MB with connect/read timeouts.
- Capability-prefixed localhost URLs support **project-relative** assets and navigation. Root-relative `/assets/...` URLs and hard-coded hosting origins must be adapted to relative paths. Static service workers are deliberately disabled to avoid stale policies; camera, microphone, geolocation, and permission prompts from imported pages are not exposed. Pages can request files through Android's document picker and save downloads through the system save/download flow — both are user-mediated, and downloads are capped at 50 MB. Exported APKs running on Android 4.x receive the CSP as an injected meta tag where response headers are unavailable.
- Library viewer origins use random session ports: their Web Storage is session-scoped, not a durable journal/database. Export a standalone APK for persistent `localStorage` and IndexedDB.
- Imports are snapshots, not live filesystem mounts: reimport after editing. Android imports are limited to 100 MB, 10,000 files, 32 folder levels, and 8 MB per HTML file. ZIP/APK export streams output but reads individual files while packaging; very large individual assets may exceed device memory.
- Removing a page retains shared assets while other pages from the same import remain; removing its last page deletes that import. Folio has no analytics or cloud backend. Android/WebView may independently contact system services such as Safe Browsing. Your own network-enabled pages can make network requests.

## Layout

```text
src/                   Browser preview UI (preview and tests only)
android/app/           Native bilingual UI, SAF import/export, library, builder, APK packaging, keys
android/runtime/       Original standalone HTML wrapper template
android/shared/        Loopback server and isolated WebView viewer
tests/                 Web tests and portable JVM-core checks
.github/workflows/     Android build + emulator test workflow
```

## فارسی

فولیو یک برنامهٔ محلی برای نگهداری صفحه‌های HTML و ساخت APK است. یک فایل یا پوشه وارد کنید؛ عنوان و توضیح صفحه‌ها در کتابخانه نمایش داده می‌شود. از منوی هر صفحه می‌توانید دسترسی به شبکه، پراکسی فقط‌خواندنی CORS و میان‌بر صفحهٔ اصلی را تنظیم کنید. دسترسی به شبکه به‌صورت پیش‌فرض خاموش است.

برای ساخت APK، صفحهٔ ورودی، نام برنامه و بسته، نسخه و نماد را انتخاب کنید. بسته روی دستگاه امضا می‌شود. برای نصب، فایل ذخیره‌شده را با نصب‌کنندهٔ اندروید باز کنید. **پیش از حذف برنامه از کلید امضا نسخهٔ پشتیبان بگیرید**؛ برای به‌روزرسانی به همان کلید نیاز دارید.

زبان فارسی از تنظیمات قابل انتخاب است و رابط راست‌به‌چپ می‌شود. پیش‌نمایش مرورگر برای آزمایش رابط است؛ ساخت APK و سرور محلی کامل به برنامهٔ اندروید نیاز دارند. ساخت نسخه‌های دیباگ و ریلیز در GitHub Actions انجام می‌شود و هر دو فایل در بخش Artifacts قرار می‌گیرند. نسخهٔ ریلیز بدون تنظیم کلیدهای مخفی امضا، بدون امضا است. نتیجهٔ آزمون شبیه‌ساز را در آخرین اجرای Actions ببینید؛ آزمایش روی دستگاه فیزیکی هنوز انجام نشده است.
