# 开发计划与进度

> 最后更新：2026-12-13

## 状态总览

| 阶段 | 内容 | 状态 |
| --- | --- | --- |
| Phase 0 | 可行性研究、架构、算法、许可证 | ✅ 完成 |
| Phase 1 | Python 原型 + 真实音频评测 | ✅ 完成 |
| Phase 2 | 引擎工程化（Kotlin，含单测） | ✅ 完成 |
| Phase 3 | Android App（UI/服务/导出） | ✅ 完成（APK 已构建） |
| Phase 4 | 体验与质量优化 | 🔄 部分完成 |
| Phase 5 | 发布准备 | 🔄 部分完成 |
| Phase 6 | 乐谱转 8-bit（v1.1） | ✅ 完成 |
| v1.2 | 乐谱搜索（Mutopia）+ 图片简谱 OCR | ✅ 真机验证（S23 Ultra） |
| v1.3 | 可选大模型识谱 + 简谱整理 | ✅ 代码/单测；v1.4.2 真实网关验证 |
| v1.3.1 | 图片 OCR 清洗、乐谱原声参考轨、双来源搜索 | ✅ 单测/构建；真机回归待解锁 |
| v1.4 | 移除普通 OCR（AI-only）、本地模型、Gitee 配置、demo 修复 | ✅ 单测/构建；真机验证 |
| v1.4.1 | 真机验证、原曲参考轨播放修复 | ✅ S23 Ultra 验证 |
| v1.4.2 | 推理模型识谱空回复（max_tokens）修复 | ✅ Magpie 网关实测 + 49 单测 |

## Phase 0 交付物

- [x] `docs/PRD.md`、`docs/ARCHITECTURE.md`、`docs/ALGORITHM.md`、`docs/AUDIO_ENGINE.md`
- [x] `docs/DEVELOPMENT_PLAN.md`、`docs/TEST_PLAN.md`、`docs/TASKS.md`、`docs/CHANGELOG.md`
- [x] 许可证核查：v1 依赖均为 Apache-2.0 / 系统 API，可商用

### 关键决策（详见 ARCHITECTURE.md 的 ADR）

| 决策 | 选择 | 原因 |
| --- | --- | --- |
| 引擎语言 | Kotlin/JVM（非 NDK） | 可测试性 + 交付确定性；实测 3 分钟歌曲桌面 ~6s，性能非瓶颈 |
| 解码 | 系统 MediaCodec | 免 FFmpeg 的包体与许可证负担 |
| 转录 | 自研显著度 + Viterbi | 无模型依赖、参数可控、可单测；预留 `Transcriber` 接口 |
| 分离 | HPSS-lite 频域分层 | Demucs 模型体积/性能/许可证不适合 v1 |
| 抗混叠 | 带限波表 | 效果等同 4× 过采样，CPU/内存低一个数量级 |

## Phase 1 结果（详见 `TEST_RESULTS.md`）

- 6 首合成曲：旋律同音级准确率 100/100/99/70/100/100%，BPM 误差 ≤0.6%。
- 3 首真实录音（Wikimedia Commons）：BPM 保持 0.1%/0.4%/1.5%，旋律一致率 57–87%。

## Phase 2 结果

- `:audioengine` 纯 JVM 模块，23 个单测全绿（DSP/合成/编曲/流水线/确定性/取消/乐谱解析/端到端）。
- 质量门限写入测试：任何算法回退都会让 CI 失败。

## Phase 3 结果

- 7 个页面：首页、导入、配置、进度、试听、导出、历史。
- 前台服务转换（真实阶段进度、可取消、通知栏）。
- Room 历史 + DataStore 默认值 + SAF 导入/导出 + 系统分享。
- `PixelTune-1.4.2-debug.apk`（20MB）与 `PixelTune-1.4.2-release.apk`（13MB，debug key 签名）。

## v1.2 / v1.3 结果

- v1.2：首页主入口改为乐谱；接入 Mutopia 搜索；图片简谱 OCR + 校对编辑器。
  Galaxy S23 Ultra 真机走通：搜索 Beethoven → 下载 Sonata No.1（1675 音符）→ 3:11 转换。
- v1.3：可选大模型识谱（OpenAI 兼容视觉接口）与简谱“AI 整理格式”，默认关闭、每次上传需确认。
  `AiScoreClientTest` / `MutopiaClientTest` 共 6 项通过；真实 API 端到端待用户配置密钥后验证。
- v1.3.0 修复：Mutopia 搜索冷启动超时（12/20s → 20/45s + 重试一次）、下载失败无提示；
  清理未引用的 `crepe_tiny.onnx`；版本号统一为 `1.3.0`（versionCode 10300）。
- v1.3.1：新增 `JianpuTextNormalizer`（模型文本去歌词/提调号速度/拆分粘连数字）；
  `JianpuParser` 支持 `1=#G`、`♩=88`、不闭合和弦；新增 `ReferenceSynth` 生成“乐谱原声”供试听页 A/B。
- v1.4：移除 ML Kit / 普通 OCR，图片识谱只走视觉模型；支持本地/局域网模型（无需密钥）；
  修复“载入 demo 后无法更换乐谱”；乐谱库改为可配置 Gitee / Git 静态库；
  引擎 29 + App 15 = 44 个单测全绿；版本号 1.4.0（10400）。
- v1.4.1：修复乐谱记录 `keyLabel` 被调性覆盖后「原曲」误加载 `.mid/.jianpu` 的问题；
  S23 Ultra 真机确认示例转换、更换乐谱、原曲参考轨与 8-bit A/B 播放。
- v1.4.2：图片识谱默认输出预算 4000 → 12000（可配置），空正文/截断时自动加倍重试；
  修复推理模型“思考吃光 tokens”导致的 empty reply；Magpie 网关真实识谱通过。

## Phase 4 待办

- [x] 模拟器端到端验证（解码 / 服务 / Room / 试听，见 TEST_RESULTS 第 5 节）
- [x] 真机验证（Redmi Note 8 音频链路、Galaxy S23 Ultra 乐谱链路）
- [ ] 时长 >10 分钟的音频内存/分段优化验证
- [ ] 试听页波形加载耗时优化（当前原始音频需完整解码一次）
- [ ] 转换质量 A/B 微调（低音掩蔽、琶音密度）

## Phase 5 待办

- [x] 自适应图标（向量像素风）
- [x] release 构建产物
- [x] 隐私政策草案（`docs/PRIVACY.md`）、开源许可清单（`docs/LICENSES.md`）
- [x] 版本号统一（1.4.2 / versionCode 10402）
- [ ] 生产签名 keystore（需用户提供）
- [ ] 商店截图/描述文案
- [ ] 设备兼容性矩阵测试

## 里程碑

| 里程碑 | 标准 | 状态 |
| --- | --- | --- |
| M1 引擎可用 | 全部算法断言通过 | ✅ |
| M2 APK 可装 | `assembleDebug/Release` 成功，签名有效，真机安装 | ✅ |
| M3 端到端可用 | 导入→转换→试听→导出 | ✅ 模拟器 + 真机（音频/乐谱两条链路） |
| M4 可发布 | 生产签名 + 素材 + 真机验证 | ⬜（仅缺生产签名与商店素材） |
