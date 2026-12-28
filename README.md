# StoryBox

完全离线的儿童本地音频故事播放器（Android）。音频只从手机本地文件夹读取，**无网络权限、无广告、无数据上报**，适合在孩子自己的设备上放心使用。

An offline, child-friendly local audio story player for Android. It reads audio from local folders only — **no `INTERNET` permission, no ads, no analytics**.

| | |
| --- | --- |
| 语言 / Language | Kotlin |
| UI | Jetpack Compose (Material 3, light) |
| 架构 / Architecture | `ui` → `domain` → `data` / `playback`（Clean 分层，Room + SAF + Media3） |
| 最低系统 / Min SDK | Android 8.0 (API 26) |
| 编译目标 / Target SDK | 37 |

## 功能特性 / Features

- 本地音频导入：通过 SAF 选择文件夹，支持 MP3 / M4A / AAC / WAV / OGG，只存 URI 引用、不复制音频（Import audio from local folders via SAF; stores URI references only, never copies files）
- 专辑与单集管理：新建/编辑/删除专辑，单集重命名、排序、移入移出（Album & track management: create/edit/delete albums, rename/reorder/assign tracks）
- 后台 & 锁屏播放：Media3 `MediaSessionService`，通知栏与锁屏媒体控制（Background & lock-screen playback via Media3 MediaSessionService）
- 续播与进度：专辑/单集进度持久化，支持“继续收听”“再听一遍”（Resume & progress tracking per album/track）
- 播放倍速（全局）与定时关闭（15/30/45/60 分钟 / 本集播完后关闭）（Global playback speed & sleep timer）
- 家长锁：算术题验证，连续 3 次错误进入 30s 冷却（Parent lock with an arithmetic challenge and 30s cooldown）
- 安全删除：默认仅删条目，删除源文件需显式勾选并二次确认（Safe deletion: removes DB entries by default; deleting source files requires explicit opt-in + confirmation）

## 构建 / Build

环境要求：Windows PowerShell，JDK 17+（本项目使用随 Android Studio 附带的 JBR，即 JDK 25）。

先设置 `JAVA_HOME`，再构建：

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'

# 调试版 APK
.\gradlew.bat assembleDebug

# 单元测试
.\gradlew.bat testDebugUnitTest

# Lint
.\gradlew.bat lintDebug
```

- 构建使用 Gradle 9.6、AGP 9.5.3、Kotlin 2.2.10（AGP 9 内置）、KSP 2.3.16。
- 依赖统一在 `gradle/libs.versions.toml` 管理。
- 发布版 APK 见 `bin/StoryBox-1.0.apk`（若需重新签名，请自备 `keystore.properties` 与密钥库，勿提交到仓库）。

## 文档 / Documentation

| 文档 | 说明 |
| --- | --- |
| `doc/StoryBoxPRD.md` | 产品需求（中文） |
| `doc/StoryBox详细设计.md` | 技术设计：分层、DB schema、播放、测试（§19 记录实现偏差） |
| `doc/StoryBox实施方案.md` | 实施计划 |
| `doc/StoryBox使用说明.md` | 用户使用说明 |

## 安装 / Install

直接安装 `bin/StoryBox-1.0.apk`，或自行构建后安装：

```powershell
adb install bin/StoryBox-1.0.apk
```

## License

MIT