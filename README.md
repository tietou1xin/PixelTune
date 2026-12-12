# PixelTune

把音乐在手机本地重新编曲、合成为 **8-bit / Chiptune 芯片音乐** 的 Android 应用。

主路径是**乐谱输入**（MIDI / MusicXML / 简谱），音高和节奏 100% 精确；也支持导入普通音频自动转录
（实验性，适合旋律清晰的曲目）。引擎会分析 BPM、节拍、旋律、低音、和弦与鼓点，再把它们重新编排到
NES 的四个声道（Pulse ×2 / Triangle / Noise）上，用带限波表的芯片合成器重新演奏，最后导出 WAV。

---

## 快速开始

### 1. 安装 APK

```
dist/PixelTune-1.3.1-release.apk
```

`minSdk 26`（Android 8.0+），`targetSdk 35`，`versionCode 10301`。当前 release 包使用 debug 签名，
仅供安装测试；上架前需要替换为生产 keystore（见 `docs/DEVELOPMENT_PLAN.md`）。

### 2. 使用流程

**主路径（乐谱）**

1. 首页选择「从乐谱创建 8-bit」：导入 MIDI / MusicXML / 简谱文本，或使用内置示例。
2. 也可以通过「乐谱搜索」检索 Mutopia 公有领域曲库，或「图片简谱」拍照/选图 OCR 后校对。
   当前搜索配置 **2 个来源**：
   - **Mutopia Project**（默认，当前网络稳定可达；古典/民谣）；
   - **Public Domain MIDI**（GitHub 上 1,014 份 CC0/公有领域 MIDI，仅在 Mutopia 无结果时尝试）。
     注意：当前手机网络无法解析 GitHub 域名，此来源可能不可用，界面会提示。
3. 在导入页确认格式、BPM、音符数与预计时长。
4. 选择音源风格（NES / Game Boy / Arcade / Retro Synth）与质量档位。
5. 开始转换（通知栏显示真实阶段进度，可取消）。
6. 试听页 A/B 对比「原曲」与 8-bit 结果，查看 BPM、调性、旋律置信度。
   - 音频输入播放原音频；乐谱输入播放转换时生成的**钢琴参考音轨**（乐谱没有原始录音）。
7. 导出 WAV 到任意文件夹，或直接系统分享。

**辅助路径（音频）**

首页底部「音频转换（实验性）」→ 选择 MP3 / AAC / FLAC / WAV / OGG → 自动转录 → 转换。
仅建议旋律清晰的曲目；密集混音的旋律保真有限（见“已知限制”）。

**可选：大模型识谱（v1.3）**

图片简谱页可在设置中填入 OpenAI 兼容接口地址、模型与 API Key（默认指向本机 Magpie 网关，
可在设置里修改）。开启后每次上传图片/文本都会二次确认。结果一律进入校对编辑器，不直接转换。

---

## 构建

本仓库包含两个 Gradle 模块：

| 模块 | 说明 |
| --- | --- |
| `android/audioengine` | 纯 Kotlin/JVM 音频引擎：分析 → 转录 → 编曲 → 合成 → WAV |
| `android/app` | Compose UI、解码、前台服务、Room、SAF、播放 |

```bash
cd android

# 单元测试（引擎 29 个 + App 13 个，共 42 个）
../tools/gradle.sh test

# 构建
../tools/gradle.sh :app:assembleDebug
../tools/gradle.sh :app:assembleRelease
```

需要 JDK 17 与 Android SDK（platform 35、build-tools 35.0.0）。`android/local.properties` 里的
`sdk.dir` 指向本机 SDK 路径。

### 命令行转换（无需设备）

```bash
cd android
../tools/gradle.sh :audioengine:convert \
  -PcliArgs="/absolute/in.wav /absolute/out.wav nes"
```

风格参数：`nes` / `gameboy` / `arcade` / `retro`。

### Python 原型与评测

```bash
cd prototype
python3 make_testdata.py      # 生成 6 首带 ground truth 的测试曲
python3 evaluate.py           # 旋律准确率 / BPM / 音频质量
python3 evaluate_real.py out.wav reference.wav   # 真实音乐对比
```

---

## 目录结构

```
AGENTS.md                 产品与工程规范（需求来源）
docs/PRD.md               产品需求
docs/ARCHITECTURE.md      架构与 ADR
docs/ALGORITHM.md         算法与参数（与实现一致）
docs/AUDIO_ENGINE.md      引擎规范
docs/TEST_PLAN.md         测试计划
docs/TEST_RESULTS.md      实测结果（合成集 + 真实音乐）
docs/DEVELOPMENT_PLAN.md  阶段与进度
docs/TASKS.md             任务清单
docs/PRIVACY.md           隐私政策草案
docs/LICENSES.md          依赖许可
prototype/                Python 参考实现、测试数据、评测脚本
android/audioengine/      Kotlin 引擎（无 Android 依赖）
android/app/              Android 应用
dist/                     构建产物、示例输出、设备截图
tools/                    开发辅助脚本（沙箱代理、Gradle 包装）
```

---

## 质量现状（详见 `docs/TEST_RESULTS.md`）

| 指标 | 结果 |
| --- | --- |
| 合成测试集旋律同音级准确率 | 100% / 100% / 99% / 70% / 100% / 100% |
| BPM 误差（合成集） | ≤ 0.6% |
| 真实录音 BPM 保持 | 0.1% – 1.5% |
| 真实录音旋律一致率 | 57% – 87% |
| 削波 / 爆音 / DC / 时长 | 全部通过自动断言 |
| 确定性 | 同输入两次输出逐位一致 |

---

## 设备验证

- **Galaxy S23 Ultra（Android 16 / arm64）**：v1.2 乐谱搜索、图片 OCR、乐谱转换、SAF 导出已走通。
- **Redmi Note 8（Android 17）**：音频链路 23.4s 音频流水线 6.6s，34s FLAC 流水线 8.9s；4:05 歌曲解码 26s + 流水线 54s。
- **Android 16 arm64 模拟器**：`python3 tools/device_smoke.py` 自动完成安装 → 推入 MP3 → 转换 → 拉回 WAV。
- v1.3 AI 识谱仅完成代码与单测；真实接口端到端与真机 UI 走查待解锁后补测。
- 截图见 `dist/screenshot_home.png`、`dist/screenshot_preview.png`、`dist/screenshot_export.png`。

## 已知限制

1. **音频自动转录有上限**：密集流行混音旋律保真约 65–72%（v1.4 谐波抵消后真机达到 85%），仍是实验性入口。
2. **复杂混音**：失真吉他与旋律同音区时（摇滚/金属），旋律准确率约 70%。
3. **调性检测**：相对大调/小调天然歧义，UI 标注“推测”；“调性吸附”默认关闭。
4. **不做音源分离**：没有 Demucs 类模型，密集复调段落只能保留最显著的一条旋律线。
5. **MP3 导出未开放**：v1 只导出 WAV（避免引入 LAME 的许可与包体成本）。
6. **图片简谱 OCR 只能给初稿**：普通 OCR 读不出八度点与减时线，清洗后音高大致正确、节奏偏平均；
   要更准请用可选的 AI 识谱，并始终人工校对。
7. **大模型识谱是可选联网功能**：默认关闭，需用户配置密钥；模型可能读错八度/时值，必须人工校对。
8. **乐谱搜索依赖海外站点**：Mutopia 服务器在加拿大，冷启动可能较慢；已加长超时并自动重试一次。
9. **长音频**：4 分钟歌曲已在真机跑通；>10 分钟未实测。
10. **密集人声流行曲的旋律保真度**：与独立人声参考对比 83%；仍未解决人声与和声叠层混合。

---

## 构建产物（2026-12-12）

| 文件 | 大小 | SHA-256 |
| --- | --- | --- |
| `dist/PixelTune-1.3.1-release.apk` | 15MB | 见 `dist/SHA256SUMS.txt` |
| `dist/PixelTune-1.3.1-debug.apk` | 26MB | 见 `dist/SHA256SUMS.txt` |

`apksigner verify` 通过；release 包当前使用 debug keystore 签名，仅供安装测试。

示例输出（引擎真实产物，可直接试听）：

- `dist/sample_piano_simple_nes.wav`、`dist/sample_pop_song_nes.wav`
- `dist/real_satie_nes.wav`、`dist/real_jazz_nes.wav`、`dist/real_greensleeves_nes.wav`

## 许可与隐私

- 全程本地处理，不上传音频（见 `docs/PRIVACY.md`）。
- 依赖均为 Apache-2.0 / 系统 API（见 `docs/LICENSES.md`）。
- 测试用真实录音来自 Wikimedia Commons 的自由许可文件，仅用于本地评测，不随产品分发。
