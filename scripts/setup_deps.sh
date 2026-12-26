#!/usr/bin/env bash
# MangaLens Setup Script (macOS / Linux)
# Fetches upstream llama.cpp (pinned commit) and built-in ONNX OCR/detection models with mirror fallback and SHA-256 verification.
# Usage:
#   ./scripts/setup_deps.sh                       # auto (ModelScope CN -> HF-Mirror -> HuggingFace)
#   MIRROR=hf-mirror ./scripts/setup_deps.sh
#   MIRROR=huggingface ./scripts/setup_deps.sh

set -euo pipefail

MIRROR="${MIRROR:-auto}"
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
    local expected="$2"
    shift 2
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

    for url in "$@"; do
        echo "==> Downloading $rel from $url..."
        if curl -L -C - --retry 2 --connect-timeout 15 --max-time 300 -o "$dest.part" "$url"; then
            local actual
            actual="$(sha256_file "$dest.part")"
            if [[ "$actual" == "$expected" ]]; then
                mv -f "$dest.part" "$dest"
                echo "    OK ($actual)"
                return 0
            fi
            echo "    SHA-256 mismatch, clearing temp file..."
            rm -f "$dest.part"
        else
            echo "    Failed, trying next mirror..."
        fi
    done

    echo "ERROR: All mirrors failed for $rel" >&2
    exit 1
}

ordered_urls() {
    local ms="$1" hfm="$2" hf="$3"
    case "$MIRROR" in
        hf-mirror)   printf '%s\n' "$hfm" "$ms" "$hf" ;;
        huggingface) printf '%s\n' "$hf" "$hfm" "$ms" ;;
        *)           printf '%s\n' "$ms" "$hfm" "$hf" ;;
    esac
}

if [[ "${SKIP_OCR:-0}" != "1" ]]; then
    if [[ "$MIRROR" == "huggingface" ]]; then
        DET_URLS=("https://huggingface.co/ogkalu/comic-text-and-bubble-detector/resolve/main/detector-v4-s_int8.onnx" "https://hf-mirror.com/ogkalu/comic-text-and-bubble-detector/resolve/main/detector-v4-s_int8.onnx")
        KO_URLS=("https://huggingface.co/monkt/paddleocr-onnx/resolve/main/languages/korean/rec.onnx" "https://hf-mirror.com/monkt/paddleocr-onnx/resolve/main/languages/korean/rec.onnx")
        EN_URLS=("https://huggingface.co/monkt/paddleocr-onnx/resolve/main/languages/english/rec.onnx" "https://hf-mirror.com/monkt/paddleocr-onnx/resolve/main/languages/english/rec.onnx")
    else
        DET_URLS=("https://hf-mirror.com/ogkalu/comic-text-and-bubble-detector/resolve/main/detector-v4-s_int8.onnx" "https://huggingface.co/ogkalu/comic-text-and-bubble-detector/resolve/main/detector-v4-s_int8.onnx")
        KO_URLS=("https://hf-mirror.com/monkt/paddleocr-onnx/resolve/main/languages/korean/rec.onnx" "https://huggingface.co/monkt/paddleocr-onnx/resolve/main/languages/korean/rec.onnx")
        EN_URLS=("https://hf-mirror.com/monkt/paddleocr-onnx/resolve/main/languages/english/rec.onnx" "https://huggingface.co/monkt/paddleocr-onnx/resolve/main/languages/english/rec.onnx")
    fi

    mapfile -t PPV5_DET_URLS < <(ordered_urls \
        "https://modelscope.cn/models/PaddlePaddle/PP-OCRv5_mobile_det_onnx/resolve/master/inference.onnx" \
        "https://hf-mirror.com/PaddlePaddle/PP-OCRv5_mobile_det_onnx/resolve/main/inference.onnx" \
        "https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx/resolve/main/inference.onnx")

    mapfile -t PPV5_REC_URLS < <(ordered_urls \
        "https://modelscope.cn/models/PaddlePaddle/PP-OCRv5_mobile_rec_onnx/resolve/master/inference.onnx" \
        "https://hf-mirror.com/PaddlePaddle/PP-OCRv5_mobile_rec_onnx/resolve/main/inference.onnx" \
        "https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_rec_onnx/resolve/main/inference.onnx")

    download_verified "app/src/main/assets/ocr/det/detector-v4-s_int8.onnx" "5fe9e4f576e49d4e7e8b0e029d6d3cdc252abd4694113e1cae120e62c931ea79" "${DET_URLS[@]}"
    download_verified "app/src/main/assets/ocr/ppv5/det.onnx" "a431985659dc921974177a95adcfbb90fd9e51989a5e04d70d0b75f597b6e61d" "${PPV5_DET_URLS[@]}"
    download_verified "app/src/main/assets/ocr/ppv5/rec.onnx" "da72dc72ca4dc220df0dfde68c1dedc31c58d3e76a25871122e5056227d50092" "${PPV5_REC_URLS[@]}"
    download_verified "app/src/main/assets/ocr/ko/rec.onnx" "322f140154c820fcb83c3d24cfe42c9ec70dd1a1834163306a7338136e4f1eaa" "${KO_URLS[@]}"
    download_verified "app/src/main/assets/ocr/en/rec.onnx" "4e16deb22c4da6468bdca539b2cd3c8687825538b67109177c47d359ab994cd7" "${EN_URLS[@]}"
fi

echo
echo "Setup complete. You can now build MangaLens in Android Studio or with Gradle 8.12."
