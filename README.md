# PixelTune

把 MIDI / MusicXML / 简谱在手机本地重新编曲、合成为 **8-bit / Chiptune 芯片音乐** 的 Android 应用。

## 功能

- **乐谱输入**：MIDI / MusicXML / 简谱文本导入；内置 39 音示例简谱
- **乐谱搜索**：Mutopia 公有领域曲库 + GitHub / Gitee 公开仓库（同步搜索，支持主题词、翻页、来源与许可证标注；支持试听预览与查看谱面）
- **AI 识谱（可选）**：上传简谱图片识别为简谱文本，可校对与修正；需要自行配置 OpenAI 兼容接口（云端或局域网 Ollama / LM Studio）
- **8 种芯片音源**：NES Classic、Game Boy、Arcade、Retro Synth、MSX、C64 SID、PICO-8、PC-98 FM
- **转换设置**：音源风格、质量档位（清晰 / 均衡 / 密集）、旋律保留、编曲复杂度、速度、生成鼓点、调性吸附
- **试听与导出**：原曲 / 钢琴参考轨与 8-bit 结果 A/B 对比、波形与进度可视化、导出 WAV、系统分享、转换历史；转换结果会保存所用乐谱副本，可随时回看简谱/谱面校对识别误差
- **本地处理**：音频与乐谱默认全程在设备上处理，不上传

## 免责声明

本项目**仅供学习交流**，不提供、不托管、不分发任何 MIDI / 音频 / 乐谱文件；安装包只包含“乐谱转 8-bit”的转换能力。
应用默认预设 4 个 MIT 仓库 + 4 个早期来源仓库，并在界面标注许可证状态；应用内 GitHub / Gitee 搜索不限制许可证，只校验公开仓库是否含 MIDI，不托管任何文件。
乐谱内容与版权归对应仓库及原作者所有，使用前请自行确认授权。

<p align="center">
  <img src="dist/screenshot_home.png" width="200">
  <img src="dist/screenshot_search.png" width="200">
  <img src="dist/screenshot_settings.png" width="200">
</p>
<p align="center">
  <img src="dist/screenshot_configure.png" width="200">
  <img src="dist/screenshot_preview.png" width="200">
  <img src="dist/screenshot_export.png" width="200">
</p>

## 安装

从 [Releases](https://github.com/tietou1xin/PixelTune/releases) 下载 `PixelTune-x.y.z-release.apk`。

需要 Android 8.0+（`minSdk 26`，`targetSdk 35`）。安装包使用生产 keystore 签名。

## 使用

1. 首页「从乐谱创建 8-bit」，导入 MIDI / MusicXML / 简谱，或使用内置示例
2. 在转换设置页选择音源风格、质量档位等参数，开始转换（通知栏显示真实进度，可取消）
3. 试听页 A/B 对比原曲与 8-bit 结果
4. 导出 WAV 到任意目录，或直接系统分享

图片识谱是可选的联网功能：需在应用内填写 OpenAI 兼容接口（云端，或局域网 Ollama / LM Studio），
每次上传都会二次确认，结果进入校对编辑器。

## 构建

```bash
cd android
../tools/gradle.sh test
../tools/gradle.sh :app:assembleDebug
```

需要 JDK 17 与 Android SDK（platform 35、build-tools 35.0.0）。本机配置写在
`android/local.properties`，不会提交到 Git：

```properties
sdk.dir=/path/to/android-sdk
# 可选：只给 debug 构建注入默认 AI 接口，release 默认留空
pixeltune.aiBase=http://<gateway>/v1/chat/completions
pixeltune.aiModel=<model-id>
```

### 发布签名

keystore 和密码都不进仓库：

- 路径与别名写在 `android/local.properties` 的 `pixeltune.storeFile` / `pixeltune.keyAlias`
- 密码只从环境变量 `PIXELTUNE_KEYSTORE_PASSWORD`、`PIXELTUNE_KEY_PASSWORD` 读取
- 未配置 keystore 时 `assembleRelease` 产出**未签名** APK（不会回退到 debug 签名）

正式签名与 debug 签名的包不能互相覆盖升级，切换签名需要先卸载旧包。

## 文档

- [架构](docs/ARCHITECTURE.md)
- [算法](docs/ALGORITHM.md)
- [隐私](docs/PRIVACY.md)
- [第三方许可](docs/LICENSES.md)

## 许可

代码采用 MIT License，见 [LICENSE](LICENSE)。
