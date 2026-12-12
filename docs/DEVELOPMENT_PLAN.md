# 开发计划与进度

> 最后更新：2026-12-11

## 状态总览

| 阶段 | 内容 | 状态 |
| --- | --- | --- |
| Phase 0 | 可行性研究、架构、算法、许可证 | ✅ 完成 |
| Phase 1 | Python 原型 + 真实音频评测 | ✅ 完成 |
| Phase 2 | 引擎工程化（Kotlin，含单测） | ✅ 完成 |
| Phase 3 | Android App（UI/服务/导出） | ✅ 完成（APK 已构建） |
| Phase 4 | 体验与质量优化 | 🔄 部分完成 |
| Phase 5 | 发布准备 | 🔄 部分完成 |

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

- `:audioengine` 纯 JVM 模块，14 个单测全绿（FFT/WAV/合成/编曲/流水线/确定性/取消/异常）。
- 质量门限写入测试：任何算法回退都会让 CI 失败。

## Phase 3 结果

- 7 个页面：首页、导入、配置、进度、试听、导出、历史。
- 前台服务转换（真实阶段进度、可取消、通知栏）。
- Room 历史 + DataStore 默认值 + SAF 导入/导出 + 系统分享。
- `app-debug.apk`（19MB）与 `app-release.apk`（13MB，debug key 签名）已构建。

## Phase 4 待办

- [x] 模拟器端到端验证（解码 / 服务 / Room / 试听，见 TEST_RESULTS 第 5 节）
- [ ] 真机验证（厂商 ROM 后台存活、SAF 持久授权）
- [ ] 时长 >10 分钟的音频内存/分段优化验证
- [ ] 试听页波形加载耗时优化（当前原始音频需完整解码一次）
- [ ] 转换质量 A/B 微调（低音掩蔽、琶音密度）

## Phase 5 待办

- [x] 自适应图标（向量像素风）
- [x] release 构建产物
- [x] 隐私政策草案（`docs/PRIVACY.md`）、开源许可清单（`docs/LICENSES.md`）
- [ ] 生产签名 keystore（需用户提供）
- [ ] 商店截图/描述文案
- [ ] 设备兼容性矩阵测试

## 里程碑

| 里程碑 | 标准 | 状态 |
| --- | --- | --- |
| M1 引擎可用 | 全部算法断言通过 | ✅ |
| M2 APK 可装 | `assembleDebug/Release` 成功，签名有效 | ✅（安装未验证） |
| M3 端到端可用 | 导入→转换→试听→导出 | ✅ 模拟器上跑通（导出到 SAF 未自动化验证） |
| M4 可发布 | 生产签名 + 素材 + 真机验证 | ⬜ |
