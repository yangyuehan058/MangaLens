<p align="center">
  <img src="docs/images/icon.png" width="112" alt="MangaLens Icon" />
</p>

<h1 align="center">MangaLens (漫译 Lens)</h1>

<p align="center">
  <strong>100% On-Device, Privacy-First Android Manga & Webtoon Screen Translator</strong><br/>
  Double-tap the floating ball to overlay natural translations directly inside speech bubbles
</p>

<p align="center">
  <a href="README.md">简体中文</a> · <strong>English</strong>
</p>

<p align="center">
  <img alt="Platform" src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-26446E" />
  <img alt="Version" src="https://img.shields.io/badge/version-v0.6.8--alpha-D96B43" />
  <img alt="Runtime" src="https://img.shields.io/badge/runtime-llama.cpp%20%2B%20ONNX%20Runtime-385A8A" />
  <img alt="License" src="https://img.shields.io/badge/license-Apache--2.0-2A6F4E" />
</p>

<p align="center">
  <a href="https://github.com/yangyuehan058/MangaLens/releases/latest"><strong>⬇️ Download APK from Releases (v0.6.8-alpha, 76.7 MB · arm64)</strong></a>
</p>

---

## Download & Install

Head to **[GitHub Releases](https://github.com/yangyuehan058/MangaLens/releases/tag/v0.6.8-alpha)** and download **`MangaLens-v0.6.8-alpha-arm64.apk`** (includes bubble detection and base multilingual/KO/EN OCR; lean `arm64-v8a` build for Android 8.0+; use a `debug` build or `v0.4.1-alpha` if running on an `x86_64` emulator).

After installing, open the **Models** tab (split into **Translation (13)** and **OCR (8)** directories) to download models matching your device RAM (`OPUS-MT` fast pack, `Hy-MT3 1.8B / 7B`, `TranslateGemma 4B`, `Qwen3 0.6B / 4B`, `EXAONE 4.0 1.2B`, `Sakura / GalTransl` JP→ZH packs, plus `PP-OCRv6` / `PP-OCRv6_manga` OCR packs), or import a local `.gguf` file.

> Note: The `v0.6.8-alpha` preview APK is signed with a debug keystore for convenient sideload testing.

## Features

- **100% Offline Local Pipeline**: Screen capture, bubble detection, OCR, LLM translation, and overlay rendering all run locally on your Android device—no screenshots uploaded, no ads, no cloud API fees.
- **Double-Tap Floating Ball Overlay**:
  - **Double-tap**: Hides the floating ball for a clean capture, auto-detects source language across 6 major languages (`KO` / `JA` / `EN` / `ZH` / `FR` / `ES`), and renders color-matched translations directly over the original bubbles.
  - **Single-tap**: Toggles original/translated comparison or opens quick actions; **long-press** any bubble to inspect OCR text, retranslate a single line, or add terms to your glossary.
  - Dense pages render progressively in chunks, with a post-overlay baseline recapture and a `3.2s` grace period to prevent flickering/premature dismissal.
- **Comic-Aware Reading Order**: Automatically clusters and sorts bubbles for Korean webtoons (top → bottom), Japanese manga (right → left), and Western comics (left → right).
- **Fluency & Per-Series Profiles (`v0.5.0-alpha`)**:
  - **Cross-bubble sentence merging**: Detects adjacent split dialogue bubbles (ellipsis/connective endings), translates them as one coherent sentence, and splits the output cleanly back at punctuation ratios.
  - **Isolated series profiles**: Each manga/webtoon stores its own reading order, style, role/honorific tone note, glossary, and rolling 8-pair cross-page context memory.
  - **Two-pass polish & area/region OCR**: Optional global colloquial polish pass plus one-tap per-bubble polish; quick menu includes **area-select translate** (multi-bubble crop-and-overlay) and **append region translate** (missed captions/notes), per-bubble hide, all 6 styles, and outline/frosted toggle.
- **Fast NMT, Dual-Track Mode & UI Polish (`v0.5.2 – v0.5.6-alpha`)**:
  - Multi-variant dynamic `llama.cpp` CPU backends (all 7 Android variants with runtime ISA scoring for `dotprod` / `i8mm` / ARMv9).
  - Bundled offline `OPUS-MT INT8 ONNX` fast engine (1–2s draft pass) plus **Dual-Track Parallel Mode**: renders fast drafts immediately while refining from OCR source text with a local GGUF model in the background, toggleable with zero wait via the side pill.
  - Fixed single-model fallback & Japanese over-merging, aligned `Hy-MT3` official terminology/context phrasing, persisted per-series context memory with visible UI preview & telemetry counts.
- **Contour-Aware Typesetting & Mochi Liquid-Glass UI (`v0.6.1 – v0.6.8-alpha`)**:
  - `BubbleMasker` strips tails on both vertical and horizontal axes, extracts a 12-band horizontal contour profile (`shapeProfile`), and anchors oversized masks back to the original text box; horizontal lines wrap with contour-aware balancing & CJK kinsoku rules, while vertical CJK improves round-bubble detection, balanced columns, and punctuation nudging.
  - 3-layer faithfulness-first prompts (`Faithfulness → Style → Detected Source Nuance`) with universal presets (default `Natural`), automatic `PromptTier` scaling (`≤2B / 4B / 7B+`), dynamic per-chunk glossary matching, and simplified **Glossary & Memory** settings (`Global` default, optional book-split sheet, toggleable/per-line deletable context memory, collapsed advanced tone tuning).
  - Model Hub splits into **Translation (13)** and **OCR (8)** tabs with tier/language filters and live per-language active OCR routing badges (`PP-OCRv6_manga v0.3`, `PP-OCRv6 Small / Medium`, keeping builtin `PP-OCRv5 Korean` for Hangul).
  - Full Mochi / iOS 26 UI overhaul with continuous-curvature squircle corners, `#F2F2F7` light & OLED `#000000` dark themes, Android 12+ live GPU backdrop blur + Android 13+ AGSL Fresnel liquid-glass rim lighting.
- **Style Control**:
  - Supports `Hy-MT3` style-control prompting with 6 universal presets (Natural, Intense Drama, Romance, Action, Humor, Fantasy) and adjustable sampling temperature (`0.0` / `0.22` / `0.42`).
- **Open Model Hub & Switchable Mirrors (CN-Friendly)**:
  - Automatically profiles device RAM, free storage, and CPU ABI (`arm64-v8a` / `x86_64`) to badge each model accordingly.
  - **Every downloadable model** (`Hy-MT3 1.8B`, `HY-MT1.5 1.8B`, `EXAONE 4.0 1.2B`, `Qwen3 0.6B`, and Latin `PP-OCRv5`) provides 3 verified routes: **ModelScope (CN Direct) / HF-Mirror / HuggingFace Official**, with an in-app route switcher, latency probe, resumable downloads, and full SHA-256 verification.
  - Shares a single `llama.cpp` runtime across models, enforces single-model mutual exclusion to prevent OOM, auto-unloads idle models, and supports local `.gguf` import.
- **Editorial Paper & Ink UI**: Inspired by Mihon / ReadYou—light paper, dark charcoal, and follow-system themes, a spring-animated floating capsule nav bar, adaptive vector launcher icon, splash animation, and a 3-step animated onboarding flow.

## Previews

> Visual previews below are exported from the project promo demo (rendered concept visuals) illustrating the `v0.4.0-alpha` workflow and model tier design.

| Double-Tap Floating Ball Overlay | Pick Models by Device Specs |
| :---: | :---: |
| ![Double-tap overlay](docs/images/hero_overlay.jpg) | ![Device-aware model tiers](docs/images/model_tiers.jpg) |
| **Open Model Hub & Local Import** | **Light / Dark Themes & Floating Capsule Nav** |
| ![Open Model Hub](docs/images/model_hub.jpg) | ![Dual themes and capsule navigation](docs/images/themes_nav.jpg) |

## Model Matrix

### 1. Built-in Detection & OCR (fetched via setup script, excluded from Git history)

| Component | Source Model | Size | Purpose | License |
| :--- | :--- | :---: | :--- | :--- |
| Bubble / text detector | `ogkalu/comic-text-and-bubble-detector` (`detector-v4-s_int8.onnx`) | 10.6 MB | Distinguishes `bubble` / `text_bubble` / `text_free` | Apache-2.0 |
| Text line detector | `PaddlePaddle/PP-OCRv5_mobile_det_onnx` | 4.6 MB | Universal DBNet line detector | Apache-2.0 |
| Multilingual OCR (default) | `PaddlePaddle/PP-OCRv5_mobile_rec_onnx` | 15.8 MB | Japanese / Chinese / French / Spanish, etc. | Apache-2.0 |
| Korean OCR | `monkt/paddleocr-onnx` (`korean`) | 12.8 MB | Korean Hangul webtoons | Apache-2.0 |
| English OCR | `monkt/paddleocr-onnx` (`english`) | 7.5 MB | Western comics / digits | Apache-2.0 |

### 2. Optional Translation LLMs (listed in `models_manifest.json`, downloadable in-app or via `.gguf` import)

| Device Tier | Model | Quant / Size | Sources (Switchable) | Notes |
| :--- | :--- | :---: | :--- | :--- |
| 8–12 GB+ (High Quality) | `tencent/Hy-MT3-1.8B-GGUF` | `Q8_0` · 1.78 GB | ModelScope / HF-Mirror / HuggingFace | 8-bit quantization for richer nuance and dialogue flow |
| 6–8 GB+ (Primary) | `tencent/Hy-MT3-1.8B-GGUF` | `Q4_K_M` · 1.26 GB | ModelScope / HF-Mirror / HuggingFace | 102 languages, OCR typo tolerance & colloquial style control |
| 6 GB+ (Lighter alt) | `tencent/HY-MT1.5-1.8B-GGUF` | `Q4_K_M` · 1.06 GB | ModelScope / HF-Mirror / HuggingFace | ~200 MB smaller than Hy-MT3 |
| 4–6 GB (Korean focus) | `LGAI-EXAONE/EXAONE-4.0-1.2B-GGUF` | `Q4_K_M` · 775 MB | ModelScope / HF-Mirror / HuggingFace | Lightweight Korean-first model for natural honorifics |
| 3–4 GB (Entry / fast) | `Qwen/Qwen3-0.6B-GGUF` | `Q8_0` · 610 MB | ModelScope / HF-Mirror / HuggingFace | Fast low-RAM option with thinking disabled |
| European OCR pack | `PaddlePaddle/latin_PP-OCRv5_mobile_rec_onnx` | `FP32` · 7.7 MB | ModelScope / HF-Mirror / HuggingFace | Official Latin pack (KO / EN / JA / ZH are bundled) |

## Architecture

```mermaid
flowchart LR
    A["Double-Tap Ball<br/>MediaProjection"] --> B["Bubble / Narration Detection<br/>RT-DETR-v2 (INT8 ONNX)"]
    B --> C["Offline Multilingual OCR<br/>PP-OCRv5 Mobile"]
    C --> D["Reading Order + Bilingual Context<br/>+ Glossary + Style Prompt"]
    D --> E["Batched Local LLM Translation<br/>llama.cpp (GGUF)"]
    E --> F["Color-Matched Solid / Pill<br/>BubbleOverlayView"]
```

## Quick Build

The repository keeps Git history lightweight (~0.4 MB of source files): `third_party/llama.cpp`, `.onnx` OCR models, and `.gguf` LLM weights are **not** committed to Git.

### 1. Prerequisites
- JDK 17
- Android SDK (`compileSdk 35`, `targetSdk 35`)
- Android NDK `28.2.13676358` and CMake `3.22.1`
- Gradle `8.12` (or open directly in Android Studio)

### 2. Fetch `llama.cpp` & Built-in OCR Models

**Windows (PowerShell):**
```powershell
git clone https://github.com/yangyuehan058/MangaLens.git
cd MangaLens
powershell -ExecutionPolicy Bypass -File .\scripts\setup_deps.ps1
```

**macOS / Linux:**
```bash
git clone https://github.com/yangyuehan058/MangaLens.git
cd MangaLens
chmod +x scripts/setup_deps.sh
./scripts/setup_deps.sh
```

The setup script:
1. Clones `ggml-org/llama.cpp` pinned at commit `525dba5653262812d0a607e9ef1d81a9c74a2fee` into `third_party/llama.cpp/`;
2. Downloads all 5 built-in OCR/detection `.onnx` models from HuggingFace into `app/src/main/assets/ocr/` and verifies each SHA-256 checksum.

### 3. Build
- Open the project root in **Android Studio** and run `app` (`debug` includes `arm64-v8a` + `x86_64`; `release` targets `arm64-v8a` only);
- Or from CLI with Gradle 8.12:
  ```bash
  gradle assembleRelease
  ```

> **Notes**:
> - `app/build.gradle.kts` currently signs the `release` variant with the `debug` keystore for convenient sideload testing. Replace it with a dedicated release keystore before any store distribution.
> - `settings.gradle.kts` includes an Aliyun Maven mirror alongside Google Maven and Maven Central; adjust repository ordering if desired for your region.

## Project Layout

```text
MangaLens/
├── app/src/main/
│   ├── assets/
│   │   ├── models_manifest.json     # Unified manifest for LLMs and optional OCR packs
│   │   └── ocr/                     # Dictionaries tracked in Git; .onnx fetched via script
│   ├── cpp/                         # llama.cpp JNI bridge & CMakeLists.txt
│   ├── java/com/mangalens/app/
│   │   ├── core/                    # Device profiler, settings store, bitmap utils, data models
│   │   ├── engine/                  # BubbleDetector, PpOcrEngine, LlamaBridge, prompt adapters
│   │   ├── modelhub/                # Manifest registry, resumable downloader, SHA-256 & local import
│   │   ├── service/                 # MediaProjection service, floating ball & overlay view
│   │   └── ui/                      # Home, Model Hub, Debug Test, Settings, Onboarding & components
│   └── res/                         # Adaptive vector launcher icon & themes
├── docs/images/                     # README preview assets
├── scripts/                         # Dependency & OCR model setup scripts (ps1 / sh)
├── LICENSE                          # Apache-2.0
└── NOTICE                           # Third-party software & model notices
```

## Status & Known Limitations

- Current version: `v0.6.8-alpha` (`minSdk 26`, lean `arm64-v8a` release APK), verified on Android 15 emulator and sideloaded physical device testing.
- Reader apps protected with `FLAG_SECURE` block screen capture at the OS level.
- MangaLens is a purely local translation utility and includes no cloud backend or copyrighted comic content.

## License & Acknowledgements

Source code is licensed under the **[Apache License 2.0](LICENSE)**. Third-party libraries and upstream models remain governed by their respective licenses (see [NOTICE](NOTICE)):

- [llama.cpp](https://github.com/ggml-org/llama.cpp) (MIT)
- [ONNX Runtime Mobile](https://github.com/microsoft/onnxruntime) (MIT)
- [ogkalu/comic-text-and-bubble-detector](https://huggingface.co/ogkalu/comic-text-and-bubble-detector) (Apache-2.0)
- [PaddlePaddle/PP-OCRv5](https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx) & [monkt/paddleocr-onnx](https://huggingface.co/monkt/paddleocr-onnx) (Apache-2.0)
- [tencent/Hy-MT3-1.8B-GGUF](https://huggingface.co/tencent/Hy-MT3-1.8B-GGUF) (Apache-2.0)
- [tencent/HY-MT1.5-1.8B-GGUF](https://huggingface.co/tencent/HY-MT1.5-1.8B-GGUF) (Tencent Hunyuan License)
- [LGAI-EXAONE/EXAONE-4.0-1.2B-GGUF](https://huggingface.co/LGAI-EXAONE/EXAONE-4.0-1.2B-GGUF) (EXAONE AI Model License)
- [Qwen/Qwen3-0.6B-GGUF](https://huggingface.co/Qwen/Qwen3-0.6B-GGUF) (Apache-2.0)
- UI typography and layout inspired by open-source readers such as Mihon, Kotatsu, and ReadYou.
