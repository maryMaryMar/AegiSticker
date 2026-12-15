# AegiSticker

Local-first WhatsApp sticker pack maker for Android. Every conversion happens on the phone:
no backend, no ffmpeg, no native libraries. Images become 512x512 static WebP stickers and
videos become 512x512 animated WebP stickers muxed by a pure-Kotlin RIFF/VP8X/ANIM/ANMF
writer.

## Build

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./gradlew test assembleDebug
```

`assembleDebug` produces three APKs in `app/build/outputs/apk/debug/`:

- `app-armeabi-v7a-debug.apk`
- `app-arm64-v8a-debug.apk`
- `app-universal-debug.apk`

Distribution targets: `minSdk 29`, `compileSdk 35`, `targetSdk 35`, package
`com.aegisticker.app`.

## What it does

| Media | Result |
| --- | --- |
| Image (JPEG/PNG/WebP/HEIF/GIF) | 512x512 static WebP, ≤ 100 KB |
| Video | 512x512 animated WebP, ≤ 500 KB, 10 fps, ≤ 5 s |
| Pack tray icon | 96x96 PNG generated on device |

Packs are stored in `filesDir/packs/<identifier>/` as `pack.json`, `tray.png` and one WebP
file per sticker (`1.webp`, `2.webp`, ...). A pack holds between 3 and 30 stickers.

## Screens

- **Main**: list of packs, `New pack` dialog, `Generate Sample Pack` (six drawn static
  stickers, one drawn animated sticker and a tray icon, all built locally).
- **Pack detail**: sticker grid, media picker (system Photo Picker, no runtime permissions),
  tap a sticker to preview it, long press to remove it, `Validate pack` and `Delete pack` in
  the overflow menu, and `Add to WhatsApp`, which starts
  `com.whatsapp.intent.action.ENABLE_STICKER_PACK` with `startActivityForResult`.

## WhatsApp integration

`content.StickerContentProvider` implements the official contract:

- authority `com.aegisticker.app.stickercontentprovider`
- URIs: `metadata`, `metadata/<id>`, `stickers/<id>`, `stickers_asset/<id>/<file>`
- cursor columns (`sticker_pack_identifier`, `sticker_pack_name`,
  `sticker_pack_publisher`, `sticker_pack_icon`, `image_data_version`,
  `whatsapp_will_not_cache_stickers`, `animated_sticker_pack`,
  `sticker_file_name`, `sticker_emoji`, ...) exactly as the WhatsApp sample expects.

`AndroidManifest.xml` declares `<queries>` for `com.whatsapp` and `com.whatsapp.w4b` and the
provider is guarded by `android:readPermission="com.whatsapp.sticker.READ"`.

The hand-off uses an `ActivityResultLauncher`, never `startActivity`. WhatsApp compares the
sticker pack authority with `Activity.getCallingPackage`, which is only set by
`startActivityForResult`, so the intent is resolved without `FLAG_ACTIVITY_NEW_TASK`
(`WhatsAppIntents.resolveIntent`). On `RESULT_CANCELED`, the reason WhatsApp gives in the
`validation_error` extra is shown in a dialog; `RESULT_OK` means the pack was added.

## Code map

```
app/src/main/java/com/aegisticker/app/
├── MainActivity.kt              pack list, new pack, sample pack
├── PackDetailActivity.kt        media import, preview, validation, WhatsApp hand-off
├── StickerContract.kt           authority, URI segments, intent extras
├── content/StickerContentProvider.kt
├── data/StickerPack.kt          models + JSON
├── data/PackRepository.kt       filesDir/packs storage
├── media/WebpChunks.kt          RIFF reader (pure Kotlin)
├── media/AnimatedWebpEncoder.kt RIFF/VP8X/ANIM/ANMF muxer (pure Kotlin)
├── media/StickerBitmapOps.kt    crop, WebP compression, gallery decoding
├── media/VideoStickerEncoder.kt MediaMetadataRetriever -> animated WebP
├── media/TrayIconGenerator.kt   96x96 PNG
├── media/SamplePackFactory.kt   fully drawn demo pack
├── ui/…                         list, grid and thumbnail cache
├── util/WhatsAppIntents.kt
└── validation/…                 specs, validators, pack report
```

`AnimatedWebpEncoder` and `WebpChunks` have no Android dependency, which keeps them directly
unit-testable on the JVM.

## Tests

`./gradlew test` covers:

- RIFF parsing of real static WebP fixtures (with and without alpha).
- Chunk extraction and re-wrapping.
- VP8X/ANIM/ANMF layout, offsets, dimensions, durations, loop count, alpha and padding.
- Frame validation errors (mismatched size, out-of-canvas frames, bad durations).
- Static/animated size limits, 512x512 and 96x96 dimension rules, pack count, identifier and
  name rules.

The encoder test also writes `app/build/verification/animated-sticker.webp`, a real animated
file that can be opened in any WebP-capable viewer.

On-device tests (`./gradlew connectedDebugAndroidTest`, with an API 29+ emulator or device)
run against the real Android runtime:

- `StickerContentProviderInstrumentedTest` queries metadata, sticker list and asset
  descriptors through `ContentResolver` and checks the returned cursor columns and MIME
  types, including path-traversal rejection.
- `VideoStickerEncoderInstrumentedTest` converts a bundled MP4 via
  `MediaMetadataRetriever` into an animated WebP under 500 KB and decodes it with
  `BitmapFactory`.
- `StickerBitmapOpsInstrumentedTest` imports images from `MediaStore`, checks EXIF
  rotation handling and verifies the 512x512 output stays under 100 KB.
