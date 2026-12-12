# PixelTune — 测试计划

> 版本：1.0

## 1. 测试层级

| 层级 | 位置 | 内容 | 运行方式 |
| --- | --- | --- | --- |
| L1 单元 | `audioengine/src/test` | FFT、窗函数、显著度、Viterbi、量化、编曲约束、合成波形、WAV 头、确定性 | `./gradlew :audioengine:test` |
| L2 集成 | `audioengine/src/test` | 合成测试曲 → 全流水线 → 指标断言 | 同上 |
| L3 原型 | `prototype/` | Python 参考实现 + 真实音频评测与调参 | `python3 prototype/evaluate.py` |
| L4 Android 单元 | `app/src/test` | ViewModel、Repository、时间格式化等 | `./gradlew :app:testDebugUnitTest` |
| L5 构建/静态 | CI | `assembleDebug`、`lint`、`apkanalyzer` | `./gradlew :app:assembleDebug` |
| L6 设备 | 真机/模拟器 | 导入→转换→试听→导出全链路 | 手动/仪器测试（本次无设备，标注为待验证） |

## 2. 测试音频集（6 类）

全部由 `prototype/make_testdata.py` 合成，**带 ground truth**（每个音符的 MIDI 音高、起止时间、BPM、和弦），存于 `prototype/testdata/`：

| 文件 | 类型 | 特征 | 验证重点 |
| --- | --- | --- | --- |
| `piano_simple.wav` | 简单钢琴曲 | 单音旋律 + 左手和弦，90BPM，C 大调 | 旋律准确率、BPM |
| `pop_song.wav` | 流行歌曲 | 旋律 + 和弦铺底 + 贝斯 + 鼓，120BPM | 旋律在混音中的可辨识度 |
| `edm.wav` | 电子音乐 | 密集鼓 + 侧链和弦 + 高音铅 | 鼓点分类、密度控制 |
| `rock.wav` | 摇滚 | 失真和弦（谐波丰富）+ 旋律 | 谐波干扰下的旋律提取 |
| `vocal.wav` | 纯人声 | 单声部 + 气声噪声 + 颤音 | 纯人声旋律提取 |
| `complex.wav` | 复杂多声部 | 4 声部 + 转调 + 变速 | 鲁棒性、调性检测 |

**真实音乐**：另取 2–3 首公共领域录音（archive.org / Wikimedia，无版权风险）做主观 + 客观抽检，结果记录在 `docs/TEST_RESULTS.md`。

## 3. 核心算法断言

> 实际测量结果见 `docs/TEST_RESULTS.md`（含真实音乐）。

### 3.1 旋律
- 合成曲（piano_simple）：pitch-class accuracy ≥ 0.95；音高序列（含八度）准确率 ≥ 0.90。
- pop_song（混音）：pitch-class accuracy ≥ 0.85。
- 纯人声：pitch accuracy ≥ 0.90。
- 允许八度误差计入“部分正确”，单独统计。

### 3.2 BPM
- 6 个合成曲：|detected − true| / true ≤ 1%；倍频/半频错误单独统计（必须为 0）。

### 3.3 编曲约束
- 每个采样时刻，同一声道最多 1 个活动音符（单声道性）。
- 所有音符 `start ≥ 0`、`duration > 0`、音高在声道音域内。
- 相邻音符间隔 ≥ 1 个 240Hz 帧。
- Pulse1 的旋律音符覆盖率 ≥ 0.95（相对识别出的旋律音符）。

### 3.4 合成
- 440Hz 方波（50% 占空比）：过零率 ≈ 880/s ±5%；稳态段 **21kHz 以上最大谱峰** < 基频峰 1%（用“频带能量求和”会把数值噪声累加成假阳性，已弃用）。
- 周期量化：请求 440Hz → 实际 440.0±0.5Hz（NES 周期表内最接近值）。
- 无削波：max|sample| ≤ 1.0；峰值 ≤ −0.9dBFS。
- 无爆音：相邻样本差最大值 < 0.5（除开头 5ms）。
- 静音段：|sample| < 1e-3。

### 3.5 WAV
- 头解析：RIFF/WAVE、fmt PCM、16bit、双声道、44100Hz。
- 时长误差 ≤ 0.05s。
- 文件大小 = 44 + 样本数×4。

### 3.6 确定性
- 同输入同参数跑两次，`ByteArray` 完全相等。

## 4. Android 层测试

- ViewModel：状态机（Idle→Converting→Done/Failed）、取消、错误映射。
- Repository：Room 插入/查询/删除、输出文件存在性校验。
- SAF 导出：使用 `DocumentFile` 抽象 + fake 实现做单元测试；真实 SAF 留待设备测试。
- 编译期：`lint` 无 error。

## 5. 性能测试

| 指标 | 方法 | 门限 |
| --- | --- | --- |
| 3 分钟歌曲引擎耗时（JVM/desktop） | JMH 简化为 `measureTimeMillis` | ≤ 15s（开发机），设备目标 ≤ 90s |
| 内存峰值 | `Runtime.totalMemory - freeMemory` 采样 | ≤ 300MB |
| 冷启动 | `am start -W`（无设备时跳过） | ≤ 1.5s |

## 6. 回归策略

- 每次改动引擎后跑 `./gradlew :audioengine:test`（必须全绿）。
- 参数/算法调整需同步更新 `docs/TEST_RESULTS.md` 的指标表与 `docs/ALGORITHM.md` 的参数。
- 加入 golden 断言：`piano_simple` 的输出 WAV 的 SHA-256 记录在 `TEST_RESULTS.md`，算法变更时人工确认。

## 7. 缺陷分级

| 级别 | 定义 | 处理 |
| --- | --- | --- |
| P0 | 崩溃、无法导出、无声、主旋律完全错乱 | 阻断发布 |
| P1 | BPM 错误、明显错位、爆音 | 发布前修复 |
| P2 | 个别音符错、和声简化过度 | 记录，迭代修复 |
| P3 | UI 细节、文案 | 排期 |

## 8. 待验证项（无设备环境）

以下需在真机验证，本次交付标注为“未验证”，不假装测试通过：

- 不同 Android 版本（8/10/13/15）的 MediaCodec 解码兼容性。
- SAF 授权持久化在重启后的行为。
- 前台服务在厂商 ROM（MIUI/ColorOS）上的后台存活。
- 大文件（>30 分钟）内存表现。
