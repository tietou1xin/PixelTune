# PixelTune

把音乐在手机本地重新编曲、合成为 **8-bit / Chiptune 芯片音乐** 的 Android 应用。

主路径是**乐谱输入**（MIDI / MusicXML / 简谱），音高和节奏 100% 精确。
音频自动转录入口已移除（实验代码保留，不再在界面展示）。引擎会分析 BPM、节拍、旋律、低音、和弦与鼓点，再把它们重新编排到
芯片声道上，用带限波表 / FM 合成器重新演奏。支持 NES、Game Boy、Arcade、Retro Synth、MSX、
C64 SID、PICO-8、PC-98 FM 八种音源，最后导出 WAV。

> 许可证：代码 MIT（见 [LICENSE](LICENSE)，作者 ixin）；乐谱库仅接入 PD/CC0 内容；音频处理默认本地完成。

---

## 快速开始

### 1. 安装 APK

从 [Releases](https://github.com/tietou1xin/PixelTune/releases/latest) 下载最新的
`PixelTune-x.y.z-release.apk`（仓库不跟踪 APK 构建产物，需要自行构建时见下文）。

`minSdk 26`（Android 8.0+），`targetSdk 35`，`versionCode 10605`。当前 release 包使用 debug 签名，
仅供安装测试；上架前需要替换为生产 keystore（见 `docs/DEVELOPMENT_PLAN.md`）。

### 2. 使用流程

**主路径（乐谱）**

1. 首页选择「从乐谱创建 8-bit」：导入 MIDI / MusicXML / 简谱文本，或使用内置示例。
2. 也可以通过「乐谱搜索」检索 Mutopia 公有领域曲库，或「AI 识谱」选图交给视觉大模型识别后校对。
   搜索结果点开可先试听约 12 秒钢琴预览、确认曲目后再导入。
   当前搜索来源：
   - **Mutopia Project**（默认，古典/民谣）；
   - **GitHub / Gitee 仓库**（搜索页右上角设置，每行一个 `owner/repo` 或仓库 URL）。
     自动扫描仓库内的 MIDI，有 `catalog.json` 时读取标题/作曲家/许可证；
     只接入 PD/CC0 内容，不接入版权流行曲。内置
     `Defiance99/midi-catalog`、`tactilegalactic/public-domain-midi`、
     `sudara/bach`、`Rsslosc/simple-staff` 四个仓库，搜索页可直接展开目录浏览、试听。
3. 在导入页确认格式、BPM、音符数与预计时长。
4. 选择音源风格（NES / Game Boy / Arcade / Retro Synth / MSX / C64 SID / PICO-8 / PC-98 FM）与质量档位。
5. 开始转换（通知栏显示真实阶段进度，可取消）。
6. 试听页 A/B 对比「原曲」与 8-bit 结果，查看 BPM、调性、旋律置信度。
   - 音频输入播放原音频；乐谱输入播放转换时生成的**钢琴参考音轨**（乐谱没有原始录音）。
7. 导出 WAV 到任意文件夹，或直接系统分享。

**可选：大模型识谱（v1.5 起支持流式思考、tokens 计数与按意见修正）**

图片识谱现在只走视觉大模型，普通 OCR 已移除。AI 识谱页右上角齿轮进入「视觉模型设置」：
填 OpenAI 兼容地址与密钥后点「拉取模型清单」；协议可选「自动 / Chat / Responses」，自动模式对 Magpie/OpenAI 优先 Responses、本地模型走 Chat 并自动回退，从服务端 `/v1/models` 返回的真实列表里选择模型；
也可填局域网 Ollama / LM Studio 并勾选“无需密钥”。每次上传都会二次确认；结果一律进入校对编辑器。

识谱按 SSE 流式读取：模型思考会实时显示在「模型思考（实时）」跑马灯里，读完再写入编辑器。
默认不发送 `max_tokens`（不限制），不指定推理强度，读超时 10 分钟——与直接在聊天里贴图一致。
结果不理想时，在编辑器下方写一句修改意见，点「让 AI 按这些意见修正」即可带着原图重出一版。
识别结果会先经过「乐谱预览」按小节排版（八度点/减时线/小节线），文本编辑器保留用于修改。
识谱期间会启动前台保活服务，息屏或切后台不会中断请求，完成后自动停止。

---

## 构建

本仓库包含两个 Gradle 模块：

| 模块 | 说明 |
| --- | --- |
| `android/audioengine` | 纯 Kotlin/JVM 音频引擎：分析 → 转录 → 编曲 → 合成 → WAV |
| `android/app` | Compose UI、解码、前台服务、Room、SAF、播放 |

```bash
cd android

# 单元测试（引擎 30 个 + App 48 个，共 78 个）
../tools/gradle.sh test

# 构建
../tools/gradle.sh :app:assembleDebug
../tools/gradle.sh :app:assembleRelease
```

需要 JDK 17 与 Android SDK（platform 35、build-tools 35.0.0）。`android/local.properties` 里的
`sdk.dir` 指向本机 SDK 路径；该文件与下面这些本机配置都不会提交到 Git。

可选：给 debug 构建注入本机默认的 AI 接口（release 构建默认留空，由用户自己在应用内填写）：

```properties
# android/local.properties
pixeltune.aiBase=http://<网关地址>/v1/chat/completions
pixeltune.aiModel=<模型 ID>
```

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
tools/                    开发辅助脚本（沙箱代理、Gradle 包装、Gitee 乐谱镜像）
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

- **Galaxy S23 Ultra（Android 16 / arm64）**：v1.2 乐谱搜索、乐谱转换、SAF 导出已走通。
  v1.4.1 真机已确认：示例简谱转换、「更换乐谱」入口、原曲参考轨与 8-bit A/B 播放。
  v1.4.2 用 Magpie 网关实测视觉识谱（推理模型）正常返回简谱。
- **Redmi Note 8（Android 17）**：音频链路 23.4s 音频流水线 6.6s，34s FLAC 流水线 8.9s；4:05 歌曲解码 26s + 流水线 54s。
- **Android 16 arm64 模拟器**：`python3 tools/device_smoke.py` 自动完成安装 → 推入 MP3 → 转换 → 拉回 WAV。
- v1.5.0：新增 MSX / C64 SID / PICO-8 / PC-98 FM 四种音源（首页下拉选择）；统一中文文件命名，导出/分享使用曲名。
- 截图见 `dist/screenshot_home.png`、`dist/screenshot_preview.png`、`dist/screenshot_export.png`。

## 已知限制

1. **音频自动转录入口已移除**：密集混音转录质量不足以作为正式功能；内部实验代码暂时保留。
2. **复杂混音**：失真吉他与旋律同音区时（摇滚/金属），旋律准确率约 70%。
3. **调性检测**：相对大调/小调天然歧义，UI 标注“推测”；“调性吸附”默认关闭。
4. **不做音源分离**：没有 Demucs 类模型，密集复调段落只能保留最显著的一条旋律线。
5. **MP3 导出未开放**：v1 只导出 WAV（避免引入 LAME 的许可与包体成本）。
6. **图片识谱必须有视觉模型**：不内置端侧大模型；可接云端接口或局域网本地模型，模型仍可能读错八度/时值，必须校对。
7. **不提供版权流行曲谱**：只接公有领域 / CC0；用户自己的谱可本地导入，或放进私有 Gitee 库自行使用。
8. **Mutopia 在海外**：冷启动可能较慢；已加长超时并自动重试。Gitee 源需用户自己镜像并配置。
9. **长音频**：4 分钟歌曲已在真机跑通；>10 分钟未实测。
10. **密集人声流行曲的旋律保真度**：与独立人声参考对比 83%；仍未解决人声与和声叠层混合。

---

## 构建产物（2026-12-15）

| 文件 | 大小 | SHA-256（见 `dist/SHA256SUMS.txt`） |
| --- | --- | --- |
| `PixelTune-1.6.5-release.apk` | 14MB | `c34eebef…c823de7` |
| `PixelTune-1.6.5-debug.apk` | 21MB | `d4b22ba8…f90ec6b` |

APK 只作为 [Releases](https://github.com/tietou1xin/PixelTune/releases) 附件分发，不提交进 Git。
`apksigner verify` 通过；release 包当前使用 debug keystore 签名，仅供安装测试。

示例输出（引擎真实产物，可直接试听）：

- `dist/sample_piano_simple_nes.wav`、`dist/sample_pop_song_nes.wav`
- `dist/real_satie_nes.wav`、`dist/real_jazz_nes.wav`、`dist/real_greensleeves_nes.wav`

## 许可与隐私

- **项目代码**：MIT License，见 [LICENSE](LICENSE)（作者 ixin）。
- **音频处理**：全程本地完成，不上传音频（见 `docs/PRIVACY.md`）。
- **图片识谱**：可选联网功能，只有你确认后才会把图片发送到自建网关或第三方模型；模型服务受其自身条款约束。
  明文 HTTP 仅允许 localhost / 局域网地址，公网接口必须用 https；API Key 存在本机 DataStore，不进入云备份或换机迁移。
- **乐谱内容**：内置/远程乐谱库只接入公有领域（PD）或 CC0 内容；用户自行导入的乐谱需自行确认版权。
- **第三方依赖**：Apache-2.0 / 系统 API 为主，完整清单见 `docs/LICENSES.md`。
- **测试素材**：真实录音来自 Wikimedia Commons 的自由许可文件，仅用于本地评测，不随产品分发。
