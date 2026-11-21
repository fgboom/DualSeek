# DualSeek

DualSeek 是一款使用 Kotlin 和 Jetpack Compose 构建的 Android AI 聊天客户端。应用直连你配置的模型和语音服务，支持文字聊天和可打断的语音通话。

## 功能

- **文字聊天**支持流式回复和 Markdown 渲染，可搜索本地会话，也可复制、编辑和批量删除消息。
- **语音通话**通过语音识别、对话模型和语音合成完成。开口说话或点击打断按钮，都能停止当前播报。
- **服务商管理**支持添加兼容 OpenAI Chat Completions 或 Responses 格式的服务商，可按服务商配置代理、获取模型列表或手动添加模型 ID。Fish Audio 和 ElevenLabs 支持获取音色列表。
- **预设与角色卡**支持一键复制 JSON 模板，再粘贴 AI 生成的 JSON 导入。预设提示词可独立启用、排序并放在对话历史前后。角色卡包含名称、设定和开场白，发出第一条消息后角色会绑定到当前对话。

对话记录保存在设备上的 SQLite 数据库中。API Key 使用 Android Keystore 提供的密钥加密保存。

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

应用支持 Android 8.0（API 26）及以上版本。构建需要 Android SDK Platform API 37，Gradle 守护进程使用 JDK 25。

用 Android Studio 打开项目根目录，等待 Gradle 同步后运行 `app`。也可以在已配置 Android SDK 的命令行环境中构建调试版。

```bash
git clone https://github.com/fgboom/DualSeek.git
cd DualSeek
./gradlew :app:assembleDebug
```

Windows 下使用 `gradlew.bat :app:assembleDebug`。调试 APK 生成在 `app/build/outputs/apk/debug/app-debug.apk`。

## 第三方组件

- 语音活动检测使用 Silero VAD 和 ONNX Runtime。 [Silero VAD 许可](app/src/main/assets/vad/LICENSE)
- Markdown 渲染使用 commonmark-java。 [CommonMark 许可](app/src/main/assets/licenses/commonmark.txt)
