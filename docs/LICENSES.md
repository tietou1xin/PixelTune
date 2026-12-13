# 第三方依赖与许可

最后更新：2026-12-13

PixelTune v1 的运行时依赖为 Apache-2.0、Google Play Services 条款或 Android 平台 API；可商用，
但分发时需在应用内保留许可声明。

## Android / Kotlin 运行时依赖

| 依赖 | 版本 | 许可证 |
| --- | --- | --- |
| Kotlin Standard Library | 2.0.21 | Apache-2.0 |
| AndroidX Core KTX | 1.15.0 | Apache-2.0 |
| AndroidX Activity Compose | 1.9.3 | Apache-2.0 |
| AndroidX Lifecycle (runtime/viewmodel-compose) | 2.8.7 | Apache-2.0 |
| Jetpack Compose (BOM 2024.12.01, Material3) | 1.7.x / 1.3.x | Apache-2.0 |
| Navigation Compose | 2.8.5 | Apache-2.0 |
| Room (runtime/ktx/compiler) | 2.6.1 | Apache-2.0 |
| DataStore Preferences | 1.1.1 | Apache-2.0 |
| Media3 (ExoPlayer) | 1.5.1 | Apache-2.0 |
| kotlinx-coroutines-android | 1.9.0 | Apache-2.0 |

> v1.4 起移除 ML Kit / 普通 OCR，图片识谱只走用户配置的视觉模型（云端或局域网）。

## 平台能力（非打包依赖）

| 能力 | 说明 |
| --- | --- |
| MediaExtractor / MediaCodec | 系统解码，支持 MP3/AAC/FLAC/WAV/OGG 由设备决定 |
| Storage Access Framework | 文件读写，无存储权限 |

## 在线服务（可选，非打包依赖）

| 服务 | 用途 | 数据传输 |
| --- | --- | --- |
| Mutopia Project (`mutopiaproject.org`) | 搜索/下载公有领域 MIDI | 仅搜索关键词 |
| OpenAI 兼容接口（用户配置） | 图片识谱 / 文本整理 | 用户确认后上传图片或简谱文本 |
| Gitee / 自建 Git 乐谱库（用户配置） | 搜索、下载 PD/CC0 MIDI | 仅搜索关键词与下载文件 |

Mutopia 与自建 Gitee 库中的乐谱应为公有领域 / CC0，下载后的 MIDI 仅在本地解析，不随 APK 分发。

## 未采用的方案（评估记录）

| 方案 | 许可证 | 未采用原因 |
| --- | --- | --- |
| FFmpeg | LGPL-2.1+ / GPL（取决于编译选项） | 包体（每 ABI ~20MB）与合规成本，v1 系统解码已够用 |
| Spotify Basic Pitch | Apache-2.0（模型权重另有限制说明） | 需要 TFLite 运行时与重采样对齐，v1 自研转录已达标 |
| Demucs | MIT（权重），训练数据许可存在争议 | 模型 80–170MB、中端机推理过慢 |
| librosa | ISC | 仅用于 Python 原型，不进入 APK |
| LAME（MP3 编码） | LGPL | v1 只导出 WAV |
| ML Kit Text Recognition | Google Play Services | v1.4 起移除 |

## 仅测试依赖

| 依赖 | 用途 | 许可证 |
| --- | --- | --- |
| `org.json:json` | JVM 单测里的 JSON 解析（不进入 APK） | JSON License（测试用） |

## 测试素材

| 素材 | 来源 | 许可 |
| --- | --- | --- |
| 6 首合成测试曲 | 本项目 `prototype/make_testdata.py` 生成 | 项目自有 |
| Satie – Gymnopédie No.3（钢琴） | Wikimedia Commons | 自由许可（Commons 标注） |
| Short jazz improvisation（钢琴） | Wikimedia Commons | 自由许可（Commons 标注） |
| Greensleeves（钢琴） | Wikimedia Commons | 自由许可（Commons 标注） |

上述真实录音仅用于本地评测，不随 APK 分发，也不包含在发布产物中。
