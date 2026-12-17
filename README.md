# DEXO

DEXO is an Android Kotlin + Jetpack Compose app for importing and organizing media that the user is allowed to save.

## Features in this starter release
- Dark red/black/silver interface
- Share text links to DEXO
- Receive shared video/audio files using Android Sharesheet
- Copy received media to `Download/DEXO/TikTok`
- Show available media metadata (resolution, FPS when available, duration, file size, MIME type)
- Share saved media onward
- GitHub Actions debug APK build

## Important limitations
- DEXO does not scrape TikTok, bypass private-video restrictions, or remove creator watermarks.
- For TikTok links, use TikTok's own Save video option when it is available, then share the saved file to DEXO.
- The quality selector is a preference display only in this starter release; imported files retain original quality. No transcoding or audio extraction is included.

## Build
Push the project to GitHub. Open **Actions**, select **DEXO Android Build**, and run the workflow (or push to `main`). Download `DEXO-debug-apk` from the completed workflow run's Artifacts section.
