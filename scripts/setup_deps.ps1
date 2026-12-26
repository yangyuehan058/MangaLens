# MangaLens Setup Script (Windows PowerShell)
# Fetches upstream llama.cpp (pinned commit) and built-in ONNX OCR/detection models with SHA-256 verification.

param(
    [switch]$SkipLlama,
    [switch]$SkipOcr
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path -Parent $PSScriptRoot
$LlamaDir = Join-Path $RepoRoot "third_party\llama.cpp"
$LlamaCommit = "525dba5653262812d0a607e9ef1d81a9c74a2fee"

if (-not $SkipLlama) {
    if (-not (Test-Path (Join-Path $LlamaDir "CMakeLists.txt"))) {
        Write-Host "==> Cloning llama.cpp ($LlamaCommit)..." -ForegroundColor Cyan
        New-Item -ItemType Directory -Force -Path (Split-Path -Parent $LlamaDir) | Out-Null
        git clone --filter=blob:none --no-checkout https://github.com/ggml-org/llama.cpp.git $LlamaDir
        git -C $LlamaDir checkout $LlamaCommit
    } else {
        Write-Host "==> llama.cpp already present at $LlamaDir" -ForegroundColor Green
    }
}

$OcrAssets = @(
    @{
        RelPath = "app\src\main\assets\ocr\det\detector-v4-s_int8.onnx"
        Url     = "https://huggingface.co/ogkalu/comic-text-and-bubble-detector/resolve/main/detector-v4-s_int8.onnx"
        Sha256  = "5fe9e4f576e49d4e7e8b0e029d6d3cdc252abd4694113e1cae120e62c931ea79"
    },
    @{
        RelPath = "app\src\main\assets\ocr\ppv5\det.onnx"
        Url     = "https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx/resolve/main/inference.onnx"
        Sha256  = "a431985659dc921974177a95adcfbb90fd9e51989a5e04d70d0b75f597b6e61d"
    },
    @{
        RelPath = "app\src\main\assets\ocr\ppv5\rec.onnx"
        Url     = "https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_rec_onnx/resolve/main/inference.onnx"
        Sha256  = "da72dc72ca4dc220df0dfde68c1dedc31c58d3e76a25871122e5056227d50092"
    },
    @{
        RelPath = "app\src\main\assets\ocr\ko\rec.onnx"
        Url     = "https://huggingface.co/monkt/paddleocr-onnx/resolve/main/languages/korean/rec.onnx"
        Sha256  = "322f140154c820fcb83c3d24cfe42c9ec70dd1a1834163306a7338136e4f1eaa"
    },
    @{
        RelPath = "app\src\main\assets\ocr\en\rec.onnx"
        Url     = "https://huggingface.co/monkt/paddleocr-onnx/resolve/main/languages/english/rec.onnx"
        Sha256  = "4e16deb22c4da6468bdca539b2cd3c8687825538b67109177c47d359ab994cd7"
    }
)

if (-not $SkipOcr) {
    foreach ($item in $OcrAssets) {
        $dest = Join-Path $RepoRoot $item.RelPath
        $dir = Split-Path -Parent $dest
        New-Item -ItemType Directory -Force -Path $dir | Out-Null

        if (Test-Path $dest) {
            $existing = (Get-FileHash $dest -Algorithm SHA256).Hash.ToLower()
            if ($existing -eq $item.Sha256) {
                Write-Host "==> Verified $($item.RelPath)" -ForegroundColor Green
                continue
            }
            Write-Host "==> Checksum mismatch, re-downloading $($item.RelPath)..." -ForegroundColor Yellow
        }

        Write-Host "==> Downloading $($item.RelPath)..." -ForegroundColor Cyan
        $tmp = "$dest.part"
        curl.exe -L -C - --retry 3 -o $tmp $item.Url
        if ($LASTEXITCODE -ne 0) {
            throw "Failed to download $($item.Url)"
        }
        $actual = (Get-FileHash $tmp -Algorithm SHA256).Hash.ToLower()
        if ($actual -ne $item.Sha256) {
            Remove-Item $tmp -Force -ErrorAction SilentlyContinue
            throw "SHA-256 mismatch for $($item.RelPath). Expected $($item.Sha256), got $actual"
        }
        Move-Item -Force $tmp $dest
        Write-Host "    OK ($actual)" -ForegroundColor Green
    }
}

Write-Host "`nSetup complete. You can now build MangaLens in Android Studio or with Gradle 8.12." -ForegroundColor Cyan
