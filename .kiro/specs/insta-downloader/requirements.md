# Requirements: InstaDownLoader (Android)

## Introduction

InstaDownLoader is an Android app that saves Instagram videos to the phone so the user can watch them offline.
The user gives the app a post link, either by sharing it from the Instagram app or by pasting it, and the app
downloads the video into the phone's gallery. The main flow is: tap the share (paper plane) button on a video
in Instagram, pick InstaDownLoader, and the download starts on its own.

The app reads Instagram's public web pages to find the video. Instagram offers no official way to do this, so
it is against Instagram's Terms of Use and can stop working whenever Instagram changes its pages. The app is
for personal use and is not meant for Google Play.

Scope for the first version:
- Single-video posts and Reels.
- Public posts only.
- Personal use: the user is responsible for having the right to save the content (Instagram's Terms of Use
  and the creator's copyright still apply).

Out of scope for the first version: Stories, private accounts, carousels with several items, photos,
bulk/profile downloads, and publishing to Google Play.

## Glossary

- **Post link**: an Instagram URL such as `https://www.instagram.com/reel/<code>/` or `https://www.instagram.com/p/<code>/`.
- **Download**: a request to save the video of one post link.
- **Gallery**: the phone's shared `Movies/InstaDownLoader` folder, visible in the Photos/Gallery apps.

## Requirements

### Requirement 1: Download by sharing from Instagram

**User story:** As a user, I want to tap the share (paper plane) button on an Instagram video, pick
InstaDownLoader, and have the video download by itself, so that I can stay in Instagram.

#### Acceptance criteria

1. WHEN the user shares a post link to InstaDownLoader from Instagram (or any other app) THEN the app SHALL
   start downloading it straight away, without the user tapping a Download button.
2. WHEN a shared link starts a download THEN the app SHALL NOT open its main screen; it SHALL show a short
   "Download started" message and the user SHALL stay in the app they shared from.
3. IF the shared text is not an Instagram post or Reel link THEN the app SHALL show "This is not an Instagram
   post link" and SHALL NOT start a download.
4. WHEN a valid link has tracking parameters (for example `?igsh=...`) THEN the app SHALL remove them before
   using it.
5. IF the user has not yet accepted the first-launch notice (Requirement 5.6) THEN the app SHALL show it once,
   and SHALL start the shared download as soon as the user accepts it.

### Requirement 1b: Download by pasting a link

**User story:** As a user, I want to paste a post link in the app, as a fallback when sharing isn't possible.

#### Acceptance criteria

1. WHEN the user pastes text into the link field and taps Download THEN the app SHALL download it.
2. WHEN the app opens and the clipboard holds a post link THEN the app SHALL offer to use it, without
   filling it in automatically.
3. Requirement 1.3 and 1.4 SHALL apply to pasted links too.

### Requirement 2: Download the video

**User story:** As a user, I want to download the video from a post link, so that I can watch it offline.

#### Acceptance criteria

1. WHEN a download starts with a valid link THEN the app SHALL read the public post page, find the video file
   of that post, and save it to the Gallery as an MP4. No Instagram login is used.
2. WHILE a download is in progress THE app SHALL show its progress as a percentage, or as "in progress" when
   the size is unknown.
3. WHEN the user leaves the app during a download THEN the download SHALL continue and SHALL show a
   notification with its progress.
4. WHEN a download finishes THEN the app SHALL show a notification that opens the video when tapped.
5. WHEN the user taps Cancel THEN the app SHALL stop the download and SHALL delete any partial file.
6. WHEN the same post was already downloaded and its file still exists THEN the app SHALL NOT download it
   again; it SHALL show an "Already downloaded" notification with an "Open" action and a "Download again"
   action.
7. The saved file SHALL be named `<account>_<post code>.mp4`, or `<post code>.mp4` when the account name is
   unknown.

### Requirement 3: Errors

**User story:** As a user, I want a clear message when a download fails, so that I know what to do.

#### Acceptance criteria

1. IF the post is private, deleted, or contains no video THEN the app SHALL say which of these it is, when it
   can tell, and SHALL NOT save a file.
2. IF there is no internet connection THEN the app SHALL say so and SHALL offer to retry.
3. IF the download stops because the connection is lost THEN the app SHALL retry up to 3 times before showing
   an error.
4. IF the phone does not have enough free space THEN the app SHALL say so before downloading, when the size
   is known.
5. IF Instagram changes how its pages work and the app can no longer find videos THEN the app SHALL show
   "Downloads from Instagram are not working right now" instead of a technical error.

### Requirement 4: Download history

**User story:** As a user, I want to see what I downloaded, so that I can open or remove those videos.

#### Acceptance criteria

1. The app SHALL list past downloads, newest first, with a thumbnail, account name, date and status.
2. WHEN the user taps a finished download THEN the app SHALL open the video in the phone's video player.
3. WHEN the user taps Share on a download THEN the app SHALL open the Android share sheet with the video.
4. WHEN the user deletes a download THEN the app SHALL ask whether to also delete the video file, and SHALL
   remove the history entry.
5. WHEN a video file was deleted outside the app THEN its history entry SHALL show "File missing".

### Requirement 5: Permissions, privacy and platform

**User story:** As a user, I want the app to ask only for what it needs and to keep my data on my phone.

#### Acceptance criteria

1. The app SHALL run on Android 8.0 (API 26) and newer.
2. The app SHALL save to the Gallery without asking for storage permission on Android 10 and newer.
3. On Android 13 and newer, the app SHALL ask for notification permission the first time a download starts,
   and downloads SHALL still work if the user refuses.
4. The app SHALL NOT see or store the user's Instagram password. Because Instagram no longer shows posts to
   logged-out visitors (confirmed 2026-11-30, see `design.md`), the user logs in once on Instagram's own login
   page inside the app; the app SHALL keep only the resulting session cookies, in its private storage, SHALL
   send them only to `instagram.com`, and SHALL offer Log out to remove them. WHEN a download needs a session
   and there is none or it expired THEN the app SHALL show the login page and start the download afterwards.
5. The app SHALL NOT send links, history or any other data to servers other than Instagram's.
6. The app SHALL show, on first launch, a short notice that the user must only download content they have the
   right to save.
