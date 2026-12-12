# PixelTune

把普通音乐在手机本地重新编曲、合成为 **8-bit / Chiptune 芯片音乐** 的 Android 应用。

不是“降采样滤镜”：引擎真的会分析 BPM、节拍、旋律、低音、和弦与鼓点，再把它们重新编排到
NES 的四个声道（Pulse ×2 / Triangle / Noise）上，用带限波表的芯片合成器重新演奏，最后导出 WAV。

---

## 快速开始

### 1. 安装 APK

```
dist/PixelTune-1.0-release.apk
```

`minSdk 26`（Android 8.0+），`targetSdk 35`。当前 release 包使用 debug 签名，仅供安装测试；
上架前需要替换为生产 keystore（见 `docs/DEVELOPMENT_PLAN.md`）。

### 2. 使用流程

1. 首页点「导入音乐」，选择 MP3 / AAC / FLAC / WAV / OGG。
2. 确认文件信息，试听原曲。
3. 选择音源风格（NES / Game Boy / Arcade / Retro Synth）与质量档位。
4. 开始转换（通知栏显示真实阶段进度，可取消）。
5. 试听页 A/B 对比原曲与 8-bit 结果，查看 BPM、调性、旋律置信度。
6. 导出 WAV 到任意文件夹，或直接系统分享。

---

## 构建

本仓库包含两个 Gradle 模块：

| 模块 | 说明 |
| --- | --- |
| `android/audioengine` | 纯 Kotlin/JVM 音频引擎：分析 → 转录 → 编曲 → 合成 → WAV |
| `android/app` | Compose UI、解码、前台服务、Room、SAF、播放 |

```bash
cd android

# 单元测试（引擎 14 个 + App 工具测试）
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

## 设备验证（Android 16 arm64 模拟器）

`python3 tools/device_smoke.py` 会自动完成：安装 APK → 推入 MP3 → 打开 → 转换 → 拉回 WAV。
真机（Redmi Note 8 / Android 17）：23.4s 音频流水线 6.6s，34s FLAC 流水线 8.9s；模拟器：4.9s。
4:05 歌曲：解码 26s + 流水线 54s，点击到可试听约 50–87s。
输出对原曲真值旋律保留 94%，SAF 导出文件与内部产物哈希一致。
截图见 `dist/screenshot_home.png`、`dist/screenshot_preview.png`、`dist/screenshot_export.png`。

## 已知限制

1. **真机已验证**：Redmi Note 8（Android 17 / arm64）上跑通导入→转换→试听→SAF 导出；其他厂商 ROM 的后台存活策略仍需按需验证。
2. **复杂混音**：失真吉他与旋律同音区时（摇滚/金属），旋律准确率约 70%。
3. **调性检测**：相对大调/小调天然歧义，UI 标注“推测”；“调性吸附”默认关闭。
4. **不做音源分离**：没有 Demucs 类模型，密集复调段落只能保留最显著的一条旋律线。
5. **MP3 导出未开放**：v1 只导出 WAV（避免引入 LAME 的许可与包体成本）。
6. 长音频：4 分钟歌曲已在真机跑通（解码 20s + 流水线 51s）；更长时间未实测。
7. **密集人声流行曲的旋律保真度**：与独立人声参考对比 83%（初版 35%）。修复点是抵消贝斯谐波；
   仍未解决人声与和声叠层混合、以及无音源分离时的复调取舍。

---

## 构建产物（2026-12-11）

| 文件 | 大小 | SHA-256 |
| --- | --- | --- |
| `dist/PixelTune-1.0-release.apk` | 13.7MB | 见 `dist/SHA256SUMS.txt` |
| `dist/PixelTune-1.0-debug.apk` | 20.4MB | 见 `dist/SHA256SUMS.txt` |

`apksigner verify` 通过；release 包当前使用 debug keystore 签名，仅供安装测试。

示例输出（引擎真实产物，可直接试听）：

- `dist/sample_piano_simple_nes.wav`、`dist/sample_pop_song_nes.wav`
- `dist/real_satie_nes.wav`、`dist/real_jazz_nes.wav`、`dist/real_greensleeves_nes.wav`

## 许可与隐私

- 全程本地处理，不上传音频（见 `docs/PRIVACY.md`）。
- 依赖均为 Apache-2.0 / 系统 API（见 `docs/LICENSES.md`）。
- 测试用真实录音来自 Wikimedia Commons 的自由许可文件，仅用于本地评测，不随产品分发。
