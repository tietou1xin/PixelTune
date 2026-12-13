# PixelTune — 任务清单

图例：✅ 完成 · 🔄 进行中 · ⬜ 待办 · ⚠️ 阻塞/风险

## Phase 0 — 可行性研究 ✅
- [x] 技术路线评估（转录/分离/解码/合成）
- [x] 架构与 ADR（6 项）
- [x] 算法设计与参数
- [x] 引擎接口规范
- [x] 测试计划
- [x] 许可证核查

## Phase 1 — Python 原型 ✅
- [x] 测试音频生成器（6 类，带 ground truth）
- [x] 核心 DSP：FFT/STFT/HPSS-lite/半音谱
- [x] 显著度 + Viterbi 旋律/低音
- [x] BPM（自相关 + 梳状 + 节拍强度）+ DP 节拍追踪
- [x] 调性 + 和弦
- [x] 鼓点检测与分类
- [x] 音符分割 + 量化
- [x] 编曲（NES 4 声道 + 风格规则）
- [x] NES 合成器 + WAV 输出
- [x] 评测脚本与指标（`evaluate.py` / `evaluate_real.py`）
- [x] 真实音乐验证（3 首 Wikimedia Commons 录音）
- [x] `docs/TEST_RESULTS.md`

## Phase 2 — 引擎工程化 ✅
- [x] Gradle 多模块骨架
- [x] `audioengine` DSP（FFT/窗/重采样/直流阻断）
- [x] 分析与转录移植（含调性混合、BPM 置信度）
- [x] 编曲与风格规则
- [x] NES/GB 合成器（带限波表 + NES 混音曲线）
- [x] WAV 写出与校验
- [x] 单元测试 14 个全绿
- [x] 集成测试质量门限
- [x] 命令行转换器（`EngineCli`）

## Phase 3 — Android App ✅
- [x] 主题与设计系统（深色 + 紫/青/蓝）
- [x] 导航与 7 个页面
- [x] MediaCodec 解码（MP3/AAC/FLAC/WAV/OGG）
- [x] Room / DataStore
- [x] 前台服务 + 真实阶段进度 + 取消
- [x] Media3 试听 + A/B 切换 + 波形
- [x] SAF 导入/导出/分享
- [x] debug APK 构建通过
- [x] release APK 构建通过（debug key 签名）
- [x] App 单元测试（工具/格式化）

## Phase 4 — 体验与质量优化 🔄
- [x] 旋律优先混音（旋律音量 12–15，琶音 4–8）
- [x] 低音断奏减少掩蔽
- [x] 调性吸附默认关闭（避免错误调性改旋律）
- [x] 波形/进度真实数据
- [x] 模拟器端到端验证（Android 16 arm64，见 TEST_RESULTS 第 5 节）
- [x] 真机性能与内存实测（Redmi Note 8 / Galaxy S23 Ultra）
- [x] 4 分钟歌曲真机跑通（解码 20s + 流水线 51s）
- [ ] 大文件（>10 分钟）分段渲染验证
- [x] 密集人声流行曲旋律保真（贝斯谐波抵消后 83%）
- [ ] 原始音频波形加载优化

## Phase 5 — 发布准备 🔄
- [x] 应用图标（自适应矢量）
- [x] release APK
- [x] 隐私政策草案 `docs/PRIVACY.md`
- [x] 开源许可清单 `docs/LICENSES.md`
- [x] 版本号统一 1.4.1（versionCode 10401）
- [ ] 生产签名 keystore（需要用户提供）
- [ ] 应用商店素材
- [ ] 多版本兼容性测试

## Phase 6 — 乐谱转 8-bit（v1.1）✅
- [x] `MidiParser`（SMF 0/1，VLQ/running status/tempo map/鼓通道）
- [x] `MusicXmlParser`（SAX，divisions/backup/chord，离线禁 DTD）
- [x] `JianpuParser`（简谱级数/八度/时值/和弦/变音）
- [x] `ScoreParser` 统一入口 + 格式嗅探
- [x] `ScoreToEvents` 分声部 + 逐拍和弦 + 低音锚定
- [x] 纯旋律自动配和弦伴奏
- [x] `ScorePipeline` 复用现有编曲/合成
- [x] CLI `:audioengine:score`
- [x] 单测：解析精度、分声部、自动伴奏、端到端（23 测试全绿）
- [x] 简谱往返 43/43 精确
- [x] Android：首页入口 / 导入页 / 服务 / 进度文案 / 外部打开
- [x] 内置示例简谱
- [x] 真机 UI 走查（Galaxy S23 Ultra）
- [ ] MusicXML 复杂谱（多声部钢琴谱）实测
- [ ] 简谱语法说明（用户文档）

## v1.2 — 乐谱搜索 + 图片简谱 ✅
- [x] `MutopiaClient` 搜索（公有领域 MIDI）
- [x] `ScoreSearchScreen` 搜索 / 下载 / 直接导入
- [x] 图片简谱：选图 → ML Kit OCR → 清洗 → 校对编辑器
- [x] `JianpuParser` OCR 容错（key=Bb / bpm 任意位置）
- [x] 真机验证：搜索 Beethoven → Sonata No.1 → 3:11 转换成功
- [x] 修复预览页底栏遮挡、乐谱转换时长未写回

## v1.3 — 可选大模型识谱 ✅（真实接口待验）
- [x] `AiScoreClient`（OpenAI 兼容 `chat/completions` + 图片 base64 + 响应清洗）
- [x] DataStore 保存接口地址 / 模型 / 密钥（默认本机 Magpie 网关，可改）
- [x] 每次上传前二次确认；结果只进校对编辑器
- [x] `AiScoreClientTest` 3 项通过
- [x] 简谱「AI 整理格式」（`refine`）接入图片简谱页
- [x] Mutopia 搜索冷启动超时修复（20/45s + 重试一次）与下载失败提示
- [x] 清理未引用的 `crepe_tiny.onnx`；版本号统一 1.3.0
- [ ] 真实 API 端到端（需用户配置密钥）
- [ ] 真机 UI 走查（设备解锁后）

## v1.3.1 — 图片清洗 + 乐谱原声 ✅（真机回归待解锁）
- [x] 图片 OCR 改用 ML Kit 中文识别器
- [x] `JianpuOcrNormalizer`：去歌词、提 `key/time/bpm`、拆分粘连数字
- [x] `JianpuParser` 支持 `1=#G`、`♩=88`、同拍号行、不闭合括号
- [x] `ReferenceSynth` 生成乐谱钢琴参考音轨
- [x] 试听页「原曲」对乐谱记录播放参考轨（旧记录自动退回 8-bit）
- [x] 单测 39 全绿；1.3.1 APK 构建
- [ ] 用真实简谱截图做真机 AI 识谱回归（三星解锁后）
- [x] 乐谱搜索第二来源：Public Domain MIDI（GitHub，1,014 份 CC0/PD MIDI）
- [ ] 更多来源评估（OpenScore MusicXML；Commons 当前网络不可达）

## v1.4 — AI-only 识谱、Gitee 乐谱库、demo 修复 ✅（真机待验）
- [x] 移除普通 OCR / ML Kit 依赖，图片识谱只走视觉模型
- [x] 支持本地 / 局域网模型（Ollama、LM Studio，可勾选无需密钥）
- [x] 修复：载入示例简谱后无法返回重新选择乐谱
- [x] 乐谱库改为可配置 Gitee / Git 静态库（catalog.json + midi/ + 可选令牌）
- [x] 内部 HTTP 单测验证目录下载、JSON 解析、URL 拼接、MIDI 下载
- [x] 44 个单测全绿；1.4.0 APK（debug 20MB / release 13MB）
- [x] `tools/mirror_scores_to_gitee.py`：把 1,014 份 PD/CC0 MIDI 打包成 Gitee 静态仓库
- [x] 真机验证：示例转换 / 更换乐谱 / 原曲参考轨 / 8-bit A/B（S23 Ultra）
- [x] 修复乐谱记录调性覆盖导致 `isScoreRecord` 误判、原曲误加载 `.mid`
- [ ] 用真实 Gitee 仓库联调（需用户提供仓库地址/令牌）
- [ ] AI 视觉模型真实接口 + 真机图片识谱回归

## 已知风险
- [x] ~~无设备验证~~ → 音频链路与乐谱链路均已真机跑通；v1.3 AI 识谱待真实接口验证。
- ⚠️ 图片识谱依赖视觉模型；不内置端侧模型，需配置云端或局域网接口。
- ⚠️ 音频自动转录能力有限（密集流行混音旋律 ~65–72%）：v1.1 已改为“乐谱为主、音频为辅”，UI 明示边界。
- ⚠️ 调性检测在相对大小调上存在歧义，UI 标注“推测”。
- ⚠️ rock/金属类同音区和弦会影响旋律提取（70%）。
- ⚠️ 简谱无标准文件格式，采用自定文本语法，需在应用内提供说明与示例。
- ⚠️ 乐谱搜索依赖 Mutopia（海外站点），弱网下仍可能超时；已做超时放宽与自动重试。
