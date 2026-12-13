# Changelog

## [Unreleased]

### 2026-12-13 — v1.4.1：真机验证与「原曲」播放修复

**修复**
- 乐谱记录转换完成后 `keyLabel` 会被写成调性（如 `A minor`），导致 `isScoreRecord()` 判定失败，
  「原曲」错误地把 `.mid/.jianpu` 交给 ExoPlayer（`UnrecognizedInputFormatException`）。
  改为同时按源文件后缀（`.mid/.midi/.musicxml/.mxl/.xml/.jianpu/.txt`）判断，兼容旧记录。
- 真机验证参考轨：`pixeltune_8_ref.wav`（38.4s、44.1k 立体声）可正常播放，
  `mean_volume -12.4dB / max -1.0dB`，与 8-bit 输出可 A/B 切换。

**真机验证（Galaxy S23 Ultra / Android 16）**
- 示例简谱 → 转换 → 试听成功；「更换乐谱」入口可重新打开文件选择器。
- 原曲参考轨与 8-bit 均能播放，进度/波形随源切换。

**版本**
- `versionCode=10401`、`versionName=1.4.1`；产物 `dist/PixelTune-1.4.1-{debug,release}.apk`。

### 2026-12-13 — v1.4.0：AI-only 识谱、本地模型、Gitee 乐谱库、demo 修复

**移除**
- 删除普通 OCR（ML Kit 文字识别）及 `play-services-mlkit-text-recognition*` 依赖。
  普通 OCR 读不出八度点/减时线，结果不可用；图片识谱统一走视觉大模型。
- `JianpuOcrNormalizer` 更名为 `JianpuTextNormalizer`，定位为模型文本/手动文本清洗。
- debug APK 26MB → 20MB，release 15MB → 13MB。

**新增**
- 视觉模型支持**本地 / 局域网**：任意 OpenAI 兼容接口（Ollama、LM Studio），
  可勾选“无需密钥”，请求不再发送空 `Authorization`。
- 乐谱库改为**可配置 Gitee / Git 静态库**：`catalog.json` + `midi/`，地址与访问令牌在
  搜索页右上角设置；仅用于 PD/CC0，Mutopia 无结果时兜底。
- `RemoteScoreLibraryHttpTest`：本地 HTTP 服务器验证目录下载、JSON 解析、URL 拼接、MIDI 下载与 token。

**修复**
- 乐谱导入页在“载入示例简谱”后没有重新选择入口：新增「更换乐谱」卡片，
  可随时重选 MIDI / MusicXML / 简谱或重新走搜索导入。

**边界**
- 仍不接入版权流行曲谱；用户可本地导入自己的谱，或把已获授权的谱放进私有 Gitee 库自用。
- Gitee 源需用户自备仓库/镜像与令牌；尚未用真实 Gitee 仓库联调。

**测试**
- `./tools/gradle.sh test`：44 个单测全绿（引擎 29 + App 15）。
- `assembleDebug` / `assembleRelease` 成功；产物 `dist/PixelTune-1.4.0-{debug,release}.apk`。
- `versionCode=10400`、`versionName=1.4.0`。

### 2026-12-13 — v1.3.1：图片简谱清洗、乐谱原声 A/B、搜索回归

**新增**
- 图片 OCR 改用 **ML Kit 中文识别器**（歌词/标题/谱面混排切行更稳）。
- `JianpuOcrNormalizer`：图片 OCR 结果专用清洗器。
  - 从“标题 / 演唱 / 歌词 / 谱面”混排中提取 `key=`、`time=`、`bpm=`；
  - 支持 `1=#G`、`♩=88`、`4/4` 这类常见简谱头；
  - 丢弃歌词/作者行，只保留音符行；拆分粘连数字（`1111` → `1 1 1 1`）。
- `ReferenceSynth`：乐谱输入没有原始录音，转换时额外渲染一条钢琴参考音轨
  （`exports/pixeltune_<id>_ref.wav`），试听页「原曲」按钮播放它，用于 A/B 对比音高与节奏。
- 试听页对乐谱记录显示说明：“原曲是乐谱的钢琴参考音轨”。

**修复**
- `JianpuParser` 不再把行内 `#` 当注释，正确解析 `1=#G`（此前会截断成 `1=`，调性丢失）。
- 支持 `♩=88` / `♪=88` 速度记号；`1=G 4/4` 同一行的拍号。
- 容忍 OCR 丢失右括号：不闭合的 `(` 按顺序解析，而不是把整段吞成一个超长和弦。
- 旧版乐谱记录没有参考轨时，「原曲」自动退回 8-bit，避免把 `.mid` 交给播放器。

**测试**
- 新增 `JianpuOcrNormalizerTest`（4 项）与 `ReferenceSynthTest`（1 项）。
- `./tools/gradle.sh test`：42 个单测全绿（引擎 29 + App 13）。
- `assembleDebug` / `assembleRelease` 成功；产物 `dist/PixelTune-1.3.1-{debug,release}.apk`。

**乐谱搜索来源（配置 2 个，当前网络可用 1 个）**
- **Mutopia Project**：默认来源，公有领域古典/民谣，网页检索；当前网络稳定可达。
- **Public Domain MIDI**（GitHub `tactilegalactic/public-domain-midi`）：1,014 份带逐文件许可证据的
  CC0 / 公有领域 MIDI；仅在 Mutopia 无结果时尝试，目录约 2MB，下载走 GitHub Contents API。
  实测当前手机网络无法解析 `github.com` / `api.github.com`，因此该来源可能不可用。
- Wikimedia Commons 同样连接超时；OpenScore（CC0 MusicXML）作为后续候选。

### 2026-12-12 — v1.3.0：搜索修复、AI 整理、版本与文档收口

**修复**
- 乐谱搜索（Mutopia）“不管用”：根因是冷启动（DNS + TLS + 查询）实测 18s，超过旧版 20s 读取超时，
  且失败后不重试。现在连接/读取超时改为 20s/45s，失败自动退避重试一次；查询参数用 `%20` 编码。
- 搜索结果下载失败此前静默无反馈；现在会把原因显示在搜索页，并提供重试提示。
- `.mid` 相对链接解析改为标准 URL 解析（支持 `../`、`//` 与绝对地址）。
- 清理图片简谱页重复的 `AlertDialog` import。

**新增**
- 简谱「AI 整理格式」接入 UI：把 OCR 后的文本发给大模型只做格式修正，结果写回校对编辑器；
  上传前二次确认，可随时取消。
- `MutopiaClientTest`：固定 HTML 解析、相对链接补全、中文别名扩展（3 项）。
- `parseHtml` 改为 `internal`，便于无网络回归测试。

**变更**
- 版本号统一：`versionName=1.3.0`、`versionCode=10300`；产物改名
  `dist/PixelTune-1.3.0-{debug,release}.apk`，并重新生成 `dist/SHA256SUMS.txt`。
- 保留 AI 默认接口为本机 Magpie 网关（测试用），可在设置中修改。
- 删除未引用的 `assets/models/crepe_tiny.onnx`（-1.9MB）。
- 文档同步：README / DEVELOPMENT_PLAN / TASKS / TEST_RESULTS 补齐 v1.2–v1.3 内容。

**测试**
- `./tools/gradle.sh test`：34 个单测全绿（引擎 23 + App 11）。
- `assembleDebug` / `assembleRelease` 成功；`apksigner verify` 通过；versionCode/Name 已核验。

### 2026-12-12 — v1.3：可选「大模型识谱」

**新增**
- `AiScoreClient`：OpenAI 兼容的视觉接口（`chat/completions` + `image_url` base64），
  提示词约束为“只输出简谱文本”，响应再做清洗（去代码块/解释、只保留简谱行）。
- 设置项（DataStore）：接口地址 / 模型 / API Key；默认 `https://api.openai.com/v1/chat/completions` + `gpt-4o-mini`。
- `ImageScoreScreen`：新增「AI 识谱（更准）」卡片；未配置时引导填写；已配置时先弹出**上传确认**，再识别。
- 结果一律写入“校对编辑器”，不自动转换。

**隐私与边界（重要）**
- 该功能会把图片上传到用户配置的第三方服务；默认关闭，需显式确认每次上传。
- 密钥仅存本机应用私有目录（DataStore），不进入任何请求日志或统计。
- 模型可能读错（八度/时值/调号），因此必须人工校对；离线 OCR 仍为默认方案。

**测试**
- `AiScoreClientTest`：响应清洗（去围栏/解释、保留 key/bpm 头）、MIME 嗅探，3 项通过。
- 真机：设置弹窗、未配置引导、卡片文案验证通过。
- 未做真实 API 端到端验证（环境无可用密钥）。

### 2026-12-12 — v1.2：乐谱为主入口、乐谱搜索、图片简谱

**产品调整**
- 首页主入口改为「从乐谱创建」；音频转换降级为底部“实验性”入口（仅限旋律清晰曲目）。

**乐谱搜索（新增）**
- 接入 **Mutopia Project**（公有领域乐库，真实 MIDI）：`MutopiaClient` 搜索 + 下载。
- 新增 `ScoreSearchScreen`：关键词搜索（`searchingfor` 全库检索）、显示曲名/作曲家/编制、点击即下载并进入导入页。
- 仅收录可自由使用的作品，**不含版权流行歌**（明确提示）。

**图片简谱（新增，带校对）**
- 新增 `ImageScoreScreen`：选图 → ML Kit 文字识别（Play Services 版，APK 仅 +4MB）→ 自动清洗 → **可编辑校对** → 转简谱。
- 清洗规则：全角→半角、剔除杂字符、把粘连数字拆分（`3277`→`3 2 7 7`）、保留 `|`, `'`, `,`, `_`, `-`, `.`。
- `JianpuParser` 增强容错：调性行支持 `key=Bb` / `key Bb` / `keyb`；速度支持任意位置的 `bpm=130` / `bm=130`（OCR 常丢字母）。

**真机验证（Galaxy S23 Ultra）**
- 搜索 “Beethoven” → 10 条结果 → 下载 Sonata No.1（1675 音符）→ 3:11 转换成功。
- 图片简谱：生成测试图 → OCR → 校对 → 130 BPM / 22 音 → 转换成功。
- 修复：预览页“导出/分享”按钮被手势导航遮挡（改为固定底栏）；乐谱转换未写回时长（预览显示 `--:--`）。
- release APK 16.9MB，debug 66MB→26.6MB（OCR 改用 Play Services 版）。

### 2026-12-12 — 定位调整：乐谱转 8-bit（v1.1）

**背景**：以《来自天堂的魔鬼》为压力测试，确认音频自动转录的上限（旋律 ~65–72%、和弦不稳定）
不足以支撑“听得出原曲”；而用真实乐谱渲染出的 8-bit 可立即辨认。据此把产品主路径调整为乐谱输入。

**新增（音频引擎，纯 JVM）**
- `com.pixeltune.audio.score`：`MidiParser`（SMF 0/1，大端 VLQ、running status、tempo map、鼓通道）、
  `MusicXmlParser`（SAX，divisions/backup/forward/chord，禁外部 DTD 防 XXE）、
  `JianpuParser`（简谱：级数/八度/时值/和弦/变音）、`ScoreParser`（嗅探分发）。
- `ScoreToEvents`：旋律/贝斯/和声/鼓自动分声部；逐拍和弦 + 低音锚定；**纯旋律自动配和弦伴奏**。
- `ScorePipeline`：复用 `Arranger`/`NesSynth`/`Mastering`/`WavWriter` 的乐谱端到端。
- CLI 新增 `:audioengine:score`（MIDI/MusicXML/简谱 → WAV），用于试听与回归。

**新增（Android）**
- 首页新增“从乐谱创建（MIDI / 简谱）”入口；`ConversionService` 新增 `ACTION_START_SCORE`。
- 新增 `ScoreImportScreen`：显示格式/BPM/音符数/预计时长与解析错误原因；支持“载入示例简谱”。
- 进度页对乐谱模式使用专门阶段文案（解析乐谱 / 编排伴奏 / 芯片合成）。
- 支持系统“用 PixelTune 打开” `.mid/.midi/.musicxml/.xml/.txt/.jianpu`。

**修复**
- MIDI 变长整数（VLQ）此前按小端累加（正确应为大端），导致音符时间被放大数十倍；已修复并加回归测试。
- 和弦检测由“按 4 拍小节聚合”改为“逐拍窗口 + 低音锚定”，恢复正确的和弦进行。

**测试**
- 新增 `ScorePipelineTest`、`ScoreFormatsTest`：解析精度、分声部、自动伴奏、端到端出声。
- 全部 23 个单测通过；简谱往返 43/43 音高与起点精确一致。

**决策记录**
- 音频转录不再作为 v1 主能力；保留为“旋律清晰曲目”的辅助入口，并在文档与 UI 说明边界。

### 2026-12-11 — 项目启动、Phase 0 完成
- 建立项目骨架（`docs/`、`prototype/`、`android/`）。
- 完成可行性研究：自研谐波显著度转录替代 Basic Pitch；频域分层替代 Demucs；系统 MediaCodec 替代 FFmpeg；纯 Kotlin/JVM 引擎替代 NDK（详见 `ARCHITECTURE.md` ADR-001..006）。
- 输出 `PRD.md`、`ARCHITECTURE.md`、`ALGORITHM.md`、`AUDIO_ENGINE.md`、`DEVELOPMENT_PLAN.md`、`TEST_PLAN.md`、`TASKS.md`。
- 许可证核查：v1 依赖均为 Apache-2.0 / 系统 API，可商用。
- 环境：自建 Android SDK（`~/android-sdk`），因原 SDK 所在外置卷 I/O 卡死；清理可再生缓存腾出磁盘空间。

### 2026-12-11 — Phase 1/2：原型与引擎
- Python 原型 `prototype/chipcore`：STFT/HPSS-lite/显著度/Viterbi/节拍/和弦/鼓/编曲/NES 合成全链路。
- 测试数据生成器（6 类，带精确 ground truth），修正两处数据生成 bug（hook 重叠、和弦音程叠加）。
- BPM 算法改为“自相关 + 抛物线插值 + 梳状评分 + 节拍强度验证”，解决 140→70 半频与颤音导致的人声误判（6/6 正确，误差 ≤0.6%）。
- Kotlin `:audioengine` 完整移植：14 个单测（FFT/WAV/合成/确定性/取消/异常/编曲/端到端质量门限）全绿。
- 合成器改为**带限波表**（加性合成 + IFFT），弃用 4× 过采样；修正混音极性（半波整流导致高频失真）；直流阻断改为一阶高通（原移动平均是梳状滤波）。
- 真实音乐验证（Wikimedia Commons：Satie、爵士即兴、Greensleeves）：BPM 保持 0.1%/0.4%/1.5%，旋律一致率 57%/69%/87%。

### 2026-12-11 — Phase 3：Android App
- 新增 `:app`：Compose + Material 3 深色主题、7 个页面、Navigation Compose。
- MediaCodec 解码 → 22.05kHz 单声道 PCM；前台服务执行转换（真实阶段进度、通知栏、取消）。
- Room 历史、DataStore 默认参数、SAF 导入/导出、系统分享、Media3 播放、真实波形。
- 构建 `app-debug.apk`（19MB）与 `app-release.apk`（13MB）。
- 引擎默认关闭“调性吸附”（相对大小调歧义，避免改坏旋律）。

### 2026-12-11 — Phase 4/5 部分
- 旋律音量提升、琶音降低、低音断奏，改善旋律可辨识度。
- 自适应图标（矢量像素风）、隐私政策草案、许可清单。

### 2026-12-11 — 收尾与稳健性
- 引擎改为**可选流式写盘**（`ConversionPipeline.convert(outputFile=...)`），避免长音频同时驻留
  “单声道 + 立体声 + WAV 字节”三份数据；分析阶段用完即释放幅度谱/谐波谱/打击谱。
- 播放状态改用 Media3 `Player.Listener` 同步，避免轮询 `isPlaying` 造成图标抖动。
- 新增流式写出单测、App 工具类单测。
- 最终产物：`dist/PixelTune-1.0-debug.apk`、`dist/PixelTune-1.0-release.apk`（debug 签名）。
- 声明：Android 层尚未在真机/模拟器上运行验证（环境无可用设备），详见 `TEST_PLAN.md` 第 8 节。

### 2026-12-11 — 设备验证与修复
- 在 Android 16（arm64）模拟器上跑通端到端：导入 MP3 → 转换（前台服务）→ 试听；Room 记录正确。
- 修复：`file://` 路径下 MediaExtractor 打不开（改为按路径直读）；`content://` 返回未知长度时先落盘 cache 再解码。
- 修复：启动即请求通知权限会弹出系统对话框打断流程，改为点击“开始转换”时才请求。
- 设备端 23.3s 音频转换耗时约 4.9s；输出对原曲真值旋律保留 94%，与桌面端一致。
- 新增 `tools/device_smoke.py`（可复现的端到端冒烟测试）。

### 2026-12-11 — 真机验证（Redmi Note 8 / Android 17）
- 真机跑通全链路：MP3/FLAC 解码、NES/Game Boy 转换、试听播放、SAF 导出（哈希与内部产物一致）。
- 真机性能：23.4s 音频流水线 6.6s；34s FLAC 流水线 8.9s（STFT 与合成各约 3s）。
- 修复横屏（rotation=3）下导入页/配置页底部主按钮被裁掉：CTA 移入 `bottomBar`，并为导出页、进度页加滚动。
- 冒烟脚本增强：强制竖屏、关闭系统错误弹窗、过滤系统 ANR 干扰。

### 2026-12-11 — 长音频与真机歌曲实测

- **解码提速 6×**：解码循环由“每帧 10ms 阻塞等待”改为非阻塞 + 1ms 让步，并按已知时长预分配
  PCM 缓冲；4 分钟 MP3 解码从 133s 降到 20–25s。
- **修复 4 分钟歌曲 OOM**：`largeHeap` + HPSS 改为逐帧逐 bin 行内计算（峰值从 mag 的 5 份降到 3 份）。
- 测试入口改用应用自身 FileProvider 的 `content://`（`file://` 私有路径会被系统重放 intent，
  在 Android 17 上触发 `FileUriExposedException` 并使 SystemUI 崩溃）。
- 真机实测用户曲目《来自天堂的魔鬼》(4:05)：流水线 50.7s，BPM 136.1（偏差 0.3%），
  但旋律保真 37–39%、调性判错 —— 记录为下一阶段首要改进项（详见 TEST_RESULTS 5.2）。
- 失败路径补齐日志（解码/服务异常带堆栈），便于真机排障。

### 2026-12-11 — 旋律提取优化（v1.3）

- **自适应音域**：宽音域（36–96）→ 若平均跳变 > 10 半音则改用主旋律音域（55–84）并衰减 55 以下基频 12dB。
- **真机 A/B（同一首歌 4:05）**：旋律同音级一致率 **37% → 67%**；调性 C 大调（错）→ A# 大调（对）；
  端到端 **196s → 87s**。
- **重采样提速**：多相核预计算（原实现每抽头调用 sin/cos，4 分钟歌曲多花约 100s）；解码阶段 134s → 26s。
- **取消“选歌即解码”**：原曲波形改为懒加载，避免与转换服务抢硬件解码器。
- 诊断新增 `melodyRange` / `wideJump`，便于定位自适应分支。
- 合成集回归：piano 100 / pop 100 / edm 99 / rock 70 / vocal 100 / complex 100（门限不变）。

### 2026-12-11 — 旋律提取修复（v1.4，关键修复）

- 定位真机用户反馈“旋律完全不对”的根因：**贝斯谐波污染**。旋律音高线在 55（贝斯基频）与 81/84 之间乱跳。
- 修复：低音先识别 → 旋律专用谱（硬切 MIDI 58 以下 + 按低音轨迹抵消 2–5 次谐波）→ 58–84 追踪。
- 验证（真机《来自天堂的魔鬼》4:05，独立人声参考 = 居中声道 + 200Hz 高通 + 独立参数）：
  引擎旋律一致率 **57% → 85%**；端到端（输出音频 vs 参考）**35% → 83%**；
  音高线跳变 8.2 → 5.7 半音；音符数 950 → 572。合成集 100/100/99/70/100/100 无退化。
- 移除上一版“自适应音域”启发式（被更根本的谐波抵消取代）。
- 命令行新增 `notes` 调试输出（导出引擎实际旋律的 CSV + 正弦试听），便于人工核对。
