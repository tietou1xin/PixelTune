# PixelTune — 音频引擎规范

> 版本：1.0 · 模块：`:audioengine`（纯 Kotlin/JVM，无 Android 依赖）

## 1. 边界与契约

引擎只接收**已解码的 PCM**，不处理文件/权限/URI。

```kotlin
data class EngineInput(
    val samples: FloatArray,      // 单声道，analysisSampleRate（默认 22050）
    val sampleRate: Int,
    val seed: Long = 0x506978656CL
)

data class EngineParams(
    val style: ChipStyle,          // NES_CLASSIC / GAMEBOY / ARCADE / RETRO_SYNTH
    val quality: QualityPreset,    // CLEAN / BALANCED / DENSE
    val melodyRetention: Float,    // 0..1
    val complexity: Float,         // 0..1
    val tempoScale: Float,         // 0.75..1.25
    val quantizeStrength: Float,   // 0..1
    val snapToKey: Boolean,
    val addDrums: Boolean,
    val outputSampleRate: Int = 44100
)

data class EngineResult(
    val wav: ByteArray,            // 完整 WAV 文件
    val rendered: FloatArray,      // 44.1k 立体声交织
    val diagnostics: Diagnostics,  // bpm, key, notes, channel usage, timings, warnings
)
```

## 2. 流水线阶段与进度

```kotlin
// 实际接口：回调 + 取消检查
ConversionPipeline.convert(
    pcm: FloatArray,
    sampleRate: Int,
    params: EngineParams,
    onProgress: ((Stage, Float) -> Unit)? = null,
    cancel: () -> Boolean = { false }
): ConversionResult
```

阶段顺序（同时也是 UI 状态顺序）：
`DECODING → ANALYZING → PITCH → RHYTHM → ARRANGING → SYNTHESIZING → EXPORTING → DONE`

- `DECODING` 由 app 层完成（MediaCodec），引擎不参与。
- `ANALYZING`：STFT/HPSS/显著度，按已处理帧比例上报。
- `PITCH`：旋律/低音 Viterbi + 音符分割。
- `RHYTHM`：BPM/节拍/和弦/鼓。
- `ARRANGING`：编曲（通常 <0.1s，进度可只报 0→1 阶段）。
- `SYNTHESIZING`：按已渲染采样数上报。
- `EXPORTING`：写 WAV + 校验。

## 3. 硬件模型（NES APU）

### 3.1 Pulse

| 参数 | 规格 |
| --- | --- |
| 占空比 | 12.5% / 25% / 50% / 75%（75% 由 25% 取反） |
| 频率 | `period = round(CPU / (16 f)) - 1`，11 位（0..2047），`f_actual = CPU/(16(period+1))` |
| 音量 | 16 级（0..15），非线性映射 `v/15`^1.3 近似实际听感 |
| 包络 | 分段线性 ADSR，逐采样求值（起点 0、终点 0，防爆音） |
| 扫频 | 可选：长音符末尾 ±1 半音下滑（`sweepDepth`） |
| 颤音 | 可选：5–7Hz，深度 0–25 cents（`vibratoDepth`） |

### 3.2 Triangle

- 32 步阶梯：`15..0, 0..15`（实际硬件顺序），周期量化同上，最小周期 2。
- 无独立音量：以“发声/静音”实现，静音时输出 0（真实硬件是保持电平，这里用 7.5 → 0 的 2ms 斜坡过渡，避免爆音）。

### 3.3 Noise

- 15 位 LFSR，反馈 `bit0 XOR bit1`；短模式（93 步）用于“金属”音色。
- 16 档周期表（4,8,16,32,64,96,128,160,202,254,380,508,762,1016,2034,4068 CPU cycles）。
- 鼓点映射：KICK→period 4068/2034 + 短包络（noise 低频轰鸣），SNARE→1016/762 + 中包络，HAT→202/160 + 极短包络。

### 3.4 混音

```
pulse_mix = 95.88 / (8128 / (p1 + p2) + 100)
tnd_mix   = 159.79 / (1 / (tri/8227 + noise/12241) + 100)
out       = pulse_mix + tnd_mix        // 硬件近似，标称 0..1
```

- 声道音量按 0..15 级计入 `p1/p2/tri/noise`。
- 不做“后期 EQ”伪装 8-bit；全部风格差异来自合成参数与编曲规则。

## 4. 抗混叠

方波在 44.1k 上直接采样会产生不可控混叠，而 4× 过采样会让 CPU 与内存翻倍。
本引擎改用**带限波表**（等价效果、成本低一个数量级）：

1. 脉冲波按占空比做加性合成：只叠加 `f·h < 20kHz` 的谐波，IFFT 生成 4096 点周期表；
2. 三角波使用硬件 32 级台阶波形（本身谐波极弱），线性插值回放；
3. 回放相位按量化后的 NES 周期累加，表内线性插值；
4. 噪声不做带限（噪声本身是宽带信号）。

测试：440Hz 方波稳态段 21kHz 以上**最大**谱峰应低于基频峰的 1%（实际约 −40dB 以下）。
（注意：不能用“频带能量求和”做判据，那会把数值噪声累加成假阳性。）

## 5. WAV 输出

- RIFF/WAVE，PCM 16-bit，立体声 44.1kHz（NES 单声道复制到双声道）。
- 头部：44 字节规范头，`data` 大小正确，偶数对齐。
- 直流阻断：**一阶 5Hz 高通**（逐采样 IIR）。不可用移动平均相减，那会形成梳状滤波给谐波染色。
- 尾部：300ms 淡出（避免截断爆音）；开头 5ms 淡入（避免 DC 冲击）。
- 峰值归一化到 −1 dBFS；若峰值 > 1 则软限幅（`tanh` 近似，阈值 0.98）。
- 校验：写完后重新解析头，断言 `duration ≈ expected`。

## 6. 性能指标（目标）

| 指标 | 目标 | 测量方法 |
| --- | --- | --- |
| 3 分钟歌曲总耗时 | ≤ 90s（中端机） | JVM 基准 + 设备实测 |
| 峰值内存 | ≤ 300MB | 分析用 FloatArray ≈ 16MB；谱 ≈ 7750×1025 float ≈ 32MB；渲染 8M 样本 ≈ 32MB |
| 单次分配 | 复用缓冲，避免 STFT 内逐帧分配 | 代码审查 + 基准 |
| 取消响应 | ≤ 200ms | 每 512 帧检查 `isActive` |

## 7. 线程模型

- 引擎本身**同步、单线程**（可预测、可测试）。
- app 层在 `Dispatchers.Default` 上运行，前台服务持有引用；取消通过 `CoroutineScope` 的 `isActive` 传递到 `ConversionSink` 的处理循环。
- 渲染阶段可按 30s 分块写入（大文件友好），块之间检查取消。

## 8. 错误枚举

| 错误 | 触发 | UI 文案 |
| --- | --- | --- |
| `UNSUPPORTED_FORMAT` | MediaExtractor 无音轨 | 不支持该音频格式 |
| `DECODE_FAILED` | MediaCodec 失败 | 音频解码失败，请换一首 |
| `TOO_SHORT` | < 3s | 音频太短（至少 3 秒） |
| `SILENT_AUDIO` | 95% 分位 RMS < −60dBFS | 音频几乎无声 |
| `NO_PITCH_FOUND` | 旋律置信度极低且无低音 | 未能识别出旋律，请尝试更清晰的录音 |
| `CANCELLED` | 用户取消 | 已取消 |
| `IO_ERROR` | 写文件失败 | 保存失败，请检查存储空间 |
| `OOM` | OutOfMemoryError | 内存不足，请尝试更短的音频 |

## 9. 诊断输出

`Diagnostics` 包含：时长、BPM、BPM 置信度、调性、旋律音符数、低音音符数、和弦数、鼓点数、各阶段耗时、各声道占用率、警告列表。写入 Room，导出页可复制。

## 10. 未来扩展点

- `Transcriber` 接口（当前 `SalienceTranscriber`，未来可插 Basic Pitch TFLite）。
- `Separator` 接口（当前 `SpectralLayerSeparator`，未来可插 Demucs ONNX）。
- `Apu` 接口（当前 `NesApu`/`GameBoyApu`，未来可加 SID、YM2612）。
