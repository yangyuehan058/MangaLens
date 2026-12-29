<p align="center">
  <img src="docs/images/icon.png" width="112" alt="MangaLens Icon" />
</p>

<h1 align="center">漫译 Lens（MangaLens）</h1>

<p align="center">
  <strong>纯本地、零上传的 Android 漫画 / 条漫屏幕翻译器</strong><br/>
  双击悬浮球，原地叠加贴合气泡的自然中文译文
</p>

<p align="center">
  <strong>简体中文</strong> · <a href="README.en.md">English</a>
</p>

<p align="center">
  <img alt="Platform" src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-26446E" />
  <img alt="Version" src="https://img.shields.io/badge/version-v0.6.8--alpha-D96B43" />
  <img alt="Runtime" src="https://img.shields.io/badge/runtime-llama.cpp%20%2B%20ONNX%20Runtime-385A8A" />
  <img alt="License" src="https://img.shields.io/badge/license-Apache--2.0-2A6F4E" />
</p>

<p align="center">
  <a href="https://github.com/yangyuehan058/MangaLens/releases/latest"><strong>⬇️ 前往 Releases 下载 APK 安装包（v0.6.8-alpha，76.7 MB · 纯 arm64）</strong></a>
</p>

---

## 下载与安装

前往 **[GitHub Releases](https://github.com/yangyuehan058/MangaLens/releases/tag/v0.6.8-alpha)** 下载 **`MangaLens-v0.6.8-alpha-arm64.apk`**（已内置气泡检测与多语/韩/英基础 OCR，纯 `arm64-v8a` 瘦身包，Android 8.0+；如需在 `x86_64` 模拟器运行请使用 `debug` 构建或 `v0.4.1-alpha` 通用包）。

安装后进入应用内 **「模型」** 页（并排分为「翻译模型 (13)」与「OCR 识别 (8)」）即可按手机内存选择并下载翻译小模型（覆盖 `OPUS-MT` 极速包、`Hy-MT3 1.8B / 7B`、`TranslateGemma 4B`、`Qwen3 0.6B / 4B`、`EXAONE 4.0 1.2B`、`Sakura / GalTransl` 日漫专精等），以及 `PP-OCRv6` / `PP-OCRv6_manga` 新一代识别包，或直接导入本地 `.gguf` 权重。

> 注：当前 `v0.6.8-alpha` 预览包使用 debug keystore 签名，仅用于个人侧载体验。

## 核心特性

- **100% 本地离线闭环**：截屏、气泡检测、OCR、端侧小模型翻译与渲染全在手机本地完成；不上传截图、零广告、零云端 API 费用，断网可用。
- **双击悬浮球原地贴合翻译**：
  - 双击悬浮球：隐藏球体抓纯净画面 → 自动识别韩 / 日 / 英 / 中 / 法 / 西 6 种主流语言 → 按气泡底色原地覆盖中文译文。
  - 单击切换原图/译文对比或展开快捷菜单；长按气泡查看 OCR 原文、单句重译并加入连载术语表。
  - 长页自动分批先显，并内置重采基准 + `3.2s` 阅读保护期，避免译文闪一下就消失。
- **按漫画阅读序自动排序**：韩漫条漫（上→下）、日漫页漫（右上→左下）、英漫/美漫（左上→右下）。
- **翻译流畅度与作品预设（`v0.5.0-alpha`）**：
  - **跨气泡合句翻译**：自动识别相邻未完结半句（省略号/连词结尾），合并送入模型译完再按标点比例回填，语义连贯度显著提升。
  - **按作品隔离的角色卡与语境**：每部漫画独立保存阅读序、文风、角色关系/口吻锚点、术语表与最近 8 句跨页记忆，切书不串台。
  - **双步口语润色 & 框定范围/框选补译**：可选整页润色 pass（去翻译腔）与气泡长按单句润色；悬浮球菜单支持 **框定范围翻译**（仅译框内多处气泡/文字）与 **框选补译漏字**（追加到当前译文层）、单框隐藏、全部 6 种文风与彩底描边切换。
- **极速离线直译 + 双轨粗精并行 & 性能升级（`v0.5.2 – v0.5.6-alpha`）**：
  - 集成多架构动态 CPU 后端（`llama.cpp` 全部 7 档 Android 变体自动评分选择，充分利用 `dotprod` / `i8mm` / ARMv9 指令集）。
  - 新增纯离线 `OPUS-MT INT8 ONNX` 极速直译引擎（1–2 秒出粗译），并支持 **双轨并行模式**：前台先出极速粗译，后台基于 OCR 原文同步跑 GGUF 精译，侧边胶囊一键零等待切换。
  - 修复单模型默认回退与日文误合句问题，对齐 `Hy-MT3` 官方术语/上文模板，跨页语境记忆持久化至本地且在「偏好」页与「实测」页可视可查。
- **像素级气泡贴合、轮廓排字 & Mochi 液态玻璃 UI（`v0.6.1 – v0.6.8-alpha`）**：
  - `BubbleMasker` 支持上下/左右双向去尾巴、孔洞消除与 12 段水平轮廓提取（`shapeProfile`），遇到大框小字自动锚定原文字框中心；横排按每行实际气泡宽度轮廓均衡换行与禁则处理，竖排优化偏圆气泡判定、多列均匀分字与 `，。、` 右上偏移。
  - 提示词重构为三层优先级（`忠实原意 → 表达风格 → 按识别语种细化`），全语种通用预设（默认`日常口语`），按模型体量（`≤2B / 4B / 7B+`）自动切换详略与动态词条匹配；偏好页简化为「译名与记忆」（默认`全局通用`，可选 `+ 分书管理` 弹窗与单条连读记忆 `×` 删除）。
  - 模型中心并排划分为 **`翻译模型 (13)` | `OCR 识别 (8)`**，支持算力档位/语种筛选，实时显示各语种当前生效的 OCR 包（含 `PP-OCRv6_manga v0.3`、`PP-OCRv6 Small / Medium`，韩语保持内置 `PP-OCRv5 Korean`）。
  - 全界面升级为连续曲率圆角 / 超椭圆图标瓷贴、`#F2F2F7` 分组浅色与 OLED `#000000` 纯黑深色主题；Android 12+ 支持实时 GPU 模糊与 Android 13+ AGSL 菲涅尔液态玻璃边缘光影。
- **文风控制与上下文记忆**：
  - 适配腾讯混元 `Hy-MT3` 官方【风格控制】模板，内置 6 种全语种通用预设（日常口语、直白张力、恋爱细腻、热血战斗、搞笑吐槽、奇幻古风），并支持采样温度调节（`0.0` / `0.22` / `0.42`）。
- **开放模型中心 & 多线路国内直连**：
  - 启动自动检测设备内存、可用存储与 CPU 架构（`arm64-v8a` / `x86_64`），为每个模型自动标注适配状态。
  - **所有可下载模型**（`Hy-MT3 1.8B`、`HY-MT1.5 1.8B`、`EXAONE 4.0 1.2B`、`Qwen3 0.6B` 与法/西语 `PP-OCRv5`）均提供 **ModelScope 魔搭国内直连 / HF-Mirror 国内镜像 / HuggingFace 官方** 三线源，支持手动切换线路、一键测延迟、断点续传与全量 SHA-256 校验。
  - 共用同一 `llama.cpp` 推理底座，单模型互斥加载防 OOM，支持闲置自动卸载省内存；支持导入任意本地 `.gguf` 权重文件。
- **极简纸墨 UI 与动效**：参照 Mihon / ReadYou 排版美学，提供纸感浅色 / 炭墨深色 / 跟随系统三档主题、悬浮胶囊弹簧底栏、自适应矢量图标、开局动画与 3 步滑动新手引导。

## 界面与流程预览

> 以下配图导出自项目宣传演示视频（概念渲染图），展示当前 `v0.4.0-alpha` 的核心交互与模型分级体系。

| 双击悬浮球原地叠加翻译 | 按手机配置自由选模 |
| :---: | :---: |
| ![双击悬浮球原地叠加翻译](docs/images/hero_overlay.jpg) | ![按手机配置自由选模](docs/images/model_tiers.jpg) |
| **开放模型中心与导入** | **纸感浅色 × 炭墨深色 & 悬浮胶囊底栏** |
| ![开放模型中心](docs/images/model_hub.jpg) | ![双主题与悬浮胶囊导航](docs/images/themes_nav.jpg) |

## 本地模型矩阵

### 1. 内置视觉与基础 OCR（通过初始化脚本下载，不直接入库 Git 历史）

| 组件 | 模型来源 | 体积 | 用途 | 协议 |
| :--- | :--- | :---: | :--- | :--- |
| 气泡与文本框检测 | `ogkalu/comic-text-and-bubble-detector` (`detector-v4-s_int8.onnx`) | 10.6 MB | 区分 `bubble` / `text_bubble` / `text_free` | Apache-2.0 |
| 文字行检测 | `PaddlePaddle/PP-OCRv5_mobile_det_onnx` | 4.6 MB | 通用 DBNet 文本行检测 | Apache-2.0 |
| 多语识别（默认） | `PaddlePaddle/PP-OCRv5_mobile_rec_onnx` | 15.8 MB | 日 / 中 / 法 / 西等 | Apache-2.0 |
| 韩语识别 | `monkt/paddleocr-onnx` (`korean`) | 12.8 MB | 韩漫谚文 | Apache-2.0 |
| 英语识别 | `monkt/paddleocr-onnx` (`english`) | 7.5 MB | 美漫英文 / 数字 | Apache-2.0 |

### 2. 可选扩展翻译小模型（`models_manifest.json` 清单，应用内下载或本地导入）

| 推荐档位 | 模型 | 量化 / 体积 | 下载源（三线可切换） | 说明 |
| :--- | :--- | :---: | :--- | :--- |
| 8–12GB+ 旗舰精译 | `tencent/Hy-MT3-1.8B-GGUF` | `Q8_0` · 1.78 GB | ModelScope / HF-Mirror / HuggingFace | 8-bit 高精度量化，对白细节与流畅度更佳 |
| 6–8GB+ 主力推荐 | `tencent/Hy-MT3-1.8B-GGUF` | `Q4_K_M` · 1.26 GB | ModelScope / HF-Mirror / HuggingFace | 102 语种互译，强化 OCR 错字容错与本地化口语 |
| 6GB+ 更轻备选 | `tencent/HY-MT1.5-1.8B-GGUF` | `Q4_K_M` · 1.06 GB | ModelScope / HF-Mirror / HuggingFace | 比 Hy-MT3 轻约 200 MB |
| 4–6GB 韩漫轻选 | `LGAI-EXAONE/EXAONE-4.0-1.2B-GGUF` | `Q4_K_M` · 775 MB | ModelScope / HF-Mirror / HuggingFace | 韩语原生轻量模型，敬语与语感自然 |
| 3–4GB 老机极速 | `Qwen/Qwen3-0.6B-GGUF` | `Q8_0` · 610 MB | ModelScope / HF-Mirror / HuggingFace | 低内存稳定运行，支持禁思考极速吐字 |
| 欧洲语系 OCR | `PaddlePaddle/latin_PP-OCRv5_mobile_rec_onnx` | `FP32` · 7.7 MB | ModelScope / HF-Mirror / HuggingFace | 官方拉丁语系扩展包（韩/英/日/中已随包内置） |

## 系统架构

```mermaid
flowchart LR
    A["双击悬浮球<br/>MediaProjection"] --> B["气泡 / 旁白检测<br/>RT-DETR-v2 (INT8 ONNX)"]
    B --> C["多语种离线 OCR<br/>PP-OCRv5 Mobile"]
    C --> D["阅读序聚类 + 双语上下文<br/>+ 术语表 + 风格模板"]
    D --> E["端侧 LLM 整页分批译<br/>llama.cpp (GGUF)"]
    E --> F["取色全遮 / 自适应胶囊<br/>BubbleOverlayView"]
```

## 快速构建

本仓库保持源码轻量（约 0.4 MB）：**不包含** `third_party/llama.cpp` 源码、`.onnx` OCR 权重以及 `.gguf` 翻译模型。

### 1. 环境要求
- JDK 17
- Android SDK（`compileSdk 35`、`targetSdk 35`）
- Android NDK `28.2.13676358` 与 CMake `3.22.1`
- Gradle `8.12`（或使用最新版 Android Studio 直接打开项目）

### 2. 拉取依赖与内置 OCR 模型

**Windows (PowerShell)：**
```powershell
git clone https://github.com/yangyuehan058/MangaLens.git
cd MangaLens
powershell -ExecutionPolicy Bypass -File .\scripts\setup_deps.ps1
```

**macOS / Linux：**
```bash
git clone https://github.com/yangyuehan058/MangaLens.git
cd MangaLens
chmod +x scripts/setup_deps.sh
./scripts/setup_deps.sh
```

脚本会自动执行：
1. 克隆 `ggml-org/llama.cpp` 并检出已验证的 commit `525dba5653262812d0a607e9ef1d81a9c74a2fee` 至 `third_party/llama.cpp/`；
2. 从 HuggingFace 下载 5 个内置 OCR / 检测 `.onnx` 文件至 `app/src/main/assets/ocr/`，并逐一校验 SHA-256。

### 3. 编译 APK
- 直接使用 **Android Studio** 打开根目录并运行 `app` 模块（`debug` 含 `arm64-v8a` + `x86_64`，`release` 仅打包 `arm64-v8a`）；
- 或在终端使用 Gradle 8.12：
  ```bash
  gradle assembleRelease
  ```

> **提示**：
> - `app/build.gradle.kts` 当前将 `release` 变体配置为使用 `debug` keystore 签名，仅方便个人侧载测试；公开发布前请替换为正式签名密钥。
> - `settings.gradle.kts` 中包含阿里云 Maven 镜像以加速国内构建；海外环境可按需调整仓库顺序。

## 目录结构

```text
MangaLens/
├── app/src/main/
│   ├── assets/
│   │   ├── models_manifest.json     # 统一模型清单（支持增量扩展模型与 OCR 包）
│   │   └── ocr/                     # 字典文件随库提交，.onnx 由脚本拉取
│   ├── cpp/                         # llama.cpp JNI 桥接与 CMakeLists.txt
│   ├── java/com/mangalens/app/
│   │   ├── core/                    # 设备分级、配置持久化、位图处理与数据模型
│   │   ├── engine/                  # 气泡检测、PP-OCRv5、llama.cpp 封装与提示词适配器
│   │   ├── modelhub/                # 模型清单解析、断点续传、SHA-256 校验与本地导入
│   │   ├── service/                 # MediaProjection 前台服务、悬浮球与气泡覆层
│   │   └── ui/                      # 首页、模型中心、实测台、设置、引导页与动效组件
│   └── res/                         # 自适应矢量图标与主题资源
├── docs/images/                     # README 预览素材
├── scripts/                         # 依赖与 OCR 模型初始化脚本 (ps1 / sh)
├── LICENSE                          # Apache-2.0
└── NOTICE                           # 第三方组件与模型许可声明
```

## 当前状态与已知限制

- 当前版本：`v0.6.8-alpha`（`minSdk 26`，正式包纯 `arm64-v8a`，已在 Android 15 模拟器及真机侧载验证）。
- 受 `FLAG_SECURE` 保护的阅读器界面会被系统限制截屏，无法抓取画面。
- 本项目为本地端侧工具，不含任何云端 API 后端或漫画版权内容。

## 开源协议与致谢

本项目源代码基于 **[Apache License 2.0](LICENSE)** 开源。所集成或引用的第三方开源项目与模型均遵循各自原始许可（详见 [NOTICE](NOTICE)）：

- [llama.cpp](https://github.com/ggml-org/llama.cpp)（MIT）
- [ONNX Runtime Mobile](https://github.com/microsoft/onnxruntime)（MIT）
- [ogkalu/comic-text-and-bubble-detector](https://huggingface.co/ogkalu/comic-text-and-bubble-detector)（Apache-2.0）
- [PaddlePaddle/PP-OCRv5](https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx) & [monkt/paddleocr-onnx](https://huggingface.co/monkt/paddleocr-onnx)（Apache-2.0）
- [tencent/Hy-MT3-1.8B-GGUF](https://huggingface.co/tencent/Hy-MT3-1.8B-GGUF)（Apache-2.0）
- [tencent/HY-MT1.5-1.8B-GGUF](https://huggingface.co/tencent/HY-MT1.5-1.8B-GGUF)（Tencent Hunyuan License）
- [LGAI-EXAONE/EXAONE-4.0-1.2B-GGUF](https://huggingface.co/LGAI-EXAONE/EXAONE-4.0-1.2B-GGUF)（EXAONE AI Model License）
- [Qwen/Qwen3-0.6B-GGUF](https://huggingface.co/Qwen/Qwen3-0.6B-GGUF)（Apache-2.0）
- UI 排版美学致敬开源社区优秀阅读器（Mihon / Kotatsu / ReadYou 等）。
