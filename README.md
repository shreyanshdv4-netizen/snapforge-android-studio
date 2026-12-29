# SnapForge Studio

An all-in-one Android creation studio combining a **100% Offline Image-to-PDF Converter** and an **AI Prompt-to-Image Generator** in a unified workflow.

## Compatibility & Architecture
- **Target Compatibility:** Android 11 (`minSdk = 30`, `targetSdk = 30`, compiled against `compileSdk = 34` for Jetpack Compose BOM `2024.10.00` AAR requirements)
- **Tech Stack:** Kotlin, Jetpack Compose, Material 3 (Dynamic Color + Dark/Light themes), MVVM (`ViewModel` + `StateFlow`), Coroutines (`Dispatchers.IO`), OkHttp, Coil.
- **Scoped Storage Compliant:** Uses Android's system Photo Picker (`PickMultipleVisualMedia` / `GetMultipleContents`), `MediaStore.Downloads` for saving PDFs, `MediaStore.Images` for saving generated artwork, and `FileProvider` for instant Open & Share intents—zero deprecated `WRITE_EXTERNAL_STORAGE` permissions.

## Core Features
1. **Image to PDF Converter (100% Offline):**
   - Pick multiple images from Gallery or capture directly from Camera.
   - **Smart Auto Crop:** Automatically detects and trims document borders, desk backgrounds, and screenshot margins—available per page (with 1-tap Undo), via **Auto Crop All**, or automatically via **Smart Auto Crop on Import**.
   - Grid preview with page numbering, reorder controls, 90° rotation, and removal.
   - Configurable **Page Size** (A4, Letter, Fit-to-Image), **Margins** (None, Small, Standard), **Compression Quality** (High, Medium, Low), and custom filename.
   - Native `android.graphics.pdf.PdfDocument` background rendering with live page progress indicator.
   - Saves directly to `Downloads` and provides instant **Open PDF** and **Share** actions.

2. **Prompt to Image Generator:**
   - Multi-line prompt editor, 5 style presets (*Photorealistic, Anime, Digital Art, Minimalist, 3D Render*), and 3 aspect ratios (*1:1, 16:9, 9:16*).
   - Works immediately out of the box via **Pollinations AI (no API key required)**.
   - Optional encrypted custom API key support for **Google Gemini Image API** (`gemini-nano-banana-2.1` / Imagen) and **Hugging Face Inference API** (`FLUX.1-schnell`) stored locally on-device using `EncryptedSharedPreferences` (AES256-GCM).
   - **1-Tap "Add to PDF":** Send any generated artwork straight into the PDF Converter workspace.

3. **Creations / History Tab:**
   - Filterable list of created PDFs and AI-generated images with quick **Open**, **Share**, **Delete**, and **Add to PDF** controls.

4. **Automatic GitHub OTA Update Server:**
   - Every push to `main` triggers GitHub Actions to sign a new release APK (using persistent repository keystore secrets so updates install seamlessly in-place), generate `update-manifest.json` with commit-based **What's New** notes, and publish a Latest GitHub Release.
   - Older installed versions automatically check `releases/latest/download/update-manifest.json` on startup, display a **New Update Available** dialog/banner with What's New details, download the APK with live progress, and launch Android's `PackageInstaller` directly.

## Building Locally
```bash
./gradlew testDebugUnitTest assembleRelease
```
