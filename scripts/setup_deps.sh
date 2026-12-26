#!/usr/bin/env bash
# MangaLens Setup Script (macOS / Linux)
# Fetches upstream llama.cpp (pinned commit) and built-in ONNX OCR/detection models with SHA-256 verification.

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
LLAMA_DIR="$REPO_ROOT/third_party/llama.cpp"
LLAMA_COMMIT="525dba5653262812d0a607e9ef1d81a9c74a2fee"

sha256_file() {
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum "$1" | awk '{print $1}'
    else
        shasum -a 256 "$1" | awk '{print $1}'
    fi
}

if [[ "${SKIP_LLAMA:-0}" != "1" ]]; then
    if [[ ! -f "$LLAMA_DIR/CMakeLists.txt" ]]; then
        echo "==> Cloning llama.cpp ($LLAMA_COMMIT)..."
        mkdir -p "$(dirname "$LLAMA_DIR")"
        git clone --filter=blob:none --no-checkout https://github.com/ggml-org/llama.cpp.git "$LLAMA_DIR"
        git -C "$LLAMA_DIR" checkout "$LLAMA_COMMIT"
    else
        echo "==> llama.cpp already present at $LLAMA_DIR"
    fi
fi

download_verified() {
    local rel="$1"
    local url="$2"
    local expected="$3"
    local dest="$REPO_ROOT/$rel"
    mkdir -p "$(dirname "$dest")"

    if [[ -f "$dest" ]]; then
        local cur
        cur="$(sha256_file "$dest")"
        if [[ "$cur" == "$expected" ]]; then
            echo "==> Verified $rel"
            return 0
        fi
        echo "==> Checksum mismatch, re-downloading $rel..."
    fi

    echo "==> Downloading $rel..."
    curl -L -C - --retry 3 -o "$dest.part" "$url"
    local actual
    actual="$(sha256_file "$dest.part")"
    if [[ "$actual" != "$expected" ]]; then
        rm -f "$dest.part"
        echo "ERROR: SHA-256 mismatch for $rel (expected $expected, got $actual)" >&2
        exit 1
    fi
    mv -f "$dest.part" "$dest"
    echo "    OK ($actual)"
}

if [[ "${SKIP_OCR:-0}" != "1" ]]; then
    download_verified \
        "app/src/main/assets/ocr/det/detector-v4-s_int8.onnx" \
        "https://huggingface.co/ogkalu/comic-text-and-bubble-detector/resolve/main/detector-v4-s_int8.onnx" \
        "5fe9e4f576e49d4e7e8b0e029d6d3cdc252abd4694113e1cae120e62c931ea79"

    download_verified \
        "app/src/main/assets/ocr/ppv5/det.onnx" \
        "https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx/resolve/main/inference.onnx" \
        "a431985659dc921974177a95adcfbb90fd9e51989a5e04d70d0b75f597b6e61d"

    download_verified \
        "app/src/main/assets/ocr/ppv5/rec.onnx" \
        "https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_rec_onnx/resolve/main/inference.onnx" \
        "da72dc72ca4dc220df0dfde68c1dedc31c58d3e76a25871122e5056227d50092"

    download_verified \
        "app/src/main/assets/ocr/ko/rec.onnx" \
        "https://huggingface.co/monkt/paddleocr-onnx/resolve/main/languages/korean/rec.onnx" \
        "322f140154c820fcb83c3d24cfe42c9ec70dd1a1834163306a7338136e4f1eaa"

    download_verified \
        "app/src/main/assets/ocr/en/rec.onnx" \
        "https://huggingface.co/monkt/paddleocr-onnx/resolve/main/languages/english/rec.onnx" \
        "4e16deb22c4da6468bdca539b2cd3c8687825538b67109177c47d359ab994cd7"
fi

echo
echo "Setup complete. You can now build MangaLens in Android Studio or with Gradle 8.12."
