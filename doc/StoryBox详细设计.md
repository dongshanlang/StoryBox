# StoryBox 详细设计文档（SDD）

| 项目 | 内容 |
| --- | --- |
| 文档名称 | StoryBox（故事盒）软件详细设计文档 |
| 文档版本 | V1.1 |
| 上游文档 | 《StoryBox PRD V1.2（合并版）》，2026-12-28 |
| 编写日期 | 2026-12-28 |
| 目标平台 | Android（真机验收机：HarmonyOS 4.2.0 兼容安卓） |
| 技术栈 | Kotlin + Jetpack Compose + Room + Media3（ExoPlayer / MediaSession） |
| 文档读者 | 开发、测试、代码评审人 |
| 文档性质 | 可直接指导编码的工程实现说明，不含产品决策 |

> 本文档只回答"怎么实现"，产品规则一律以 PRD V1.2 为准。PRD 与本文件的冲突处，业务规则以 PRD 为准，技术实现以本文档为准。
>
> 修订记录 V1.1（2026-12-28）：与 PRD V1.2 对齐冲突——补全专辑字段（简介/适用年龄区间/标签）与编辑流程；删除专辑改为弹窗逐项确认（单集可转为未归类）；家长锁确定为代码校验的算术题（移除答案哈希字段）；定时关闭补 45 分钟、扫描补 OGG；同步仓库实际 Gradle 9.6 / AGP 9.5.3 配置；标注 P1 功能待设计。

---

## 1. 设计目标与约束回顾

### 1.1 必须满足的硬约束

| 编号 | 约束 | 设计落点 |
| --- | --- | --- |
| C1 | 完全离线，不申请 INTERNET 权限 | Manifest 不声明 INTERNET；不引入任何联网 SDK |
| C2 | 音频来源仅手机本地文件夹（SAF） | 全部文件访问走 `ContentResolver` + 持久化 URI 权限 |
| C3 | 单孩子档案 | 数据表不含 `childId`，全局唯一播放记录集 |
| C4 | 删除默认不删源文件 | 删除分两级：逻辑移除（DB）→ 可选物理删除（需勾选 + 二次确认） |
| C5 | 全局倍速，无单集倍速 | `track` 表无 `speed` 字段；速度只存在 `app_setting.playback_speed` |
| C6 | 每个专辑独立续播 | 续播由 `track.albumId` + `play_record.updatedAt` 聚合得出，无冗余字段 |
| C7 | 后台/锁屏继续播放 | `MediaSessionService` + 前台服务 + 通知媒体控件 |
| C8 | minSdk 26 | 不使用 API 27+ 专属能力，窗口函数等 SQL 特性需真机验证 |
| C9 | 异常不崩溃 | 统一 `Result` 包装 + 单集级降级，播放失败不影响列表与其他单集 |

### 1.2 明确的实现取舍

| 取舍 | 决定 | 理由 |
| --- | --- | --- |
| 单进程 vs 多进程 | **单进程**（Service 与 UI 同进程） | 家庭单用户场景，多进程反而增加 IPC 与状态同步成本 |
| 音频文件是否拷贝 | **不拷贝**，只存 URI 引用 | 节省双份存储；代价是需处理源文件被移动/删除 |
| 播放器实例归属 | **由 Service 独占创建**，UI 只持 `MediaController` | 避免出现两个 ExoPlayer、状态双写 |
| 音频焦点 | **自行接管**（`handleAudioFocus=false` + 自建 `AudioFocusManager`） | PRD 要求"通话结束不强制恢复播放"，ExoPlayer 默认会自动恢复 |
| 定时关闭 | 进程内协程计时 + 持久化"截止时间戳" | 进程被杀可恢复剩余时间；不承诺系统强杀后的精确触发 |
| 续播进度存储 | `play_record` 每 track 唯一一行 | 数据量小、查询简单；`Index(trackId, unique)` 保证幂等 |
| 专辑进度口径 | 优先时长口径，缺失时退化为集数口径 | 导入初期时长可能尚未解析完成 |

### 1.3 文档范围

- 本文档详细覆盖 **P0 / MVP 核心**（内容导入、专辑与单集管理、播放与续播、儿童界面、家长锁、设置、删除）。
- PRD 中的 **P1 功能**（收藏、搜索/筛选/排序、收听记录与统计、每日/单次时长限制、播放模式、单集编辑、FLAC/OPUS、耳机/蓝牙策略配置等）尚未在本文档展开设计，列入“待设计清单”，实施前需先补设计。
- 技术实现以本文档为准；构建/清单配置以仓库实际文件为准（见 §3）。

---

## 2. 总体架构

### 2.1 分层结构

```
┌───────────────────────────────────────────────────────┐
│ UI Layer（Jetpack Compose + ViewModel + UiState）      │
│  HomeScreen / AlbumDetailScreen / PlayerScreen /       │
│  SettingsScreen / ImportFlow / ParentLockDialog        │
└───────────────┬───────────────────────────────────────┘
                │ 只依赖 Domain 接口 + PlaybackUiState
┌───────────────▼───────────────────────────────────────┐
│ Domain Layer（UseCase + Repository 接口 + 领域模型）    │
│  AlbumRepository / TrackRepository /                   │
│  PlayRecordRepository / SettingRepository /            │
│  PlaybackRepository（封装 MediaController）            │
└───────────────┬───────────────────────────────────────┘
                │
┌───────────────▼───────────────────────────────────────┐
│ Data Layer（Room + ContentResolver + SAF）             │
│  Entity / DAO / Converter / Importer / MediaProbe      │
└───────────────┬───────────────────────────────────────┘
                │
┌───────────────▼───────────────────────────────────────┐
│ Platform Layer（Android 系统能力）                      │
│  MediaSessionService + ExoPlayer + Notification        │
│  AudioFocusManager + SleepTimer + Bootstrapper         │
└───────────────────────────────────────────────────────┘
```

### 2.2 依赖规则（强制，代码评审必查）

1. UI **不得**直接引用 `androidx.room.*`、`androidx.media3.exoplayer.*`。
2. Domain **不得**引用 Compose 类型。
3. Data 层 DAO 只被 Repository 调用，UI 不得直接持有 DAO。
4. 只有 `PlaybackModule`（Service 内部）创建 `ExoPlayer`；任何 ViewModel 不得 `ExoPlayer.Builder(...)`。
5. `Application` 只做依赖装配（手写 DI 容器），不写业务逻辑。

### 2.3 运行时组件与生命周期

| 组件 | 生命周期 | 职责 |
| --- | --- | --- |
| `StoryBoxApp` | 进程级 | 构建 `AppContainer`（DB、Repository、PlaybackConnection） |
| `MainActivity` | 前台 | 承载 Compose，连接 `MediaController` |
| `PlaybackService` | 由 MediaSession 拉起，播放期间常驻 | 创建 ExoPlayer、发布 MediaSession、处理通知、保存进度 |
| `PlaybackConnection`（App 单例） | 进程级 | 暴露 `StateFlow<PlaybackUiState>`，向 UI 屏蔽控制器细节 |
| `ImportWorker`（可选） | 任务级 | 大目录导入的后台化（V1.1 可先用协程，见 §6.4） |

---

## 3. 工程结构与构建配置

### 3.1 包结构

以下为实际实现的包结构（与源码目录一致）：

```
com.storybox
├── StoryBoxApp.kt                 // Application + AppContainer（手写 DI 容器）
├── MainActivity.kt
├── core
│   ├── result/AppResult.kt        // AppResult / ErrorCode 统一结果封装
│   ├── time/TimeSource.kt         // 可注入时钟，便于测试
│   ├── log/AppLog.kt              // 统一日志门面（不接三方统计）
│   └── permission/PermissionChecker.kt
├── data
│   ├── db
│   │   ├── StoryBoxDatabase.kt
│   │   ├── Converters.kt          // tags 列表转换
│   │   ├── dao/{AlbumDao,TrackDao,PlayRecordDao,AppSettingDao}.kt
│   │   └── entity/{AlbumEntity,TrackEntity,PlayRecordEntity,AppSettingEntity}.kt
│   ├── repository/{AlbumRepositoryImpl,TrackRepositoryImpl,
│   │                PlayRecordRepositoryImpl,SettingRepositoryImpl,Mappers}.kt
│   ├── importer
│   │   ├── SafImporter.kt         // AudioImportRepository 实现：持久化授权 + 批量导入
│   │   ├── AudioScanner.kt        // SAF 递归扫描、深度上限 8、自然排序
│   │   ├── MediaMetadataProbe.kt  // MediaMetadataRetriever 探测时长/标题/内嵌封面
│   │   ├── DuplicateResolver.kt
│   │   └── NaturalOrder.kt        // 自然序比较器
│   └── file
│       ├── SafPermissionStore.kt
│       ├── CoverStore.kt          // 封面复制到 files/covers/album_{id}.jpg
│       └── AndroidSourceFileDeleter.kt // 唯一物理删除入口（仅 DocumentsContract）
├── domain
│   ├── model/{Models.kt,ContinueLabel.kt}   // Album/Track/PlayRecord/AlbumProgress/ContinueLabel
│   ├── parentlock/ParentLockController.kt   // a+b 验证与 3 次/30s 冷却（纯 Kotlin）
│   ├── repository/{Repositories.kt,AudioImportRepository.kt}
│   └── usecase
│       ├── AlbumProgressCalculator.kt       // 纯计算：进度百分比、完成判定、续播标签
│       ├── BuildAlbumProgressUseCase.kt
│       └── DeleteUseCases.kt                // 单集/专辑删除，DB 与物理删除分离
├── playback
│   ├── PlaybackService.kt         // 唯一 ExoPlayer 宿主；拥有进度保存/定时/倍速/焦点
│   ├── PlaybackModule.kt          // ExoPlayer 与 MediaSession 的唯一构建入口
│   ├── PlaybackConnection.kt      // MediaController 封装 + StateFlow<PlaybackUiState>
│   ├── PlaybackUiState.kt         // UiState、SleepTimerOption/State、PlaybackRepository
│   ├── PlaybackRuntime.kt         // 进程内共享：定时器状态、定时结束事件
│   ├── QueueBuilder.kt            // Album → MediaItem 列表（extras 携带 albumId/封面/时长）
│   ├── ProgressSaver.kt
│   ├── SleepTimerController.kt
│   ├── StoryAudioFocusManager.kt
│   └── SettingsObserver.kt        // 全局倍速热更新
└── ui
    ├── StoryBoxViewModel.kt       // LocalAppContainer + storyBoxViewModel 工厂辅助
    ├── theme/{Color,Type,Theme,PlayerIcons}.kt
    ├── navigation/StoryBoxNavHost.kt
    ├── home/{HomeScreen,HomeViewModel}.kt
    ├── album/{AlbumDetailScreen,AlbumDetailViewModel,AlbumEditScreen,AlbumEditViewModel}.kt
    ├── player/{PlayerScreen,PlayerViewModel}.kt
    ├── settings/{SettingsScreen,SettingsViewModel}.kt
    ├── importflow/{ImportScreen,ImportViewModel}.kt
    ├── parentlock/{ParentLockDialog,ParentLockViewModel}.kt
    ├── component/{AlbumCover,TrackRow,MiniPlayerBar}.kt
    └── util/TimeFormat.kt
```

> 说明：UiState/Event 与对应 Screen/ViewModel 同文件定义（如 `HomeUiState` 在 `HomeViewModel.kt` 内）；`PlaybackRepository` 接口位于 `playback/PlaybackUiState.kt`。

### 3.2 Gradle 关键配置

以下为仓库实际配置（与 `app/build.gradle.kts`、`gradle/libs.versions.toml` 保持一致）：

```kotlin
// app/build.gradle.kts（当前实际配置）
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.storybox"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.storybox"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures { compose = true }
    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
}
```

工具链与构建约定：

- Gradle 9.6、AGP 9.5.3、Kotlin 2.2.10、Compose BOM 2026.02.01；版本目录为 `gradle/libs.versions.toml`，依赖版本统一在目录中维护，模块脚本不写版本字面量。
- AGP 9 内置 Kotlin：只应用 `org.jetbrains.kotlin.plugin.compose`，**不要**添加 `org.jetbrains.kotlin.android` 或 `composeOptions`。
- daemon JDK 25 由 `gradle/gradle-daemon-jvm.properties` 固定；`gradle.properties` 已开启配置缓存与构建缓存。
- KSP 已接入：插件版本 **2.3.16**（KSP1 独立版本线；`2.2.10-2.0.2` 与 AGP 9 内置 Kotlin 不兼容），`ksp { arg("room.schemaLocation", "$projectDir/schemas") }` 已配置，Room v1 schema 导出到 `app/schemas/com.storybox.data.db.StoryBoxDatabase/1.json`。
- Release R8 使用 AGP 9 的 `optimization {}` 块；keep 规则放 `app/src/main/keepRules/*.keep`（当前为 `rules.keep`），不再使用 `proguard-rules.pro`。
- 调试包 `.debug` 后缀、release 签名配置与 `versionName = "1.1.0"` 属发布阶段待实现（见 §14.1、§14.3）。

依赖清单（版本以 `gradle/libs.versions.toml` 锁定，升级需单独验证）。**以下依赖（含测试依赖）均已加入版本目录与 `app/build.gradle.kts`**：

| 依赖 | 版本 / 说明 |
| --- | --- |
| `androidx.compose.bom` | 2026.02.01；`compose.ui` / `material3` / `ui-tooling-preview`，debug 加 `ui-tooling` |
| `androidx.activity:activity-compose` | 1.13.1 |
| `androidx.core:core-ktx` | 1.20.0 |
| `androidx.lifecycle:*` | 2.11.1（runtime-ktx / viewmodel-compose 等） |
| `androidx.room:room-runtime` + `room-ktx` | 2.8.5；`room-compiler` 走 KSP 2.3.16，不用 kapt |
| `androidx.media3:media3-exoplayer` / `media3-session` / `media3-common` | 1.11.2 |
| `io.coil-kt:coil-compose` | 2.7.0；仅加载本地 `file://` 封面，无网络模块 |
| `androidx.navigation:navigation-compose` | 2.10.2 |
| `kotlinx-coroutines-android` | 1.11.0 |
| `androidx.compose.material:material-icons-core` | 仅使用基础图标（播放等），暂停/上一集/下一集为自绘 `ImageVector`（`ui/theme/PlayerIcons.kt`） |
| `androidx.documentfile:documentfile` | 1.1.0；SAF `DocumentFile` 扫描与删除 |
| `androidx.test.ext:junit` / `espresso` / `compose-ui-test` | 见 §15（当前仅使用 `androidx.test.ext:junit` 与 `ui-test` 相关依赖做编译检查） |
| `org.jetbrains.kotlinx:kotlinx-coroutines-test` / `org.robolectric:robolectric` | 1.11.0 / 4.18.1；单测用（Robolectric 已入目录，当前单测仍为纯 JVM） |

### 3.3 Manifest 关键点

```xml
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools">

    <!-- 不声明 android.permission.INTERNET，保证离线可审计 -->
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
    <!-- Android 13+ 通知权限需运行时申请；拒绝时仍可播放，仅无媒体控件 -->
    <!-- Media3 合并清单会带入 ACCESS_NETWORK_STATE，本应用完全离线，显式移除 -->
    <uses-permission
        android:name="android.permission.ACCESS_NETWORK_STATE"
        tools:node="remove" />

    <application
        android:name=".StoryBoxApp"
        android:allowBackup="false"
        android:dataExtractionRules="@xml/data_extraction_rules"
        android:fullBackupContent="false"
        android:icon="@mipmap/ic_launcher"
        android:roundIcon="@mipmap/ic_launcher_round"
        android:label="@string/app_name"
        android:supportsRtl="true"
        android:theme="@style/Theme.StoryBox">

        <activity
            android:name=".MainActivity"
            android:exported="true"
            android:launchMode="singleTask"
            android:theme="@style/Theme.StoryBox"
            android:configChanges="orientation|screenSize|keyboardHidden"
            android:windowSoftInputMode="adjustResize">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>

        <service
            android:name=".playback.PlaybackService"
            android:exported="false"
            android:foregroundServiceType="mediaPlayback">
            <intent-filter>
                <action android:name="androidx.media3.session.MediaSessionService" />
            </intent-filter>
        </service>
    </application>
</manifest>
```

要点：
- `allowBackup=false`：播放数据为家庭本地数据，不做云备份，避免"卸载后数据丢失"表述与实际不符。
- `launchMode=singleTask`：从通知返回不新建 Activity 栈。
- 不做 `android:requestLegacyExternalStorage`，全部走 SAF。
- Media3 会通过清单合并引入 `ACCESS_NETWORK_STATE`，因此用 `tools:node="remove"` 显式剔除；`aapt dump permissions` 实测最终 APK 仅保留 `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_MEDIA_PLAYBACK`、`POST_NOTIFICATIONS`、`WAKE_LOCK` 及 Media3 动态接收器权限，无 `INTERNET` / `ACCESS_NETWORK_STATE`。
- 该 Manifest 配置已落地（不再是模板）；`res/values/themes.xml` 仅保留 `Theme.StoryBox`（`Theme.Material.Light.NoActionBar`）。

---

## 4. 数据层详细设计

### 4.1 表结构（最终版）

#### album

| 列 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| id | INTEGER | PK AUTOINCREMENT | 专辑主键 |
| name | TEXT | NOT NULL | 专辑名 |
| cover_uri | TEXT | NULL | 封面本地 URI（content:// 或 file://）；为空时用占位图或首集内嵌封面 |
| description | TEXT | NOT NULL DEFAULT '' | 专辑简介 |
| age_range | TEXT | NOT NULL DEFAULT '' | 适用年龄区间，如 "3-6" |
| tags | TEXT | NOT NULL DEFAULT '' | 标签（`List<String>` 经 `Converters` 存取，见 §4.6） |
| created_at | INTEGER | NOT NULL | 毫秒时间戳 |
| updated_at | INTEGER | NOT NULL | 毫秒时间戳；列表排序键 |

索引：`updated_at`（降序展示用，数据量小可省，建议加）。

#### track

| 列 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| id | INTEGER | PK AUTOINCREMENT | 单集主键，同时作为 MediaItem.mediaId |
| album_id | INTEGER | NULL, FK→album.id ON DELETE SET NULL | 所属专辑；NULL 表示"未归类"（删除专辑但保留单集时产生） |
| title | TEXT | NOT NULL | 故事标题（去扩展名） |
| file_uri | TEXT | NOT NULL | SAF 文档 URI，字符串保存 |
| file_name | TEXT | NOT NULL | 原始文件名 |
| duration_ms | INTEGER | NULL | 解析完成前为 NULL |
| sort_index | INTEGER | NOT NULL DEFAULT 0 | 专辑内顺序，0 基 |
| file_size | INTEGER | NOT NULL DEFAULT 0 | 去重依据 |
| last_modified | INTEGER | NOT NULL DEFAULT 0 | 去重依据 |
| created_at | INTEGER | NOT NULL | — |
| updated_at | INTEGER | NOT NULL | — |

索引：`album_id`；`(album_id, sort_index)`；建议唯一索引 `(album_id, file_uri)` 防止同专辑重复导入同一文件。

#### play_record

| 列 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| id | INTEGER | PK AUTOINCREMENT | — |
| track_id | INTEGER | NOT NULL, FK→track.id ON DELETE CASCADE, UNIQUE | 一个单集一条 |
| position_ms | INTEGER | NOT NULL DEFAULT 0 | 上次位置 |
| duration_ms | INTEGER | NOT NULL DEFAULT 0 | 最近一次已知总时长 |
| is_completed | INTEGER | NOT NULL DEFAULT 0 | 0/1，≥95% 判定完成 |
| updated_at | INTEGER | NOT NULL | 续播取最新依据 |

索引：`track_id` 唯一；`updated_at`（全局"继续收听"取最新）。

#### app_setting（单行表）

| 列 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| id | INTEGER | PK，固定 1 | 单例 |
| playback_speed | REAL | NOT NULL DEFAULT 1.0 | 全局倍速 |
| default_sleep_timer | TEXT | NOT NULL DEFAULT 'OFF' | OFF/15/30/45/60/TRACK_END |
| parent_lock_enabled | INTEGER | NOT NULL DEFAULT 1 | 默认开启，避免孩子误入管理；算术题由代码校验，不存答案哈希 |
| sleep_timer_deadline | INTEGER | NULL | 定时关闭截止时间戳（进程恢复用） |
| updated_at | INTEGER | NOT NULL | — |

> 工程化说明：家长锁采用随机算术题，答案仅在内存中校验，因此不设答案哈希字段；新增 `sleep_timer_deadline` 支持进程被杀后恢复倒计时。属于技术实现细化，不改业务规则。

### 4.2 数据库与初始化

```kotlin
@Database(
    entities = [AlbumEntity::class, TrackEntity::class,
                PlayRecordEntity::class, AppSettingEntity::class],
    version = 1,
    exportSchema = true
)
abstract class StoryBoxDatabase : RoomDatabase() {
    abstract fun albumDao(): AlbumDao
    abstract fun trackDao(): TrackDao
    abstract fun playRecordDao(): PlayRecordDao
    abstract fun settingDao(): AppSettingDao

    companion object {
        fun build(context: Context): StoryBoxDatabase =
            Room.databaseBuilder(context, StoryBoxDatabase::class.java, "storybox.db")
                .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onOpen(db: SupportSQLiteDatabase) = Unit
                })
                .build()
    }
}
```

- `WRITE_AHEAD_LOGGING`：播放进度写与列表读并发更友好。
- 首启初始化：`SettingRepository.initIfAbsent()`，事务内 `INSERT OR IGNORE` 默认行（`id=1, speed=1.0, timer=OFF, lock=1`），避免并发重复插入。
- v1 阶段 `fallbackToDestructiveMigration` **不允许**开启（防止误删数据）；后续版本必须写 Migration 并用 `MigrationTestHelper` 验证。

### 4.3 DAO 完整契约

```kotlin
@Dao
interface AlbumDao {
    @Query("SELECT * FROM album ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM album WHERE id = :id")
    suspend fun getById(id: Long): AlbumEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(album: AlbumEntity): Long

    @Update
    suspend fun update(album: AlbumEntity)

    @Query("DELETE FROM album WHERE id = :id")
    suspend fun deleteById(id: Long)
}
```

```kotlin
@Dao
interface TrackDao {
    @Query("SELECT * FROM track WHERE album_id = :albumId ORDER BY sort_index ASC, id ASC")
    fun observeByAlbum(albumId: Long): Flow<List<TrackEntity>>

    @Query("SELECT * FROM track WHERE album_id = :albumId ORDER BY sort_index ASC, id ASC")
    suspend fun getByAlbumOnce(albumId: Long): List<TrackEntity>

    @Query("SELECT * FROM track WHERE id = :id")
    suspend fun getById(id: Long): TrackEntity?

    @Query("SELECT * FROM track WHERE album_id = :albumId AND file_uri = :uri LIMIT 1")
    suspend fun findByUri(albumId: Long, uri: String): TrackEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: TrackEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(entities: List<TrackEntity>): List<Long>

    @Query("UPDATE track SET title = :title, updated_at = :now WHERE id = :id")
    suspend fun rename(id: Long, title: String, now: Long)

    @Query("UPDATE track SET sort_index = :index, updated_at = :now WHERE id = :id")
    suspend fun updateSortIndex(id: Long, index: Int, now: Long)

    @Query("DELETE FROM track WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT COALESCE(MAX(sort_index), -1) FROM track WHERE album_id = :albumId")
    suspend fun maxSortIndex(albumId: Long): Int

    @Query("SELECT COUNT(*) FROM track WHERE album_id = :albumId")
    suspend fun countByAlbum(albumId: Long): Int

    @Query("SELECT * FROM track WHERE album_id IS NULL ORDER BY created_at ASC, id ASC")
    fun observeUnassigned(): Flow<List<TrackEntity>>

    @Query("UPDATE track SET album_id = :albumId, sort_index = :sortIndex, updated_at = :now WHERE id = :id")
    suspend fun assignToAlbum(id: Long, albumId: Long?, sortIndex: Int, now: Long)
}
```

```kotlin
@Dao
interface PlayRecordDao {
    @Query("SELECT * FROM play_record WHERE track_id = :trackId")
    suspend fun getByTrack(trackId: Long): PlayRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(record: PlayRecordEntity)

    @Query("SELECT * FROM play_record ORDER BY updated_at DESC LIMIT 1")
    fun observeLatestGlobal(): Flow<PlayRecordEntity?>

    @Query("""
        SELECT p.* FROM play_record p
        INNER JOIN track t ON t.id = p.track_id
        WHERE t.album_id = :albumId
        ORDER BY p.updated_at DESC LIMIT 1
    """)
    suspend fun getLatestByAlbum(albumId: Long): PlayRecordEntity?

    @Query("""
        SELECT
            t.album_id                                   AS albumId,
            COUNT(DISTINCT t.id)                         AS totalCount,
            COALESCE(SUM(CASE WHEN t.duration_ms IS NULL THEN 1 ELSE 0 END), 0) AS unknownDurationCount,
            COALESCE(SUM(CASE WHEN p.is_completed = 1 THEN 1 ELSE 0 END), 0) AS completedCount,
            COALESCE(SUM(CASE WHEN p.is_completed = 1 THEN t.duration_ms ELSE 0 END), 0) AS completedDurationMs,
            COALESCE(SUM(t.duration_ms), 0)              AS totalDurationMs
        FROM track t
        LEFT JOIN play_record p ON p.track_id = t.id
        WHERE t.album_id = :albumId
        GROUP BY t.album_id
    """)
    suspend fun countAlbumProgress(albumId: Long): AlbumProgressRow?

    @Query("DELETE FROM play_record WHERE track_id = :trackId")
    suspend fun deleteByTrack(trackId: Long)
}
```

> 设计说明：**不再用一条大 SQL 同时取"最新记录 + 统计"**。统计与"最新一条"拆成两个查询，在 Repository 内组合，避免 `LEFT JOIN` 下 `p.*` 语义依赖 `track_id` 唯一性的隐含假设，后续若要支持"一个故事多条历史"也不需要重写 SQL。

```kotlin
@Dao
interface AppSettingDao {
    @Query("SELECT * FROM app_setting WHERE id = 1")
    fun observe(): Flow<AppSettingEntity?>

    @Query("SELECT * FROM app_setting WHERE id = 1")
    suspend fun get(): AppSettingEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(entity: AppSettingEntity): Long

    @Update
    suspend fun update(entity: AppSettingEntity)
}
```

### 4.4 查询结果模型与进度计算

```kotlin
data class AlbumProgressRow(
    val albumId: Long,
    val totalCount: Int,
    val unknownDurationCount: Int,
    val completedCount: Int,
    val completedDurationMs: Long,
    val totalDurationMs: Long
)

data class AlbumProgress(
    val albumId: Long,
    val totalCount: Int,
    val completedCount: Int,
    val percent: Int,                 // 0..100
    val lastTrackId: Long?,
    val lastTrackTitle: String?,
    val lastPositionMs: Long?,
    val lastDurationMs: Long?,
    val lastPlayedAt: Long?
) {
    val hasContinue: Boolean get() = lastTrackId != null
}
```

计算规则（与 PRD 一致）：

```kotlin
fun computePercent(row: AlbumProgressRow): Int {
    if (row.totalCount == 0) return 0
    val byDuration = row.unknownDurationCount == 0 && row.totalDurationMs > 0
    val ratio = if (byDuration) {
        row.completedDurationMs.toDouble() / row.totalDurationMs
    } else {
        row.completedCount.toDouble() / row.totalCount
    }
    return (ratio * 100).roundToInt().coerceIn(0, 100)
}
```

时长口径只在该专辑**全部**单集 `duration_ms` 均非 NULL（`unknownDurationCount == 0`）时启用；否则退化为集数口径，避免"部分时长缺失导致进度虚高"。

### 4.5 事务边界

| 场景 | 事务范围 | 说明 |
| --- | --- | --- |
| 导入一批文件 | 每 20 条一个事务（album 已存在则只插 track） | 中断可续，已入库批次不回滚 |
| 删除单集 | `track` 删除 + `play_record` 级联 | 单事务；仅勾选"同时删除源音频文件"并在事务**之后**逐个物理删除 |
| 删除专辑（默认） | `album` 删除；`track.album_id` 置 NULL（未归类），`play_record` 保留 | 单事务；不删单集、不删源文件；专辑私有封面文件可一并清理 |
| 删除专辑（勾选同时删单集） | `album` 删除 + 专辑内 `track` 删除 + 对应 `play_record` 级联 | 单事务；仅再勾选"同时删除源音频文件"并在二次确认后，于事务之后逐个物理删除源文件（失败汇总提示） |
| 保存进度 | 单条 upsert | 独立 IO，不与其他操作混用 |

> 删除专辑/单集均需弹出确认框，清晰区分"移除条目"与"删除源文件"两种结果；源文件物理删除复用 §11 的 `deleteSourceFile`，无权限的条目保持已移除状态并提示失败数量。

```kotlin
suspend fun importBatch(albumId: Long, tracks: List<TrackEntity>) {
    db.withTransaction {
        val base = trackDao.maxSortIndex(albumId) + 1
        trackDao.insertAll(tracks.mapIndexed { i, t -> t.copy(sortIndex = base + i) })
    }
}
```

### 4.6 类型转换

- 所有时间统一 `Long` 毫秒时间戳（不用 `Date`），由 `TimeSource` 提供，便于单测注入固定时钟。
- URI 统一存 `String`，读写时 `Uri.parse`，避免 Parcelable 跨层传递。
- 布尔统一 `Int`/`Boolean` 由 Room 处理，导出 JSON 时注意 0/1。
- `Album.tags`（`List<String>`）通过 `Converters` 存为 JSON 字符串（空列表存 `[]`/空串），读取时还原；不单独建标签表。

---

## 5. 导入模块详细设计（SAF）

### 5.1 SAF 打开目录

```kotlin
val launcher = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocumentTree()
) { uri -> if (uri != null) viewModel.onFolderPicked(uri) }
// 触发
launcher.launch(null)
```

获取持久权限：

```kotlin
fun persist(uri: Uri) {
    context.contentResolver.takePersistableUriPermission(
        uri,
        Intent.FLAG_GRANT_READ_URI_PERMISSION
    )
    // 同时写入 SafPermissionStore（SharedPreferences 或 DataStore）
}
```

- 必须在 `OpenDocumentTree` 的返回结果上调用，且只能对 **tree URI** 持久化。
- 持久权限上限（系统级约 128 个 tree，单 App 更少），导入成功后记录到 `SafPermissionStore.roots: Set<String>`，启动时逐个 `checkUriPermission` 校验。
- 权限丢失处理：`playback` 前 `canRead(uri)` 校验失败 → 单集标记 `Unavailable`，提示"重新授权目录"。

### 5.2 扫描流程（AudioScanner）

```
DocumentFile.fromTreeUri(context, treeUri)
  → 递归 traverse（最大深度 8，防软链/异常目录）
  → 过滤 mime/扩展名 ∈ {mp3, m4a, aac, wav, ogg}（P0；FLAC、OPUS 属 P1，后续加入）
  → 产出 AudioFileRef(uri, displayName, size, lastModified)
  → 按 displayName 自然排序（自然序：数字按数值比较，其余按字典序）
```

关键实现细节：

| 问题 | 处理 |
| --- | --- |
| `DocumentFile.listFiles()` 在大目录下慢 | 分页递归（每层 `listFiles()` 后立即转简短模型，不长期持有 DocumentFile） |
| 子目录无权限 | 单个目录失败跳过并计数，不中断整体 |
| 同名文件 | 保留两者，标题追加 "(2)"？→ 按 PRD：文件名即标题，允许重名，仅在导入结果中提示 |
| 非音频但后缀伪装 | 交由 `MediaMetadataProbe` 解析，失败计入"失败" |
| 扁平/超大目录（>2000 文件） | 分批 yield（`ensureActive()`），UI 展示进度；必要时迁到 WorkManager |

### 5.3 元数据探测（MediaMetadataProbe）

```kotlin
suspend fun probe(uri: Uri): ProbeResult = withContext(Dispatchers.IO) {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, uri)
        val duration = retriever
            .extractMetadata(METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        val title = retriever.extractMetadata(METADATA_KEY_TITLE)
        val embeddedPicture = retriever.embeddedPicture   // ByteArray?
        if (duration <= 0) ProbeResult.Failed("无法解析时长") else
            ProbeResult.Ok(durationMs = duration, metaTitle = title, coverBytes = embeddedPicture)
    } catch (t: Throwable) {
        ProbeResult.Failed(t.message ?: "解析失败")
    } finally {
        retriever.release()
    }
}
```

- 并发度 2（`Semaphore(2)`），避免 `MediaMetadataRetriever` 内存峰值与鸿蒙解码器争抢。
- 失败的文件仍入库（`duration_ms = null`），UI 显示"时长未知"，播放时二次探测；若播放也失败 → 标 `Unavailable`。
- 内嵌封面：取专辑第一集的 `embeddedPicture` 作为默认封面，落盘为应用私有目录 `files/covers/album_{id}.jpg`，DB 存 `file://` 路径（避免每次解码大图）。

### 5.4 去重规则

```kotlin
suspend fun isDuplicate(albumId: Long, ref: AudioFileRef): DuplicateState {
    val existing = trackDao.findByUri(albumId, ref.uri.toString())
    if (existing != null) return DuplicateState.SameUri
    val sameName = trackDao.getByAlbumOnce(albumId)
        .filter { it.fileName == ref.displayName && it.fileSize == ref.size }
    return if (sameName.isNotEmpty()) DuplicateState.SameNameAndSize else DuplicateState.None
}
```

- `SameUri` → 静默跳过。
- `SameNameAndSize` → 默认"跳过"，结果页可展开，允许"仍然导入"（需要用户显式操作）。
- 不基于内容哈希（大文件哈希代价高），MVP 接受文件名+大小近似的误判率。

### 5.5 导入状态机

```
Idle
 └─(选目录)→ Scanning ──→ WaitingAlbumChoice
                │                │
                │(0 个音频)       └─(新建/选已有)→ Importing
                └→ Empty                          │
                                    ┌─────────────┴─────────────┐
                                    ▼                           ▼
                                 Cancelled                   Finished(成功/跳过/失败计数)
                                    │
                                    └→ 已入库批次保留
```

`ImportViewModel` 实际状态（`ui/importflow/ImportViewModel.kt`）：

```kotlin
enum class ImportStep { IDLE, SCANNING, EMPTY, CHOOSE, IMPORTING, FINISHED }
enum class ImportError { SCAN, PERMISSION, NO_ALBUM, NAME_REQUIRED, IMPORT }

data class ImportUiState(
    val step: ImportStep = ImportStep.IDLE,
    val albums: List<ImportAlbumOption> = emptyList(),
    val scannedCount: Int = 0,
    val scannedSkippedDirs: Int = 0,
    val useNewAlbum: Boolean = true,
    val selectedAlbumId: Long? = null,
    val newAlbumName: String = "",
    val progress: ImportProgress = ImportProgress(),
    val summary: ImportSummary? = null,
    val cancelled: Boolean = false,
    val error: ImportError? = null
)
```

`ImportProgress` 额外携带 `duplicateFiles: List<ScannedAudio>`，用于导入中途取消时仍能展示"同名同大小被跳过"的文件并支持显式"仍然导入"。`ImportSummary.skippedDuplicates` 保存最终可重试的同名同大小列表；`startImport` / `importDuplicatesAnyway` 均有重入保护（`startingImport`），避免连点重复创建专辑或重复导入。

**可取消且可续**：每 20 条一个事务提交，每个批次提交后立即更新计数；取消时停在下一次批处理前，已入库部分生效（PRD F-1 验收要求）。UI 取消按钮在 `Importing` 才可点。重复导入（"仍然导入"）仅对同一专辑内 `同名+同大小` 的文件生效，`同 URI` 始终静默跳过。

---

## 6. 播放层详细设计（核心）

### 6.1 组件关系

```
MainActivity (onStart → connect / onStop → disconnect)
  └─ PlaybackConnection (App singleton，实现 PlaybackRepository)
        ├─ MediaController (SessionToken -> PlaybackService)
        ├─ StateFlow<PlaybackUiState>   ← Player.Listener + 500ms 轮询 + PlaybackRuntime
        ├─ SettingRepository.observe    → 同步 speed 到 UiState
        └─ PlaybackRuntime.sleepTimerState → 同步定时器状态到 UiState

PlaybackService (同进程，唯一 ExoPlayer 宿主)
  ├─ ExoPlayer（由 PlaybackModule.createPlayer 创建，唯一实例）
  ├─ MediaSession（sessionActivity = MainActivity；onConnect 注册自定义 SessionCommand）
  ├─ ProgressSaver + ProgressSnapshotProvider   → 读真实 player.currentPosition，5s 采样
  ├─ SleepTimerController                        → 计时/暂停 + 持久化 app_setting.sleep_timer_deadline
  ├─ SettingsObserver                            → 读 app_setting.playback_speed 并 setPlaybackParameters
  ├─ StoryAudioFocusManager（自管焦点，handleAudioFocus=false）
  └─ Notification（MediaSession 自动生成，默认 Media3 通知）
```

**为什么 UI 用 MediaController 而不是直接用 ExoPlayer**：进程只允许一个播放实例；Service 活着时 Activity 可能被回收重建，Controller 可反复重连而不会产生第二个播放器。

**为什么 ProgressSaver / SleepTimerController / SettingsObserver 放在 Service 而非 Connection**：进度保存、定时暂停、倍速应用都需要直接读取或操作唯一的 `ExoPlayer` 实例（真实 `currentPosition`、`pause()`、`pauseAtEndOfMediaItems`、`setPlaybackParameters`）；Service 在 Activity 退后台/销毁期间仍存活。Connection 只通过 `MediaController` 读取状态和下发命令，避免 UI 持有播放器。Service 与 Connection 共享进程内 `PlaybackRuntime`（定时器状态 `StateFlow` + 定时结束事件），用于把 Service 内部状态即时呈现给播放页；跨进程恢复仍依赖 `app_setting.sleep_timer_deadline`。

### 6.2 Service 构建

实际实现（`playback/PlaybackService.kt`）要点：

- `onCreate()`：从 `(application as StoryBoxApp).container` 取依赖；设置 `DefaultMediaNotificationProvider` 与通知渠道；调用 `PlaybackModule.createPlayer(this)` 创建唯一 `ExoPlayer`；创建并启动 `ProgressSaver`（`ProgressSnapshotProvider` 读取 `player.currentMediaItem` / `currentPosition` / `duration`）、`SettingsObserver`、`SleepTimerController`、`StoryAudioFocusManager`；创建 `MediaSession`（`sessionActivity = MainActivity`）；初始化 `app_setting` 后调用 `sleepTimerController.restore()` 恢复持久化的定时器。
- `onGetSession()` 返回 `session`。
- `onTaskRemoved()`：先保存当前进度；若 `!player.playWhenReady` 则 `stopSelf()`，播放中则继续。
- `onDestroy()`：保存进度快照，停止各组件、放弃音频焦点、释放 player 与 session。
- `MediaSession.Callback.onConnect()`：**不要调用已废弃的 `super.onConnect()`**（其返回空的 `Player.Commands`，会让 MediaController 无法执行 `setMediaItems`/`prepare`/`play`）；应以 `MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS` 为基础加入 `ACTION_SAVE_NOW` 与 `ACTION_SET_SLEEP_TIMER`，并通过 `AcceptedResultBuilder(session, controller)` 显式设置 `DEFAULT_PLAYER_COMMANDS`。
- `onCustomCommand()`：`ACTION_SAVE_NOW` → 立即保存进度快照；`ACTION_SET_SLEEP_TIMER` → 按 `Bundle` 中 `sleep_timer` 值启动 `SleepTimerController`；其他命令返回 `SessionError.ERROR_NOT_SUPPORTED`。
- `Player.Listener`：
  - `onIsPlayingChanged(true)` 时如尚无音频焦点则请求，失败则暂停；
  - 暂停/结束且非 `playWhenReady` 时保存进度并释放焦点；
  - `onPlayWhenReadyChanged(false, END_OF_MEDIA_ITEM)` 且定时为 `TrackEnd` 时：若还有下一集则先 `seekToNextMediaItem()`，再 `sleepTimerController.handleTrackEndReached()`（实现"本集播完后关闭"且不自动播下一集）；
  - `onMediaItemTransition(AUTO)` 时将旧集按 100% 完成写入（若已知时长），随后绑定新 `trackId` 与已知时长。
- `PlaybackModule.createPlayer` 的配置与 SDD 一致（`handleAudioFocus=false`、`setHandleAudioBecomingNoisy(true)`、`setPauseAtEndOfMediaItems(false)`、前后跳 10s）；`PlaybackModule` 是 `ExoPlayer.Builder` 的唯一出现位置。

`PlaybackModule.createPlayer`：

```kotlin
fun createPlayer(context: Context): ExoPlayer =
    ExoPlayer.Builder(context)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            /* handleAudioFocus = */ false        // 焦点交给 StoryAudioFocusManager
        )
        .setHandleAudioBecomingNoisy(true)         // 耳机拔出自动暂停
        .setPauseAtEndOfMediaItems(false)          // 由定时器动态切换
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(10_000)
        .build()
```

### 6.3 播放队列构建（QueueBuilder）

```kotlin
fun build(albumId: Long, albumTitle: String, tracks: List<TrackEntity>): List<MediaItem> =
    tracks.map { t ->
        MediaItem.Builder()
            .setMediaId(t.id.toString())
            .setUri(Uri.parse(t.fileUri))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(t.title)
                    .setAlbumTitle(albumTitle)
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .build()
            )
            .build()
    }
```

规则：
- 队列**永远只包含一个专辑**（PRD 明确不做跨专辑混合队列）。
- `mediaId = track.id` 是后续"mediaId → trackId"反查进度的唯一依据，禁止用下标。
- 切专辑时：`player.stop()` → `setMediaItems(newList)` → `prepare()` → `seekTo(index, position)` → `play()`，避免旧队列元素残留。
- 播放某单集：`setMediaItems(list, index = 该集下标, startPositionMs = 记录位置)`。

### 6.4 播放控制的领域接口

```kotlin
interface PlaybackRepository {
    val state: StateFlow<PlaybackUiState>
    fun connect()                               // onStart 连接（幂等）
    fun disconnect()                            // onStop 停止轮询（保留连接以便后台继续）
    suspend fun playAlbum(albumId: Long, startTrackId: Long? = null, positionMs: Long? = null)
    suspend fun playTrack(trackId: Long)
    fun togglePlayPause()
    fun next()
    fun previous()
    fun seekTo(positionMs: Long)
    fun seekBy(deltaMs: Long)
    suspend fun setSpeed(speed: Float)          // 仅写 app_setting，由 Service 的 SettingsObserver 应用
    suspend fun setSleepTimer(option: SleepTimerOption)
    fun clearSleepTimer()
    fun clearError()
    fun release()
}
```

实现补充（`PlaybackConnection`）：
- 通过 `MediaController.Builder(context, SessionToken(...)).buildAsync()` 连接；连接失败时 2s 后按需重连；`playAlbum`/`playTrack`/`setSleepTimer` 会短暂等待连接（上限 5s）。
- `playAlbum` 从仓库读取专辑与排序后的单集，`QueueBuilder.build(...)` 生成队列；`startTrackId` 无效时回落到第 0 集；未显式传 `positionMs` 时用 `resolveStartPosition(trackId)`（已完成记录从 0 开始，否则恢复 `positionMs`）。切换队列前先发 `SAVE_NOW` 自定义命令保存旧集。
- 首次起播（`applyQueue` 后）若当前定时器为 `Off` 且 `app_setting.default_sleep_timer != OFF`，自动下发 `SET_SLEEP_TIMER`。
- `togglePlayPause` 处理 `STATE_ENDED`（回到 0 重播）与"播完但暂停在末尾且有下一集"（先 `seekToNextMediaItem()` 再播）；`next()`/`previous()` 前均先发 `SAVE_NOW`。
- 状态合并：`MediaController` 的 `Player.Listener` + 500ms 轮询刷新 `PlaybackUiState`；`error` 字段为 `PlayerErrorState(trackId, message)`，由 UI 展示可跳过的错误提示。
- 队列 extras：`QueueBuilder` 通过 `MediaMetadata.extras` 携带 `albumId`、`coverUri`、`durationMs`，供 Connection 在切换后还原专辑信息与已知时长。

### 6.5 状态模型

```kotlin
data class PlayerErrorState(
    val trackId: Long?,
    val message: String
)

data class PlaybackUiState(
    val connected: Boolean = false,
    val isPlaying: Boolean = false,
    val trackId: Long? = null,
    val albumId: Long? = null,
    val albumTitle: String? = null,
    val trackTitle: String? = null,
    val coverUri: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
    val sleepTimer: SleepTimerState = SleepTimerState.Off,
    val queueSize: Int = 0,
    val queueIndex: Int = 0,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val error: PlayerErrorState? = null
) {
    val progress: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

sealed interface SleepTimerState {
    data object Off : SleepTimerState
    data class Countdown(val remainMs: Long, val option: SleepTimerOption) : SleepTimerState
    data class TrackEnd(val trackId: Long?) : SleepTimerState
}

enum class SleepTimerOption(val persistValue: String, val durationMs: Long?) {
    OFF("OFF", null), MIN15("15", 15 * 60_000L), MIN30("30", 30 * 60_000L),
    MIN45("45", 45 * 60_000L), MIN60("60", 60 * 60_000L), TRACK_END("TRACK_END", null)
}
```

状态来源：
- `Player.Listener`（`onIsPlayingChanged`、`onMediaItemTransition`、`onPlaybackStateChanged`、`onPlayerError`）。
- 位置：前台可见时 500ms 轮询；后台只靠 `ProgressSaver` 的 5s 采样（不轮询通知，省电，见 NFR）。

### 6.6 进度保存（ProgressSaver）

```kotlin
class ProgressSaver(
    private val repo: PlayRecordRepository,
    private val scope: CoroutineScope,
    private val clock: TimeSource
) {
    private var loopJob: Job? = null
    private var lastSavedTrackId: Long? = null
    private var lastSavedPosition: Long = -1

    fun start(player: Player, trackIdProvider: () -> Long?) { /* 5s 循环 */ }
    fun onTrackTransition(oldTrackId: Long?, oldPosition: Long, duration: Long) { /* 立即存旧集 */ }
    fun saveNow(player: Player) { /* 暂停/切后台/停止/退出时调用 */ }

    private suspend fun persist(trackId: Long, position: Long, duration: Long) {
        val completed = duration > 0 && position >= duration * 0.95
        repo.save(trackId, if (completed) 0 else position, duration, completed)
    }
}
```

设计要点（这是最容易出 bug 的地方，逐条强制）：

1. **先存旧、后切新**：`onMediaItemTransition(mediaItem, reason)` 回调里，旧集的 `currentPosition` 已经不可读，因此必须在**用户触发切集之前**（`next()`/`previous()`/`playTrack()` 内部）显式 `saveNow(currentTrackId)`，再执行切换。
2. **去重写入**：仅当 `|position - lastSavedPosition| ≥ 1000` 或完成状态变化时才落库，避免 5s 一次的无意义写库。
3. **暂停即存**：`onIsPlayingChanged(false)`、`onPause`、`onStop`、`onTaskRemoved`、`onDestroy` 都要 `saveNow`。
4. **写入失败不影响播放**：`repo.save` 内部 try-catch，失败只记日志，不向上抛。
5. **完成判定 95%**：达标时写入 `position=0, isCompleted=true`，同时**保留** `updated_at = now`，这样"最近收听"仍指向它（PRD 允许"听完后显示已听完"，续播入口可展示"重新播放"）。
6. **播放位置来源**：Service 内用真实 `player.currentPosition`；UI 侧只做展示，不参与持久化。

> 实现说明：`ProgressSaver` 实际由 `PlaybackService` 持有（不在 `PlaybackConnection`）。构造为 `ProgressSaver(repository, serviceScope, intervalMs = 5_000)`，通过 `ProgressSnapshotProvider` 获取 `ProgressSnapshot(trackId, positionMs, durationMs)`；`saveSnapshot()` 负责 95% 完成判定（写 `position=0, isCompleted=true`）、1s 位置去重与完成状态变化写入。触发保存的时机：5s 轮询、暂停/播完（`onIsPlayingChanged`）、`onMediaItemTransition(AUTO)` 旧集补写 100%、`onTaskRemoved`/`onDestroy` 快照、以及 Connection 在切集/换队列前发送的 `SAVE_NOW` 自定义命令。由于切集前的旧集位置由 Service 实时读取，仍满足"先存旧、后切新"。

### 6.7 音频焦点（StoryAudioFocusManager）

```kotlin
class StoryAudioFocusManager(
    private val audioManager: AudioManager,
    private val onPause: () -> Unit,        // 暂停
    private val onDuck: (Boolean) -> Unit   // 降低/恢复音量
) : AudioManager.OnAudioFocusChangeListener {

    fun request(): Boolean = audioManager.requestAudioFocus(
        this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN
    ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED

    override fun onAudioFocusChange(focusChange: Int) {
        when (focusChange) {
            AUDIOFOCUS_LOSS,
            AUDIOFOCUS_LOSS_TRANSIENT -> onPause()          // 来电/其他 App 抢占：暂停
            AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> onDuck(true)
            AUDIOFOCUS_GAIN -> onDuck(false)                 // 仅恢复音量，不自动 play()
        }
    }
}
```

关键：`AUDIOFOCUS_GAIN` 分支**不调用 `play()`**，满足 PRD"通话结束后不强制自动恢复"。用户重新点播放时再 `request()` 一次。

### 6.8 定时关闭（SleepTimerController）

```kotlin
class SleepTimerController(
    private val scope: CoroutineScope,
    private val settingRepo: SettingRepository,
    private val clock: TimeSource,
    private val onExpire: () -> Unit
) {
    private var job: Job? = null

    fun start(option: SleepTimerOption, durationMs: Long?) {
        job?.cancel()
        when (option) {
            SleepTimerOption.OFF -> clear()
            SleepTimerOption.TRACK_END -> {
                setPauseAtEndOfItems(true)     // ExoPlayer 原生能力，最稳
                persist(deadline = 0, option = TRACK_END)
            }
            else -> {
                val deadline = clock.now() + requireNotNull(durationMs)
                persist(deadline, option)
                job = scope.launch {
                    while (true) {
                        val remain = deadline - clock.now()
                        if (remain <= 0) { onExpire(); clear(); break }
                        emitCountdown(remain)
                        delay(min(remain, 1000L))
                    }
                }
            }
        }
    }
}
```

设计细节：

| 场景 | 处理 |
| --- | --- |
| 15/30/45/60 分钟 | 协程 1s 粒度倒计时；截止时 `player.pause()`，不停止服务（便于用户继续） |
| 本集结束 | 用 `ExoPlayer.setPauseAtEndOfMediaItems(true)`，播完当前集自动停，且**不**触发自动下一集 |
| 进程被杀 | `app_setting.sleep_timer_deadline` 已持久化；重启后剩余 = deadline - now，≤0 则直接暂停并清空 |
| 用户手动切集 | "本集结束"绑定的是启动时的 trackId；切集后按 PRD 视为"新的一集结束后停"，更新绑定 |
| 取消 | `job.cancel()` + `setPauseAtEndOfMediaItems(false)` + 清库字段 |
| 到达时间后回前台 | 播放页需能显示"定时已结束"的瞬时提示（Snackbar），状态回 `Off` |

> 实现说明：`SleepTimerController` 位于 `PlaybackService`，由 `PlaybackService` 处理 `SET_SLEEP_TIMER` 命令（UI 经 `PlaybackConnection` 通过 `MediaController.sendCustomCommand` 发送），并通过回调把状态写入 `PlaybackRuntime.sleepTimerState`、把"定时已结束"写入 `PlaybackRuntime.sleepTimerFinished` 供播放页 Snackbar 消费。`handleTrackEndReached()` 由 Service 在 `onPlayWhenReadyChanged(false, END_OF_MEDIA_ITEM)` 且定时为 `TrackEnd` 时调用；Service 在 `onCreate` 中初始化设置后执行 `restore()`，若持久化 `deadline <= now` 则直接清理（Service 未恢复到播放态时无需再暂停）。`SleepTimerOption` 的持久化值固定为 `OFF/15/30/45/60/TRACK_END`。

### 6.9 全局倍速（SettingsObserver）

```kotlin
class SettingsObserver(
    private val settingRepo: SettingRepository,
    private val scope: CoroutineScope,
    private val applySpeed: (Float) -> Unit
) {
    fun start() = scope.launch {
        settingRepo.observeSetting()
            .map { it?.playbackSpeed ?: 1.0f }
            .distinctUntilChanged()
            .collect { applySpeed(it) }
    }
}
```

> 实现说明：`SettingsObserver` 位于 `PlaybackService`（`start()`/`stop()` 随 Service 生命周期），通过 `settingRepository.observe().map { it?.playbackSpeed ?: 1.0f }.distinctUntilChanged()` 驱动 `player.setPlaybackParameters`；`PlaybackConnection.setSpeed()` 只写入 `SettingRepository`（范围 `MIN_SPEED..MAX_SPEED`，即 0.75x–2.0x），由 Service 侧 Flow 热更新播放器。`PlaybackConnection` 同时监听 `settingRepository.observe()` 把速度同步到 `PlaybackUiState.speed`。

- 写入：设置页 → `SettingRepository.updateSpeed(speed)`（Room 更新）。
- 生效：上面的 Flow 收集 → `player.setPlaybackParameters(PlaybackParameters(speed, 1.0f))`。正在播的音频立即变速，不需要重新 prepare。
- 新建 Service 时，`PlaybackModule` 在 `setMediaItems` 之前先读一次 DB 的 speed 并 apply，避免前 1 秒用 1.0x。
- 禁止任何 `track.speed` 读写路径（代码评审项，`grep -r "track.speed"` 必须为空）。

### 6.10 播放状态机（显式定义，避免 undefined 行为）

```
NoSession --playAlbum--> Preparing --READY--> Playing <--pause/resume--> Paused
                                                 |
                                                 | onPlaybackStateChanged(ENDED)
                                                 v
                                              Ended
                                 ┌───────────────┴────────────────┐
                    有下一集且未触发本集结束                 无下一集
                                 │                                 │
                                 v                                 v
                   Media3 自动前进回 Playing                 Stopped（播放结束）
```

关键约束：
- `MediaItemTransition(reason=AUTO)` 且 `pauseAtEndOfMediaItems=false` → Media3 自动前进到下一集并继续播放；我们只在 `ENDED` 且 `hasNext=false` 时把 UI 置为"播放结束"。
- `Paused` 状态下用户再次 `play()` 回到 `Playing`，不会自动恢复之前因音频焦点丢失而暂停的播放。
- 播放错误（`onPlayerError`）→ `PlayerErrorState(trackId, message)`，UI 显示"该故事暂时无法播放"，**不停止整个队列**，提供"跳过此集"。
- 单一集文件失效（`FileNotFoundException` / 权限丢失）→ 标 `Unavailable`，`seekToNext` 自动跳过；若队列全部失效 → 停止并提示重新授权目录。

### 6.11 恢复播放（冷启动）

```
App 启动
 → MainActivity 连接 MediaController（异步，超时 5s）
 → 读取 play_record 全局最新一条
 → 若 Service 已在播放（进程未死，Activity 重建）→ 直接展示真实状态，忽略 DB
 → 若 Service 未在播放 → 首页"继续收听"卡片取该记录；不自动开播（避免孩子一开机就响）
```

**不做自动播放**：这是产品侧隐含的安全默认（避免半夜自动响），同时降低启动期音频焦点冲突。

---

## 7. UI 层详细设计

### 7.1 导航与路由

```
Scaffold (contentWindowInsets = WindowInsets(0,0,0,0))
├─ NavHost(start = "home")
│   ├─ "home"                     HomeScreen
│   ├─ "album/{albumId}"          AlbumDetailScreen（albumId: Long）
│   ├─ "album/{albumId}/edit"     AlbumEditScreen（albumId > 0 为编辑；albumId <= 0 为新建；进入前 ParentLock 校验）
│   ├─ "player"                   PlayerScreen（全屏，来自 MiniPlayer / 列表点击 / 继续收听）
│   ├─ "settings"                 SettingsScreen（进入前 ParentLock 校验）
│   └─ "import"                   ImportScreen（进入前 ParentLock 校验）
├─ bottomBar: MiniPlayerBar（当前路由 != player 且 playbackState.trackId != null 时显示）
└─ ParentLockDialog（顶层；ParentLockViewModel key = "parent_lock"）
```

路由参数只用 `Long albumId`，不用对象传递；`player` 路由不带参数，状态全部来自 `PlaybackConnection.state`（避免"路由里的 trackId 与实际播放不一致"这类经典 bug）。

实现说明（`ui/navigation/StoryBoxNavHost.kt`）：
- 进入受保护页面前（首页长按专辑、详情页编辑按钮、首页导入/设置入口）统一调用 `ParentLockViewModel.guard { navController.navigate(...) }`；验证通过后执行导航，取消保持原页面。
- 详情页单集长按同样先过家长锁再展示操作菜单；播放类操作（点行播放、播放全部/继续收听、下一集）不加锁。
- 首页/详情页的"播放"事件先交给 ViewModel 起播，仅当存在可播放单集时再导航到 `player`（`launchSingleTop = true`）；首页全局"继续收听"仅在有 `globalContinue` 时导航。
- 专辑编辑保存成功后 Toast"已保存"并 `popBackStack()`；删除专辑成功后 Toast 结果并 `popBackStack(Routes.HOME, inclusive = false)`。
- 新建专辑当前由导入流程内联创建（`ImportViewModel` 选择"新建专辑"输入名称）；`album/{0}/edit` 路由保留给新建专辑编辑模式（ViewModel 中 `albumId == null`）。
- `MainActivity` 在 `onStart` 调用 `playbackConnection.connect()`、`onStop` 调用 `disconnect()`，并在 API 33+ 请求 `POST_NOTIFICATIONS`。

### 7.2 各页面 UiState

以下为实际实现的 UiState（UiState/Event 与 Screen/ViewModel 同文件；文案由 UI 用 `strings.xml` 渲染，UiState 中只放结构化数据）：

```kotlin
// Home（HomeViewModel.kt）
data class HomeUiState(
    val loading: Boolean = true,
    val albums: List<AlbumCardUi> = emptyList(),
    val globalContinue: GlobalContinueUi? = null,
    val error: Boolean = false
)
data class AlbumCardUi(
    val albumId: Long, val name: String, val coverUri: String?,
    val ageRange: String, val trackCount: Int, val percent: Int,
    val finished: Boolean, val continueLabel: ContinueLabel
)
data class GlobalContinueUi(
    val albumId: Long, val albumName: String, val coverUri: String?,
    val trackId: Long, val trackTitle: String, val label: ContinueLabel
)

// AlbumDetail（AlbumDetailViewModel.kt；TrackRowUi 在 ui/component/TrackRow.kt）
data class AlbumDetailUiState(
    val loading: Boolean = true,
    val missing: Boolean = false,
    val albumId: Long = 0,
    val name: String = "", val coverUri: String? = null,
    val description: String = "", val ageRange: String = "",
    val tags: List<String> = emptyList(),
    val tracks: List<TrackRowUi> = emptyList(),
    val totalDurationMs: Long? = null,
    val percent: Int = 0,
    val continueLabel: ContinueLabel = ContinueLabel(ContinueKind.NONE),
    val actionMenu: ActionMenuUi? = null,
    val renameDialog: RenameDialogUi? = null,
    val deleteDialog: DeleteTrackDialogUi? = null,
    val sourceConfirm: SourceConfirmUi? = null,
    val message: AlbumDetailMessage? = null
)
data class TrackRowUi(
    val trackId: Long, val index: Int, val title: String,
    val durationMs: Long?, val progressPercent: Int,
    val completed: Boolean, val unavailable: Boolean,
    val isCurrent: Boolean, val hasError: Boolean = false
)

// AlbumEdit（家长锁保护，AlbumEditViewModel.kt）
data class AlbumEditUiState(
    val isNew: Boolean = false,
    val loading: Boolean = true,
    val missing: Boolean = false,
    val albumId: Long? = null,             // null = 新建
    val name: String = "", val description: String = "",
    val ageRange: String = "", val tagsText: String = "",
    val coverUri: String? = null,
    val albumTracks: List<Track> = emptyList(),
    val unassignedTracks: List<Track> = emptyList(),
    val saving: Boolean = false,
    val nameError: Boolean = false, val coverError: Boolean = false,
    val saveError: Boolean = false, val deleteError: Boolean = false,
    val deleteDialog: DeleteAlbumDialogUi? = null,
    val sourceConfirmCount: Int? = null,
    val done: Boolean = false,
    val deleteOutcome: DeleteOutcome? = null
)

// Player（PlayerViewModel.kt）
data class PlayerScreenState(
    val playback: PlaybackUiState = PlaybackUiState(),
    val showSpeedDialog: Boolean = false,
    val showTimerDialog: Boolean = false,
    val timerFinished: Boolean = false
)

// Settings（SettingsViewModel.kt）
data class SettingsUiState(
    val loading: Boolean = true,
    val speed: Float = 1.0f,
    val defaultSleepTimer: SleepTimerOption = SleepTimerOption.OFF,
    val parentLockEnabled: Boolean = true,
    val notificationGranted: Boolean = true,
    val versionName: String = ""
)

// Import（ImportViewModel.kt，详见 §5.5）
// ParentLock（ParentLockViewModel.kt）：题目 a/b、输入、错误次数、剩余冷却秒数等
```

### 7.3 页面与组件职责

| 页面 | 数据来源 | 关键交互 | 空/异常态 |
| --- | --- | --- | --- |
| Home | `albumRepository.observeAll()` + `trackRepository.observeAll()` + `playRecordRepository.observeAll()`（`combine`；卡片进度由 `AlbumProgressCalculator` 计算） | 点卡片→详情；长按→家长锁→专辑编辑；右上导入→家长锁→import；"继续收听"卡片→`playAlbum(albumId, trackId, position)` 并进入播放页 | 无专辑：引导点击右上角导入；加载异常：错误提示 + 重试按钮；全局继续收听仅当最新记录所属专辑仍有未听完进度时显示 |
| AlbumDetail | `albumRepository.observeById` + `trackRepository.observeByAlbum` + `playRecordRepository.observeByAlbum` + `playbackConnection.state`；文件可读性在 IO 线程用 `PermissionChecker` 检查 | 点行→播放（不可用行仅提示不播放）；长按→家长锁→操作菜单（重命名 / 上移 / 下移 / 移出专辑 / 删除单集）；顶部"播放全部"/"继续收听"/"再听一遍"；编辑入口→家长锁→AlbumEdit | 单集 `unavailable`：灰化 + "文件不可用"；专辑为空：提示到编辑页添加或导入；专辑不存在：提示并返回 |
| AlbumEdit | `AlbumEditUiState`（由 `albumRepository.getById` 预填 + `trackRepository.observeByAlbum` + `trackRepository.observeUnassigned` 驱动；新建时首次保存产生 albumId 后动态订阅专辑/未归类流） | 编辑名称/简介/适用年龄区间/标签；选封面（保存时复制到 `files/covers/album_{id}.jpg`，未设置时使用首集内嵌封面或占位图）；从"未归类单集"加入/移出专辑；删除专辑（确认弹窗逐项勾选"同时删除单集条目"→"同时删除源音频文件"，后者需二次确认） | 名称为空提示错误；封面读取失败提示重试；新建专辑保存时若封面复制失败，专辑记录与表单已保留（`isNew` 变为 false），可重试封面或继续添加单集/删除专辑 |
| Player | `PlayerViewModel` 合并 `playbackConnection.state` 与本地弹窗状态 | 播放/暂停、上一集/下一集、拖动进度（默认可用）、倍速弹窗、定时器弹窗（关闭/15/30/45/60/本集结束）、返回、进入专辑；定时结束 Snackbar 提示 | 播放错误：显示"该故事暂时无法播放"+ "跳过此集"；无当前单集：空状态与返回；未知时长显示"时长未知" |
| Settings | `settingRepository.observe()` + 通知权限状态（`ON_RESUME` 刷新） | 倍速单选（0.75x/1.0x/1.25x/1.5x/2.0x）、默认定时（关闭/15/30/45/60/本集结束）、家长锁开关、通知权限跳转、后台运行帮助、版本与离线说明 | 通知被拒：显示"未开启…"与"去开启"按钮 |
| Import | `ImportUiState`（`ImportViewModel`） | 选 SAF 目录→扫描→选择已有专辑/新建专辑→导入（进度、当前文件、"取消导入"）→结果；对"同名同大小"被跳过文件可点"仍然导入这些文件"；`FolderPicked` 由 UI 启动 SAF 选择器后回传 | 0 音频：提示目录无支持音频；扫描/权限/无专辑/名称为空/导入失败分别提示；取消后保留已入库批次并展示部分结果 |
| ParentLockDialog | `ParentLockViewModel.state`（`ParentLockController` 驱动） | 展示算术题、输入答案、确认/取消；错误提示剩余次数；3 次错误进入 30s 冷却并显示倒计时 | 输入为空提示；冷却期间禁用确认 |

### 7.4 家长锁交互契约

```kotlin
sealed interface ParentLockResult { data object Success; data object Cancelled }

// 触发点（统一走这一层，UI 不得自行放行）
class ParentLockGate(private val vm: ParentLockViewModel) {
    suspend fun require(): Boolean   // 弹算术题，答对 true；取消/超次 false
}
```

- 算术题：每次随机生成 `a + b`（a,b ∈ 10..49），用户输入答案后由代码直接校验是否等于 `a + b`；不落库、不存答案哈希，也无首次设置流程。
- 连续错误 3 次 → 30s 冷却（内存计时即可，不需持久化）。
- 家长锁默认开启（`parent_lock_enabled = 1`）。
- 保护范围：导入、专辑编辑（名称/简介/适用年龄区间/标签/封面）、删除专辑、删除单集、设置页进入。
- 不保护：首页浏览、进入专辑、播放、暂停、切集、拖动进度（避免孩子正常使用被拦）。

### 7.5 主题与可访问性

- Material 3，`lightColorScheme` 为唯一主题（V1.1 不做深色，PRD 列为后续）。
- 字号：正文 ≥ 16sp，标题 ≥ 20sp；触控目标 ≥ 48dp。
- 状态双编码：进度用"进度条 + 百分比文字"，完成用"✓ 图标 + 文案"，不只靠颜色。
- 每个图标按钮必须有 `contentDescription`（无障碍与自动化测试都用得上）。

---

## 8. 关键时序

### 8.1 导入时序

```
User → Home: 点导入
Home → ParentLockGate: require()
ParentLockGate → User: 算术题
User → ParentLockGate: 答对
Home → ImportScreen: OpenDocumentTree
User → System: 选目录
System → ImportVM: treeUri
ImportVM → SafImporter: persistPermission(uri)
ImportVM → AudioScanner: scan(uri)          [进度]
AudioScanner → ImportVM: List<AudioFileRef>
ImportVM → User: 选择「新建专辑/已有专辑」
ImportVM → MediaMetadataProbe: probe(each, 并发2)
ImportVM → DB: 每20条事务插入（track）
ImportVM → User: 结果页(成功/跳过/失败)
```

### 8.2 专辑续播时序

```
User → Home: 点「三国演义」卡片
Home → AlbumDetailVM: load(albumId)
AlbumDetailVM → PlayRecordDao: getLatestByAlbum(albumId)
PlayRecordDao → AlbumDetailVM: record(trackId, position)
AlbumDetailVM → TrackDao: getById(trackId) / getByAlbumOnce()
AlbumDetailVM → UI: continueEnabled, label "继续收听：第 32 集"
User → AlbumDetail: 点继续
AlbumDetail → PlaybackRepo: playAlbum(albumId, startTrackId, positionMs)
PlaybackRepo → Controller: setMediaItems(queue, index, position)
PlaybackRepo → Service: prepare()/play()
PlaybackRepo → ProgressSaver: 绑定当前 trackId, 启动 5s 循环
```

### 8.3 切集保存时序（防丢进度）

```
User → Player: 点下一集
Player → PlaybackRepo: next()
PlaybackRepo: saveNow(currentTrackId, player.currentPosition, duration)   ← 先存旧
PlaybackRepo → Controller: seekToNextMediaItem()
Controller → Service: onMediaItemTransition(newItem, AUTO/MANUAL)
Service → Connection: state 更新 trackId = newItem.mediaId
ProgressSaver: 旧 job 取消 → 新 job 绑定新 trackId
```

### 8.4 后台/锁屏

```
App 退后台
Activity onStop → PlaybackConnection: detachUi 轮询（保留 state flow）
Service: 前台服务通知仍在，播放继续
锁屏 → 系统从 MediaSession 渲染媒体控件（标题/封面/上一集/下一集）
点通知 → sessionActivity → MainActivity(singleTask) → 读当前状态
```

---

## 9. 并发、线程与生命周期

| 工作 | 调度器 | 说明 |
| --- | --- | --- |
| Room 读写 | `Dispatchers.IO`（Room suspend） | 事务包装用 `withTransaction` |
| SAF 扫描/探测 | `Dispatchers.IO` + `Semaphore(2)` | 不占 Default |
| 播放控制 | 主线程（MediaController 要求） | 调用点统一 `Main.immediate` |
| 进度保存 | `IO` | 5s 节流，失败吞掉 |
| 定时倒计时 | `Default` + `delay` | 1s 粒度，随 Service 存活 |
| UI 状态合并 | `viewModelScope` + `combine` | 避免在 Composable 内做 DB 查询 |

生命周期注意：
1. `PlaybackConnection` 由 Application 持有，`MediaController` 断连重连在 `MainActivity.onStart/onStop`；不要在 ViewModel 里持有 Controller（ViewModel 会被清）。
2. Service 被系统回收时，`MediaSession` 的连接由 Media3 负责重新拉起；App 侧只保证"重连后读 DB 恢复 UI"。
3. `ProgressSaver` 的 scope 使用 Service 的 `CoroutineScope(SupervisorJob + Main)`；`onDestroy` 时 `saveNow` + cancel。
4. 所有 `Flow.collect` 使用 `repeatOnLifecycle(STARTED)`，避免后台空转。

---

## 10. 错误处理与降级矩阵

| 错误 | 触发点 | 用户可见表现 | 系统行为 | 恢复手段 |
| --- | --- | --- | --- | --- |
| SAF 权限失效 | 启动校验/播放前 | 顶部横幅"目录授权已失效" | 单集置 `Unavailable` | 重新选目录并 takePersistable |
| 源文件被删除/移动 | MediaItem prepare 失败 | 行灰化 + "文件不可用" | 自动跳过该集，继续下一集 | 重新导入 |
| 解码失败（不支持的编码） | `onPlayerError` | "该故事暂时无法播放" | 不停止队列，仅该集失败 | 跳过 / 换格式重导 |
| 时长解析失败 | 导入 probe | "时长未知" | `duration_ms = null` | 播放时二次探测 |
| DB 写入失败 | 进度保存/导入 | 静默（进度可能回退 5s） | 记日志，不崩溃 | 下一次保存自动纠正 |
| 封面文件丢失 | Coil 加载失败 | 占位封面 | 不阻塞列表 | 重设封面 |
| 通知权限被拒 | Android 13+ | 设置页"去开启" | 播放正常，无媒体控件 | 用户手动授予 |
| 后台被系统清理 | 鸿蒙省电策略 | 播放中断 | 服务被杀 | 引导页 + 重开恢复进度 |
| MediaController 连接超时 | 冷启动 | 播放页显示"正在连接" | 5s 超时后提示重试 | 重连 |

统一结果封装：

```kotlin
sealed interface AppResult<out T> {
    data class Ok<T>(val data: T) : AppResult<T>
    data class Err(val code: ErrorCode, val message: String, val cause: Throwable? = null) : AppResult<Nothing>
}
enum class ErrorCode { IO, PERMISSION, DB, DECODE, UNKNOWN }
```

禁止裸 `try { } catch (e: Exception) { }`（空 catch 代码评审直接打回）；catch 必须带 `AppLog.e` 与 `ErrorCode`。

---

## 11. 安全与隐私实现

| 项 | 实现 |
| --- | --- |
| 无网络 | Manifest 无 INTERNET；CI 加检查：`aapt dump permissions` 不得出现 INTERNET |
| 无三方 SDK | `./gradlew :app:dependencies` 审查，禁止任何 analytics/ads/ad SDK |
| 本地数据 | Room 私有目录 + 应用 `filesDir` 封面；不导出到公共目录 |
| 家长锁 | 算术题由代码内存校验，答案不落库、不做持久化；`parent_lock_enabled` 仅保存开关 |
| 文件写入 | 仅读取 SAF 源文件；物理删除仅在用户显式勾选后调用 `DocumentsContract.deleteDocument` |
| 备份 | `allowBackup=false`，避免系统云备份把儿童收听数据带走 |
| 日志 | Release 关闭 debug 日志；不打印文件绝对路径（只打 `trackId`） |

物理删除实现（唯一允许写外部文件的路径）：

```kotlin
suspend fun deleteSourceFile(uri: Uri): Boolean = withContext(Dispatchers.IO) {
    try {
        DocumentsContract.deleteDocument(context.contentResolver, uri)
    } catch (e: Exception) {
        AppLog.e("deleteSourceFile", e); false
    }
}
```

- 仅当 `uri.authority == "com.android.externalstorage.documents"` 或 tree 授权内才调用；`file://` 类型不支持删除，直接返回 false。
- 返回 false → UI 提示"条目已移除，但源文件删除失败（可能无权限）"，条目保持已移除状态。

---

## 12. 性能设计

| 指标 | 目标 | 手段 |
| --- | --- | --- |
| 冷启动到首页 | ≤ 2s（目标机） | 首页只查 album 列表 + 进度聚合（Room 索引）；封面 Coil 异步 + 占位；不做启动期全量扫描 |
| 列表滚动 | 60fps | `LazyVerticalGrid` + `key = albumId`；封面按显示尺寸采样（Coil `size()`） |
| 起播延迟 | ≤ 2s（本地） | `setMediaItems` 后用 `prepare()` 而非 `prepare()+play()` 串行；同专辑内切集复用队列，不重建 |
| 切集 | ≤ 500ms | 预加载：队列已 set 时 `seekToNext` 即可 |
| 内存 | 稳态 < 150MB | 不缓存音频；封面内存缓存上限 25%（Coil 默认）；`MediaMetadataRetriever` 用后立即 release |
| 电量 | 后台 1 小时耗电可控 | 后台停止 500ms 轮询；仅 5s 进度采样；通知不自定义高频刷新 |
| DB 写入 | 不抖动 | 进度写 5s 节流 + 位置去重；导入批量事务（20/次） |
| 大库 | 100 专辑 / 500 集 | 列表分页非必需（数据量小），但禁止在 Composable 内做全表查询 |

---

## 13. 兼容性与真机适配（HarmonyOS 4.2.0）

### 13.1 版本行为差异 checklist

| 系统版本 | 关注点 | 处理 |
| --- | --- | --- |
| Android 8（26） | 通知渠道必须创建 | `NotificationChannel("playback", ...)`，低重要性 |
| Android 11（30） | 分区存储强制 | 全部 SAF，无 `WRITE_EXTERNAL_STORAGE` |
| Android 12（31） | 前台服务启动限制；通知 trampoline 限制 | 播放由用户点击触发；`PendingIntent` 用 `FLAG_IMMUTABLE` |
| Android 13（33） | `POST_NOTIFICATIONS` 运行时权限 | 首次进播放或设置页时请求；拒绝不阻断播放 |
| Android 14（34） | `foregroundServiceType=mediaPlayback` 必填且需对应权限 | Manifest 已声明；启动前检查类型合规 |
| Android 15（35） | 前台服务超时/更严格后台限制 | 播放由前台交互启动；保持 MediaSession 合规 |

### 13.2 鸿蒙专项

- 鸿蒙 4.2 的安卓兼容层常见为 Android 12（API 31），`minSdk 26` 覆盖；以真机"关于本机"为准。
- 需引导用户：应用启动管理 → 允许自启动/后台活动；电池优化 → 不限制；通知 → 允许。
- 设置页提供"后台运行帮助"（纯文本 + 步骤图，无深链跳转，避免厂商 ROM 差异导致崩溃）。

---

## 14. 构建、签名与发布

### 14.1 版本与构建类型

| 类型 | 用途 | 配置（当前 / 待实现） |
| --- | --- | --- |
| debug | 日常开发 | 当前无 `applicationIdSuffix`；`.debug` 后缀为发布阶段待实现，用于与 release 共存 |
| release | 家庭安装 | 当前已启用 AGP 9 `optimization { enable = true; packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**") }`；签名配置与 `versionName = "1.1.0"` 属发布阶段待实现 |

### 14.2 R8 / Keep 规则要点

keep 规则文件位于 `app/src/main/keepRules/*.keep`（AGP 会合并该目录下所有规则文件传给 R8），**不使用** `proguard-rules.pro`。建议规则：

```proguard
-keep class com.storybox.data.entity.** { *; }     # Room 实体反射
-keepclassmembers class * extends androidx.media3.session.MediaSessionService { *; }
-keep class androidx.media3.** { *; }              # 保守起见，Media3 混淆规则易踩坑
```

### 14.3 签名（发布阶段待实现）

```bash
keytool -genkeypair -v -keystore storybox-release.jks -alias storybox \
  -keyalg RSA -keysize 2048 -validity 10000
```

- 当前 `app/build.gradle.kts` 尚未配置 `signingConfigs`，落地签名时一并补上。
- keystore 与密码不入 Git；落地签名时需将 `*.jks`、`keystore.properties` 加入 `.gitignore`（当前尚未加入）。
- `signingConfigs.release` 从 `keystore.properties` 读取，缺失时 release 构建失败（避免误产物）。

### 14.4 发布流程

1. `./gradlew :app:assembleRelease`
2. `apksigner verify --print-certs app-release.apk`
3. 真机安装 → 跑 §15.3 冒烟清单
4. 打 tag：`git tag v1.1.0 && git push --tags`（仅在仓库初始化 git 后执行；当前目录尚未初始化 git）

---

## 15. 测试设计

### 15.1 单元测试（JVM）

已实现以下 JVM 单测（`app/src/test/java/com/storybox/`，共 7 个测试类、68 个用例；曾通过 `:app:testDebugUnitTest`）：

| 测试类 | 覆盖 |
| --- | --- |
| `domain.usecase.AlbumProgressCalculatorTest` | `computePercent`（全时长已知/部分未知/零集/全完成/超 100 截断）、完成判定、续播标签（继续/已听完/无记录）、`lastTrack` 选取、95% 完成边界 |
| `playback.ProgressSaverTest` | 5s 节流、位置去重（<1s 不写）、95% 完成判定（position=0, isCompleted=true）、切集/新曲立即写入、快照读取容错 |
| `playback.SleepTimerControllerTest` | 倒计时到期暂停并清空、取消、`TRACK_END` 持久化与绑定、`restore()` 恢复剩余/过期清理、`handleTrackEndReached` 回调 |
| `data.importer.DuplicateResolverTest` | SameUri / SameNameAndSize / None |
| `data.importer.NaturalOrderTest` | `第2集` < `第10集`、数字前缀/大小写/混合文本排序 |
| `domain.parentlock.ParentLockControllerTest` | 题目范围 a,b∈10..49、答案校验、错误 3 次进入 30s 冷却、冷却后恢复、输入清洗、取消 |
| `domain.usecase.DeleteUseCasesTest` | 删除单集默认仅删条目并清理播放记录；勾选删源文件后有/无失败计数；删除专辑默认保留单集与记录（albumId→null）；勾选删除单集条目；再勾选源文件删除；封面清理 |

测试 fake 位于 `testing/Fakes.kt`（内存版 Album/Track/PlayRecord/Setting Repository 与 SourceFileDeleter）；依赖 `kotlinx-coroutines-test`（`runTest` + `backgroundScope` + 可注入 `TimeSource`），无 Android 依赖。Room/Robolectric 集成测试尚未落地（见 §15.2、§18）；新增 DB schema 变更时仍需提供 Migration + migration 测试。

### 15.2 仪器/UI 测试

| 用例 | 断言 |
| --- | --- |
| 导入测试目录（预置 fixture） | 生成专辑与 N 集，DB 计数一致 |
| 续播：两专辑交叉播放 | 各自位置独立、杀进程后仍正确 |
| 删除单集 | 默认 DB 移除且源文件存在；勾选+确认后文件不存在 |
| 删除专辑 | 默认专辑删除、单集转为未归类且源文件存在；勾选删除单集+源文件并二次确认后，DB 记录与文件均不存在 |
| 倍速 | 设置 1.5x → 重启 → 仍显示 1.5x，且 `track` 无 speed 字段 |
| 家长锁 | 错误 3 次后冷却；正确后进入设置 |
| 播放错误 | 注入损坏文件 → 显示失败提示且可跳过 |

> 实现现状：已实现 `OfflineManifestInstrumentedTest`（校验 `applicationContext is StoryBoxApp`、最终声明的权限不含 `INTERNET` / `ACCESS_NETWORK_STATE`），并通过 `:app:compileDebugAndroidTestKotlin` 编译；其余需要设备/模拟器的仪器与 UI 测试尚未编写，也未在本环境执行（`connectedDebugAndroidTest` 需连接设备）。单元测试与构建门禁可在无设备环境执行。

### 15.3 真机冒烟清单（每版必跑）

1. 安装/覆盖安装/卸载重装均正常。
2. 选目录 → 导入 20 个文件 → 结果计数正确。
3. 杀进程重开 → 目录仍可读、专辑仍在。
4. 播放 → 锁屏 → 通知栏暂停/下一集。
5. 播放中断（拔耳机）→ 自动暂停。
6. 来电 → 暂停；挂断 → 不自动播放。
7. 全局倍速 1.5x → 立即生效 → 重开仍生效。
8. 定时关闭 15 分钟（可临时改 30s 验证）→ 到点暂停。
9. 两个专辑各听不同集 → 首页进度分别正确。
10. 删除单集（不勾选）→ 文件仍在；勾选 → 文件已删（仅 documents 类型）。
11. 删除专辑（不勾选删单集）→ 单集转为未归类且源文件仍在；勾选删单集+源文件并二次确认 → 记录与文件均删除。
12. 家长编辑专辑简介/年龄区间/标签/封面 → 重启保留；家长锁答错 3 次 → 30 秒冷却。
13. 后台 1 小时持续播放不被杀（鸿蒙允许后台后）。
14. 无网络状态全流程可用（飞行模式）。

---

## 16. 编码规范与评审清单

### 16.1 规范

- Kotlin 官方风格 + 4 空格缩进；禁止通配符 import。
- 所有公开 API 显式返回类型；`suspend` 函数不得捕获 `CancellationException`。
- Composable 一律 `@Composable fun X(state: XUiState, onEvent: (XEvent) -> Unit)`，不在内部持有可变业务状态。
- 禁止在 UI/ViewModel 内 `Thread.sleep`、`runBlocking`。
- 所有字符串走 `strings.xml`（便于后续若要多语言）。

### 16.2 代码评审硬门槛

- [ ] 全仓 `grep -rn "ExoPlayer.Builder"` 只出现在 `PlaybackModule`
- [ ] 全仓无 `INTERNET` 权限、无 ads/analytics 依赖
- [ ] `track` 实体无 `speed` 字段，无任何读写
- [ ] 无空 catch；每个 catch 有日志 + ErrorCode
- [ ] DAO 调用只出现在 repository/usecase
- [ ] 新增 DB 变更同时提供 Migration + MigrationTest
- [ ] 删除路径：DB 移除与物理删除严格分离，物理删除需双重确认

---

## 17. 开发排期（技术视角）

| 阶段 | 交付物 | 出口条件 |
| --- | --- | --- |
| P0 骨架 | 工程、Application、DI、DB 空实现 | Release/Debug 可安装，DB 可打开 |
| P1 数据层 | 4 表 + DAO + Repository + 单测 | 单测绿，schema 导出成功 |
| P2 导入 | SAF + 扫描 + 探测 + 去重 + 导入页 | 20 文件导入成功，重开可读 |
| P3 列表 | 首页封面墙 + 专辑详情 + 编辑/移动 | 列表滚动流畅，DB 一致 |
| P4 播放内核 | Service + Controller + 队列 + 通知 | 后台/锁屏可播，切集正常 |
| P5 续播 | 进度保存 + 单集/专辑续播 + 首页进度 | 两专辑交叉续播正确 |
| P6 设置 | 倍速 + 定时 + 家长锁 + 后台帮助 | 冒烟清单 1–14 全通 |
| P7 打磨 | 异常态、性能、真机适配、签名 | 鸿蒙真机验收通过 |

---

## 18. 遗留与后续技术议题

| 编号 | 议题 | 影响 | 建议 |
| --- | --- | --- | --- |
| T1 | 一个故事多历史记录（如"多孩子/多设备"） | `play_record` 需加维度列 | V2.0 前重构为 `(trackId, profileId)` |
| T2 | 大目录导入（>2000 文件）阻塞 UI | 导入体验 | 迁移 WorkManager + 前台通知进度 |
| T3 | 章节分段（长音频内切分） | 模型需 `chapter` 表 | V1.1 评估，不改 `track` 结构则用 `startMs/endMs` 扩展 |
| T4 | 局域网导入 | 与"仅 SAF"约束冲突 | 属 V2.0 产品决策，当前禁止实现 |
| T5 | 鸿蒙深度后台保活 | 播放连续性 | 只做引导，不做违规保活（合规风险） |
| T6 | 数据库迁移策略 | 升级丢数据风险 | 每次 schema 变更强制 Migration + 测试 |

---

## 19. 实施现状与偏差记录（2026-12-28）

MVP（阶段 0–6）已实现并完成构建验证，以下记录实际落地时对前文设计的有意调整/补充：

1. **播放辅助组件归属 Service**：`ProgressSaver`、`SleepTimerController`、`SettingsObserver`、`StoryAudioFocusManager` 均由 `PlaybackService` 持有并直接操作唯一 `ExoPlayer`；`PlaybackConnection` 只通过 `MediaController` 观察状态和下发命令。原因：后台播放期间 Activity/Connection 可断开，且进度保存、定时暂停、倍速生效、音频焦点都需要真实播放器实例。详见 §6.1、§6.6、§6.8、§6.9。
2. **`PlaybackRuntime` 进程内共享**：新增 `playback/PlaybackRuntime.kt`，以 `MutableStateFlow<SleepTimerState>` 与 `MutableSharedFlow<Unit>` 让 Service 把定时器状态与"定时已结束"瞬时事件同步给 `PlaybackConnection`/播放页 Snackbar；跨进程恢复仍只依赖 `app_setting.sleep_timer_deadline`。
3. **自定义会话命令**：`PlaybackService.onConnect` 注册 `SAVE_NOW`（切集/换队列前保存旧集）与 `SET_SLEEP_TIMER`（设置定时器）两个 `SessionCommand`；`onCustomCommand` 未识别命令返回 `SessionError.ERROR_NOT_SUPPORTED`。
4. **默认定时器**：`PlaybackConnection.applyQueue` 首次起播新队列时，若定时器当前为 `Off` 且 `app_setting.default_sleep_timer != OFF`，自动下发对应 `SET_SLEEP_TIMER`。
5. **导入实现**：领域接口 `AudioImportRepository` 由 `data/importer/SafImporter` 实现（`persistAndScan` / `importIntoAlbum`）；`ImportProgress` 增加 `duplicateFiles`，`ImportSummary` 增加 `skippedDuplicates`；扫描结果自然排序，标题优先使用元数据标题（无则文件名去扩展名）；元数据探测失败的文件仍入库（时长未知）；内嵌封面仅在专辑无封面时使用；每 20 条一批提交，取消保留已提交批次；`同 URI` 静默跳过，`同名+同大小` 默认跳过并可在结果页显式"仍然导入"。
6. **构建细节**：KSP 固定为 `2.3.16`（KSP1 独立版本线，`2.2.10-2.0.2` 与 AGP 9 内置 Kotlin 不兼容）；新增 `androidx.documentfile:documentfile:1.1.0` 与 `androidx.compose.material:material-icons-core`；因 `material-icons-core` 无 Pause/SkipNext/SkipPrevious，使用 `ui/theme/PlayerIcons.kt` 中的自绘 `ImageVector`。
7. **Manifest 合并清理**：Media3 通过清单合并带入 `ACCESS_NETWORK_STATE`，在 `AndroidManifest.xml` 用 `tools:node="remove"` 显式移除；最终 APK 额外含有 Media3 自动加入的 `WAKE_LOCK` 与动态接收器权限，无 `INTERNET`/`ACCESS_NETWORK_STATE`。`backup_rules.xml`、模板 `colors.xml` 已删除。
8. **家长锁路由层实现**：由顶层 `ParentLockViewModel`（`ParentLockController`）和 `ParentLockDialog` 实现，路由层对进入受保护页面的导航与受保护事件调用 `guard {}`；题目在内存生成/校验，不落库；连续 3 次错误冷却 30s。
9. **单集操作菜单**：长按单集先过家长锁，再展示操作菜单（重命名 / 上移 / 下移 / 移出专辑 / 删除单集）；删除单集弹窗含"同时删除源音频文件"复选框与二次确认。
10. **专辑编辑**：
    - 新建专辑由导入流程内联创建（选择"新建专辑"并输入名称）；`AlbumEditViewModel` 支持 `albumId == null` 的新建模式（`album/{0}/edit` 路由预留）。
    - 保存语义：新建时先创建专辑行，再复制封面；若封面复制失败，专辑行保留（`isNew` 动态变为 false），页面停留并提示封面错误，用户可重试保存、继续添加/移出单集或删除专辑。
    - 保存成功 Toast"已保存"并返回上一页；删除专辑成功后回到首页。
11. **删除安全**：`AndroidSourceFileDeleter` 仅允许 `com.android.externalstorage.documents` 或已持久授权 tree 下的 `content://` URI，`file://` 一律拒绝；删除专辑/单集时 DB 行移除与物理删除严格分离，物理删除必须显式勾选并二次确认；失败计数通过 `DeleteOutcome`/消息反馈，不中断其余删除。
12. **首页全局继续收听**：取 `play_record.updated_at` 全局最新记录；仅当该记录所属轨道仍归属某专辑且该专辑的续播标签为 `ContinueKind.CONTINUE` 时展示卡片，点击后按该专辑进度续播（不自动开播）；不归属专辑或专辑已听完时不展示。专辑卡片/详情页的续播标签由 `AlbumProgressCalculator` 计算，文案在 UI 层用字符串资源渲染。
13. **错误态**：`PlaybackUiState` 增加 `error: PlayerErrorState?`（播放错误不停止队列，播放页提供"跳过此集"），`TrackRowUi.hasError` 标记出错单集；`AlbumDetailViewModel` 在 IO 线程检测文件可读性并标记 `unavailable`，不可用单集点击仅提示不播放。
14. **测试现状**：JVM 单测 68 个用例全部通过（详见 §15.1）；`OfflineManifestInstrumentedTest` 已编写并通过 androidTest Kotlin 编译，未在无设备环境下执行。Room 集成/迁移测试与其余仪器 UI 测试待补充；当前 schema 为 v1 初始版本，无 Migration 需求；禁止 `fallbackToDestructiveMigration`。
15. **验证门禁**：`$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'` 下执行 `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug` 全部成功；`aapt dump permissions` 已核对无网络权限；全仓 `ExoPlayer.Builder` 仅出现在 `PlaybackModule.kt`；UI 无 `androidx.room.*`/`androidx.media3.exoplayer.*` 导入；`track` 无 speed 字段、无 `childId` 列。
16. **按目录建集导入**（2026-12-31）：`AudioScanner.scanDirectories` 递归扫描，每个“直接含音频的目录”（含多层嵌套，深度上限 8）生成一个 `DirectoryAudio` group，目录名即故事集名，根目录散落音频用根目录名建组；`SafImporter.importDirectories` 逐个 group 建集/导入，空集回滚删除。**按名称合并**：`AlbumDao/AlbumRepository` 新增 `findByName(name)`，导入时目录名命中已有同名故事集则复用其 id 追加导入（去重基于该专辑内部，已有的同 URI/同名同大小文件被跳过），未命中才新建；结果页区分展示“创建/并入/跳过空集”数量。**目录内封面自动识别**：`AudioScanner.coverPriority(fileName)` 识别 `cover`/`folder` 前缀（忽略大小写）+ 图片扩展名（jpg/jpeg/png/webp），优先级 cover>folder、jpg>jpeg>png>webp；命中封面写入 `DirectoryAudio.coverUri`，`importDirectories` 仅在本次**新建**故事集时用 `CoverStore.copyImageToCover` 落盘封面，复用已有同名集不覆盖其封面。I/O 延迟优化：`PermissionChecker.readableRoots()` 一次读取持久权限，`isReadable()` 用 `DocumentsContract` 文档 id 前缀判断文件是否落在某 tree 下，替代原先逐条 `openInputStream`（120 集打开从 10s+ 降到近即时），`AlbumDetailViewModel` 的 availability 独立成流并 `onStart { emit(emptyMap()) }` 让首屏不阻塞。

---

*本文档与 PRD V1.2 配套使用：产品规则看 PRD，实现细节看本文档。任何偏离本文档的实现，需在 PR 描述中说明理由并回写本文档。*