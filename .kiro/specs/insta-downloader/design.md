# Design: InstaDownLoader (Android)

## Overview

A native Android app in Kotlin with Jetpack Compose. The main flow needs no screen at all:

1. In Instagram the user taps the share (paper plane) button on a video and picks InstaDownLoader
   (directly, or through "Share to…" / the Android share sheet).
2. Instagram sends the post link as text (`ACTION_SEND`, `text/plain`).
3. A transparent activity reads the link, queues a background download, shows "Download started", and closes
   straight away. The user stays in Instagram.
4. A background worker finds the video address from Instagram's public pages, downloads it, saves it to
   `Movies/InstaDownLoader`, and shows a notification. Tapping the notification opens the video.

The main screen is only needed for pasting a link, the history, and the first-launch notice.

**Platform:** minSdk 26 (Android 8.0), targetSdk / compileSdk 35, Kotlin 2.x, Gradle Kotlin DSL, a single
`app` module.

**Libraries:**

| Need | Library |
|---|---|
| UI | Jetpack Compose + Material 3, Navigation Compose |
| Background downloads | WorkManager (`CoroutineWorker` running as a foreground worker) |
| HTTP | OkHttp |
| JSON | kotlinx.serialization |
| HTML parsing | Jsoup |
| History database | Room |
| Settings (notice accepted) | DataStore Preferences |
| Thumbnails in the history | Coil |
| Dependency injection | Hilt |
| Tests | JUnit 4, MockK, OkHttp MockWebServer, Robolectric, Room in-memory, Compose UI test |

## Architecture

```
 Instagram ──share text──▶ ShareReceiverActivity (transparent, no UI)
                                  │
 MainActivity (Compose) ──paste──▶│
                                  ▼
                           StartDownloadUseCase
                        (parse link, check duplicate,
                         insert history row, enqueue)
                                  │
                                  ▼
                           DownloadWorker (WorkManager, foreground)
                     ┌────────────┼──────────────┬───────────────┐
                     ▼            ▼              ▼               ▼
              ExtractorChain   FileDownloader  MediaStoreSaver  DownloadNotifier
              (find video URL) (OkHttp stream) (Gallery file)   (progress / done / error)
                     │
                     ▼
             DownloadRepository (Room) ◀──── HistoryViewModel ◀── MainActivity
```

Packages: `ui` (screens, view models), `share` (receiver activity), `domain` (use cases, models),
`extract` (link parser, extractors), `download` (worker, downloader, saver, notifier), `data` (Room,
DataStore, repository), `di` (Hilt modules).

## Components and interfaces

### ShareReceiverActivity

- Declared with an `ACTION_SEND` / `text/plain` intent filter, `Theme.Translucent.NoTitleBar`,
  `excludeFromRecents="true"`, `noHistory="true"`, and its own task affinity, so it never shows up as a
  screen and never brings the main screen forward.
- `onCreate`: read `EXTRA_TEXT`, call `StartDownloadUseCase`, show a `Toast` with the result
  ("Download started", "This is not an Instagram post link", "Already downloaded"), then `finish()`.
  Requirements 1.1–1.4.
- If the first-launch notice was not accepted yet, it opens `MainActivity` with the link as an extra instead.
  `MainActivity` shows the notice and starts the download after the user accepts it. Requirement 1.5.
- On Android 13+, if notification permission was never asked, it asks once. The download is queued whatever
  the answer. Requirement 5.3.

### LinkParser

```kotlin
sealed interface ParsedLink {
    data class Post(val shortcode: String, val cleanUrl: String) : ParsedLink
    data object NotInstagram : ParsedLink
}
fun parse(sharedText: String): ParsedLink
```

- Finds the first URL in the text. Instagram sometimes adds a caption around it.
- Accepts hosts `instagram.com`, `www.instagram.com` and `m.instagram.com`, with paths `/p/<code>`,
  `/reel/<code>`, `/reels/<code>` and `/tv/<code>`. The code matches `[A-Za-z0-9_-]+`.
- `cleanUrl` drops the query string and fragment (`?igsh=…`, `?utm_source=…`) and becomes
  `https://www.instagram.com/p/<code>/`. Requirement 1.4.
- Rejects stories (`/stories/`), profiles and every other path, because they are out of scope.

### StartDownloadUseCase

1. Parse the link. If it's `NotInstagram`, return that result.
2. Look up the history by `shortcode`. If a row is `DONE` and its file still exists, return `AlreadyDownloaded`
   and post the "Already downloaded" notification with Open and Download again actions. Requirement 2.6.
3. Otherwise insert or reset the row to `QUEUED` and enqueue a unique work named `download-<shortcode>`
   with `ExistingWorkPolicy.KEEP`, so sharing the same post twice doesn't run it twice. The work requires a
   connected network.
4. A `force` flag, used by the "Download again" action, skips step 2.

### Extractor chain

```kotlin
data class VideoInfo(
    val shortcode: String,
    val videoUrl: String,
    val owner: String?,        // account name, for the file name
    val thumbnailUrl: String?,
)

sealed class ExtractError {
    data object Private : ExtractError()
    data object NotFound : ExtractError()
    data object NoVideo : ExtractError()      // photo post or unsupported carousel
    data object Blocked : ExtractError()      // rate-limited or login wall
    data object Unrecognized : ExtractError() // page format changed
}

interface VideoExtractor {
    suspend fun extract(shortcode: String): Result<VideoInfo>  // failure carries an ExtractError
}
```

`ExtractorChain` tries these in order and returns the first success. If they all fail, it returns the most
specific error: `Private`, `NotFound` and `NoVideo` win over `Blocked`, which wins over `Unrecognized`.

1. **GraphQlExtractor**: POSTs to `https://www.instagram.com/graphql/query` with the public web query for a
   post, using the shortcode. Reads `video_url`, `owner.username`, `display_url` and `is_video`. Request
   headers mimic the public web client (`X-IG-App-ID` and a desktop browser user agent). No cookies, no login.
2. **EmbedExtractor**: GETs `https://www.instagram.com/p/<code>/embed/captioned/` and reads the video URL from
   the JSON in the page's scripts, or from the `<video>` element.
3. **OgMetaExtractor**: GETs the post page and reads the `og:video` / `og:video:secure_url` meta tags.

**Spike result (2026-11-30):** without login all three fail, from a cloud server and from a phone on its own
network: GraphQL answers HTTP 403 / 401 `{"require_login":true}`, and the embed and post pages answer
Instagram's generic error page (`"pageID":"httpErrorPage"`, HTTP 200) even for public Reels. So the app now
logs in (Requirement 5.4):

- `LoginActivity` shows `https://www.instagram.com/accounts/login/` in a WebView (JavaScript on, no file
  access, navigation limited to instagram.com and facebook.com). It closes when the `sessionid` cookie appears.
  The password is typed into Instagram's page; the app never reads it.
- The session stays in the WebView cookie store (app-private, `allowBackup=false`). `WebViewCookieJar` gives
  those cookies to OkHttp for `instagram.com` hosts only, never to the video CDN.
- **MediaInfoExtractor** runs first: `GET /api/v1/media/<id>/info/` with `X-IG-App-ID` and `X-CSRFToken`,
  where `<id>` is the shortcode decoded as base 64. It reads `items[0].video_versions[0].url`,
  `user.username`, `image_versions2.candidates[0].url` and `media_type` (2 = video). HTTP 400 "Media not found
  or unavailable" means deleted or private-and-not-followed. The three methods above remain as fallbacks.
- `ExtractError.LoginRequired` (HTTP 401, login redirect, `require_login`) ranks below Private/NotFound/NoVideo
  and above Blocked. The worker then drops the `sessionid` cookie, and the failure notification's Log in action
  opens the login page and retries the post.
- Risk: Instagram may rate-limit or flag accounts that download a lot. The app suggests a secondary account.

Instagram changes these endpoints without notice. The
first implementation task is a spike that confirms which ones work and records the exact query id and headers.
Each extractor gets saved-response test fixtures, so a broken format is caught by a test instead of by users.
Requirement 3.5 maps `Unrecognized` and `Blocked` to "Downloads from Instagram are not working right now".

### DownloadWorker

A `CoroutineWorker` that calls `setForeground()` with a progress notification, so the download continues when
the user leaves Instagram or the app. Requirement 2.3.

1. Row becomes `EXTRACTING`. Run the `ExtractorChain`. On an error, the row becomes `FAILED` with the error
   type, and an error notification is posted.
2. Row becomes `DOWNLOADING`. A `HEAD`-like request (or the response's `Content-Length`) gives the size. If it
   is known and bigger than the free space (`StatFs` on the target volume), fail with `NoSpace`.
   Requirement 3.4.
3. `FileDownloader` streams the body into the pending Gallery file in 64 KB chunks, updating progress at most
   every 500 ms (`setProgress` and notification). Unknown size shows an indeterminate bar. Requirement 2.2.
4. On a network error mid-download it returns `Result.retry()`, with exponential backoff starting at 10 s.
   After the 3rd attempt (`runAttemptCount >= 3`) the row becomes `FAILED` with `Network`. Requirement 3.3.
5. On success: publish the Gallery file, set the row to `DONE` with the file URI, and post the "Download
   complete" notification. Tapping it opens the video. Requirement 2.4.
6. Cancel: the notification's Cancel action and the history's Cancel button call
   `WorkManager.cancelUniqueWork`. The worker catches `CancellationException`, deletes the pending file, and
   sets the row to `CANCELLED`. Requirement 2.5.

### MediaStoreSaver

- File name: `<owner>_<shortcode>.mp4`, or `<shortcode>.mp4` when the owner is unknown. Characters that aren't
  letters, digits, `.`, `_` or `-` are replaced with `_`. Requirement 2.7.
- **Android 10+ (API 29+):** insert into `MediaStore.Video.Media` with
  `RELATIVE_PATH = Movies/InstaDownLoader` and `IS_PENDING = 1`. Write through `openOutputStream`, then set
  `IS_PENDING = 0`. No storage permission is needed. Requirement 5.2.
- **Android 8–9 (API 26–28):** write to `Environment.getExternalStoragePublicDirectory(DIRECTORY_MOVIES)/
  InstaDownLoader/`, then call `MediaScannerConnection.scanFile` so the Gallery sees it. This needs
  `WRITE_EXTERNAL_STORAGE` (declared with `maxSdkVersion="28"`), requested the first time a download starts
  on those versions.
- `delete(uri)` removes the file. `exists(uri)` queries the URI to detect files deleted outside the app.

### DownloadNotifier

Channels: `downloads_progress` (low importance, silent) and `downloads_result` (default importance).

| Notification | Actions |
|---|---|
| Progress | Cancel |
| Download complete | tap opens the video (`ACTION_VIEW`, `video/mp4`, `FLAG_GRANT_READ_URI_PERMISSION`); Share |
| Already downloaded | Open, Download again |
| Failed | Retry (except for `Private`, `NotFound` and `NoVideo`) |

If notifications are not allowed, everything still works and the result is visible in the history.

### UI (MainActivity, Compose)

- **First-launch notice:** a full-screen dialog, "Only download content you have the right to save. Saving
  Instagram content may break Instagram's Terms of Use." with an "I understand" button. Acceptance is stored
  in DataStore. Requirement 5.6.
- **Home:** a link field with a paste button and Download. When the clipboard holds a post link on resume,
  a chip says "Use copied link". It does not fill the field by itself. Requirement 1b.
- **History:** a `LazyColumn` from `DownloadRepository.observeAll()`, newest first, with a thumbnail (Coil,
  from `thumbnailUrl`), account, date, and a status chip (Queued, Downloading 42%, Done, Failed with reason,
  Cancelled, File missing). Requirement 4.1.
  - Tap a Done row to open the video. Requirement 4.2.
  - Menu: Share (`ACTION_SEND` with the content URI), Retry, Cancel, Delete. Requirement 4.3.
  - Delete asks "Also delete the video file?" with a checkbox, then removes the row and, if ticked, the file.
    Requirement 4.4.
  - On screen resume, rows that are Done are checked with `exists(uri)`. Missing ones are shown as "File
    missing". Requirement 4.5.

## Data model

Room database `insta.db`, one table:

```kotlin
@Entity(tableName = "downloads", indices = [Index(value = ["shortcode"], unique = true)])
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val shortcode: String,
    val sourceUrl: String,          // cleaned post link
    val owner: String?,
    val thumbnailUrl: String?,
    val status: DownloadStatus,     // QUEUED, EXTRACTING, DOWNLOADING, DONE, FAILED, CANCELLED
    val progress: Int?,             // 0..100, null when unknown
    val errorType: ErrorType?,      // PRIVATE, NOT_FOUND, NO_VIDEO, BLOCKED, UNRECOGNIZED, NETWORK, NO_SPACE
    val fileUri: String?,
    val fileName: String?,
    val createdAt: Long,
    val updatedAt: Long,
)
```

One row per post: downloading a post again reuses its row. "File missing" is computed in the UI, not stored.

DataStore keys: `notice_accepted` (Boolean), `notification_permission_asked` (Boolean).

## Error handling

| Error | When | Message | Retry |
|---|---|---|---|
| Not a post link | Parser rejects the text | This is not an Instagram post link | No |
| `PRIVATE` | Page says the account is private or asks for login on that post | This post is from a private account | No |
| `NOT_FOUND` | HTTP 404 or "page isn't available" | This post was deleted or doesn't exist | No |
| `NO_VIDEO` | Post found, `is_video` false | This post has no video | No |
| `BLOCKED` | HTTP 429, 401 or login redirect on every extractor | Downloads from Instagram are not working right now | Yes |
| `UNRECOGNIZED` | No extractor understood the response | Downloads from Instagram are not working right now | Yes |
| `NETWORK` | No connection, or 3 failed attempts | No internet connection | Yes |
| `NO_SPACE` | Size known and bigger than free space | Not enough free space on the phone | Yes |

Without a connection at all, the work waits for the network constraint and the row stays Queued
("Waiting for connection"). Requirement 3.2.

Privacy: the only network calls go to `instagram.com` and Instagram's CDN (`*.cdninstagram.com`,
`*.fbcdn.net`). There is no analytics or crash reporting library. Requirement 5.5. The app never shows a login
screen and stores no credentials. Requirement 5.4.

## Testing strategy

- **Unit tests (JVM):**
  - `LinkParser`: Reels, posts, `/tv/`, `m.` host, links with captions around them, tracking parameters,
    stories, profiles, non-Instagram links.
  - Each extractor against saved fixtures in `src/test/resources/fixtures/`: a public Reel, a public video
    post, a photo post, a private post, a 404 and a login wall. Served by MockWebServer.
  - `ExtractorChain`: order, fallback, and which error wins.
  - `StartDownloadUseCase`: new link, duplicate with file, duplicate with missing file, force.
  - File name sanitizing.
- **Worker tests** (Robolectric + `TestListenableWorkerBuilder`): success, retry then failure after 3
  attempts, cancel deletes the partial file, no space.
- **Room tests:** in-memory database, unique shortcode, status updates.
- **Instrumented tests** on an emulator (API 26 and API 34): `MediaStoreSaver` writes, publishes and deletes;
  a share intent to `ShareReceiverActivity` finishes without showing a screen and enqueues the work.
- **Manual check before each release:** share a public Reel and a public video post from the Instagram app on
  a real phone, because the extractors depend on live Instagram behaviour that tests can't fully cover.

## Risks

- **Instagram changes or blocks the public endpoints.** This is the main risk. The extractor chain, the
  fixtures and the "not working right now" message limit the damage, but fixing it needs an app update.
- **More posts may require login over time.** Those will show as `PRIVATE` or `BLOCKED`. Supporting login
  would conflict with Requirement 5.4.
- **Instagram's share sheet** sometimes shows its own targets first. InstaDownLoader appears under "Share
  to…" / "More", where the user can pin it for one-tap access.
