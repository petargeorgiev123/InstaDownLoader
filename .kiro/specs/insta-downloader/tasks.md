# Implementation Plan: InstaDownLoader (Android)

Each task builds on the previous ones and ends with code that compiles and passes its tests. References like
_(2.3)_ point to the acceptance criteria in `requirements.md`.

- [ ] 1. Project setup
  - [x] 1.1 Create the Gradle project
    - Single `app` module, Kotlin DSL, version catalog (`gradle/libs.versions.toml`), Gradle wrapper.
    - Package `com.instadownloader`, minSdk 26, targetSdk/compileSdk 35, Java 17 toolchain.
    - Add the libraries from the design: Compose + Material 3, Navigation Compose, WorkManager, OkHttp,
      kotlinx.serialization, Jsoup, Room (KSP), DataStore, Coil, Hilt; test libraries JUnit 4, MockK,
      MockWebServer, Robolectric, Room testing, Compose UI test.
    - `InstaDownLoaderApp` (`@HiltAndroidApp`) with WorkManager configured through `HiltWorkerFactory`.
    - Empty `MainActivity` showing a placeholder screen.
    - `.gitignore`, `README.md` with build and install steps (`./gradlew assembleDebug`, `adb install`).
    - _(5.1)_
  - [x] 1.2 Package structure and DI modules
    - Packages `ui`, `share`, `domain`, `extract`, `download`, `data`, `di`.
    - Hilt modules providing a shared `OkHttpClient` (desktop browser user agent, 30 s timeouts), DataStore
      and `WorkManager`. The Room database is provided in task 5.
  - [ ] 1.3 CI build on GitHub Actions
    - `.github/workflows/android.yml`: JDK 17, Gradle 8.10.2 (no wrapper committed), runs
      `testDebugUnitTest assembleDebug`, uploads the APK as an artifact; `versionCode` from the run number;
      optional fixed signing key from repository secrets.
    - Verify: the workflow run is green and its APK installs and opens on a phone.

- [ ] 2. Spike: confirm how to get the video URL today
  - Try the three methods from the design (GraphQL query, `/embed/captioned/`, `og:video` meta tags) against
    one public Reel, one public video post, one photo post and one non-existent post, from a plain HTTP client
    with no login.
  - Record in `docs/extraction-notes.md`: which methods work, the exact URL, query id, headers and the JSON
    paths for `video_url`, owner, thumbnail and `is_video`, and what private/404/login-wall responses look like.
  - Save the raw responses (with any personal data removed) as fixtures in `app/src/test/resources/fixtures/`.
  - If a method no longer works, drop it from the chain and update `design.md`. If none works, stop and report
    before continuing.

- [x] 3. Link parsing
  - [x] 3.1 Implement `LinkParser`
    - Find the first URL in shared text; accept `instagram.com`, `www.` and `m.` hosts with `/p/`, `/reel/`,
      `/reels/`, `/tv/` paths; build `cleanUrl` without query or fragment; reject stories, profiles and other
      hosts.
    - _(1.3, 1.4)_
  - [x] 3.2 Unit tests for `LinkParser`
    - Reels, posts, `/tv/`, `m.` host, link inside a caption, `?igsh=` and `?utm_source=` removed, story link,
      profile link, non-Instagram link, empty text.

- [ ] 4. Video extraction
  - [x] 4.1 Models and interface
    - `VideoInfo`, `ExtractError`, `VideoExtractor` as in the design.
  - [ ] 4.2 Extractors confirmed in task 2
    - One class per working method, each mapping HTTP status and page content to `VideoInfo` or an
      `ExtractError` (`Private`, `NotFound`, `NoVideo`, `Blocked`, `Unrecognized`).
    - _(2.1, 3.1, 3.5)_
  - [x] 4.3 `ExtractorChain`
    - Tries extractors in order, returns the first success; otherwise the most specific error
      (`Private`/`NotFound`/`NoVideo` > `Blocked` > `Unrecognized`).
  - [ ] 4.4 Tests
    - Each extractor against the task 2 fixtures served by MockWebServer: public Reel, public video post,
      photo post, private post, 404, login wall, unexpected HTML.
    - Chain: fallback order and which error wins.

- [x] 5. Data layer
  - [x] 5.1 Room
    - `DownloadEntity`, `DownloadStatus`, `ErrorType` (with type converters), `DownloadDao`, `AppDatabase`.
    - Unique index on `shortcode`.
  - [x] 5.2 `DownloadRepository`
    - `observeAll()` newest first, `findByShortcode`, `upsertQueued`, `updateStatus`, `updateProgress`,
      `markDone`, `markFailed`, `delete`.
    - _(4.1)_
  - [x] 5.3 `SettingsRepository` (DataStore)
    - `noticeAccepted` and `notificationPermissionAsked` flows and setters.
  - [x] 5.4 Tests
    - In-memory Room: insert, unique shortcode, reuse row on re-download, ordering, status updates.

- [ ] 6. Saving to the Gallery
  - [x] 6.1 File naming
    - `<owner>_<shortcode>.mp4` or `<shortcode>.mp4`; replace characters other than letters, digits, `.`, `_`,
      `-` with `_`. Unit tests.
    - _(2.7)_
  - [x] 6.2 `MediaStoreSaver`
    - API 29+: `MediaStore.Video.Media` insert in `Movies/InstaDownLoader` with `IS_PENDING`, write, publish.
    - API 26–28: write to the public Movies folder and run `MediaScannerConnection.scanFile`;
      `WRITE_EXTERNAL_STORAGE` declared with `maxSdkVersion="28"`.
    - `createPending`, `openOutput`, `publish`, `delete`, `exists`, plus free-space check with `StatFs`.
    - _(2.1, 3.4, 4.5, 5.2)_
  - [ ] 6.3 Instrumented test
    - On an emulator: create, write, publish, check `exists`, delete.

- [ ] 7. Notifications
  - [x] 7.1 `DownloadNotifier`
    - Channels `downloads_progress` and `downloads_result`.
    - Progress (with Cancel), Download complete (tap opens the video, Share action), Already downloaded
      (Open, Download again), Failed (Retry when retryable, with the messages from the design's error table).
    - `NotificationActionReceiver` handling Cancel, Retry and Download again.
    - Works silently when notification permission is refused.
    - _(2.3, 2.4, 2.5, 2.6, 3.1–3.5, 5.3)_
  - [ ] 7.2 Robolectric tests
    - Each notification is posted on the right channel with the right actions and text.

- [ ] 8. Background download
  - [x] 8.1 `FileDownloader`
    - OkHttp streaming in 64 KB chunks with a progress callback limited to one update every 500 ms; reports
      unknown size as null progress.
    - _(2.2)_
  - [x] 8.2 `DownloadWorker` (`@HiltWorker`, foreground)
    - Steps from the design: EXTRACTING → space check → DOWNLOADING → publish → DONE.
    - Network errors return `Result.retry()` with exponential backoff from 10 s; after 3 attempts mark
      `FAILED` with `NETWORK`.
    - Cancellation deletes the pending file and marks `CANCELLED`.
    - Requires a connected network; while waiting the row stays `QUEUED` ("Waiting for connection").
    - _(2.1–2.5, 3.2, 3.3, 3.4)_
  - [ ] 8.3 Worker tests (Robolectric + `TestListenableWorkerBuilder`, MockWebServer)
    - Success, extraction error, retry then failure after 3 attempts, cancel removes the partial file, no space.

- [x] 9. Starting downloads
  - [x] 9.1 `StartDownloadUseCase`
    - Parse; if already `DONE` and the file exists, return `AlreadyDownloaded` and post that notification;
      otherwise upsert `QUEUED` and enqueue unique work `download-<shortcode>` with `KEEP`; `force` skips the
      duplicate check.
    - _(1.1, 1.3, 2.6)_
  - [x] 9.2 Unit tests
    - New link, invalid link, duplicate with existing file, duplicate with missing file, force, same link shared
      twice in a row enqueues once.

- [ ] 10. Share flow (main feature)
  - [x] 10.1 `ShareReceiverActivity`
    - Manifest: `ACTION_SEND` + `text/plain` intent filter, translucent no-title theme,
      `excludeFromRecents`, `noHistory`, own `taskAffinity`.
    - Read `EXTRA_TEXT`, call the use case, show the Toast ("Download started", "This is not an Instagram post
      link", "Already downloaded"), `finish()` without showing a screen.
    - If the notice isn't accepted yet, open `MainActivity` with the link instead.
    - Android 13+: ask notification permission once (first share), enqueue regardless of the answer.
    - Android 8–9: ask storage permission once before the first download.
    - _(1.1–1.5, 5.3)_
  - [ ] 10.2 Instrumented test
    - Sending a share intent with a Reel link finishes the activity, shows no screen of its own, and enqueues
      `download-<shortcode>`.

- [ ] 11. App screens
  - [x] 11.1 First-launch notice
    - Full-screen dialog with the text from the design and "I understand"; stores acceptance; if a shared link
      was waiting, starts its download after acceptance.
    - _(1.5, 5.6)_
  - [x] 11.2 Home screen
    - Link field, paste button, Download button; "Use copied link" chip when the clipboard holds a post link,
      without filling the field automatically.
    - _(1b.1–1b.3)_
  - [x] 11.3 History screen
    - List from `observeAll()` with thumbnail, account, date and status chip (Queued / Waiting for connection,
      Downloading NN%, Done, Failed with reason, Cancelled, File missing).
    - Tap Done row opens the video; menu with Share, Retry, Cancel, Delete; Delete dialog with "Also delete the
      video file?"; on resume check `exists()` for Done rows.
    - _(4.1–4.5)_
  - [ ] 11.4 Navigation and view models
    - `HomeViewModel`, `HistoryViewModel`, Navigation Compose between Home and History.
  - [ ] 11.5 Compose UI tests
    - Notice shown once; invalid pasted link shows the error; history rows render each status; delete dialog.

- [ ] 13. Instagram login (spike outcome: no method works without login)
  - [x] 13.1 `LoginActivity` (WebView on Instagram's login page), `InstagramSession`, `WebViewCookieJar`
    limited to instagram.com; account card with Log in / Log out on the home screen.
  - [x] 13.2 `MediaInfoExtractor` (`/api/v1/media/<id>/info/`) first in the chain; `LoginRequired` error,
    login prompt before shared downloads, Log in action on the failure notification. Unit tests.
  - [ ] 13.3 Manual check on a phone: log in, share a public Reel, confirm it downloads.
    - _(5.4)_

- [ ] 12. Final checks
  - [ ] 12.1 Privacy review
    - Confirm the only hosts called are `instagram.com` and Instagram's CDN, no analytics/crash libraries, no
      login screen or stored credentials; network security config allows only HTTPS.
    - _(5.4, 5.5)_
  - [ ] 12.2 Build and full test run
    - `./gradlew lint testDebugUnitTest assembleDebug` clean; instrumented tests on emulators API 26 and API 34.
  - [ ] 12.3 Manual check on a real phone
    - Install the debug APK, share a public Reel and a public video post from the Instagram app, confirm the
      file appears in the Gallery and the notification opens it; share a photo post and a private post and
      check the messages. Write the steps in the README.
