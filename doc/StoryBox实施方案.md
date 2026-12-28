# StoryBox 实施方案

| 项目 | 内容 |
| --- | --- |
| 文档版本 | V1.0 |
| 编写日期 | 2026-12-28 |
| 上游文档 | 《StoryBox PRD V1.2》《StoryBox 详细设计 V1.1》 |
| 适用代码基线 | 当前仓库（仅 Compose 模板） |

> 本方案基于已修订的 PRD V1.2 / SDD V1.1，按“每阶段可独立编译、测试、验收”的方式拆分。

---

## 1. 依赖版本（已核对 Maven 元数据，截至 2026-12-28）

### 1.1 已锁定工具链（保持不动）

| 项 | 版本 |
| --- | --- |
| Gradle Wrapper | 9.6.0 |
| Android Gradle Plugin | 9.5.3 |
| Kotlin | 2.2.10（AGP 9 内置，只应用 `kotlin-compose`） |
| Compose BOM | 2026.02.01 |
| compileSdk / targetSdk | 37 |
| minSdk | 26 |
| Java 源码/目标 | 11 |
| daemon JDK | 25（`gradle/gradle-daemon-jvm.properties`） |

### 1.2 需要升级的现有依赖

| 依赖 | 当前 | 调整为 | 原因 |
| --- | --- | --- | --- |
| `androidx.core:core-ktx` | 1.10.1 | **1.20.0** | SDK 37 / 新 API |
| `androidx.lifecycle:lifecycle-runtime-ktx` | 2.6.1 | **2.11.1** | 与 Compose/ViewModel 版本族一致 |
| `androidx.activity:activity-compose` | 1.8.0 | **1.13.1** | 新 Compose BOM 兼容 |
| `androidx.test.ext:junit` | 1.1.5 | **1.3.0** | 测试库 |
| `androidx.test.espresso:espresso-core` | 3.5.1 | **3.7.0** | 测试库 |
| JUnit | 4.13.2 | 保持 | — |

### 1.3 新增依赖（均取稳定版）

| 依赖 | 版本 | 用途 |
| --- | --- | --- |
| KSP 插件 `com.google.devtools.ksp` | **2.3.16** | 实际接入结论：`2.2.10-2.0.2` 与 AGP 9.5.3 内置 Kotlin 2.2.10 不兼容，已改用独立版本线最新稳定 `2.3.16` |
| `androidx.room:room-runtime` / `room-ktx` / `room-compiler`(ksp) / `room-testing` | **2.8.5** | 本地数据库、schema 导出、迁移/DAO 测试 |
| `androidx.media3:media3-exoplayer` / `media3-session` / `media3-common` | **1.11.2** | 播放内核、后台播放、MediaSession（1.12.0 仍是 rc） |
| `androidx.navigation:navigation-compose` | **2.10.2** | 页面路由 |
| `androidx.lifecycle:lifecycle-viewmodel-compose` / `lifecycle-runtime-compose` | **2.11.1** | ViewModel、`collectAsStateWithLifecycle` |
| `io.coil-kt:coil-compose` | **2.7.0** | 本地封面加载（SDD 指定坐标；无网络模块） |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` / `kotlinx-coroutines-test` | **1.11.0** | 异步与协程单测（1.12.0 仍是 rc） |
| `org.robolectric:robolectric` | **4.18.1** | JVM 上跑 Room/Android 相关单测（4.19 仍是 beta） |
| `androidx.documentfile:documentfile` | **1.1.0** | SAF `DocumentFile` 扫描与删除 |
| `androidx.compose.material:material-icons-core` | 随 Compose BOM | 基础图标；暂停/上一集/下一集为自绘 `ImageVector` |

### 1.4 `gradle/libs.versions.toml` 计划变更

```toml
[versions]
agp = "9.5.3"
kotlin = "2.2.10"
composeBom = "2026.02.01"
coreKtx = "1.20.0"
lifecycle = "2.11.1"
activityCompose = "1.13.1"
junit = "4.13.2"
junitVersion = "1.3.0"
espressoCore = "3.7.0"
ksp = "2.3.16"
room = "2.8.5"
media3 = "1.11.2"
navigation = "2.10.2"
coil = "2.7.0"
coroutines = "1.11.0"
robolectric = "4.18.1"

[plugins]
android-application = { id = "com.android.application", version.ref = "agp" }
kotlin-compose = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
ksp = { id = "com.google.devtools.ksp", version.ref = "ksp" }
```

`app/build.gradle.kts` 增加 `alias(libs.plugins.ksp)`、`ksp { arg("room.schemaLocation", "$projectDir/schemas") }`、`testOptions { unitTests.isIncludeAndroidResources = true }` 及对应依赖块；**不加** `kotlin.android`、`composeOptions`、`jvmToolchain`。

> 实施记录（2026-12-28）：实际落地时 KSP 版本调整为 `2.3.16`（见 §1.3），Manifest 还通过 `tools:node="remove"` 移除了 Media3 合并带入的 `ACCESS_NETWORK_STATE`；实现偏差汇总见 SDD §19。阶段 0–6 已完成，Phase 7（真机打磨/签名/发布）待做。

---

## 2. 阶段拆分

### Phase 0：构建基线、依赖接入与骨架（约 0.5–1 天）

**目标**：依赖可解析、KSP/Room 可生成代码、Manifest 符合离线与后台播放要求。

**修改/新增文件**

- `gradle/libs.versions.toml`（修改）
- `app/build.gradle.kts`（修改）
- `app/src/main/AndroidManifest.xml`（修改：`StoryBoxApp`、`allowBackup=false`、`fullBackupContent=false`、`MainActivity` `singleTask` / `configChanges`；`PlaybackService` 声明留到 Phase 3，避免引用不存在类）
- `app/src/main/keepRules/rules.keep`（补 Room / Media3 keep 规则）
- `app/src/main/res/values/strings.xml`（先补 app 名与基础文案，后续每阶段继续补）
- `app/src/main/java/com/storybox/StoryBoxApp.kt`（新建，AppContainer 占位）
- `app/src/main/java/com/storybox/MainActivity.kt`（重写为最小入口）
- `app/src/main/java/com/storybox/ui/theme/Theme.kt`（后续 Phase 4 再改浅色主题，Phase 0 保持可编译）

**验证**

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:dependencies --configuration debugCompileClasspath
```

通过标准：构建成功；依赖树无 ads/analytics；KSP 与 Kotlin/AGP 无兼容报错；`INTERNET` 不在 Manifest。

---

### Phase 1：Core + 数据层 + 领域接口（约 1–2 天）

**目标**：四表数据库、DAO、Repository、Usecase 与依赖装配完成，schema 导出成功，核心计算可单测。

**新增文件**

- `core/result/AppResult.kt`、`core/time/TimeSource.kt`、`core/log/AppLog.kt`、`core/permission/PermissionChecker.kt`
- `domain/model/{Album,Track,PlayRecord,AlbumProgress}.kt`
- `domain/repository/{AlbumRepository,TrackRepository,PlayRecordRepository,SettingRepository,PlaybackRepository}.kt`
- `domain/usecase/{BuildAlbumProgressUseCase,ContinueAlbumUseCase,SaveProgressUseCase,RemoveTrackUseCase,DeleteAlbumUseCase,ImportFolderUseCase}.kt`
- `data/db/entity/{AlbumEntity,TrackEntity,PlayRecordEntity,AppSettingEntity}.kt`
- `data/db/dao/{AlbumDao,TrackDao,PlayRecordDao,AppSettingDao}.kt`
- `data/db/{StoryBoxDatabase,Converters}.kt`
- `data/model/AlbumContinueInfo.kt`
- `data/repository/{AlbumRepositoryImpl,TrackRepositoryImpl,PlayRecordRepositoryImpl,SettingRepositoryImpl}.kt`
- `StoryBoxApp.kt` 内的 `AppContainer` 完整装配（DB、Repository、UseCase，`initIfAbsent` 默认设置行）

**关键实现约束**

- `album` 含 `name/cover_uri/description/age_range/tags/created_at/updated_at`；`tags` 由 `Converters` 存取。
- `track.album_id` 可空，FK `ON DELETE SET NULL`；实现 `observeUnassigned()`、`assignToAlbum()`。
- `app_setting` 无答案哈希字段，含 `playback_speed/default_sleep_timer/parent_lock_enabled/sleep_timer_deadline/updated_at`。
- `AlbumProgressRow` 含 `unknownDurationCount`；`computePercent` 仅在全部单集时长已知时按时长口径。
- DB 禁止 `fallbackToDestructiveMigration`；导出 `app/schemas/.../1.json`。

**测试文件**

- `app/src/test/java/com/storybox/domain/ComputePercentTest.kt`
- `app/src/test/java/com/storybox/domain/NaturalOrderTest.kt`
- `app/src/test/java/com/storybox/data/DuplicateResolverTest.kt`（Phase 2 前置可先建逻辑）
- `app/src/test/java/com/storybox/data/StoryBoxDatabaseTest.kt`（Robolectric + 内存/临时 Room）
- `app/src/test/java/com/storybox/domain/DeleteAlbumUseCaseTest.kt`（未归类 / 级联删除两种分支）
- `app/src/test/java/com/storybox/domain/AlbumProgressTest.kt`

**验证**

```powershell
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:assembleDebug
Test-Path app\schemas\com.storybox.data.db.StoryBoxDatabase\1.json
```

通过标准：单测全绿；schema 文件生成；重建数据库后默认设置行存在。

---

### Phase 2：导入模块与家长锁逻辑（约 2–3 天）

**目标**：SAF 选择目录 → 持久权限 → 扫描 → 元数据探测 → 去重 → 每 20 条事务入库；家长锁算术题逻辑独立可测。

**新增/修改文件**

- `data/file/SafPermissionStore.kt`、`data/file/CoverStore.kt`
- `data/importer/{SafImporter,AudioScanner,MediaMetadataProbe,DuplicateResolver}.kt`
- `domain/usecase/ImportFolderUseCase.kt`（串联入库事务）
- `ui/parentlock/ParentLockViewModel.kt`（或先抽 `domain/parentlock/ParentLockGate.kt`；随机 a+b，10..49，3 次错误 30s 冷却，默认开启）
- `app/src/test/java/com/storybox/ui/parentlock/ParentLockTest.kt`
- `app/src/test/java/com/storybox/data/AudioScannerTest.kt`（可测自然排序、格式过滤、深度上限）

**关键实现约束**

- 格式过滤：`mp3/m4a/aac/wav/ogg`；递归最大深度 8；扫描可取消、每批让出主线程；并发探测 `Semaphore(2)`；失败文件仍入库且 `duration_ms=null`。
- 去重：同 URI 静默跳过；同名同大小默认跳过但可显式“仍然导入”。
- 内嵌封面落盘 `files/covers/album_{id}.jpg`。

**验证**

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

通过标准：扫描/去重/顺序/家长锁测试通过；导入 20 条中断后已入库批次保留（逻辑测试）。

---

### Phase 3：播放内核与 Service（约 3–4 天）

**目标**：唯一 ExoPlayer 运行在 `PlaybackService`，UI 通过 `PlaybackConnection` 的 `StateFlow` 观察；后台/锁屏、进度保存、音频焦点、定时关闭、全局倍速全部接通。

**新增/修改文件**

- `playback/PlaybackUiState.kt`
- `playback/QueueBuilder.kt`
- `playback/PlaybackModule.kt`（唯一 `ExoPlayer.Builder`）
- `playback/StoryAudioFocusManager.kt`
- `playback/SleepTimerController.kt`
- `playback/SettingsObserver.kt`
- `playback/ProgressSaver.kt`
- `playback/PlaybackConnection.kt`（实现 `PlaybackRepository`）
- `playback/PlaybackService.kt`
- `AndroidManifest.xml`（加 `PlaybackService`、`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_MEDIA_PLAYBACK`、`POST_NOTIFICATIONS` 权限与 service 声明）
- `StoryBoxApp.kt`（AppContainer 暴露 PlaybackConnection）

**关键实现约束**

- `handleAudioFocus=false`，`setHandleAudioBecomingNoisy(true)`；焦点 `GAIN` 不自动 play。
- 队列只含一个专辑；`mediaId = track.id`；切专辑按 stop→set→prepare→seek→play。
- `ProgressSaver`：切集前先存旧集；5s 采样；位置变化 ≥1s 或完成状态变化才写；95% 判定完成后 `position=0, isCompleted=true, updated_at=now`。
- 定时关闭含 15/30/45/60/TRACK_END；持久化 `sleep_timer_deadline`，进程恢复后计算剩余。
- Service `onTaskRemoved`：播放中继续，暂停则停止；`onDestroy` 先 `saveNow` 再释放。

**测试文件**

- `app/src/test/java/com/storybox/playback/ProgressSaverTest.kt`（5s 节流、去重、95% 完成、切集先存旧）
- `app/src/test/java/com/storybox/playback/SleepTimerControllerTest.kt`（到期、取消、TRACK_END、恢复剩余时间）
- 可选 `app/src/test/java/com/storybox/playback/QueueBuilderTest.kt`

**验证**

```powershell
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:assembleDebug
Select-String -Path app\src\main\java\com\storybox\**\*.kt -Pattern 'ExoPlayer.Builder'   # 应只在 PlaybackModule
```

通过标准：单测绿；仅 `PlaybackModule` 出现 `ExoPlayer.Builder`；Manifest 无 INTERNET。

---

### Phase 4：UI 框架与核心只读页面（约 2–3 天）

**目标**：浅色主题、导航、MiniPlayerBar、Home / AlbumDetail / Player / Settings 页面可运行并可操作播放。

**新增/修改文件**

- `ui/theme/{Color,Theme,Type}.kt`（浅色 Material 3；字号/触控约束）
- `ui/navigation/StoryBoxNavHost.kt`
- `ui/AppViewModelFactory.kt`（手写 Factory，从 AppContainer 取依赖）
- `ui/home/{HomeScreen,HomeViewModel,HomeUiState}.kt`
- `ui/album/{AlbumDetailScreen,AlbumDetailViewModel}.kt`
- `ui/player/{PlayerScreen,PlayerViewModel}.kt`
- `ui/settings/{SettingsScreen,SettingsViewModel}.kt`
- `ui/component/{AlbumCard,TrackRow,MiniPlayerBar,ProgressRing}.kt`
- `MainActivity.kt`（承载 NavHost，`repeatOnLifecycle` 收集状态，通知权限请求）
- `res/values/strings.xml`（补齐所有文案）

**验证**

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest
```

通过标准：可编译安装；首页展示专辑墙/继续收听；播放页可播放/暂停/切集/拖动/倍速/定时；家长锁保护进入设置。

---

### Phase 5：专辑编辑、删除、导入 UI 与家长锁接入（约 2–3 天）

**目标**：补齐 F-1.2 / F-1.4 / F-3.3 完整交互。

**新增/修改文件**

- `ui/album/{AlbumEditScreen,AlbumEditViewModel}.kt`
- `ui/importflow/{ImportScreen,ImportViewModel}.kt`
- `ui/parentlock/{ParentLockDialog,ParentLockViewModel}.kt`
- `ui/navigation/StoryBoxNavHost.kt`（新增 `album/{albumId}/edit`、`import`，进入前 ParentLock）
- `domain/usecase/{DeleteAlbumUseCase,RemoveTrackUseCase}.kt`（完善物理删除与未归类分支）

**关键实现约束**

- 专辑编辑：名称/简介/年龄区间/标签/封面（相册复制到 `files/covers/`），从“未归类单集”加入专辑。
- 删除专辑确认弹窗：默认仅删专辑（单集转未归类、保留源文件）；可选“同时删除单集条目”；仅勾选后才可勾选“同时删除源音频文件”，并二次确认不可恢复；物理删除通过 `DocumentsContract.deleteDocument`，失败汇总提示。
- 导入界面支持取消且已入库批次保留；结果页展示成功/跳过/失败计数。
- 家长锁保护导入、专辑编辑、删除、设置页；首页浏览/播放/切集不拦截。

**验证**

- 手动走通：选目录导入 → 新建专辑 → 编辑封面/简介/标签 → 删除专辑两种勾选分支 → 未归类单集重新归入。
- `.\gradlew.bat :app:testDebugUnitTest` 全绿。

---

### Phase 6：收口、测试与真机验证（约 2–4 天）

**目标**：完成 SDD §15 测试、冒烟清单、发布前检查。

**收口工作**

- 错误矩阵落地：`AppResult`/`ErrorCode`、统一日志、无空 catch；权限失效/坏文件/通知被拒等提示。
- 无障碍：所有图标按钮 `contentDescription`；状态双编码。
- 检查 `strings.xml` 覆盖所有用户可见文案。
- 如需发布：在 `app/build.gradle.kts` 补 `.debug` 后缀、release 签名配置、`versionName 1.1.0`；`.gitignore` 加 `*.jks`、`keystore.properties`；初始化 git 后再打 tag。

**新增测试文件（按需）**

- `app/src/androidTest/java/com/storybox/ImportInstrumentedTest.kt`
- `app/src/androidTest/java/com/storybox/PlaybackServiceTest.kt`
- 替换/删除模板 `ExampleUnitTest.kt`、`ExampleInstrumentedTest.kt`

**最终验证步骤**

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'

# 1. 单元测试 + 单测聚焦
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:testDebugUnitTest --tests "com.storybox.playback.ProgressSaverTest"

# 2. 构建与 lint
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:lintDebug

# 3. 权限审计：输出不得包含 INTERNET
$aapt = Get-ChildItem "$env:LOCALAPPDATA\Android\Sdk\build-tools" -Filter aapt.exe -Recurse | Sort-Object FullName -Descending | Select-Object -First 1
& $aapt.FullName dump permissions app\build\outputs\apk\debug\app-debug.apk

# 4. 依赖审计：不得出现广告/统计/网络 SDK
.\gradlew.bat :app:dependencies --configuration releaseRuntimeClasspath

# 5. 设备/模拟器测试（可选/需连接设备）
.\gradlew.bat :app:connectedDebugAndroidTest
```

真机按 SDD §15.3 的 14 项冒烟清单逐项验收（安装/导入/重启保留/锁屏控制/拔耳机/来电/全局倍速/定时/两专辑续播/删除单集与专辑/家长锁/后台保活/飞行模式）。

---

## 3. 执行顺序注意事项

1. **Phase 0 先验证 KSP + AGP 9 内置 Kotlin 组合**，这是最可能卡住的构建风险；失败时优先按 Gradle 报错调整 KSP 版本，不要回退添加 `kotlin.android` 插件。
2. Phase 1 的 DB schema 一旦落地即视为 v1 基线；后续任何字段变更必须 Migration + `MigrationTestHelper`，禁止 `fallbackToDestructiveMigration`。
3. Phase 2/3 可部分并行（数据层接口定义后），但播放接入 UI 必须等 Phase 3 完成。
4. 全程遵守：`ExoPlayer.Builder` 仅 `PlaybackModule`、UI 不 import Room/ExoPlayer、物理删除仅 `DocumentsContract.deleteDocument`、`track` 无 speed 字段、`INTERNET` 不出现。
5. 若实现与本方案/SDD 有偏差，先回写 SDD 再继续。
