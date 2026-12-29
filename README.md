# DualSeek

DualSeek 是一款 Android AI 聊天客户端，支持文字聊天、可打断的语音通话和角色扮演。你可以自己选择对话模型、语音识别和语音合成服务。

**开始前**请准备一台 Android 8.0 或更高版本的设备，以及对话服务商的 API Key。只想用文字聊天时，可以跳过语音配置。服务商可能按用量收费。

[首次配置](#首次配置) · [构建与运行](#构建与运行) · [反馈问题或建议](https://github.com/fgboom/DualSeek/issues/new/choose)

## 功能

- **文字聊天**支持流式回复和 Markdown 渲染，可复制、编辑和批量删除消息。
- **语音通话**通过语音识别、对话模型和语音合成完成。开口说话或点击打断按钮，都能停止当前播报。
- **服务商管理**支持添加兼容 OpenAI Chat Completions 或 Responses 格式的服务商，可按服务商配置代理、获取模型列表或手动添加模型 ID。Fish Audio 和 ElevenLabs 支持获取音色列表。
- **预设与角色卡**支持一键复制 JSON 模板，再粘贴 AI 生成的 JSON 导入。预设提示词可独立启用、排序并放在对话历史前后。角色卡包含名称、设定和开场白，发出第一条消息后角色会绑定到当前对话。

- **世界书与剧情总结**可以为角色补充背景设定。长对话可按会话开启自动总结，也可以手动编辑摘要并保留原始消息。

## 数据与隐私

对话记录保存在设备上的 SQLite 数据库中。API Key 使用 Android Keystore 提供的密钥加密保存。

生成回复时，应用会将相关消息和提示词发送给你配置的模型服务。语音识别会向识别服务发送音频，语音合成会向合成服务发送待朗读的文字。请使用可信的 HTTPS 接口，并查看相应服务商的数据保留政策。

## 首次配置

1. 从聊天页打开左侧栏，进入「设置 → 服务商」。
2. 选择内置服务商，或添加兼容服务商并填写 Base URL、接口格式和所需的 API Key。保存后获取模型，勾选要使用的模型，也可以手动添加模型 ID。
3. 回到「设置 → 对话模型」，选中一个已添加的模型，就可以开始文字聊天。
4. 使用语音通话时，再在「语音合成」中选择模型和音色，在「语音识别」中选择模型。首次进入通话需允许麦克风权限。

| 用途 | 内置服务商 |
| --- | --- |
| 对话 | DeepSeek |
| 语音合成 | 火山引擎 · Agent Plan 语音合成、Fish Audio、ElevenLabs |
| 语音识别 | 豆包 · 录音识别极速版 |

## 构建与运行

项目使用 Kotlin 和 Jetpack Compose，最低支持 Android 8.0（API 26）。构建需要 Android SDK Platform API 37，Gradle 守护进程使用 JDK 25。

用 Android Studio 打开项目根目录，等待 Gradle 同步后运行 `app`。也可以在已配置 Android SDK 的命令行环境中构建调试版。

```bash
git clone https://github.com/fgboom/DualSeek.git
cd DualSeek
./gradlew :app:assembleDebug
```

Windows 下使用 `gradlew.bat :app:assembleDebug`。调试 APK 生成在 `app/build/outputs/apk/debug/app-debug.apk`。

## 反馈与贡献

欢迎通过 [GitHub Issues](https://github.com/fgboom/DualSeek/issues/new/choose) 报告问题或提出建议。反馈内容公开可见，请先移除 API Key、私人对话和截图中的个人信息。

提交代码前，请说明改动解决的问题和验证步骤。界面改动可附上使用示例数据的截图。

## 第三方组件

- 语音活动检测使用 Silero VAD 和 ONNX Runtime。 [Silero VAD 许可](app/src/main/assets/vad/LICENSE)
- Markdown 渲染使用 commonmark-java。 [CommonMark 许可](app/src/main/assets/licenses/commonmark.txt)

## 许可证

DualSeek 的原创代码采用 [MIT 许可证](LICENSE)。你可以使用、修改、分发和商用，包括发布闭源改版。分发项目副本或实质性部分时，请保留版权和许可声明。第三方组件遵循各自的许可证。
