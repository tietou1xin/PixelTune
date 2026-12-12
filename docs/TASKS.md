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
- [ ] 真机性能与内存实测
- [x] 4 分钟歌曲真机跑通（解码 20s + 流水线 51s）
- [ ] 大文件（>10 分钟）分段渲染验证
- [ ] 密集人声流行曲旋律保真（当前 37–39%）
- [ ] 原始音频波形加载优化

## Phase 5 — 发布准备 🔄
- [x] 应用图标（自适应矢量）
- [x] release APK
- [x] 隐私政策草案 `docs/PRIVACY.md`
- [x] 开源许可清单 `docs/LICENSES.md`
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
- [ ] 真机 UI 走查（设备锁屏待解锁）
- [ ] MusicXML 复杂谱（多声部钢琴谱）实测
- [ ] 简谱语法说明（用户文档）

## 已知风险
- [x] ~~无设备验证~~ → 已跑通音频链路；乐谱链路已完成代码级与桌面验证，Android UI 待真机解锁后走查。
- ⚠️ 音频自动转录能力有限（密集流行混音旋律 ~65–72%）：v1.1 已改为“乐谱为主、音频为辅”，UI 明示边界。
- ⚠️ 调性检测在相对大小调上存在歧义，UI 标注“推测”。
- ⚠️ rock/金属类同音区和弦会影响旋律提取（70%）。
- ⚠️ 简谱无标准文件格式，采用自定文本语法，需在应用内提供说明与示例。
