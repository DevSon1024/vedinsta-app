# AI Agent Instructions for VedInsta Development

This document serves as the absolute source of truth for any AI agent or LLM assisting with the development of the **VedInsta** project. You must strictly adhere to these rules, architectural guidelines, and development philosophies before generating or modifying any code.

## 1. Core Development Philosophy

- **Goal:** VedInsta is a 100% native Android media downloader for Instagram, Facebook, and WhatsApp Statuses built with Kotlin, Jetpack Compose, and a C++17 NDK native engine. (Legacy Python/Chaquopy code has been completely removed.)
- **Soul & Body Architecture:** The main app (`:app` + `:core:media-contract`) is the permanent "Soul", while platform extraction logic (`:vedinsta-library`) is the hot-swappable "Body" delivered Over-The-Air (OTA) as a standalone `extractors.dex` from `DevSon1024/vedinsta-library`.
- **Focus:** Prioritize a clean, zero-frame-drop, 60/120 FPS native user experience.
- **No Hallucinations:** Only use existing APIs, classes, and resources within the project. If you are unsure about an existing implementation, ask the user to fetch the file contents.

## 2. UI / Jetpack Compose Guidelines (Material 3 Expressive)

- **Framework:** Jetpack Compose is the primary UI framework. Avoid legacy XML layouts entirely for UI screens (XML is only permitted for drawables, vector assets, manifests, and basic values).
- **Material 3 Expressive:** Strictly utilize Material Design 3 (`androidx.compose.material3.*`) with Expressive foundations: dynamic tonal surfaces (`surfaceContainerLow`, `surfaceContainerHigh`, `primaryContainer`), softened segmented rounded containers (`24.dp` outer / `4.dp` inner corners), bold typography, edge-to-edge `WindowInsets`, and adaptive `WindowSizeClass` (`NavigationBar` on phones, `NavigationRail` on tablets/foldables).
- **Navigation & Motion:** Use standardized hardware-accelerated Material 3 Expressive transitions (`NavTransitions.kt`) with shared-axis / spring physics and Android 14+ Predictive Back (`android:enableOnBackInvokedCallback="true"`). Guard navigation calls against double-tap duplicate back-stack pushes.
- **Composables:** Keep composable functions focused and modular. Never allow monolithic screens (split large screens like `PostViewScreen` into focused sub-files). Extract reusable UI elements into `ui/` or `ui/screen/setting/SettingsComponents.kt`.
- **State Hoisting:** Prefer state hoisting for UI components to keep them stateless and reusable. Never perform O(N) calculations, disk I/O, or network calls directly inside composable functions.

## 3. Code Quality & 60/120 FPS Performance Optimization

- **Languages:** Kotlin for Android app/UI/architecture and C++17 (NDK/CMake/JNI) strictly inside `:core:native-engine` for heavy CPU/memory operations.
- **Asynchronous Operations:** Use Kotlin Coroutines and Flows (`StateFlow`/`SharedFlow`) for all asynchronous programming and state observation. Avoid RxJava or legacy callbacks.
- **Null Safety:** Handle nullable types safely. **Never** use the not-null assertion operator (`!!`) unless undeniably necessary (and accompanied by an explanatory inline comment).
- **Compose Stability & Zero Jank:**
  - Annotate UI state models and list wrappers with `@Immutable` or `@Stable`.
  - Always provide a stable, unique `key` and `contentType` on every `LazyColumn`, `LazyVerticalGrid`, and `HorizontalPager`.
  - Use `derivedStateOf` for scroll-state derived flags and `Modifier.graphicsLayer { ... }` for draw-phase animations.
  - Reuse a single `ExoPlayer` instance for the currently settled pager page (`pagerState.settledPage`) and never instantiate `ExoPlayer` inside grid items.
  - Apply `Haze` blur (`hazeSource`) only to minimal scrollable containers and cap blur radius (`16.dp` to `20.dp`) to avoid GPU overdraw.
- **Native Engine Rules (`:core:native-engine`):**
  - Never call JNI methods on `Dispatchers.Main`; always dispatch to `Dispatchers.Default` or `Dispatchers.IO`.
  - Always provide a safe Kotlin fallback when `!NativeEngine.isAvailable`.
  - Always release JNI local references (`DeleteLocalRef`) in loops and free NDK handles (`AMediaExtractor_delete`, `AndroidBitmap_unlockPixels`).
- **File & I/O Operations:** Always dispatch Room database, network, MediaStore, and file operations to `Dispatchers.IO`.
- **Code Comments and Notation:** Do not use the em-dash symbol in comments, strings, or documentation. Always use a single `-` symbol instead (e.g. `- example -`), never repeated dashes or blank divider lines made of repeated dashes.

## 4. Documentation & Update Tracking

You must actively maintain the project's changelog. After every completed task, error resolution, or feature addition, you must append an entry to the `update_details.md` file.

**Format and Rules for `update_details.md`:**

- Do NOT read or rewrite the whole file every time. Simply append the new data at the very end of the document.
- Include a Date and Time stamp for the update.
- Whenever a fix, optimization, or feature is completed, you MUST document it using the following format:

- **Issue:** (Briefly describe the exact issue or bottleneck that was just solved)
- **Type:** (Specify the category: e.g., Error, Bug, UI, Performance, Architecture, Feature)
- **Solution:** (Explain how the issue was solved. Maximum 10 lines.)
- After the details of the latest update, you must append exactly `---` on a new line to close out that specific session.
- Do not include any conversational filler in the file.

## 5. Version Control (Git) Protocol

- **Do not commit or push** any changes to the repository until explicitly asked to do so by the developer.
- **Do not change any `.gitignore` files** unless explicitly instructed. Never commit compiled binaries such as `extractors.dex`.

## 6. Multi-Module Project Architecture & Structure

Adhere strictly to **MVVM** and the existing multi-module boundaries:

- **`:core:media-contract`** (Frozen Pure Kotlin Contract): Contains `ContractVersion`, `ExtractorPlugin`, `HostBridge`, `PlatformExtractor`, `UnifiedPostResult`, `UnifiedMediaItem`, `ExtractionException`, `MediaPlatform`, `MediaType`, and `ScriptScanner`. **Rule:** Never rename or remove existing fields or methods here; breaking changes break older installed APKs.
- **`:core:native-engine`** (C++17 NDK / JNI Library `vedinsta_native`): Contains `NativeEngine.kt` and C++ sources (`html_scanner.cpp`, `media_probe.cpp`, `bitmap_ops.cpp`, `native_hash.cpp`).
- **`:extractor:facebook`** (Isolated Facebook Extractor): Contains `FacebookPublicExtractor` and `FacebookPlatformExtractor`.
- **`:vedinsta-library`** (Dynamic `.dex` Body): Contains `VedInstaPluginEntry` and platform extractors compiled into `extractors.dex` via `./gradlew :vedinsta-library:buildExtractorDex`. Shared dependencies (`okhttp`, `org.json`, `jsoup`, `coroutines`) must stay `compileOnly` in the `.dex` build.
- **`:app`** (The Soul):
  - `com.devson.vedinsta.plugin`: `AppHostBridge`, `DynamicExtractorLoader`, `ExtractorUpdateManager`.
  - `com.devson.vedinsta.ui`: Compose screens, dialogs, navigation (`NavGraph`, `NavTransitions`, `MainPagerScreen`), and Material 3 theme. Keep business logic out of UI files.
  - `com.devson.vedinsta.viewmodel`: ViewModels exposing `StateFlow`s to the UI and delegating work to repositories/managers.
  - `com.devson.vedinsta.repository`: `UnifiedMediaRouter` (singleton), `MediaFetcherRepository`, `SecurePreferences`, `DownloadQuotaManager`, `DownloadRepository`.
  - `com.devson.vedinsta.database`: Room Database (`AppDatabase`), Entities (`DownloadedPost`, `NotificationEntity`), and DAOs.
  - `com.devson.vedinsta.service`: Foreground and background Services (`DownloadService`, `SharedLinkProcessingService`, `StatusCleanupWorker`).
  - `com.devson.vedinsta.notification`: Notification managers and initializers.

## 7. Specific Domain Rules (VedInsta Logic)

- **Dynamic `.dex` Loading & Security:**
  - Verify every downloaded `extractors.dex` via `NativeEngine.sha256File()` before loading.
  - Enforce `dexFile.setReadOnly()` before creating `DexClassLoader` (mandatory on Android 14 / API 34+).
  - Initialize the singleton `UnifiedMediaRouter` with the persisted dynamic `.dex` during `VedInstaApplication.onCreate()` before any service or repository uses it.
  - Wrap dynamic loading and extraction in `try/catch (Throwable)` with automatic fallback to bundled extractors.
  - Keep ProGuard/R8 keep rules intact for `com.devson.vedinsta.core.contract.**`, `com.devson.vedinsta.nativeengine.NativeEngine`, and `com.devson.vedinsta.library.VedInstaPluginEntry`.
- **Public-First, Authenticated-Fallback Extraction:**
  - Always attempt unauthenticated public extraction first for both Instagram and Facebook.
  - Only attach session cookies when a login wall / `AuthRequired` is hit and the user has an active session enabled.
  - Keep Instagram and Facebook sessions 100% isolated in `SecurePreferences` (`EncryptedSharedPreferences`) and intercepted via `WebViewClient`.
  - Keep **Extractor Engine & Diagnostics** (`EngineSettingsScreen`) always accessible regardless of whether Account Mode is enabled.
- **Media Downloading & Storage:**
  - All physical file downloading must be handled by `EnhancedDownloadManager` and `DownloadService` with proper platform headers (e.g. `FacebookPublicExtractor.USER_AGENT` for `fbcdn.net`).
  - Index downloaded media into Android `MediaStore` immediately and support custom filename templates (`{username}`, `{short_id}`, `{milliseconds}`, `{date}`).

## 8. Dependency Management

- **`libs.versions.toml`:** All dependency versions, libraries, and plugins are strictly managed in `gradle/libs.versions.toml`. Never hardcode version numbers inside `.gradle.kts` files.

---

**By reading this file, you agree to format your output and structure your code according to these project-specific guardrails.**