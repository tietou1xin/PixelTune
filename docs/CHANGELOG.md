# Changelog

## [Unreleased]

### 2026-12-15 — v1.6.5：密钥保护与发布准备

**安全**
- 明文 HTTP 仅允许 localhost / 局域网主机：公网地址若用 `http://` 会直接报错并提示改用 https，
  避免视觉模型的 API Key 被明文发往任意服务（`AiScoreClient.requireSafeUrl`，含单元测试）。
- DataStore（API Key、乐谱库 token）排除在云备份与换机迁移之外：
  新增 `res/xml/data_extraction_rules.xml`（API 31+）与 `res/xml/backup_rules.xml`（API 26–30），
  转换历史仍可正常备份。

**构建/分发**
- 版本 `versionCode=10605`、`versionName=1.6.5`。
- GitHub Releases 附 release/debug APK；README 改为从 Releases 下载。
- `docs/PRIVACY.md` 同步备份与明文 HTTP 的说明。

### 2026-12-14 — 本机开发配置移出代码（准备开源）

**变更**
- AI 接口默认地址/模型不再硬编码在 `SettingsRepository.kt`，改由 `android/local.properties`
  中的 `pixeltune.aiBase` / `pixeltune.aiModel` 注入（仅 debug 构建）。
- release 构建的默认值为空，由用户在应用内自行填写；「Magpie」预设按钮只在 debug 构建显示。
- README 补充本机配置说明；新增 GitHub Actions CI（单元测试 + Debug APK 构建）。

### 2026-12-14 — v1.6.4：最近转换自适应数量

**调整**
- 首页用 `BoxWithConstraints` 按屏幕高度决定「最近转换」显示条数：
  - ≥860dp：4 条
  - ≥760dp：3 条
  - ≥660dp：2 条
  - 更矮：1 条
- 仍保持首页单屏、不滚动；小屏自动减少，大屏不再显得空洞。

**版本**
- `versionCode=10604`、`versionName=1.6.4`。

### 2026-12-14 — v1.6.3：移除音频转录入口

**移除**
- 首页「音频转换（实验性）」入口、音频文件选择器与相关回调。
- Manifest 不再接收外部 `audio/*` 打开请求；音频自动转录 UI 入口正式下线。
- README 同步：音频转录不再作为产品功能，内部实验代码暂时保留。

**版本**
- `versionCode=10603`、`versionName=1.6.3`。

### 2026-12-14 — v1.6.2：首页单屏显示

**调整**
- 首页取消滚动，压缩为一屏：
  - 顶部留白 40 → 24dp，Logo 46 → 40dp；
  - Hero 卡片内边距 20 → 16dp，标题行高、说明文字压缩；
  - 三入口高度 64 → 58dp；
  - 音源下拉去掉常驻说明文字（说明保留在菜单项）；
  - 「最近的转换」只显示最新 1 条，其余进「全部」；
  - 底部“音频转换 / 版本信息”合并到同一行，并用弹性空白顶到底部。
- 增加 `navigationBarsPadding()`，避免被系统导航栏遮挡。

**版本**
- `versionCode=10602`、`versionName=1.6.2`。

### 2026-12-14 — v1.6.1：控件可点击性 + AI 曲名

**交互**
- `SurfaceCard` 区分状态：
  - 可点击卡片：Cyan 描边 + `Role.Button` 语义 + ripple；
  - 纯内容卡片：中性 Outline，不再和可点击卡片长得一样。
- 仓库卡片「展开 / 刷新」改成带背景的小按钮，触控区域更大。

**曲名**
- 识谱提示词新增：图上有标题/曲名时输出 `title=曲名`。
- 简谱清洗器保留 `title=` / 曲名 / 歌名 / 标题，不再当歌词丢弃。
- 解析器、乐谱预览支持 title 行。
- 识谱完成后若「曲名」输入框为空，自动填入模型识别出的标题。

**版本**
- `versionCode=10601`、`versionName=1.6.1`。

### 2026-12-14 — v1.6.0：UI 统一与体验优化

**设计系统**
- 新增 `Spacing / Radius / ContentMaxWidth` 设计 token；首页内容最大宽度 640dp，横屏/平板不再拉满。
- 首页 Hero 压缩，首屏更容易看到「最近转换」。
- 三入口保持统一背景/圆角/高度，文字 12sp。

**AI 识谱**
- 新增步骤条：上传 → 思考 → 生成简谱 → 校对。
- 已等待秒数、tokens、取消按钮保持；正文开始流式时步骤自动推进。

**试听**
- 波形支持点击/拖动跳转；A/B 分段控件与时间显示沿用。

**搜索 / 仓库**
- 仓库卡片显示缓存时间（刚刚更新 / N 分钟前 / N 小时前）。
- 加载失败提供「重试」；刷新时显示进度。
- 搜索结果按仓库分组、分页保持。

**导出**
- 文件名下方实时预览最终文件名。
- 保存成功后显示文件名，并可直接「分享这个文件」。

**动效**
- 页面切换加入轻量 slide + fade。

**版本**
- `versionCode=10600`、`versionName=1.6.0`。

### 2026-12-14 — v1.5.9：统一首页三入口样式

**调整**
- 「从乐谱创建 / 乐谱搜索 / AI 识谱」三个并列入口统一为：
  - 同一 `Surface2` 背景、同一边框/圆角/高度；
  - 图标统一 Cyan，文字统一 12sp；
  - 不再用“一主两副”的紫色/深色混排。

**版本**
- `versionCode=10509`、`versionName=1.5.9`。

### 2026-12-14 — v1.5.8：尊重网关隐藏推理，提高图片分辨率

**诊断（来自 Magpie usage 日志）**
- App 的成功识别请求实际需要约 **3 分 55 秒**：
  `first_reasoning_ms=1.7s`，但 `first_text_ms=228.9s`，输出约 30k tokens。
- 这些请求标记 `reasoning_hidden: true`：网关不把思考内容发给 App。
  之前 90 秒“无新输出”看门狗因此误杀正常请求，表现为“流式突然停止”。
- 同时 App 上传图片约 70KB，而 OpenCode 约 300KB，分辨率明显偏低。

**修复**
- 移除 90 秒无输出看门狗；保留：
  - 600 秒 socket 空闲超时；
  - 30 分钟总时长兜底；
  - 手动「取消」。
- 图片不再一律压到 1600px：
  - 长边 ≤2400 且 ≤3MB 的图片**原样上传**（与 OpenCode 贴图一致）；
  - 超大图缩到 2400；PNG 保持 PNG（避免减时线/八度点被 JPEG 糊掉）。
- 识谱阶段显示「已等待 Ns」；超过 30 秒提示“部分网关隐藏思考内容，正文会在完成后出现”。

**版本**
- `versionCode=10508`、`versionName=1.5.8`。

### 2026-12-14 — v1.5.7：Responses 流结束检测 + 卡住看门狗

**修复**
- 部分网关发完 `response.output_text.done` 后不再发 `response.completed` / `[DONE]`：
  之前 App 会继续等，表现为“流式突然停住”。现在收到 `output_text.done` 即返回正文。
- 增加流式看门狗：
  - 连续 90 秒没有新的思考/正文 → 自动停止并报错，显示最后事件类型；
  - socket 空闲超时 100 秒；
  - 保留手动「取消」。
- 事件类型写入 logcat（`PixelTuneAI`），便于定位网关卡在哪个事件。

**版本**
- `versionCode=10507`、`versionName=1.5.7`。

### 2026-12-14 — v1.5.6：支持 Responses API（自动回退）

**新增**
- 视觉模型支持两种协议：
  - **Chat Completions**：`/v1/chat/completions`；
  - **Responses**：`/v1/responses`。
- 设置页新增「接口协议」：自动 / Chat / Responses。
  - 自动：Magpie、OpenAI 优先 Responses；Ollama / LM Studio / localhost 走 Chat；
  - Responses 404/405/不支持时自动回退 Chat。
- Responses 流式解析：
  - `response.reasoning_summary_text.delta` → 跑马灯；
  - `response.output_text.delta` / `.done` → 正文；
  - `response.completed` → 结束与 usage/tokens；
  - 非流式 JSON 也能解析 `output[]` 与 `usage`。
- 已用 Magpie `/v1/responses` + 图片实测：19 秒返回正文与结束事件。

**版本**
- `versionCode=10506`、`versionName=1.5.6`。

### 2026-12-14 — v1.5.5：去掉识谱 5 分钟硬上限，修复流结束阻塞

**修复**
- 取消单次识别 5 分钟硬上限（改为 30 分钟兜底）；空闲读超时 120s → 600s，
  与直接在 OpenCode 里贴图一致，长谱面不再被过早终止。
- 部分网关在 `finish_reason` 之后不再发送 `data: [DONE]`、也不关闭连接：
  之前会继续 `readLine()` 阻塞到超时，内容已生成却被判失败。
  现在收到 `finish_reason` 后立即结束并返回正文。
- 保留「取消」按钮与主动断开 socket，卡住时仍可立刻停止。

**版本**
- `versionCode=10505`、`versionName=1.5.5`。

### 2026-12-14 — v1.5.4：首页三个入口并列

**调整**
- 「从乐谱创建」「乐谱搜索」「AI 识谱」改为同一行三个等宽按钮，
  图标在上、文字在下，不再是一主两副的布局。

**版本**
- `versionCode=10504`、`versionName=1.5.4`。

### 2026-12-14 — v1.5.3：识谱卡住问题修复

**修复**
- 识谱/修正不再可能无限“转圈”：
  - 流式读取空闲超时从 10 分钟改为 **120 秒**，无数据即失败并提示；
  - 单次识别最长 8 分钟，超时停止；
  - 超时不再自动重试（以前会再等一整个超时周期）。
- AI 识谱卡片新增「取消」：立即取消协程并断开 socket，释放保活服务。
- 取消/超时后不会再把错误写进校对编辑器。

**版本**
- `versionCode=10503`、`versionName=1.5.3`。

### 2026-12-14 — v1.5.2：搜索结果按仓库分组

**修复**
- 搜索页布局顺序错误：之前「找到 N 条结果」出现在仓库卡片上方，像结果里混进了仓库。
  现在顺序为：搜索框 → 已添加仓库 → 搜索结果。
- 搜索结果按来源仓库分组显示（`📦 GitHub · owner/repo` / `Mutopia Project`），
  每条谱子明确属于哪个仓库；结果卡片不再重复显示来源。
- 仓库卡片标题允许两行，避免 `owner/repo` 被过早截断。

**版本**
- `versionCode=10502`、`versionName=1.5.2`。

### 2026-12-14 — v1.5.1：分页、仓库缓存、命名修正、许可

**乐谱搜索 / 仓库**
- 搜索结果分页：每次 20 条，「加载更多」继续；仓库索引最多返回 200 条。
- 仓库目录分页：每个目录先显示 60 个 MIDI，「加载更多」继续，不再只显示前 100 个。
- 仓库索引持久化到 `files/repo_index/`，默认缓存 7 天：
  - 每周第一次打开自动更新；
  - 卡片右上角「刷新」可手动强制更新；
  - 刷新失败时回退旧缓存，目录不会消失。

**命名修复**
- 搜索结果直接转换时优先使用搜索标题，不再被 MIDI 内部乐器名（如「钢琴」）覆盖。
- 文件选择导入仍优先使用乐谱内部标题。

**界面**
- 修复全局仍显示 NES 的问题：
  - 进度页阶段名改为当前风格（如「MSX 合成」）；
  - 试听/导出页风格徽章加载前不再显示 NES；
  - 首页介绍文案不再写死 NES。

**项目信息**
- 新增 MIT `LICENSE`（作者 ixin）；README 增加许可与隐私说明（代码 MIT、依赖许可、PD/CC0 内容、AI 联网说明）。

**版本**
- `versionCode=10501`、`versionName=1.5.1`。

### 2026-12-14 — v1.5.0：四种新音源 + 中文文件命名

**新增音源风格**
- `MSX`（AY-3-8910）：三方波 + 噪声，明亮紧凑。
- `C64 SID`：脉冲/锯齿/三角 + 柔性滤波近似，厚实低音。
- `PICO-8`：四通道脉冲/三角/噪声，短促明亮。
- `PC-98 FM`：三路 2-op FM + 噪声，新增 FM 振荡器与金属感包络。
- 首页音源选择改为**下拉列表**，八种风格统一展示；配置页自动列出新风格。

**命名与中文**
- 新增统一 `FileNames`：保留中文、只替换非法字符、限制长度、空白兜底。
- 标题优先级：乐谱内部标题（MIDI meta / MusicXML work-title / 简谱 `title=`）→ 文件名 → 未命名。
- 搜索导入不再忽略 `displayName`，中文曲名会写入记录。
- AI 识谱页新增「曲名」输入框，用于记录与导出文件名。
- 导出名格式：`<曲名>_<风格>_8bit.wav`（如 `茉莉花_NES_8bit.wav`）。
- 系统分享前复制为友好文件名，不再分享 `pixeltune_<id>.wav`。

**测试**
- 引擎：八种风格两两输出不同；新增 FM 通道测试。
- App：`FileNamesTest` 覆盖中文、非法字符、长度、扩展名。

**版本**
- `versionCode=10500`、`versionName=1.5.0`。

### 2026-12-14 — v1.4.9：仓库目录浏览 + Gitee 分享链接

**新增**
- 乐谱搜索页顶部直接显示「已添加的仓库」，点开即可浏览目录：
  - 面包屑 + 上一级，文件夹显示内含 MIDI 数量；
  - 文件显示标题/作曲家，点击直接进入试听预览；
  - 目录数据按仓库缓存 1 小时。
- 新增 Gitee 预设仓库 `Rsslosc/simple-staff`（82 个 MIDI）。

**修复**
- Gitee 分享链接 `.../tree/master?svcp_stk=...` 以前会解析错分支/仓库名：
  - 现在会先去掉 `?query` / `#fragment`，识别 `/tree/<branch>`；
  - 也支持 `owner/repo@branch`。

**测试**
- `RepoScoreLibraryClientTest` 增加分享链接解析、目录树构建用例。

**版本**
- `versionCode=10409`、`versionName=1.4.9`。

### 2026-12-14 — v1.4.8：自定义乐谱库改为 GitHub / Gitee 仓库

**调整**
- 「Gitee 乐谱库」设置改为「GitHub / Gitee 乐谱库」：
  - 只需每行填一个仓库（`owner/repo`、仓库 URL，或 `repo@branch`），
    不再要求 catalog.json / midi 基址 / 两个 raw 地址。
  - 自动扫描仓库内 `.mid/.midi`，有 `catalog.json` 时读取标题、作曲家、许可证；
    许可证非 PD/CC0 的条目会被跳过。
  - 下载优先走 CDN/raw（GitHub 用 jsDelivr，Gitee 用 raw）；GitHub 失败时回退
    `api.github.com/contents`（base64），避免 CDN 被墙时完全不可用。
- 内置三个可直接使用的仓库：
  - `Defiance99/midi-catalog`（Mutopia 镜像，1873 个 MIDI，带 catalog）
  - `tactilegalactic/public-domain-midi`（1014 个 PD MIDI）
  - `sudara/bach`（135 个 Bach MIDI）
- 默认启用该来源；失败会显示警告并回退 Mutopia。

**新增测试**
- `RepoScoreLibraryClientTest`：仓库解析、URL/分支、两种 catalog 格式、标题清洗。

**版本**
- `versionCode=10408`、`versionName=1.4.8`。

### 2026-12-14 — v1.4.7：推理档位、tokens 计数、API 预设、体验修正

**调整**
- 默认推理强度改为 `low`，设置页标注「不建议选高推理强度」（高档会让识谱耗时过长、挤占输出预算）。
- 「模型思考」计数从字符数改为 **tokens**：流式阶段用估算，收到 `usage` 后显示准确思考 tokens。
  - 请求加入 `stream_options.include_usage`；不支持该参数的服务会自动去掉重试。
- 作者名统一为 **ixin**；首页底部显示 `PixelTune v<versionName> · 作者 ixin`。
- 删除首页「全程本地处理，音频不会离开你的手机」文案（识谱是可选联网功能，原表述不准确）。

**新增**
- 视觉模型设置页增加快速预设：Magpie、**DeepSeek 官方 API**、OpenAI。
  - DeepSeek 预设：`https://api.deepseek.com/v1/chat/completions`，模型 `deepseek-chat`；
    是否支持图片取决于官方模型，可用「拉取模型清单」确认。

**修复**
- 从搜索预览点「用这个乐谱」后，导入页会短暂闪「选择一份乐谱」：新增 `scoreLoading` 加载态。
- 不支持 `reasoning` / `stream_options` / `stream` 的 OpenAI 兼容服务：自动逐项去掉可选参数重试。

**版本**
- `versionCode=10407`、`versionName=1.4.7`。

### 2026-12-14 — v1.4.6：风格可选、搜索预览、版本与作者

**修复**
- 首页四种音源风格不可点击：`StylePill` 缺少 `clickable`，现已接上 `vm.setStyle`，
  选择后会持久化并用于后续转换。

**新增**
- 首页底部显示 `PixelTune v<versionName> · 作者 ixin`。
- 乐谱搜索改为「先预览、再使用」：
  - 点击结果先下载 MIDI 并解析，显示 BPM / 轨数 / 音符数；
  - 渲染前约 12 秒的钢琴参考音轨，可直接试听确认曲目；
  - 确认后点「用这个乐谱」进入导入流程，复用已下载文件，不重复下载。

**版本**
- `versionCode=10406`、`versionName=1.4.6`。

### 2026-12-14 — v1.4.5：思考字数、乐谱预览、四种音源、息屏保活

**修复**
- 思考字数到 2000 后不再增长：显示改用独立的总字数计数，跑马灯只保留尾部文本。
- 识谱/修正期间息屏导致连接中断：新增前台保活服务 `AiKeepAliveService`
  （`dataSync` + 部分唤醒锁 + Wi-Fi 锁），识谱结束自动停止；息屏解锁后请求继续。

**新增**
- 「乐谱预览」：把简谱文本按小节排版——八度点、减时线、附点、延长线、小节线、
  和弦组都按谱面绘制，FlowRow 按小节换行；文本编辑器仍可改。
- 四种音源真正拉开差异：
  - NES Classic：2A03 非线性混音、双脉冲 + 三角波。
  - Game Boy：4-bit 波表贝斯、线性混音、较暗低通、GB 鼓组。
  - Arcade：三脉冲（pulse3 高八度装饰层）、明亮混音、脉冲失谐、更硬鼓。
  - Retro Synth：锯齿波贝斯、温暖低通、长释放、失谐合唱。
- 新增 `SynthProfile`（混音模式/波表/低通/增益/失谐），由 `ChipStyle` 映射。

**测试**
- 引擎：四种风格两两输出不同；GB/Retro 使用 `wave` 贝斯，Arcade 使用 `pulse3`。
- App：`JianpuNotationTest` 覆盖调号/小节、八度/减时/附点/变音、粘连延音、和弦组。

**版本**
- `versionCode=10405`、`versionName=1.4.5`。

### 2026-12-13 — v1.4.4：流式思考跑马灯、无限输出、按意见修正

**新增**
- 识谱改为 **SSE 流式**：模型 `reasoning_content` 实时回传，AI 识谱页用跑马灯展示“模型思考（实时）”；
  正文流完后再写入校对编辑器。
- 「结果不对？直接告诉模型怎么改」：填一句修改意见 → 重新带图片 + 当前简谱 + 意见请求修正，
  结果写回编辑器，仍可继续人工校对。
- 空正文时错误提示附带模型最后的思考片段，便于判断是读错还是没输出。

**调整**
- 默认 **不再发送 `max_tokens`**（0 = 不限制，由服务端决定），与直接聊天一致；设置页仍可手填。
- 推理强度默认留空（不干预）。
- 读超时 10 分钟；网络中断 / 推理溢出自动重试一次。

**验证**
- 网关 SSE 握手：`delta.reasoning_content` 与 `delta.content` 均按预期逐块返回（curl 实测）。
- `AiScoreClientTest`：payload 不再带 max_tokens、默认不限、模型清单解析等，全部通过（引擎 29 + App 26）。

**版本**
- `versionCode=10404`、`versionName=1.4.4`。

### 2026-12-13 — v1.4.3：视觉模型设置页（拉取模型清单）+ 识谱超时/空回复修正

**新增**
- 独立的「视觉模型设置」页（AI 识谱右上角齿轮进入）：
  - 填地址 / 密钥后「拉取模型清单」，直接读取服务端 `/v1/models`；
  - 展示每个模型是否支持图片、是否推理、可选推理档位，点选即切换；
  - 推理强度（默认 / 最少 / 低 / 高）与「最大输出 tokens」可调。
- `AiScoreClient.listModels` / `parseModels`；兼容 OpenAI `data[]` 与 Ollama `models[]`。

**修复**
- 识谱超时 / “empty reply”：原因是 `max_tokens=12000` 被 DeepSeek V4.1 Flash 的思考 token 吃光，
  且客户端 150s 读超时先到。现在与直接对话一致：
  - 整张图一次请求（不切段），图片长边只压到 1600px；
  - 默认 `max_tokens=64000`，默认**不指定** reasoning（不再强行 minimal）；
  - 读超时 600s；推理溢出或网络中断自动重试一次（预算最高 200000）。
- 模型清单页可显式选择 `opencode-go/deepseek-v4.1-flash` 等直连 ID，绕开 `group/auto` 路由。

**测试**
- `AiScoreClientTest` 新增模型清单解析、URL 推导、reasoning 参数用例；
  单测全绿（引擎 29 + App 25，共 54）。
- 真机：模型清单拉取 123 个、图片筛选 94 个；单行简谱端到端识别成功。

**版本**
- `versionCode=10403`、`versionName=1.4.3`。

### 2026-12-13 — v1.4.2：推理模型识谱空回复修复

**修复**
- 图片识谱在推理模型（如 DeepSeek V4）上报 “an empty reply / WorkBuddy”：
  `max_tokens` 固定 4000，全部被思考 token 吃掉，`content` 为空。现在：
  - 默认输出预算 4000 → **12000**，可在「视觉模型设置」里调整（512–64000）。
  - 正文为空且被长度截断、或只返回 `reasoning_content` 时，**自动加倍预算（≥16000）重试一次**。
  - 网关在 HTTP 200 响应里返回的 `error`、截断、空正文都转成中文可操作提示，不再原样显示英文报错。
  - 读超时 90s → 150s（推理模型首字节慢）。
- 局域网 HTTP 视觉模型需要明文流量：`AndroidManifest` 补 `usesCleartextTraffic="true"`
  （否则 Android 9+ 会直接拒绝 Magpie / Ollama / LM Studio 的 `http://` 请求）。

**测试**
- `AiScoreClientTest` 新增 5 项：推理空回复形状、正常正文解析、HTTP 200 内 `error`、payload 字段、默认预算下限。
- 真实 Magpie 网关端到端：2 行简谱图片在 `max_tokens=12000` 下 26s 返回
  `key=C ...`（reasoning 2070 / 总 2119 tokens，`finish_reason=stop`）。
- `./tools/gradle.sh test`：49 个单测全绿（引擎 29 + App 20）；
  `assembleDebug` / `assembleRelease` 成功；产物 `dist/PixelTune-1.4.2-{debug,release}.apk`。

**版本**
- `versionCode=10402`、`versionName=1.4.2`。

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
