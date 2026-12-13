# PixelTune — 架构设计

> 版本：1.0（Phase 0 定稿）

## 1. 关键决策（ADR 摘要）

### ADR-001 音频引擎用纯 Kotlin/JVM 模块，而不是 C++/NDK

- **背景**：规范建议 C++/NDK + JNI，理由是性能与复用。
- **实测约束**：本机 Android SDK 不可用（外置卷 I/O 卡死），需自建工具链；NDK 额外 ~1.2GB 下载 + 交叉编译链路，且无实体设备可做 native 调试。
- **决策**：`:audioengine` 为 **纯 Kotlin/JVM 模块（零 Android 依赖）**，用 `FloatArray`/`ShortArray` 做信号处理，JVM 单元测试直接覆盖算法。
- **性能评估**：3 分钟 22.05kHz 单声道 = 3.97M 样本；STFT(2048/512) ≈ 7750 帧 × FFT 2048 ≈ 1.7亿次浮点乘加，Kotlin/JVM 约 1.5–3s（AOT 后的 ART 同量级）；合成阶段 4 声道 × 8M 采样 ≈ 3千万次操作，<1s。整体远低于 90s 目标。
- **风险缓解**：引擎所有 DSP 通过 `Pcm`/`EventList` 纯数据接口交互，若未来需要迁移到 C++，可保持接口不变替换实现。
- **结论**：性能不是瓶颈，**可测试性和可交付性**才是；选择 Kotlin 是工程最优解，文档记录原因（规范允许“及时调整并说明原因”）。

### ADR-002 解码用系统 MediaCodec，不引入 FFmpeg

- Android 平台原生支持 MP3/AAC/FLAC/OGG/WAV 解码（`MediaExtractor` + `MediaCodec`）。
- FFmpeg 会带来 LGPL/GPL 许可、包体（每 ABI ~20MB）与构建复杂度；v1 不需要。
- 无法解码的格式（如 APE、部分 DRM）明确报错，不静默失败。

### ADR-003 不做音源分离（Demucs），做“频域分层 + 显著度”

- Demucs（htdemucs）权重 ~80–170MB，推理需 PyTorch Mobile/ONNX，中端机 3 分钟歌曲 > 5 分钟，且模型许可（MIT 权重，但训练数据）与包体风险高。
- 采用**轻量频域分层**：用 HPSS-lite（谐波/打击分离）+ 频带限制 + 谐波显著度求和 + Viterbi 平滑，分离出旋律、低音、和声、鼓点四层。
- 局限（诚实说明，UI 中也展示）：复杂混音（失真吉他、密集鼓）中旋律/低音可能被干扰；v1 用“旋律优先 + 低音保守”策略降低听感损失。后续版本可用 ONNX Runtime Mobile 接入轻量分离模型。

### ADR-004 音符识别自研（谐波显著度 + Viterbi），不打包 Basic Pitch

- Basic Pitch 是 TF/TFLite 模型（~2MB，Apache-2.0），单音/复调转录质量好，但需要 TFLite 运行时 + 音频重采样对齐，且其输出仍需自定义后处理（量化、去重、声部分配）。
- v1 自研算法：对数频率显著度（harmonic summation）+ 动态规划平滑，纯 numpy/Kotlin 实现，参数完全可控、可测试、无模型依赖。
- 预留 `Transcriber` 接口：后续可插入 Basic Pitch/ONNX 实现而不改上层。

### ADR-005 输出 WAV 24kHz→44.1kHz？不，直接用 44.1kHz

- NES 真实输出约 1.79MHz 方波经低通；我们用 44.1kHz 采样合成，带 2× 过采样 + 抗混叠（简单的 PolyBLEP 或 4× 过采样 + 半带低通），避免方波混叠产生“廉价”音色。
- 采用 **4× 过采样 + 窗函数低通降采样**，这是“真实芯片味”和“刺耳锯齿味”的分界线。

### ADR-006 状态与并发

- 转换流水线在 `ForegroundService`（`ConversionService`）中运行，`StateFlow<ConversionProgress>` 暴露阶段与进度；UI 通过 `ConversionRepository`（单例）订阅。
- 进度是**真实阶段进度**（每阶段按已处理帧/样本数计算），无阶段级百分比的阶段显示“阶段名 + 转圈”。
- 取消 = `Job.cancel()` + 清理临时文件 + 记录 `CANCELLED`。

## 2. 模块图

```
┌──────────────────────────── app (Android) ────────────────────────────┐
│  ui/ (Compose)          presentation/ (ViewModel)      data/          │
│  HomeScreen             HomeViewModel                  Room DAOs      │
│  ImportScreen           ImportViewModel                DataStore      │
│  ConfigureScreen        ConfigureViewModel             SAF helper     │
│  ProgressScreen         ProgressViewModel              MediaCodec     │
│  PreviewScreen          PreviewViewModel                 decoder      │
│  ExportScreen           ExportViewModel                              │
│  HistoryScreen          HistoryViewModel                             │
│         │                      │                          │          │
│         └────── ConversionRepository (StateFlow) ─────────┘          │
│                                │                                      │
│                     ConversionService (foreground)                    │
└────────────────────────────────┼──────────────────────────────────────┘
                                 │ 纯数据：FloatArray + Params
┌────────────────────────────────▼──────────────────────────────────────┐
│                       audioengine (pure Kotlin/JVM)                   │
│  dsp/  Fft, Window, Resampler, Envelope, Biquad, Loudness             │
│  analysis/  Stft, LogSpec, HarmonicSalience, PitchTracker(Viterbi),   │
│             OnsetDetector, TempoEstimator, BeatTracker, KeyDetector,  │
│             ChromaAnalyzer, BandEnergy                              │
│  transcription/  NoteSegmenter, Quantizer, MusicEvents, MidiWriter    │
│  arrange/  Arranger, ChannelAllocator, DensityGuard, StyleRules       │
│  synth/  NesApu (Pulse, Triangle, Noise), GameBoyApu (Wave),          │
│          ChipMixer, Envelope240Hz                                    │
│  render/  ChiptuneRenderer (events → FloatArray), WavWriter           │
│  pipeline/  ConversionPipeline (PCM → ChiptuneResult)                 │
└───────────────────────────────────────────────────────────────────────┘
```

## 3. 数据流

```
content:// URI
  → MediaExtractor/MediaCodec → PCM16 (原始 SR, 原声道)
  → 重采样/混音 → 单声道 22.05kHz FloatArray（分析用）
  → ConversionPipeline:
        STFT → 分层 → 音高/节拍/和弦/鼓 事件
        → Arranger（风格规则 + 声道约束）→ ChipEvent[]
        → Renderer（4× 过采样合成）→ 44.1kHz FloatArray
        → 归一化/淡入淡出/软限幅 → WAV (files/exports/*.wav)
  → Room 记录（源 URI、参数、风格、时长、输出路径）
  → 试听（Media3 ExoPlayer）/ 导出（SAF）/ 分享（FileProvider）
```

## 4. 分层与依赖规则

- `app` 依赖 `audioengine`；`audioengine` 不依赖 Android —— 由 Gradle 模块边界强制。
- UI 层不得出现任何 DSP 逻辑；ViewModel 只做状态与调度。
- `audioengine` 每个阶段都是可独立测试的纯函数（`object` / 无状态 class），除 `ConversionPipeline` 外无共享可变状态。
- 所有随机性（噪声种子、抖动）必须显式传入，保证确定性输出。

## 5. 存储

| 数据 | 位置 | 生命周期 |
| --- | --- | --- |
| 导入的源音频 | 不复制，仅保存 content URI + 持久化读权限 | 用户删除记录时释放权限 |
| 转换结果 WAV | `files/exports/<id>.wav` | 删除记录时删除 |
| 历史记录 | Room `conversions.db` | 用户删除 |
| 用户设置 | DataStore `settings.preferences_pb` | 持久 |

## 6. 构建与工具链

- Gradle 8.x + AGP 8.x，Kotlin 2.x（Compose Compiler 插件），`compileSdk 35`，`minSdk 26`，`targetSdk 35`。
- 自建 SDK：`~/android-sdk`（cmdline-tools + platform 35 + build-tools 35）；项目 `local.properties` 指向它。
- CI/本地验证：`./gradlew :audioengine:test`（算法）、`:app:assembleDebug`、`apkanalyzer` 校验产物。

## 7. 错误处理与可观测性

- 统一 `ConversionException` 枚举：`UNSUPPORTED_FORMAT`、`DECODE_FAILED`、`TOO_SHORT`、`SILENT_AUDIO`、`NO_PITCH_FOUND`、`CANCELLED`、`IO_ERROR`、`OOM`。
- 每个阶段记录耗时与关键统计（BPM、调性、音符数、声道占用率）到 Logcat（DEBUG）与 Room（便于问题定位）。
- 引擎输出 JSON 诊断摘要（`diagnostics.json`），导出页可“复制诊断信息”。

## 8. 已知限制

1. 复调复杂的段落旋律可能被和声干扰（旋律置信度低时自动退化为“最强音高线”）。
2. 鼓点分类只有 kick/snare/hat 三档，无法识别桶鼓、镲片细节。
3. 变速（rubato）曲目按中位 BPM 量化，可能轻微错位。
4. 单声道 22.05kHz 分析会丢失 >11kHz 信息（对 NES 输出无影响）。

## 9. 乐谱输入层（v1.1 新增）

为把“自动转录”这一不确定环节替换为“乐谱解析”这一确定环节，在 `:audioengine` 新增纯 JVM 的
`com.pixeltune.audio.score` 包，**完全复用**既有编曲与合成：

```
乐谱文件 ──► 解析器 ──► ParsedScore ──► ScoreToEvents ──► MusicEvents ──► Arranger ──► NesSynth ──► WAV
 (MIDI/MusicXML/简谱)                    (分声部+配伴奏)      (与音频路径同一结构)      (零改动复用)
```

| 组件 | 职责 | 关键点 |
| --- | --- | --- |
| `MidiParser` | SMF 格式 0/1 解析 | 变长整数（大端 VLQ）、running status、tempo map→秒→拍、鼓通道 9 |
| `MusicXmlParser` | score-partwise SAX 解析 | 禁外部 DTD（离线/安全）、divisions、backup/forward 游标、`<chord/>` |
| `JianpuParser` | 简谱文本解析 | 首调级数、八度 `'`/`,`、时值 `_`/`-`/`.`、和弦 `()`, `#`/`b` 变音 |
| `ScoreParser` | 统一入口 | 按扩展名/内容嗅探自动选择解析器 |
| `ScoreToEvents` | 分声部映射 | 旋律/贝斯/和声/鼓评分判定；逐拍和弦（低音锚定）；纯旋律自动配和弦 |
| `ScorePipeline` | 端到端 | 复用 `Arranger`/`NesSynth`/`Mastering`/`WavWriter`，仅上游替换 |

**Android 集成**：`ConversionService` 新增 `ACTION_START_SCORE`；`MainViewModel.pickScore()` 在导入时即解析并显示格式/BPM/音符数；进度页对乐谱模式显示“解析乐谱 / 编排伴奏 / 芯片合成”专门阶段文案；首页新增“从乐谱创建”入口，并支持系统“用 PixelTune 打开” `.mid/.xml/.txt`。

**约束**：乐谱解析全部纯 Kotlin，无第三方库；MusicXML 通过 `EntityResolver` 返回空，杜绝网络与 XXE。

## 10. 乐谱获取与识谱（v1.2 / v1.3）

乐谱入口有三条来源，最终都落到同一个 `ParsedScore`：

```
本地文件（SAF）──┐
Mutopia 搜索 ────┼──► ParsedScore ──► ScoreToEvents ──► …
AI 识谱 ─────────┘
```

| 组件 | 职责 | 边界 |
| --- | --- | --- |
| `MutopiaClient` | 搜索公有领域乐谱，解析结果表格，下载 `.mid` | 仅 HTTP GET + 正则解析，无第三方库；海外站点，超时 20/45s + 重试一次 |
| `ScoreSearchScreen` | 关键词搜索/中文别名扩展/下载并导入 | 下载失败显示原因，不静默 |
| `AiScoreClient` | 视觉模型识谱（OpenAI 兼容） | 云端或局域网；上传前确认；结果进校对编辑器 |
| `JianpuTextNormalizer` | 清洗模型返回的简谱文本 | 去歌词/提头/拆粘连数字；不改音高 |

**设计取舍**：
- 不把 AI 结果直接送进转换，而是统一进入“校对编辑器”，避免把识别错误当成转换质量差。
- 普通 OCR（ML Kit）在 v1.4 移除：读不出八度点/减时线，结果不可用；图片识谱统一走视觉模型。
- Mutopia 搜索使用公开网页而非 API（官方无稳定 API）；解析逻辑用固定 HTML fixture 做单测。
- 自建 Gitee 乐谱库通过 `catalog.json` + `midi/` 静态结构接入，地址与令牌可配置，仅允许 PD/CC0。
- 大模型只做“读图”或“格式整理”，不负责编曲决策，编曲仍由本地确定性算法完成。
