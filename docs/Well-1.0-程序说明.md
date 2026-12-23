# Well-1.0 程序说明（文本由 AI 生成）

| 项       | 值                                                                           |
| ------- | --------------------------------------------------------------------------- |
| 适用版本    | Well-1.0（versionCode 1；第一个正式开源版）                                            |
| 客户端接口版本 | `CLIENT_API_VERSION = 7`                                                    |
| 服务端接口版本 | `API_VERSION = 7`                                                           |
| 服务端版本   | `SERVER_VERSION = "Well-1.0"`（与客户端同号；`/ping` 回包 `version`、启动横幅与只读管理页副标题同显示） |
| 服务政策版本  | `PRIVACY_VERSION = 1`（文本由 AI 生成）                               |
| 成文日期    | 2026-12-22                                                                  |
| 对应源码包   | `Well-1.0-源码`（客户端主源码 + 单元测试 + 构建文件 + 服务端运行程序 + 当前版本说明）                      |

本文只描述 **Well-1.0 这一版**的代码：第 0 章怎么用这份文档、怎么编译与运行，第 1 章工程总览，  
第 2 章数据层，第 3 章领域纯函数，第 4 章状态中枢 `WellViewModel`，第 5 章界面层，  
第 6 章服务端 `server.mjs`，第 7 章六条关键链路，第 8 章代码里写死的边界与坑。

> 版本号、常量、依赖版本、文件清单按源码包核对。文中出现的代码位置以**符号名**  
> （文件名 / 类名 / 函数名）为准，`文件:行号` 只用于帮助大致定位。

## 第 0 章 这份文档怎么用

### 0.1 读者是谁

**要改这个 App 的人**——不是用户。默认你已经会 Kotlin、看得懂 `data class` 与 `suspend`，  
但**没读过这份代码**。所以本文不解释语法，只解释「为什么这里要这么写」和「改这里会连带坏哪里」。

### 0.2 怎么用：按链路查，不要按文件查

遇到一个具体问题（「用户说打卡按钮点了没反应」），按下面这条链从上往下查，**每一层都能独立定位**：

```
点了一个按钮
  ↓ ① 界面层（ui/，本文第 5 章）
     Composable 里调了哪个 vm.xxx()
  ↓ ② 状态中枢（domain/WellViewModel.kt，本文第 4 章）
     方法做什么校验、改哪些字段、要不要联网
  ↓ ③ 数据层（data/，本文第 2 章）
     落盘怎么写的（Store）、报文怎么拼的（Wire）、错误怎么翻成人话的（Net.friendly）
  ↓ ④ 纯函数（domain/ 其余文件，本文第 3 章）
     这颗按钮背后的规则本身（积分怎么算、日期怎么判、排序怎么排）
```

**判断该改哪一层的口诀**：

| 症状                 | 大概在                                            |
| ------------------ | ---------------------------------------------- |
| 数字算错了（分数、连续天数、完成率） | 第 3 章的纯函数。**不要**在界面里改，界面里不该有业务算式               |
| 点了没反应 / 按钮不灰       | 第 4 章：`busy` 有没有举起来、`commit()` 有没有被调到          |
| 重启后数据变样 / 丢数据      | 第 2 章：`Store` 的三态读盘、`quiet` 参数                 |
| 提示文案莫名其妙           | 第 2 章：`Net.friendly()` 与各处 `ActResult.message` |
| 布局 / 动画 / 键盘遮挡     | 不在这份文档里                                        |

### 0.3 与《使用说明》的分工

|        | 《Well 使用说明》  | 本文（程序说明）                                 |
| ------ | ------------ | ---------------------------------------- |
| 回答     | 怎么点          | 为什么这样、代码在哪                               |
| 读者     | 用户           | 维护者                                      |
| 遇到「积分」 | 在哪打开、怎么选起算日  | `pointsSince` / `deductSince` 各存什么、为什么分开 |
| 遇到「补卡」 | 在哪个面板、能不能补今天 | 补卡为什么一定是「晚」，为什么 `makeupScore` 只影响之后的卡    |

**两份文档冲突时以代码为准。** 界面行为的问题以《Well-1.0-使用说明.md》为准；  
本文站在维护者视角讲实现，只对应 Well-1.0 这一版源码包。

### 0.4 一条硬规矩

**每个断言都要能落到行号或符号名。** 本文写「补卡默认算 1 分」，就一定注明是  
`data/Model.kt#AppData.makeupScore = true` 加 `domain/WellViewModel.kt#makeUpCheck` 里的  
`if (d.makeupScore) 1.0 else 0.0`。看到没有出处的数字，当它是错的。


### 0.5 编译与运行

#### 0.5.1 编译 Android 客户端

**环境要求**（Windows 下用命令行或 PowerShell；Linux / macOS 同理）：

| 项           | 要求                                                                                            |
| ----------- | --------------------------------------------------------------------------------------------- |
| JDK         | JDK 17 及以上（本工程用 JDK 21 验证过），设 `JAVA_HOME`，并把 `%JAVA_HOME%\bin` 加进 `PATH`                      |
| Android SDK | 设 `ANDROID_HOME`（`ANDROID_SDK_ROOT` 同值）；`platforms;android-36`、`build-tools` 齐备               |
| Gradle      | 用工程自带的 wrapper：`gradlew.bat`（Windows）/ `./gradlew`（Linux、macOS）；版本 `8.14.3`，wrapper 首次运行会自行下载 |
| 签名文件        | 工程根目录的 `keystore.properties` 与 `.jks` 密钥库（**不在源码包里**，见下）                                      |

**在 PowerShell 里设环境变量（只对当前窗口生效）**：

```powershell
$env:JAVA_HOME = "C:\path\to\jdk-21"
$env:ANDROID_HOME = "C:\path\to\android-sdk"
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:ANDROID_USER_HOME = "C:\path\to\android-user"   # 建议单独指定，避免与别的工程共用调试签名
$env:GRADLE_USER_HOME = "C:\path\to\gradle-home"     # 可选，指定 Gradle 缓存目录
```

**构建 release 包**（在源码包根目录，即 `gradlew.bat` 所在目录）：

```powershell
.\gradlew.bat assembleRelease --no-daemon
```

- 产物：`app\build\outputs\apk\release\app-release.apk`（需要发送给别人的正式包就是它）。
- 只想本机调试可以跑 `assembleDebug`，产物在 `app\build\outputs\apk\debug\`；**debug 包不可对外分发**。
- 第一次构建需要联网下载依赖（或事先准备好对应的 Gradle / Maven 缓存）。

**`keystore.properties` 的写法**（放在工程根目录，**不要提交、不要放进源码包**）：

```properties
storeFile=../keys/well-release.jks
storePassword=你的密钥库口令
keyAlias=你的别名
keyPassword=你的密钥口令
```

- 工程用 `readFlatProps()` 逐行解析这四个键（按第一个 `=` 切分，去掉 UTF-8 BOM），  
  不走 `java.util.Properties.load`，所以路径里的反斜杠不会被当转义符吞掉。
- **没有 `keystore.properties` 或密钥库读不出来时，release 构建会直接失败**：`doFirst` 先拦一次，  
  `packageRelease` 的 `doLast` 再把刚写出的未签名产物删掉——不会留下一个看起来成功、其实装不上的包。
- 仅本机调试想强行产出未签名包时才用 `-PallowUnsignedRelease=true`；这种包装不到手机上。

**构建完成后核对三件事**：

```powershell
# 1) 签名证书指纹应当是你自己的证书（发布包必须是同一张证书，才能覆盖安装旧版）
& $env:ANDROID_HOME\build-tools\<版本>\apksigner.bat verify --print-certs app\build\outputs\apk\release\app-release.apk

# 2) release 包不可调试：这条命令应当没有任何输出
& $env:ANDROID_HOME\build-tools\<版本>\aapt.exe dump xmltree app\build\outputs\apk\release\app-release.apk AndroidManifest.xml | findstr debuggable

# 3) 安装到已连接的手机（覆盖安装保留数据）
adb install -r app\build\outputs\apk\release\app-release.apk
```

**单元测试**（纯 JVM，不需要手机）：

```powershell
.\gradlew.bat testDebugUnitTest --rerun-tasks
```

- 共 **535** 条：data 78 条、domain 453 条、ui 4 条。
- 一定要带 `--rerun-tasks`：不带时 Gradle 可能直接取上次的缓存结果，改了代码也不会重新跑。
- 报告在 `app\build\reports\tests\testDebugUnitTest\index.html`。
- 测试源码在 `app/src/test/java/com/ruomu/well/`，共 43 个文件；其中一部分是「源码守护测试」——  
  直接读 `app/src/main/...` 的文本做断言（例如地址校验的顺序、默认值不能回潮），改代码时别绕过。

#### 0.5.2 启动服务端

服务端在 `server/` 目录，**零第三方依赖**，只需要 **Node.js 18 或更高版本**（用到了 `node:http` / `node:fs` / `node:crypto` / `node:path` / `node:url` / `node:os`）。三个文件：

| 文件                  | 用途                                              |
| ------------------- | ----------------------------------------------- |
| `server/server.mjs` | 服务端全部代码（`API_VERSION = 7`）                      |
| `server/启动服务器.cmd`  | Windows：**双击运行**。文件是 GBK 编码，别另存成 UTF-8          |
| `server/start.sh`   | Linux / macOS：`chmod +x start.sh && ./start.sh` |

**Windows**：装好 Node.js 18+ 后双击 `启动服务器.cmd`，窗口保持打开（关掉窗口 = 停止服务器）。  
**Linux / macOS**：在 `server` 目录执行：

```sh
chmod +x start.sh
./start.sh
```

也可以在任何目录直接 `node server.mjs`（两个脚本都会先切到自己所在的目录，保证 `data.json` 落在同一个文件夹）。

- 启动后看窗口里打印的 **「手机请填：http://…」** 那一行，把这个地址填进 App 的服务器地址。
- 默认监听 `DX_HOST=0.0.0.0`（同一 Wi-Fi / 局域网里的手机可以直接连）；要在外网用，见 6.1.4 / 6.1.5 的 `DX_PUBLIC=1` + `DX_PUBLIC_URL` + `DX_ADMIN_KEY`（`启动服务器.cmd` 顶部有注释示例）。
- 运行期会在 `server/` 目录生成：`data.json`（全部数据）、`backups/`（自动备份）、`images/`（任务与头像图片）。  
  迁移或备份服务器时，**这三个一起拷走**。
- 其它可选环境变量（`DX_PORT`、`DX_PUBLIC`、`DX_NO_ASK` 等）见 6.1.1。

---

## 第 1 章 工程总览


### 1.1 技术栈与版本（读自 `app/build.gradle.kts` 与 `gradle/libs.versions.toml`）

| 项 | 值 | 出处 |
| --- | --- | --- |
| AGP | `8.13.2` | `libs.versions.toml#versions.agp` |
| Gradle | `8.14.3`（wrapper 的 `distributionUrl` 指向官方 `gradle-8.14.3-bin.zip`） | `gradle/wrapper/gradle-wrapper.properties` |
| Kotlin | `2.2.21` | `versions.kotlin` |
| Compose BOM | `2026.06.00` | `versions.composeBom` |
| compileSdk / targetSdk | `36` | `app/build.gradle.kts#android` |
| minSdk | `24`（安卓 7.0） | 同上 |
| versionCode / versionName | `1` / `"Well-1.0"` | 同上（versionCode 从 Well-1.0 起重新计数） |
| Java 源码/目标兼容 | `JavaVersion.VERSION_17` | `compileOptions` |
| jvmTarget | `JVM_17` | `kotlin.compilerOptions` |
| activity-compose | `1.12.4` | `versions.activityCompose` |
| lifecycle | `2.10.0` | `versions.lifecycle` |
| core-ktx | `1.18.0` | `versions.coreKtx` |
| core-splashscreen | `1.2.0` | `versions.splashscreen` |
| material-icons-core | 不写版本，由 BOM 锁（注释写明是 `1.7.8`） | `libs.versions.toml` 注释 |
| 单测 | 只有 `junit:junit:4.13.2`，`testImplementation` | `dependencies` |

三条与版本有关的工程约定：

1. **`isMinifyEnabled = false`**——项目本身开源，混淆藏不住东西（`build.gradle.kts` 注释原话）。
2. **release 必须有签名**，否则构建直接失败。这是**两道闸**：
   - `assembleRelease` / `bundleRelease` 的 `doFirst`（早失败、省时间）；
   - `packageRelease` / `packageBundleRelease` 的 `doLast`——因为 `packageRelease` 是
     `assembleRelease` 的**依赖**，先跑完并把 `app-release-unsigned.apk` 写进
     `outputs/apk/release/`，之后 `doFirst` 才抛异常。构建是 FAILED，但产物已经躺在目录里了，
     CI 只要取目录就拿到一个装不上的包。所以第二道闸把刚生成的 `.apk` / `.aab` **删掉**再抛错。
   - 想强行出未签名包：`-PallowUnsignedRelease=true`。
3. **`keystore.properties` 不用 `java.util.Properties.load`**，用 `readFlatProps()` 自己逐行切第一个 `=`。
   原因是 `Properties` 把反斜杠当转义符：`storeFile=<你的目录>\a.jks` 读出来是 `<你的目录>a.jks`，
   而且这一步发生在 `load()` 内部，之后再 `replace('\\','/')` 已经救不回来。
   `readFlatProps()` 还额外削掉了 UTF-8 BOM（`\uFEFF`），因为 `trim()` 不去 BOM，
   第一行的 key 会变成 `"\uFEFFstoreFile"`，报错信息里完全看不出是 BOM。


### 1.2 目录结构与每个包的职责

```
app/src/main/java/com/ruomu/well/
├── MainActivity.kt        单 Activity，setContent 之前先 Palette.apply 上色
├── data/                  数据层：结构、存储、网络、报文、更新、番茄钟底座
├── domain/                领域层：纯函数 + 唯一状态中枢
├── service/               PomodoroService（前台服务 + 系统计时器通知）、TaskReminder（任务快结束提醒：闹钟 + 通知 + 广播接收器）
├── ui/                    界面层（本文不覆盖）
└── res/                   mipmap 图标、xml/network_security_config.xml、values
```

`data/` 每个文件的职责（行数按源码包实测）：

| 文件 | 行数 | 职责 | 碰 Android？ |
| --- | --- | --- | --- |
| `Model.kt` | 648 | 全部数据类与常量；`customServer()` / `serverBase()` / `hasServer()`；`CLIENT_API_VERSION` | 否 |
| `Store.kt` | 1244 | SharedPreferences + org.json 整份读写、多账号、三态读盘、序列化；`PRIVACY_VERSION` | 是 |
| `AppCipher.kt` | 107 | 凭据字段落盘加密：AndroidKeyStore 里的 AES-256-GCM 密钥，只包 token / 密码散列 / 手机号 / 身份码；解不开按「没有」处理，任务数据不受影响 | 是 |
| `Identity.kt` | 203 | 身份码生成/规整、PBKDF2 散列与校验、base64url（手写） | 否（纯 JVM，可单测） |
| `ImageStore.kt` | 256 | 本机任务图片文件：压缩、存 `filesDir/images/`、按天归属的读写与删除 | 是 |
| `GlassBgStore.kt` | 141 | 液态玻璃的自定义背景图：相册选图 → 压缩成 `files/glass_bg.jpg`，只存本机 | 是 |
| `Net.kt` | 523 | `/api/sync`、`/api/poll`、`/api/login`、伙伴动作、空地址总闸、`cleartextAllowed()`、`friendly()` | 是（走 IO 线程） |
| `Wire.kt` | 383 | 本地结构 → 服务器 JSON 的**出方向**映射 | 否（手写 JSON） |
| `SyncParser.kt` | 71 | `/api/sync` 回包 → `SyncPayload`、`/api/poll` 回包 → `PollReply` 的**入方向**映射 | 用 org.json |
| `Update.kt` | 451 | 检查更新、判新、下载、地址白名单、`resolveUpdateBase()` / `resolveFeedbackUrl()`（站点与反馈页均由使用者自填，无内置地址） | 是 |
| `Json.kt` | 47 | 极小的 JSON 拼装 + 转义 | 否 |
| `PomodoroEngine.kt` | 28 | 番茄钟「到点推进」唯一入口 | 是（读盘 + 通知） |
| `PomodoroNotify.kt` | 92 | 完成通知 + 震动 | 是 |

`domain/` 每个文件的职责：

| 文件 | 行数 | 职责 |
| --- | --- | --- |
| `WellViewModel.kt` | 2730 | **唯一状态持有者**：状态 + 全部操作 + 同步/轮询循环 + 服务器地址校验（第 4 章） |
| `DateUtil.kt` | 192 | 本地日期/时分、ISO 解析、日期选择器 UTC 换算 |
| `Points.kt` | 246 | 积分规则：迟到判定、漏做生成、计分、连续天数、分数格式化 |
| `Calendar.kt` | 396 | 42 格月历、那天的清单、补卡候选、未来日计划排序、色阶档位 |
| `Reports.kt` | 413 | 趋势柱、积分明细、每任务近 30 天完成率、排期文案 |
| `Cycle.kt` | 403 | 自定义打卡周期纯规则：周期日进度、排班、可见窗口、超时结算、连续天数、快照历史 |
| `Reminders.kt` | 173 | 任务快结束提醒纯函数：该提醒的任务（日常 / 周期）、此刻补发、下一次触发时刻、通知文案、去重键 |
| `Partners.kt` | 399 | 未读、排序、状态、今日排行、同步合并、鼓励/夸奖文案与冷却 |
| `Merge.kt` | 95 | 用身份码恢复时的两端合并（**唯一的合并点之一**，见 3.8） |
| `Quota.kt` | 121 | 配额人话 + 暂停上传状态机 |
| `Pomodoro.kt` | 143 | 番茄钟状态机（纯函数） |
| `SyncHash.kt` | 107 | 三份 FNV-1a 64 位指纹 + 手机号是否丢失 |
| `SyncThrottle.kt` | 34 | `SYNC_MIN_GAP_MS` + `syncDelayMs()`：两次 sync 之间的最小间隔（4.1.5） |
| `PollCursor.kt` | 82 | `shouldAdvancePollSince()`：poll 游标什么时候才能前进（4.1.5） |
| `GlassTheme.kt` | 285 | 液态玻璃纯规则：系统支持分档（Android 13+，低于 13 拦截）、背景预设、强度映射、模糊档位 |
| `Images.kt` | 230 | 图片纯规则：编号格式、每天 20 张上限、缩放尺寸、按天归属与合并 |
| `ServerCopyView.kt` | 69 | 「本机 / 服务器」对照块的状态文案与颜色档位 |
| `TodayOrder.kt` | 33 | 今日页三栏排序：未完成在前、已完成沉底；「原位停顿」期间仍按未完成排 |
| `ThemeColors.kt` | 195 | 8 预设、hex↔HSL、WCAG 派生色 |
| `Accounts.kt` | 147 | 本机账号索引（排序/增删/JSON）+ 注销范围判定 |
| `Notes.kt` | 44 | 随手记排序、按天分组、上限 300 |
| `TextUtil.kt` | 28 | 按**码点**截断（不劈 emoji） |
| `SyncError.kt` | 25 | 「是不是我少带了身份码」的精确判定 |

> 行数是当前现状（`wc -l`）。`data/` 与 `domain/` 的其余文件都直接或间接被 `WellViewModel` 使用，
> 界面层在 `ui/`，第 5 章单独讲。
`service/` 每个文件的职责：

| 文件 | 行数 | 职责 | 碰 Android？ |
| --- | --- | --- | --- |
| `PomodoroService.kt` | 183 | 番茄钟前台服务：每 500ms 推进一次 `pomoAdvance`，常驻通知显示剩余时间 | 是 |
| `TaskReminder.kt` | 192 | 任务快结束提醒：`TaskReminder.sync()` 重排 AlarmManager 闹钟、发到点的系统通知、写去重键；`TaskReminderReceiver`（到点）/ `TaskReminderBootReceiver`（开机、更新安装、改时间 / 时区 / 日期） | 是 |



### 1.3 一次点击经过的四层

以「今日页点一下任务行的圆圈」为例：

**① 界面（Composable）**
调 `vm.toggleCheck(task.id)`（`ui/` 里那一行，本文不展开）。界面**只做三件事**：
读 `vm.data`、调 `vm.xxx()`、把 `Boolean` 结果翻成文案。**界面里不许有业务算式**。

**② WellViewModel（状态与业务）**
`toggleCheck` 先查「这一天这一任务有没有记录」：
有 → 删（撤销）；没有 → 造一条 `CheckIn(points = null)`，用 `isLateCheck()` 判晚，
再 `pointsForCheck()` 定分，然后 `commit(...)`。

**③ Store / Net（持久化与网络）**
`commit()` 做两件事：`data = next`（Compose 状态，立刻重组）＋ `WellStore.save()`（写盘）。
第三个动作是**有条件的**：`profile.code` 非空时往 `syncSignal` 丢一个信号，
同步循环收到就推一次——**`/api/sync` 只有这一个触发源，没有定时轮询**。
但别把这句话读成「整个 App 不联网」：另一条通道 `/api/poll` 在前台是**固定 5 秒一次**的心跳，
只拉聊天 / 通知 / 待处理申请。两条通道的分工见 4.1.5。

**多一道前提**：`profile.code` 非空还不够，服务器地址也必须是空的以外的值
（`hasServer`）。没填地址 = 单机模式，`commit` 照样发信号，但 `startSync` / `startPoll`
在起循环之前就 `return` 了，一个请求都不会发出去（见 4.1.5）。

**④ 纯函数（domain）**
`isLateCheck()` / `pointsForCheck()` 是 `Points.kt` 里的顶层函数，
不碰存储、不碰时间源（`at` 由调用方传），所以能在 JVM 单测里逐条断言。

**这条链的设计意图**：规则全部下沉到 ④，状态变更全部收敛到 ②，
界面永远不会「自己算一遍」。所以改积分规则只动 `Points.kt` 一处，
不会出现「今日页 2 分、统计页 1 分」这种事。

### 1.4 为什么不用 Room

`Store.kt` 顶部注释写明了理由：

> 这一阶段只需要「整份读、整份写」，数据量在几十 KB 级，Room 的迁移与 DAO 是净增成本。

补充三条代码层面的事实：

1. **这份 JSON 本身就是同步载荷**。`Wire.syncBody()` 把这些数组原样拼成请求体，
   换成 Room 之后还要多一层「查出来再拼」。
2. **字段还在演进**。`fromJson()` 里每个字段都用 `optXxx(key, 默认值)`，
   加字段不写迁移：`pointsEnabled` / `makeupScore` / `deductScore` /
   `deductSince` / `rankShow` 这些字段都是直接加，旧盘读到缺键走默认值。
3. **单账号一份文件、多账号多份文件**（`acct_<id>`）比 Room 的多租户隔离简单得多。

**代价说清楚**：每次改一个字节都要重写整份 JSON。所以代码里到处是
`if (next != data) commit(...)` 这种「内容没变就不写」的保护
（见 `pushOnce` 的成功分支、`settlePoints` 的空 `added` 直接 return）。

### 1.5 为什么不用 `ModalBottomSheet`

工程约定：

> 底部面板一律用 `ui/sheet/AppSheet.kt` 的外壳（遮罩 + 滑入白卡 + 键盘避让），
> 不要用 `ModalBottomSheet`：**它是独立窗口，Android 10 上键盘弹出会把面板收起、点击坐标错位。**

这条是**真机踩过的**，不是偏好。所以「面板」在本文里统一指 `AppSheet` 那一套，
不是 M3 的 `ModalBottomSheet`。

---

## 第 2 章 数据层


### 2.1 `Model.kt` —— 数据结构与常量

**它解决什么问题**：定义「一份数据长什么样」，并且这份结构要能**同时**
（a）整份存进 SharedPreferences、（b）整份丢给服务器、（c）被纯函数直接当参数。
所以字段一律是不可变 `val` + `data class`，`copy()` 就是「改一个字段」。

#### 2.1.1 常量的用途与联动

| 常量 | 值 | 谁在用 / 改的时候要连带改什么 |
| --- | --- | --- |
| `DEFAULT_POINTS` | `2.0` | `Points.kt` 全部计分；`Store.missFromJson` 的缺省分。**UI 不许写死 2.0** |
| `DEFAULT_SETTLE` | `"23:00"` | `Group.settleTime`、`Profile.settleTime` 缺省 |
| `APP_VERSION` | `"Well-1.0"` | 「我的」页设置卡「版本」行显示、登录页页脚、服务政策、反馈报文、`Update` 的 `User-Agent`。**必须与 `versionName` 一致** |
| `APP_VERSION_CODE` | `1` | `Update.decide()` 第三层判定。**必须与 `versionCode` 一致**；Well-1.0 起重新从 1 计数。不用 `BuildConfig.VERSION_CODE`——工程没开 `buildConfig` 特性 |
| `CLIENT_API_VERSION` | `7` | `Wire.syncBody` / `Wire.loginBody` 的 `apiVersion` 字段。**是 7**：3 加 `share.points`，4 加图片接口与 `images` / `avatarImage`，5 加 `dayImages` 按天归属，6 加 `deletedCheckIns` 删除墓碑，7 加自定义打卡周期：任务 `kind: "cycle"`、打卡 `late` 冻结标签、同步顶层 `cycle` / `cycleHistory`（见 2.1.2） |
| `FIELD_TASKS` / `FIELD_CHECK_INS` / `FIELD_POINTS` | `"tasks"` / `"checkIns"` / `"points"` | **三处必须逐字一致**：上行键名、`quota.field`、`AppData.quotaPaused` 里的字段名。写错一个字母不报错，只会「提示说打卡满了、实际停的是任务」 |
| `DEFAULT_SERVER` | `"http://127.0.0.1:8787"` | **`serverBase()` 已经不用它了**。唯一用途：`customServer()` 用它认出「存量数据里被兜底写进去的值」。见 2.1.6 的警告 |
| `TASK_COLORS` | 6 个 `#rrggbb` | 新任务默认色 `TASK_COLORS.first()`；`Store` 里 `color` 缺省 |
| `CYCLE_MIN_DAYS` / `CYCLE_MAX_DAYS` | `2` / `31` | 自定义打卡周期一个循环的天数范围；`CycleConfig.ready`、服务端 `cleanCycleConfig`、`CycleWheelDialog` 三处同口径 |
| `CYCLE_DEFAULT_DAYS` | `7` | 新建周期任务的默认循环天数 |
| `CYCLE_EARLY_HOURS` | `20` | 提前多少小时出现在今日页、可提前打卡（`Cycle.kt` `CYCLE_EARLY_MS`；服务端 `CYCLE_EARLY_MS` 同值） |
| `CYCLE_LATE_HOURS` | `3` | 超过截止多少小时内打卡算「迟到完成」、之后结算超时并从今日页移除 |
| `CYCLE_HISTORY_MAX` | `200` | 周期设置快照（多套模式 × 各自历史）最多保留多少份；合并与服务端同口径 |
| `REMINDER_DEFAULT_MIN` / `REMINDER_MIN_MINUTES` / `REMINDER_MAX_MINUTES` | `15` / `1` / `720` | 任务快结束提醒的提前量：默认 15 分钟，可填 1–720；`Store.taskRemindMinutes`、`Reminders.kt`、界面输入校验同口径 |
| `REMINDER_PRESET_MINUTES` | `listOf(5, 10, 15, 30, 60)` | 「任务快结束前提醒」五个档位胶囊（分钟） |

**为什么任务颜色存字符串而不是 `Color`**：这份 JSON 要直接丢给服务器，
网页版 / 安卓 / iOS 复用同一份数据（`Model.kt` 注释）。

#### 2.1.2 `CLIENT_API_VERSION = 7` 意味着什么

客户端能说多「新」的话；服务器按自己支持的版本回话。逐级加的东西：

| 版本 | 增项 | 客户端怎么用 |
| --- | --- | --- |
| 3 | `share` 多了 `points`（给不给伙伴看积分） | 随同步上行；服务器据此决定 `partnerView` 下不下发积分 |
| 4 | 三个图片接口（`/api/imageUpload` / `/api/imageGet` / `/api/imageDelete`）、任务 `images`、资料 `avatarImage` | 只在看到服务器回包的 `apiVersion >= 4` 时才上传图片 |
| 5 | 任务图片改为按天归属 `dayImages`（日期 → 编号列表）；`imageGet` 带 `today` / `tz` 让服务器核对是不是对方今天的任务图 | 只在对面 `apiVersion >= 5`（或还不知道版本）时才发 `dayImages` |
| 6 | 打卡记录支持选择性删除；同步带 `deletedCheckIns` 删除墓碑，换机恢复时不会把已删记录又从服务器/旧副本并回来 | 服务端只在 `>= 6` 时保存墓碑，老服务端忽略该字段 |
| 7 | 自定义打卡周期：`TaskKind.CYCLE`（线上 `kind: "cycle"`）、`CheckIn.late` 冻结标签、同步顶层 `cycle` / `cycleHistory` | 服务端只在 `apiVersion >= 7` 时收周期设置；`login` 回包带 `cycle` / `cycleHistory`；伙伴视图按同一套周期规则只下发对方今日页此刻会显示的那几次排班（6.4.5 / 6.5.3） |

关键点：**服务端只按 `>= 2` 判断能不能省略身份码**，所以升到 7 不影响老服务端。
这和 2.6 里「`Wire.me` 写死 `< 2`」是同一件事的两面——**客户端能力往上走，
服务端的兼容闸门不该跟着往上走**。图片、按天归属、删除墓碑这几类新字段都是同样处理：
对面版本不够就只在本机生效，不硬传、不报错。

#### 2.1.3 `PartnerShare`：三个字段，两套判定

```kotlin
data class PartnerShare(
    val global: Boolean = false,      // 系统默认
    val partners: Map<String, Boolean> = emptyMap(),  // 单独设置，键是对方身份编号
    val points: Boolean = true,       // 给不给看积分
)
```

| 字段 | 默认 | 判定/语义 |
| --- | --- | --- |
| `global` | `false`（**不给看**） | 只对「没单独设置过」的伙伴生效 |
| `partners` | `{}` | 键是**服务器认的身份编号 `id`**，不是 8 位码 |
| `points` | `true` | 允许伙伴看到积分。**只在 `pointsEnabled = true` 时才有机会真的为 true**（字段从接口版本 3 起随同步上行） |

两条必须记住的规则：

1. **`forPartner(id) = partners[id] ?: global`**——单独设置优先，没设过才跟随系统默认。
   `isCustom(id) = partners.containsKey(id)` 只决定界面显示「已单独设置」还是「跟随系统默认」。
2. **`points = true` 是默认值，但不能直接信**。新手机刚登录时 `pointsEnabled` 是
   `false`（默认关），而 `share.points` 读出来是 `true`——所以 `Wire.me` 里发的是
   `data.share.points && data.pointsEnabled`（`Wire.kt`）。**不能只信存盘那个值。**

**为什么 `points` 默认 `true`**：这个字段出现之前，「给不给看积分」和任务共用同一个开关；
缺省值取 `true`，升级后不会突然把已经开着的人弄成不给看。

#### 2.1.4 `Partner` 的 `pointsHidden` vs `tasksHidden`

这两个标记是**两件不同的事**，判断「没开放」只能看标记，不能靠数组为空推断：

| 字段 | 含义 | 服务器行为 | 客户端表现 |
| --- | --- | --- | --- |
| `tasksHidden` | 对方没让我看任务和积分 | 不下发 `tasks`，也不下发 `points` | 状态行「未开放」、完成率记 `-1` 垫底 |
| `pointsHidden` | 对方允许看任务，但**积分功能关着** | 照常下发 `tasks`，**不下发 `points`** | 进度照常显示，积分位置写「未开放积分」 |

`Partner` 的三个派生属性都是 `get()`：`doneCount` / `totalCount` / `lateCount`，
`statusOf()` 与 `rateOf()` 只用它们，不自己再 `count` 一遍。

**为什么 `pointsHidden` 是独立字段而不是 `points == null`**：`Partner.points` 的类型是
`Double?`（`data/Model.kt`），可空本身就带着「不知道 / 没有」的歧义；而
`tasksHidden` 的注释已经明确了「不能靠任务为空推断」，同一个理由适用于积分。
用**独立的布尔标记**表达「服务器没下发积分」这件事，语义没有歧义，
读取方也不需要先约定「`null` 到底什么意思」。

> **已由第 6 章回答**：服务端 `partnerView` 在许可不给时走 `...(pointsOk ? { points } : { pointsHidden: true })`，
> 也就是 **`points` 键整体不出现**（见 6.5.2）。客户端只认 `pointsHidden` 标记、不去猜键在不在，
> 所以这里不依赖服务端写法这一条依然成立。

#### 2.1.5 `Profile` 与身份四项

| 字段 | 空串的含义 |
| --- | --- |
| `id` | 还没有身份（服务器认的编号，App 生成，一次生成不再变） |
| `code` | 还没有身份码（8 位，字母表排除了 `I O 0 1`） |
| `phone` | 没绑手机号（多一条找回路径） |
| `password` | **存散列串**`v2.迭代.盐.散列`，不存明文，格式与服务器一致 |

`themeColor` 单独说：**只存本机**。服务器身份资料里没有这个字段，换手机不会跟着回来，
也不会因为同步被覆盖（`Wire.me` 只送 `nickname` / `avatarColor` / `avatarEmoji` 等已知字段）。

#### 2.1.6 `serverUrl` / `serverBase()` / `hasServer()`：地址只有「存的值」，没有「兜底的值」

```kotlin
const val DEFAULT_SERVER = "http://127.0.0.1:8787"   // 只剩一个用途：认出存量数据

fun customServer(raw: String): String {              // 只做迁移，不是默认值
    val t = raw.trim()
    return if (t == DEFAULT_SERVER) "" else t         // 存量兜底值 → 当成没配过
}
fun serverBase(raw: String): String = customServer(raw)          // 空就是空
fun hasServer(raw: String): Boolean = serverBase(raw).isNotBlank()  // 唯一的「要不要联网」
```

**地址只有「存的值」，没有「兜底的值」**——这是这一节最容易读错的一段，按顺序看三件事：

| # | 事实 | 后果 |
| --- | --- | --- |
| 1 | `serverBase()` 里**没有** `.ifBlank { DEFAULT_SERVER }` 了 | 没填地址 = 空串 = **单机模式**，什么都不连 |
| 2 | `DEFAULT_SERVER` 常量**还在**（`Model.kt:260`） | 它**不在任何拨号路径上**，只被 `customServer()` 用来做一次比对 |
| 3 | 有 `ServerUrlGuardTest` 的源码级断言钉着 | `serverBase` 的函数体里出现 `DEFAULT_SERVER` 就变红；另有两条钉 `setServerUrl` 的语句顺序 |

**为什么留这个常量而不是删掉**：早期版本存盘时会用它兜底，于是**旧数据里的
`serverUrl` 可能还是这串字面量**。数据线（`adb reverse`）那套方案已经去掉，如果
还把它当成「已配置」，这些手机就会每 5 秒去连一个连不上的 `127.0.0.1:8787`。
所以 `customServer()` 认它、把它翻成空串——**这是一次迁移，不是默认值**。

同一件事的另一半：`Store.toJson` 写的是 `customServer(data.serverUrl)`，`fromJson` 读出来
也过一遍 `customServer()`。两处都过，是因为存量 JSON 里那个值可能从来没被改写过。

> **三条硬规矩（改这里必须同时满足）**
> 1. 任何地方都**不许**再写 `ifBlank { DEFAULT_SERVER }`（包括加空格、换行的写法）——
>    那等于把「默认连本机」请回来，`ServerUrlGuardTest` 会红。
> 2. 用户**手打**一遍 `http://127.0.0.1:8787` 必须被**校验层拒绝**并给出提示，不能让它
>    静默走进 `customServer()` 被吞成空串——否则面板一关、输入框还是空的，用户以为没保存上。
>    判据是 `setServerUrl` 里那句 `if (raw.isNotBlank() && !isUsableServerUrl(raw)) return false`。
> 3. 所有 `Net.*` 调用点仍然一律传 `serverBase(data.serverUrl)`，**不要各自判空**。
>    空串的统一拦截在 `Net.post()` 开头（`base.isBlank()` → 一句人话），那是**总闸**。

**「手机自己的地址」为什么必须拒**：只能无线之后，手机上的 `127.0.0.1` 就是手机自己，
8787 端口上什么都没有。`isLoopbackHost()` 认三种写法——`localhost`、`[::1]`（方括号先剥掉）、
整个 `127/8` 段。**`169.254/16` 不在拦截范围**：那是链路本地地址，有的机器真会拿到，拦掉纯属误伤
（`ServerAddressTest` 有一条专门断言它放行）。

#### 2.1.7 `AppData` 每个字段（逐个解释，含默认值）

| 字段 | 默认值 | 含义 / 边界 |
| --- | --- | --- |
| `version` | `1` | 磁盘 schema 号。**目前没有消费方**——`fromJson` 只读进来、`toJson` 只写出去，没有任何分支判断它。别指望它做迁移 |
| `profile` | `null` | `null` = 还没有身份资料；但 `WellViewModel.init` 会补一个 `Profile("我", 23:00, false)` |
| `tasks` | `emptyList()` | 任务（日常 / 一次性待办 / 自定义打卡周期，`Task.kind = TaskKind.DAILY / TODO / CYCLE`） |
| `checkIns` | `emptyList()` | 打卡（补的卡也在里面，`makeup = true`） |
| `misses` | `emptyList()` | 漏做扣分。同 `taskId@date` 最多一条 |
| `group` | `Group("我的小组", "23:00")` | 小组结算时间。阶段 2 只有一个默认小组 |
| `pointsSince` | `""` | 积分起算日。空 = 不限（但 `init` 会把它补成今天）。用户打开积分时选「从今天」还是「计算所有」就写在这里 |
| `token` | `""` | 服务器通行证。30 天不用失效；失效后要用身份码/手机号重新登录 |
| `serverSince` | `""` | 上次同步时服务器回的时间，只取这之后的新消息 |
| `pollSince` | `""` | **poll 通道的游标**。和 `serverSince` 分开存：两条通道各推各的基线，共用一份会互相把对方的时间推走、漏消息 |
| `serverUrl` | `""` | 用户真填过的服务器地址；**空 = 单机模式**。见 2.1.6 |
| `updateBase` | `""` | 使用者填的更新站点地址（整段站点前缀）；**空 = 未配置**（不检查、不发请求）。只存本机、不同步。见 2.8.1 |
| `feedbackPage` | `""` | 使用者填的反馈页地址（**完整网页地址**，选填）；**空 = 不显示「问题反馈」入口**。与 `updateBase` 互相独立，只存本机、不同步。见 2.8.1 |
| `partners` | `emptyList()` | 伙伴 + 对方今天的视图。**存本机**，断网也能看名单 |
| `messages` | `emptyList()` | 通知（打气/夸奖/申请结果），**新的在前** |
| `chats` | `emptyList()` | 聊天，**旧的在前**（按 `timeOf(at)` 升序） |
| `requests` | `emptyList()` | 别人发给我、还没处理的加伙伴申请 |
| `outgoing` | `emptyList()` | 我发出去、还在等对方同意的申请 |
| `share` | `PartnerShare()` | 我的许可设置，随同步送给服务器，**由服务器拦截** |
| `notes` | `emptyList()` | 随手记。**只存本机**，不上服务器、不进伙伴页、不被任何统计读到 |
| `pointsEnabled` | **`false`** | 积分计算总开关，**默认关** |
| `makeupScore` | **`true`** | 补卡算不算分：`true` = 1 分，`false` = 0 分。**只影响之后补的卡** |
| `deductScore` | **`true`** | 漏做扣不扣分。`false` 时不再生成扣分记录，已有的保留 |
| `deductSince` | `""` | 扣分从哪天起算（空 = 跟 `pointsSince`） |

| `rankShow` | **`-1`** | 今日排名：`-1` 跟随 `share.global` / `0` 手动关 / `1` 手动开 |
| `ackedTasks` / `ackedCheckIns` / `ackedPoints` | `""` | 服务器**已经收下**的指纹。和本地指纹一样就只报指纹、不传数组 |
| `sentPhone` / `sentPw` / `sentCode` | `""` | 上一次同步成功时服务器收下的手机号、密码散列、身份码。没变就不上行 |
| `serverApiVersion` | `0` | 服务器报的接口版本。**`0` = 不知道 / 老服务器**，`>= 2` 才敢省略身份码 |
| `quotaPaused` | `""` | 撞配额上限后暂停上传的类，格式 `field:limit:current`，多条逗号连接 |
| `cycle` | `CycleConfig()` | 当前自定义打卡周期设置（最近保存的一份；每条周期任务各有独立一份，`modeId = "t-<任务id>"`；`days = 0` 表示还没配置） |
| `cycleHistory` | `emptyList()` | 旧周期设置快照（按 `from` 生效日；过去的日子按当时那份推算），最多 `CYCLE_HISTORY_MAX = 200` 份 |
| `deletedCheckIns` | `emptyList()` | 已删除打卡记录编号墓碑（最多 `MAX_CHECKIN_TOMBSTONES = 5000`），随同步上行；口径见 2.6.2 / 3.8 |

**`pointsEnabled` 关着的时候到底发生了什么**（`Model.kt` 注释 + 代码）：

- `WellViewModel.settlePoints()` 第一行就 `return`——不判漏做；
- 界面 7 处积分数字全部收起，只留「我的 → 数据 → 积分」那一行（写「已关闭」）；
- 伙伴那边收不到积分（`Wire.me` 发 `false`，服务器不下发 `points`，改发 `pointsHidden: true`）；
- **打卡本身照常记，分值快照照常按规则算好**。所以重新打开、选「计算所有」时历史分数还在，
  不会因为中间关过一段就变成空白。这条很重要：分值在打卡那一刻就写进了
  `CheckIn.points`，之后改结算时间也不改写历史分。

**`deductSince` 为什么要和 `pointsSince` 分开**：因为存在「积分开着、但扣分关过一段」的状态。
重新打开扣分时若追着把那段关着的日子扣回来，用户会觉得「我关的时候明明不扣」。
所以 `setDeductScore(true)` 会把 `deductSince` 设成当天，判漏做从这天往后算。

**`rankShow` 的三态为什么不用 `Boolean?`**：它要进 `AppData` 的整份 JSON，
`int` 在 `fromJson` 里一个 `optInt("rankShow", -1)` 就够；`Boolean?` 要区分
「键不存在 / 显式 null / true」三态，反而更绕。

> **抽查结论（与源码逐字核对）**：`pointsEnabled = false`、`makeupScore = true`、
> `deductScore = true`、`rankShow = -1`、`share.points = true`——与 `fromJson` 里的
> 缺省值完全一致（`optBoolean("pointsEnabled", false)` / `optBoolean("makeupScore", true)` /
> `optBoolean("deductScore", true)` / `optInt("rankShow", -1)` / `optBoolean("points", true)`）。
> **两处一致**是刻意的：老盘缺键走 `fromJson` 默认值，新盘走 `AppData` 默认值，必须同口径。

---

#### 2.1.8 自定义打卡周期的三个结构（`CycleConfig` / `CycleSlot` / `CycleTaskSetting`）

| 类型 | 字段 | 含义 |
| --- | --- | --- |
| `CycleConfig` | `from` / `days` / `anchor` / `slots` / `modeId` | 一份周期设置快照。`from` 生效日（`yyyy-MM-dd`）；`days` 循环天数；`anchor` 生效日是循环第几天（1..days）；`slots` 这条设置里的全部排班；`modeId` 分组编号。`ready = days in 2..31 && from.length == 10` |
| `CycleSlot` | `day` / `taskId` / `time` / `enabled` | 「循环第 `day` 天做 `taskId` 这条任务」：打卡时间 `time`（HH:mm）与独立开关 `enabled`；关掉 = 那天这条任务休息（不显示、不扣分、不算连续） |
| `CycleTaskSetting` | `days` / `anchor` / `slots` | 任务面板保存「自定义打卡周期」时交上来的草稿（`CycleSlot.taskId` 留空，由 ViewModel 填）；`addTask` / `updateTask` 收下后写成这条任务自己的 `CycleConfig` |

三条口径（`Model.kt` / `Cycle.kt` 注释）：

1. **每条周期任务一份独立设置**：`modeId = "t-<任务id>"`，不再多任务共用一套循环模式；`modeId` 字段保留只是存储 / 同步协议兼容（老数据里的共享模式快照仍能解析、并会按「把该任务摘出去」的方式迁移，见 4.2.13）。
2. **修改从保存当天生效**：新快照 `from = 保存当天`，旧的一份留在 `cycleHistory`；过去的日子按当时那份推算，其它任务不受影响。
3. **`CheckIn.late`**（`Boolean?`，默认 `null`）：打卡生成那一刻冻结的「迟到」标签（补卡恒为 `true`）；`null` = 老记录，仍按 `isLateCheck()` 现算。之后改截止时间 / 改周期 / 改规则都不重写旧记录的标签与分数。

```kotlin
const val CYCLE_MIN_DAYS = 2
const val CYCLE_MAX_DAYS = 31
const val CYCLE_DEFAULT_DAYS = 7
const val CYCLE_EARLY_HOURS = 20
const val CYCLE_LATE_HOURS = 3
const val CYCLE_HISTORY_MAX = 200
```

`Store.kt` 的读写：`AppData.cycle` 存 `"cycle"` 对象、`cycleHistory` 存 `"cycleHistory"` 数组（`Store.cycleToJson` / `Store.cycleFromJson`；缺键 = 未配置，坏槽位直接丢弃不炸）；`CheckIn.late` 存 `"late"`（`JSONObject.NULL` ↔ `null`）。

---


### 2.2 `Store.kt` —— SharedPreferences + JSON

**它解决什么问题**：把「一整份 `AppData`」可靠地存到盘上、读回来，并且**读坏的时候不能装作没读到**。

#### 2.2.1 一个文件、两类键

SharedPreferences 文件名 `well`（`PREFS_NAME`），键名如下：

| 键 | 类型 | 属于 | 用途 |
| --- | --- | --- | --- |
| `data` | String(JSON) | 账号 | **当前账号那份的镜像** |
| `current` | String | 账号 | 当前账号编号；空串 = 在登录页 |
| `accounts` | String(JSON 数组) | 账号 | 账号索引（只放列表要显示的东西） |
| `acct_<id>` | String(JSON) | 账号 | 每个账号的完整数据 |
| `data.corrupt-<时间>` | String | 账号 | 坏掉的镜像原文（隔离副本） |
| `acct_<id>.corrupt-<时间>` | String | 账号 | 坏掉的账号份原文 |
| `privacyAgreed` | Boolean | **设备级** | 老键，只用来兼容老用户（读到 `true` 按「同意过第 1 版」算） |
| `privacyVersion` | Int | **设备级** | 同意过第几版政策 |
| `autoUpdate` | Boolean | **设备级** | 启动时自动查一次更新，缺键 = 开 |
| `uiTab` / `uiChat` / `uiDraft` / `uiAccount` | Int/String | 设备级 | 界面停在哪（`UiState`） |
| `taskRemindOn` | Boolean | **设备级** | 「任务快结束前提醒」开关，缺键 = 关；清空数据 / 退出 / 换账号都不改 |
| `taskRemindMin` | Int | **设备级** | 提前分钟数（1–720），缺键 = 15；读写都 `coerceIn(1, 720)` |
| `taskRemindFired` | StringSet | **设备级** | 已提醒去重键 `任务id|日期`；`TaskReminder.sync` 只留今天及以后 |

番茄钟另存**单独一个文件** `well_pomo`，键 `pomo`——前台服务每秒读写一次，
混进 `data` 那份大 JSON 会每秒连带任务、打卡、聊天一起重写。

**「设备级」的意思**：不属于某个账号，清空数据 / 退出登录 / 移除账号都不该抹掉它。
唯一的例外是 `resetPrivacyAgreed()`——**只在注销账号时调**，因为「注销 = 这个人从这台手机上消失」，
下一个注册的可能是另一个人，不能继承上一个人的同意。

#### 2.2.2 JSON 序列化格式

- **写**：`toJson()` 手搓 `JSONObject`，字段名与 `fromJson()` 一一对应。
- **读**：`fromJson()` 全部用 `o.optXxx(key, 默认值)`，**缺字段不崩**。
- 可空字段用 `JSONObject.NULL` 表示（`profile`、`deadline`、`dueDate`、`checkIn.points`、`partner.points`）。
- 读可空字段有两个私有扩展，**不能直接用 `optString`**：

```kotlin
private fun JSONObject.optNullableString(key: String): String? {
    if (!has(key) || isNull(key)) return null
    val v = optString(key, ""); return v.ifBlank { null }
}
```

为什么：AOSP 的 `org.json` 遇到「键存在、值是 `null`」时，`optString` 会返回**字符串 `"null"`**
而不是走默认值，`ifBlank` 兜不住。`outgoingNickname()` 那条注释写了它已经造成的后果——
代码里专门防了这种情况：若把这个字面量 `"null"` 写进 JSON，读回来就会变成四个字母当昵称显示。
`outgoingNickname()` 额外把 `"null"` 这个字面量也挡掉。

**`mapObjects` 的作用**：`JSONArray?.mapObjects { }` 在数组为 `null`（键不存在）时返回
`emptyList()`，并且跳过非对象元素。所以「服务器少给一个数组」不会变成 NPE。

#### 2.2.3 读本地数据的 `Ok / Empty / Broken` 三态

```kotlin
sealed interface LoadOutcome<out T> {
    data class Ok<T>(val value: T) : LoadOutcome<T>
    object Empty : LoadOutcome<Nothing>
    data class Broken(val raw: String) : LoadOutcome<Nothing>
}
```

**为什么必须分三态**：

> 两者都返回 `null` 的话，损坏的数据会被当成首次启动，紧接着被空白覆盖，原数据就没了。

具体到代码：

- `read()` 返回三态；`load()` 只是 `(read() as? Ok)?.value`，**老的调用点继续用它**（兼容）。
- `accountStorageKey(id)` 暴露出来，是为了让「账号份坏了」时隔离副本按来源分键。
- `loadAccountOutcome()` 是账号份的三态版。以前 `acct_<id>` 是「读不出来就当没有」，
  结果点账号什么都不发生。

`loadOutcome()` 抽成 `internal` 纯函数，是为了**能在 JVM 单测里跑**——真解析要 `org.json`，
本地测试环境里它是「not mocked」的桩（见 `data/StoreLoadTest.kt`）。

#### 2.2.4 坏文件改名 `data.corrupt-<时间>` 的规则

```kotlin
val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
val key = "$sourceKey.corrupt-$stamp"
```

| 规则 | 为什么 |
| --- | --- |
| 键名是 `<来源键>.corrupt-<yyyyMMdd-HHmmss>` | 时间戳格式固定，人能直接认；`sourceKey` 让镜像和账号份**各存各的** |
| **不动原键** | 原文还在原键上，用户理论上还能捞回来；只有「下次正常写盘」才会覆盖它 |
| **只留最新一份**（先 `remove` 同来源的所有旧副本再 `put`） | 这些副本里是整份个人数据的明文，越攒越多，而且「注销账号」之后还留在设备上 |
| 落盘放 `withContext(Dispatchers.IO)` | 调用点在 `WellViewModel.init`（主线程），原文可能几百 KB，同步写会卡在「数据刚坏、最需要 App 打开」的时刻 |
| `purgeCorrupt(sourceKey = null)` = **所有来源**都清 | 只给「清空数据 / 注销账号」用 |

**按来源分键这件事真踩过**：以前只有一个 `data.corrupt-*` 命名空间，结果是
「账号 B 坏了」会把「镜像 A 的备份」删掉，移除任意一个账号又会把所有副本清空
。现在 `removeAccount` 只清它自己的：

```kotlin
if (clearData) {
    purgeCorrupt(context, ACCT_PREFIX + id)
    if (isCurrent) purgeCorrupt(context, KEY_DATA)
}
```

#### 2.2.5 多账号：`acct_<id>` 与 `data` 镜像的关系

```
accounts      → 索引：[{id, code, nickname, avatarColor, avatarEmoji, lastUsedAt, needLogin}, ...]
acct_A        → A 的完整 AppData
acct_B        → B 的完整 AppData
data          → 当前账号的那一份 = acct_<currentId> 的镜像
current       → "A"
```

**为什么要一份镜像**：几百处读 `WellStore.load()` 的代码一行不用改
。`save()` 里**两份一起写、同一个 editor**：

```kotlin
val ed = p.edit().putString(KEY_DATA, json)
if (id.isNotBlank()) ed.putString(ACCT_PREFIX + id, json)
ed.apply()
```

同一 editor 的意义：不会出现「只写了镜像我、账号份还是旧的」，切回来数据变旧。

`save()` 还顺手把索引里的昵称 / 头像 / emoji 同步过去——否则换了头像，账号列表还是旧样子。

| 方法 | 做什么 | 关键边界 |
| --- | --- | --- |
| `bootstrap()` | 单槽数据 → 多账号，只迁一次 | 靠「`current` 这个键**存不存在**」判断是不是第一次跑多账号版本。没身份的数据留在 `data` 里，`current` 写 `""`，登录页能提示「有 N 条没归属」 |
| `addAccount()` | 登录/注册成功：写索引 + 写 `acct_` + 写镜像 + 设 `current` | **不做任何合并**，这个账号的数据就是它自己的 |
| `switchAccount()` | 切号：刷新 `lastUsedAt`、写镜像、写 `current`，返回那份数据 | 本机没有就返回 `null`，**绝不拿当前账号的数据去合并** |
| `clearCurrent()` | 回登录页：`current` 置空、镜像写成空白 | **保留服务器地址**——换个账号不该把连服务器的方式弄丢 |
| `markNeedLogin()` | 账号份 `token` 清空 + 索引标 `needLogin` | **不动 `current`**：这时界面上还盖着「已下线」提示，等用户点掉再回登录页 |
| `removeAccount(id, clearData)` | 摘索引 + 删 `acct_` | `clearData = true` 才清镜像；**只在自己主动移除时为 true**，建档失败必须传 `false` |
| `dropHalfAccount(id, mirror)` | 摘掉半成品账号，并把镜像写回 `mirror` | 和 `removeAccount` 的差别就在最后这步：那边写空白，这边写回原件 |

**`dropHalfAccount` 为什么必须存在**：`createIdentity()` 登记失败时要摘掉半成品账号。
用 `removeAccount` 会把镜像清成空白，连登录页期间记下的任务/打卡一起抹掉。
所以那边传 `false`，并且把 `seed`（登记前那份）写回去。

#### 2.2.6 `quiet = true` 是什么，为什么同步自己写盘必须 `quiet`

`quiet` 是 `WellViewModel.commit(next, quiet)` 的参数，唯一作用：

```kotlin
if (!quiet && next.profile?.code?.isNotBlank() == true) syncSignal.trySend(Unit)
```

也就是 **`quiet = true` = 「这次写盘不要触发下一轮同步」**。

规则：**同步自己写盘时必须带 `quiet = true`，否则会触发下一次同步，变成死循环。**

代码里 `quiet = true` 出现的地方（全部属于「写盘结果不是用户的动作」）：

| 位置 | 为什么不能触发同步 |
| --- | --- |
| `pushOnce` 成功分支的 `commit(next, quiet = true)` | 这是同步的结果，再触发就是自己叫自己 |
| `pushOnce` 的 `authFailed` / `shouldResendCode` 分支 | 清 token / 清 `sentCode` 是善后，不是新数据 |
| `setPassword` / `setPhone` / `setServerUrl` | 这些方法自己会调 `pushOnce()`，同步由它负责 |
| `markNoticesRead` / `markChatRead` | 已读标记不上行（服务器那边有自己的规则） |
| `urgePartner` / `sendChat` 的乐观上屏与失败回滚 | 网络请求紧接着就发了，不需要再插一脚 |
| `addNote` / `deleteNote` | 随手记**不传服务器** |
| `setRankShow` / `setThemeColor` | 一个是本机显示偏好，一个是纯本机字段 |

反过来，**不带 `quiet` 的** `commit` 有两类：用户改了会上行的东西（任务、打卡、许可、
昵称、结算时间），以及 `updateProfile`。这类改完就该尽快推一次。

#### 2.2.7 原子写怎么做

**老实说：这个工程没有真正的原子写，只有「同一个 editor 一次提交」。**

- `save()` / `addAccount()` / `switchAccount()` / `removeAccount()` 都把要改的键放进
  **同一个 `SharedPreferences.Editor`**，最后一次 `apply()`。这样「镜像 + 账号份 + 索引」
  三处不会出现只写了一半的中间态。
- `apply()` 是「内存立刻生效、磁盘异步落」——打卡这种高频操作不卡 UI（`save()` 注释）。
- 真正需要同步确认的地方用 `commit()`（SharedPreferences 的 `commit()`，不是 ViewModel 那个），
  只有 `quarantineBroken()` 用它：坏数据留档必须确认写进去了，否则提示文案里的键名可能是假的。

**边界（要承认的）**：`apply()` 是异步落盘，进程被 kill 在落盘之前会丢最后一次写。
这里**没有做** WAL / 双缓冲 / `fsync`。取舍是：数据量几十 KB、写入极频繁，
做事务化的收益小于复杂度；真丢一次也只会丢掉最后那一两个动作，而 `data.corrupt-*` 机制
挡的是「读坏」，不是「写丢」。

---


### 2.3 `Identity.kt` —— 身份码与密码散列

**它解决什么问题**：在没有账号密码体系的前提下，给用户一个「能抄在纸上」的身份码，
以及一个**和服务器、网页版逐字节一致**的密码散列实现。

#### 2.3.1 身份码怎么生成

```kotlin
const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"  // 32 个字符
const val CODE_LEN = 8
private val secureRandom = SecureRandom()
fun generateCode(rand: Random = secureRandom.asKotlinRandom()): String
```

| 项 | 值/做法 | 为什么 |
| --- | --- | --- |
| 字母表 | 32 个字符，**去掉了 `I O 0 1`** | 手抄时这几个最容易认错 |
| 长度 | 8 | 32⁸ ≈ 1.1×10¹²，撞车极少；真撞上了 `createIdentity()` 最多重试 5 次 |
| 随机源 | `SecureRandom().asKotlinRandom()` | 身份码是「恢复身份凭据的一半」，必须密码学随机。**不是** `kotlin.random` 的默认源 |
| 可注入 | `rand` 参数 | 单测里传固定序列才能断言输出 |

配套两个纯函数：

- `normalizeCode(raw)`：转大写 → 丢掉字母表以外的字符 → 最多 8 位。
  这样粘贴进来的空格、小写、连字符都不会导致「看起来一样却登不进去」。
- `isValidCode(raw)`：长度 8 **且**每个字符都在字母表里。
- `isValidPhone(raw)`：正则 `^1\d{10}$`。

#### 2.3.2 密码散列：`v2.迭代.盐.散列`

```
v2.100000.<base64url(16 字节盐) >.<base64url(32 字节 DK)>
```

- 算法：**PBKDF2-HMAC-SHA256**，32 字节输出，base64url **不带 `=` 填充**；
- 默认迭代 `DEFAULT_ITERATIONS = 100_000`；
- 服务器拿这个串自己算一遍来核对，所以两边实现必须逐字节一致。

**为什么自己写 PBKDF2 而不用 `SecretKeyFactory("PBKDF2WithHmacSHA256")`**：
那个算法在 Android 上要 **API 26**，本工程 `minSdk = 24`。自己用
`Mac.getInstance("HmacSHA256")` 拼，24 上也能跑，而且能在电脑上跑单测对答案。

实现上的一个性能点（`pbkdf2()` 注释）：

> **`Mac` 实例在整轮循环里复用**：HMAC 的密钥是固定的（就是密码），每轮都
> `Mac.getInstance` + `init` 的话，这两步要占总耗时的八成以上。

`doFinal()` 之后 `Mac` 会自动回到 init 后的状态，直接接着用；代码里封了个
`fun hmac(data) { mac.reset(); return mac.doFinal(data) }`。

另一个细节：**空密码会让 `SecretKeySpec` 抛「Empty key」**，PBKDF2 本身也没定义空密码，
所以 `pbkdf2()` 里补了一个 0 字节，而不是抛异常。

**`Base64Url` 为什么手写**：不用 `android.util.Base64`（JVM 单测里是空壳，调用会抛
not-mocked），也不用 `java.util.Base64`（要 API 26）。

#### 2.3.3 校验与迭代白名单

```kotlin
fun verifyPassword(stored: String, password: String): Boolean {
    if (stored.isBlank() || password.isEmpty()) return false
    if (stored.startsWith("v1.")) return verifyLegacy(stored, password)
    val parts = stored.split('.')
    if (parts.size != 4 || parts[0] != "v2") return false
    val iterations = parts[1].toIntOrNull() ?: return false
    if (iterations <= 0 || iterations > MAX_ITERATIONS) return false
    ...
    return constantTimeEquals(calc, expect)
}
```

| 规则 | 说明 |
| --- | --- |
| **不抛异常，只返回 false** | 登录路径上任何一处异常都会变成「点了没反应」，这里必须给确定答案 |
| 迭代次数 **`<= 0` 或 `> MAX_ITERATIONS`** 一律「格式不认识」 | 见下 |
| `v1.` 前缀走 `verifyLegacy()` | 网页版早期留下的弱格式 `v1.<djb2 36 进制>.<密码长度>`，能认就认 |
| 比较用 `constantTimeEquals()` | 逐字节都比较完再返回，不让人从「快慢」里猜密码 |

**`MAX_ITERATIONS = 2_000_000` 为什么是 200 万，而服务端是 20 万**（`Identity.kt` 长注释）：

| | 客户端 | 服务端 |
| --- | --- | --- |
| 判据 | **自保** | **别人不能占我的 CPU** |
| 读的是谁的串 | 自己手机上存下来的 | 任何自称客户端的人送上来的 |
| 风险 | 数据被改成 `v2.999999999.…` → 几十亿轮 HMAC → 界面卡死 | 200 万轮 = 248 毫秒/次（实测），几十个请求就把所有人的同步堵死 |
| 取值 | 200 万（默认的 20 倍，够以后加强而不必改这一版） | 20 万 |

> **两个数有意不同，不要为了「看起来一致」把它们改成同一个。**
> 一个防本机脏数据，一个防远端算力放大。
>
> 同一件事的另一半在服务端：那里还有 `MAX_VERIFY_ITERATIONS = 2_000_000`
> **只给登录校验用**，因为库里那些 30 万轮的历史散列还得登得进来——
> 「写入上限」和「校验上限」是两个数，各有各的用处。

#### 2.3.4 日志脱敏

**`Identity.kt` 里没有任何日志输出**（没有 `Log.` / `println`）。
这就是「日志脱敏」在数据层的落实方式：**身份码、密码、散列一个字节都不进日志。**

服务器那边配套的一条：`server.mjs` 的拒绝日志默认只写「拒绝」两个字，
因为原因里常带对方昵称（「你和 张三 已经是伙伴了」），而日志会被截图、贴进工单、发给别人看。
排查要用 `DX_DEBUG=1` 启动服务器。

**要改这里的人请注意**：给 `Identity` 加日志时必须只打长度或是否为空，
不能打 `stored` / `password` 原文——这条比「方便排查」重要。

---


### 2.4 `Accounts.kt` —— 多账号索引（纯函数）

**它解决什么问题**：把「这台手机上用过哪几个账号」这件事从 `Store.kt` 的
SharedPreferences 里剥出来，变成**能单测的纯函数**。

#### 2.4.1 `AccountSlot` 为什么只存 7 个字段

```kotlin
data class AccountSlot(
    val id: String, val code: String = "", val nickname: String = "我",
    val avatarColor: String = "", val avatarEmoji: String = "",
    val lastUsedAt: Long = 0L, val needLogin: Boolean = false,
)
```

理由（注释原话）：**启动页要列出账号让你点，不能为了画一行字把几十条任务全解析一遍。**

`needLogin = true` 的语义：这个账号被别的手机顶下线了，本机通行证已作废。
**标了它的账号不能一点就进**——进去也同步不上，只会又弹一次「在另一台手机上登录了」。

#### 2.4.2 五个纯函数

| 函数 | 规则 | 边界 |
| --- | --- | --- |
| `accountsSorted(list)` | `lastUsedAt` 倒序 → 昵称 → id | **顺序必须稳定**，否则列表每次刷新都跳一下，点起来会点错 |
| `upsertAccount(list, slot)` | 有同 id 就替换，没有就追加 | 用于「昵称/头像改了」 |
| `markNeedLoginIn(list, id)` | 有就 `copy(needLogin = true)` | id 空 或 列表里没有 → **原样返回同一个对象**（`if (next !== list)` 才能判断「有没有变」） |
| `dropAccount(list, id)` | `filterNot { it.id == id }` | 只删本机，服务器上不动 |
| `accountsToJson(list)` | 手写 JSON | 用 `Json` 而不是 `org.json`，单测可以逐字断言 |

`markNeedLoginIn` 抽成纯函数的理由写得很直白：原来这步只在 `Store.markNeedLogin` 里做，
而它要 SharedPreferences，JVM 单测里根本跑不起来，于是这段逻辑**一直零覆盖**。

#### 2.4.3 切号、移除、单点登录

**切号**（`WellViewModel.switchAccount`，数据层配合 `WellStore.switchAccount`）：

1. 已经在当前账号 → `true`；
2. 索引里 `needLogin = true` → 返回 `false`（**不进去**，让登录页带它去密码登录）；
3. `loadAccountOutcome()` 三态读：`Broken` → 留档 + 写 `switchError` 给一句能读懂的下一步；
4. `Loaded` → 停同步、停番茄钟、`switchAccount()` 写镜像、换 `data` / `currentId`；
5. **`ui = UiState()`**——换人就把「上次停在哪」清掉，否则会带着上一个账号的聊天对象和草稿进来
   （这是「切账号数据不能混」这条红线的变种）。

**移除**：`forgetAccount(id)` → 是当前账号就先 `logout()`，然后 `removeAccount()`。
服务器上那份不动，以后还能用身份码登回来。

**单点登录 / token 只留最新一张**：

- 服务器每个账号只留最新一张通行证（`u.tokens = [新的一张]`），**只有 `/api/login` 能发新证**。
  服务器不能再「散列对得上就补发」——那会变成两台手机互相踢。
- 客户端收到 `kicked = true` 时做四件事（`pushOnce` 的 `authFailed` 分支）：
  1. `commit(data.copy(token = ""), quiet = true)`；
  2. `syncJob.cancel()`，`syncState = OFF`——别让它继续推、反复报「登录已失效」；
  3. `kicked = true`，界面弹一层「这个账号在另一台手机上登录了」；
  4. **`WellStore.markNeedLogin(app, currentId)`**——必须落盘。
     只在内存里记 `kicked` 不够：用户杀掉进程再进来，点那个账号会带着已作废的通行证
     又撞一次，来回弹框。
- 数据一个字节都不动（`markNeedLogin` 只清 `token`）——打卡、随手记都还在，
  重新登录后拿它们补齐服务器。

**为什么 `removeAccount` 有 `clearData` 参数**：建档失败摘半成品账号必须传
`false`，否则会把登录页期间记下的数据一起抹掉。见 2.2.5 的 `dropHalfAccount`。

#### 2.4.4 注销的范围（`DeleteScope`，也在这个文件里）

```kotlin
fun deleteScopeOf(data: AppData): DeleteScope = when {
    data.token.isNotBlank() -> ServerThenLocal
    data.sentPw.isNotBlank() || data.ackedTasks.isNotBlank() ||
        data.ackedCheckIns.isNotBlank() || data.ackedPoints.isNotBlank() -> NeedLoginFirst
    else -> LocalOnly
}
```

| 分支 | 判据 | 行为 |
| --- | --- | --- |
| `ServerThenLocal` | 有通行证 | 先求服务器删，**它删成功才动本机** |
| `NeedLoginFirst` | 以前同步过、但现在没通行证 | **直接拒绝**，让用户先重新登录 |
| `LocalOnly` | 四个「已同步」标记全空、也没 token | 纯单机，本机这份就是全部，直接删 |

**为什么不能只看「有没有 token」**（注释原话，这段话是整个分支存在的理由）：

> 至少有一条确定会走到的路径——同步时服务器回 `authFailed`（在另一台手机登录过），
> `WellViewModel` 会把 token 清成空串保存下来。这时候只看 token 就会「跳过服务器、只删本机」，
> 用户看到「注销成功」，服务器上那份任务、打卡、聊天、反馈原样留着。
> 那比原来那句「连不上服务器」更糟：原来至少是明确失败。

**为什么 `LocalOnly` 不在本地硬核对散列**：「随时能注销」是政策里写死的承诺。
本机那份散列万一坏了，用户就永远删不掉自己的数据。宁可少一道仪式，也要保证这个出口通畅。

---


### 2.5 `Net.kt` —— 网络层

**它解决什么问题**：把「发一个 JSON POST、拿回一个 JSON」这件事做对，
并且**所有失败都翻成人话**，界面不需要 `when (e)`。

#### 2.5.1 地址只有一处来源，空地址在 `Net.post()` 一处拦

> **注意**：`serverBase()` / `hasServer()` 定义在 `Model.kt`（2.1.6），不在 `Net.kt`。
> `Net` 只**接收** `base: String` 参数——它自己不读 `AppData`，也不知道服务器地址存在哪。

这样分的理由：

1. `Net` 是 `object`，无状态、可在任何地方调用；让它去读盘会把网络层和存储层绑在一起。
2. 单测里可以直接传 `"http://127.0.0.1:8787"` 喂给 `cleartextAllowed()` 之类的纯逻辑。
3. 「地址只有一个来源」这条规矩靠的不是「Net 自己知道地址」，而是「所有调用方都传
   `serverBase(data.serverUrl)`」。所以本文把 `WellViewModel` 里每一处 `Net.*` 都数过一遍，没有例外。

**`Net.post()` 的第一行有一道总闸**：

```kotlin
if (base.isBlank()) {
    return@withContext NetReply(false, "还没填服务器地址：去「我的 → 服务器」填上服务器地址（不填就一直单机用）")
}
```

| 为什么放在这一层 | 说明 |
| --- | --- |
| 调用点有十几个（同步 / 拉取 / 登录 / 伙伴动作 / 反馈 / 清空 / 注销） | 逐个判必然漏一个，漏了就是把英文异常弹给用户 |
| 空 base 会拼出 `/api/sync` 这种相对路径 | `URL()` 抛 `MalformedURLException`，翻成人话也还是「连不上服务器：no protocol」，指不到真正原因 |

**但它是最后一道，不是唯一一道**：`startSync` / `syncNow` / `syncNowIfStale` / `startPoll`
四处还各有一句 `if (!hasServer) return`（见 4.1.5）。那些守卫防的是「白耗电 + 状态行刷红」
——请求根本不该被发起来，光靠 `Net.post` 拦已经晚了一步（状态机会先进 `SYNCING` 再报错）。

#### 2.5.2 `cleartextAllowed()` 放行哪些地址

```kotlin
internal fun cleartextAllowed(rawHost: String): Boolean {
    val host = rawHost.trim().lowercase().removePrefix("[").removeSuffix("]")
    if (host.isEmpty()) return false
    if (host == "localhost" || host == "::1") return true
    val parts = host.split('.'); if (parts.size != 4) return false
    // 每段必须是 0..255 的整数
    return when {
        n[0] == 127 -> true                          // 环回
        n[0] == 10 -> true                           // 10/8
        n[0] == 192 && n[1] == 168 -> true           // 192.168/16
        n[0] == 172 && n[1] in 16..31 -> true        // 172.16/12
        n[0] == 169 && n[1] == 254 -> true           // 169.254/16
        else -> false
    }
}
```

| 输入 | 结果 | 说明 |
| --- | --- | --- |
| `localhost` / `::1` / `[::1]` | ✅ | 方括号会先被去掉 |
| `127.x.x.x` | ✅ | 整个 127/8，不止 `127.0.0.1` |
| `10.x.x.x` / `192.168.x.x` / `172.16–31.x.x` / `169.254.x.x` | ✅ | 私网 + 链路本地 |
| 域名（任何） | ❌ | **一个域名解析到哪儿由 DNS 说了算**，只有 https 能保证中途没人改包 |
| 公网 IP | ❌ | |
| 空串 / 段数不是 4 / 某段越界 / 非数字 | ❌ | |

**这道门放在客户端是有原因的**：`res/xml/network_security_config.xml` 里
`base-config cleartextTrafficPermitted="true"` 是全工程**唯一**的明文放行口，
而它**不支持 `192.168.0.0/16` 这种网段写法**（写了也不会匹配）。要在客户端这一层收死，
就只能把「私网明文」整条路砍掉——而产品需要它（自建的家里 / 宿舍那台服务器）。
所以真正的门在 `Net.post()`（`Net.kt:307`）：

```kotlin
if (target.protocol.equals("http", true) && !cleartextAllowed(target.host)) {
    return@withContext NetReply(false, "这个地址不能用 http 连接；请把服务器地址改成 https://…")
}
```

`cleartextAllowed()` **只放行环回 + 私网**（`10/8`、`172.16/12`、`192.168/16`、`169.254/16`），域名一律拒绝。
提示文案也不按「局域网 / 公网」二分讲——用户只看见「你填的地址是 http 还是 https」，
所以提示只按地址说。

> **一个容易误会的点**：`cleartextAllowed()` 放行环回，但**用户已经填不进环回地址了**
> ——`setServerUrl` 会先用 `isUsableServerUrl()` 拒掉 `localhost` / `127/8` / `[::1]`（2.1.6）。
> 两条规则不冲突，各管一段：一条管「这个地址能不能存」，一条管「这个地址能不能用明文拨」。
> **改其中一条时不要顺手把另一条也改掉**：`CleartextTest` 与 `ServerAddressTest` 分别钉着它们。

**以后新增任何网络出口（图片加载 / WebView / 三方 SDK / 新的下载器）都必须重新评估这条配置**：
它放行的是**整个进程**的明文流量，不是只对同步那一条连接生效。

#### 2.5.3 超时

| 位置 | 连接 | 读 |
| --- | --- | --- |
| `Net.post()`（同步 / 登录 / 伙伴动作） | `5_000` ms | `8_000` ms |
| `UpdateChecker.get()`（版本清单） | `8_000` ms | `12_000` ms |
| `UpdateDownloader.download()`（APK） | `8_000` ms | `20_000` ms |

同步给得短是有意的：**服务器没开时界面几秒内就能给出提示**，不会让人以为按钮卡死。

#### 2.5.4 `friendly()` 错误文案怎么映射

```kotlin
private fun friendly(e: Exception): String = when (e) {
    is SocketTimeoutException -> "服务器没响应（超时了）"
    is ConnectException -> "连不上服务器：检查网络，或确认「服务器地址」填对了"
    is UnknownHostException -> "这个服务器地址解析不了"
    else -> e.message?.takeIf { it.isNotBlank() }?.let { "连不上服务器：$it" } ?: "连不上服务器"
}
```

**措辞要求**（注释原话）：不要写成「看看电脑上的服务器窗口 / 数据线」。
这个 App 的定位是**不同网络下的人用同一台服务器当媒介**，用户看不到服务器在哪，
也不该被要求去检查某台「自己的电脑」。

同一套口径还体现在另外四处文案里（只讲「你该填什么」，不假设服务器在哪）：

| 位置 | 现文案 | 删掉的是什么假设 |
| --- | --- | --- |
| `Net.kt` `post()`（空地址） | 「还没填服务器地址：去「我的 → 服务器」填上服务器地址（不填就一直单机用）」 | 不再暗示「你应该有一台同一 WiFi 的电脑」 |
| `Net.kt` `post()`（http 被拒） | 「这个地址不能用 http 连接；请把服务器地址改成 https://…」 | 删掉「明文」与「只有私网允许 http」的说明——那是实现细节，用户只需要知道该填什么 |
| `WellViewModel.setServerUrl`（填了环回地址） | 「不能填手机自己的地址；请填服务器地址，比如 https://well.example.com」 | 示例从「电脑的局域网地址」换成 https 域名 |
| `WellViewModel.setServerUrl`（格式不对） | 「地址要写成 https://域名 的样子，比如 https://well.example.com」 | 同上 |

> **改文案时注意**：两句提示**不能合成一句「地址不合法」**。两种错的改法完全不同
> ——「格式没写对」要改写法，「填了 `127.0.0.1`」是概念错（那是手机自己），必须直接告诉他
> 该填服务器地址。这条有单测钉着（`ServerAddressTest` 的「填本机地址时的提示是让他改填电脑地址」
> 那条用例，断言 `contains("不能填手机自己的地址")` 且 `contains("https://well.example.com")`）。

除异常之外，还有几处「服务器明确说不行」的映射：

| 报文 | 翻成 | 代码 |
| --- | --- | --- |
| HTTP 状态非 2xx 且正文不是 JSON | `"服务器返回的内容看不懂（HTTP $status）"` | `post()` |
| `ok = false` 且没给 `error` | `"服务器拒绝了这次请求"` | `post()` |
| 有 `auth` 键且值为 false | `authFailed = true` | `post()` |
| `kicked = true` | 单独的 `kicked` 标记（**不与普通失效混在一起**） | `NetReply` |
| `/api/sync` 回包解析失败 | `"服务器返回的内容看不懂"` | `Net.sync()` |

#### 2.5.5 关于「登录锁」

|  |  |
| --- | --- |
**`Net.kt` 里没有登录锁。** 登录锁（双账本：`身份码|IP` 10 次 + 全局「≥2 个不同来源
且累计 ≥20 次」）**完全在服务端 `server.mjs` 里**，客户端只是收到 `ok = false` 加一句
人话原因就照原样显示（`NetReply.error`）。

客户端能做的只有两件防连点的事，都不叫「锁」：

1. `WellViewModel` 的 `busy` 标志——所有登录 / 建档 / 改密码入口都是
   `if (busy) return "正在处理，等一下"`；
2. `Identity.hashPassword` 走 `withContext(Dispatchers.Default)`，避免主线程卡住。

> **登录锁只在服务端**（规则是「同一来源 10 次」+「≥2 个不同来源且累计 ≥20 次」）。客户端代码里找不到它，这是正常的。

---


### 2.6 `Wire.kt` / `SyncParser.kt` —— 报文映射

**它解决什么问题**：本地结构和服务器 JSON 之间只做「字段搬家」，不做任何判断。
分成两个文件是为了**出方向和入方向各管一头**：

| 文件 | 方向 | 用什么 | 能单测吗 |
| --- | --- | --- | --- |
| `Wire.kt` | 本地 → 服务器（**出**） | 手写 `Json` 拼字符串 | ✅ 输出可以直接逐字断言 |
| `SyncParser.kt` | 服务器 → 本地（**入**） | `org.json` | ❌ JVM 单测里 `org.json` 是空壳，靠真机验证 |

**`Json.kt` 为什么不直接用 `org.json`**：`org.json` 在 JVM 单测里只是个会抛 not-mocked 的
空壳，用了就没法给同步载荷写单测。而 `Json` 只做转义和拼接，输出内容可以直接断言。

#### 2.6.1 三处命名不一样（改的时候最容易踩）

| 本地 | 服务器 | 位置 |
| --- | --- | --- |
| `TaskKind.DAILY` / `TODO` | 小写 `"daily"` / `"todo"` | `wireKind()` / `kindOf()` |
| `misses` | **`points`** | `Wire.miss()` / `syncBody` 的 `points` 键 |
| `settleTime` | **`settle`** | `Wire.me()` 的 `"settle"` |
| `CheckIn.points`（`Double?`） | `"points"`（可为 `null`） | `Json.num(it) ?: "null"` |

第三处最容易看错：服务器回包里 `points` 数组装的是**扣分记录**，
而 `me.points` 对象装的是 `{today, total}`——**同名不同物**。

#### 2.6.2 请求体字段一览（`Wire.syncBody`）

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `apiVersion` | Int | `CLIENT_API_VERSION = 3`。**必带**（R5：服务端靠它决定要不要给手机号明文回声） |
| `today` / `now` / `tz` | String / String / Int | 本地日期、本地时分、时区偏移分钟（北京 = 480） |
| `token` | String | 通行证 |
| `since` | String | 上次的服务器时间，只影响「它推给我的新消息」 |
| `me` | Object | 见 2.6.3 |
| `tasksHash` / `checkInsHash` / `pointsHash` | String | 三份指纹，**每次都带**（除非该类被 `suppressed`） |
| `tasks` / `checkIns` / `points` | Array | **只在需要整套传时才带** |

`me` 对象（`Wire.me`）：

| 字段 | 说明 |
| --- | --- |
| `id` / `nickname` / `avatarColor` / `avatarEmoji` | 每次必带 |
| `phone` | **只在 `data.sentPhone != p.phone` 时带** |
| `pw` | **只在 `data.sentPw != p.password` 时带** |
| `code` | 见 2.6.4 |
| `settle` / `useCustomSettle` | 结算设置 |
| `points` | `{today, total}`，来自 `pointsSummary()` |
| `pointsSince` | 积分起算日 |
| `share` | `{global, points, partners}` |

**为什么手机号/密码散列只在变了才发**：以前每 5 秒重发一次，局域网被嗅探
就等于拿到「可离线暴力破解的散列」。发空串会覆盖服务器上的值，
所以「没变」时**干脆不带这个键**，而不是发空串；解绑手机号属于「变了」，照常带。

`share.partners` 有一个坑（注释原话）：

> 键是身份编号，**不能再套一层 `Json.str`**：`Json.obj` 会自己转义键名，
> 再包一次就变成 `"\"8bb2…\""`，服务器按 id 查不到，等于没开。

#### 2.6.3 响应体字段（`SyncParser.parse`）

| 字段 | 本地落点 | 缺字段时 |
| --- | --- | --- |
| `token` / `serverTime` | `SyncPayload.token` / `.serverTime` | 空串 → `mergeSync` 保留旧值 |
| `partners` / `messages` / `chats` / `requests` / `outgoing` | 同名数组 | `emptyList()` |
| `hasPw` | `Boolean` | **默认 `true`**（老服务器不回这个字段，当成「有」才安全：否则会一直重传密码散列） |
| `hasPhone` | `Boolean?` | **缺字段 = `null`**（服务器没说），不能当 `false` |
| `phoneHash` | String | 空串 = 没绑 |
| `apiVersion` | Int | `0` = 老服务器 |
| `quotas` | `List<QuotaHit>` | 优先读 `quotas`，没有就退回单条 `quota` |

**`hasPhone` 的三态为什么必须**（`SyncPayload` 注释）：

> 老服务器缺字段时如果当成「没有」，本机会以为服务器把手机号弄丢了，
> 于是每轮都重传一次手机号明文 —— 正好把少传手机号省下来的曝光量又还回去。

配套的教训：**缺字段的默认值要往「安全方向」给**。
`hasPw` 默认 `true` 是安全方向（不重传），手机号那条默认给空串就是错的方向。

#### 2.6.4 `API_VERSION = 3` 的协商，以及为什么 `Wire.me` 写死 `< 2`

```kotlin
if (p.code.isNotBlank() && (data.serverApiVersion < 2 || data.sentCode != p.code)) {
    fields += "code" to Json.str(p.code)
}
```

拆开看这个条件：

| 子条件 | 作用 |
| --- | --- |
| `p.code.isNotBlank()` | 本机还没有身份时（登录页期间）`code` 是空串。**空身份码一律不上行**——发过去在老服务端会被判「身份码格式不对」，新服务端也只是原样回一句没用的话 |
| `data.serverApiVersion < 2` | **对面是老服务端 → 每轮都带**，不敢省 |
| `data.sentCode != p.code` | 对面够新 → 只在**变了**的时候带 |

**为什么写死 `2` 而不用 `CLIENT_API_VERSION`**（注释原话）：

> **判据写死 2，不能用 CLIENT_API_VERSION**：那个常量会随客户端能力往上走
> ，拿它当门槛的话，一台只支持接口 3 的旧服务器
> 明明支持省略，客户端却会退回去每次同步都重发身份码。

这就是「客户端能力版本」和「协议兼容闸门」的区别：

- `CLIENT_API_VERSION` 回答「我是第几代客户端」（它会一直涨）；
- `2` 回答「从哪一代服务端开始支持『没带就沿用』」（**它永远不变**）。

`serverApiVersion` 从哪来、为什么要落盘：

| 来源 | 代码 |
| --- | --- |
| 登录成功 | `WellViewModel.restore()`：`serverApiVersion = r.apiVersion`（`Net.login` 读回包 `apiVersion`） |
| 同步成功 | `pushOnce()`：`serverApiVersion = payload?.apiVersion ?: d.serverApiVersion` |
| 换服务器 | `setServerUrl()`：**重置成 `0`** |

**落盘的理由**：重启后第一轮就得用对，否则又会先失败一次。
**换服务器要重置的理由**：本机记着上一台服务端的
`apiVersion = 2`，用户把地址改到一台老服务端之后，客户端仍然省略身份码
——每轮都被判「身份码格式不对」，「成功一次、失败一次」的交替又回来了。
配额上限同理：那是上一台机器的规矩，所以 `quotaPaused` 也一起清空。

#### 2.6.5 `Wire` 里其余报文

| 方法 | 端点 | 必带 | 备注 |
| --- | --- | --- | --- |
| `loginBody` | `/api/login` | `password`（明文）+ `pw`（本地算的散列） | 身份码与手机号二选一。`apiVersion` 也带（R5） |
| `requestPartnerBody` | `/api/requestPartner` | `token`、`by`（`code`/`phone`）、`key` | |
| `respondRequestBody` | `/api/respondRequest` | `token`、`requestId`、`accept` | |
| `removePartnerBody` | `/api/removePartner` | `token`、`partnerId` | |
| `urgeBody` | `/api/urge` | `token`、`toId`、`kind`、`line`、`text`、`clientId` | `clientId` 用于去重 |
| `chatBody` | `/api/chat` | `token`、`toId`、`text`、`clientId` | 同上 |
| `feedbackBody` | `/api/feedback` | `token`、`text`、`version`、`platform` | **界面已经不再调它**，留着给旧版客户端和备用入口 |
| `clearBody` | `/api/clear` | 只有 `token` | 不做成「传空数组」——那样要依赖增量指纹判断，边界多 |
| `deleteAccountBody` | `/api/deleteAccount` | `token` + **密码明文** | 密码是让服务器确认「本人要删」，不是用来登录的 |

`clientId` 的意义：网络超时重发时，服务器按 id 认，**不会变成两条一样的消息**。

---


### 2.7 `SyncHash.kt` / `SyncError.kt` —— 指纹增量同步

**它解决什么问题**：每次同步都整份上传三份数组太浪费。改成「先报指纹，
一样就什么都不传，不一样才整套传」。

#### 2.7.1 三份指纹 + 一条自愈路径

```
本地算 tasksHash / checkInsHash / pointsHash
        ↓
和 ackedTasks / ackedCheckIns / ackedPoints（服务器已收下的）比
        ↓
  一样 → 只报指纹，不带数组
  不一样 → 整套传，服务器收下后把这些指纹记回 ackedX
        ↓
服务器发现指纹和它存的对不上 → 回 needFull
        ↓
客户端 forceFull：三个 include 全部置 true 再传一次
```

`needFull` 是**正常的自愈流程，不是错误**（`SyncReply.needFull` 注释）。
`pushOnce` 里的处理：

```kotlin
var r = Net.sync(serverBase(d.serverUrl), bodyOf(full = false))
if (!r.ok && r.needFull && !forceFull) {
    r = Net.sync(serverBase(d.serverUrl), bodyOf(full = true))
}
```

#### 2.7.2 为什么是 FNV-1a **64 位**

| 理由 | 说明 |
| --- | --- |
| 纯整数运算 | JVM 上稳定，安卓和服务器不需要同一实现（只有 App 算） |
| 不需要加密强度 | 只要「改一个字就变」 |
| 16 位十六进制 | 32 位只有约 43 亿种取值，改完恰好撞上旧指纹（约 1/2³²）时**这一次变更就不上传、也不报错**；64 位把这个概率压到可以忽略 |

**口径必须严格**（注释原话）：同一个任务在两次同步之间算出来的结果要一样。所以：

- 字段顺序写死；
- 可空字段用固定占位符 `"-"`；
- 布尔用 `"1"` / `"0"`；
- 数字统一写法：`num(v)` 里 `2.0` 写成 `2`；
- **条目顺序不影响结果**：`digest(lines)` 先 `sorted()` 再拼。
  这样「合并时把新记录插到前面」不会让指纹无意义地变一遍、白传一次全量。

空串也有值（FNV-1a 的 offset basis），不会和「没算过」混起来。

#### 2.7.3 `needFull` 之外的两条自愈

**① 手机号 / 密码「服务器那边丢了」**：`SyncHash.phoneLost(hasPhone, serverHash, localPhone)`。

| 输入 | 结论 | 为什么 |
| --- | --- | --- |
| 本机没绑手机号 | 不重传 | `sentPhone` 与本机一致，本来就不带这个字段 |
| `hasPhone == null` | **不重传** | 服务器没说 → 不知道 → 别动。当成「没有」的话每轮都重传明文 |
| `hasPhone == false` | 重传 | 服务器上确实没有 |
| `hasPhone == true` 但 `serverHash` 空 | 不重传 | 信息不全，宁可不动（下一轮再对） |
| `hasPhone == true` 且指纹不同 | 重传 | 本机用同一算法算 `fnv1a("phone:$localPhone")` 对一遍 |

密码那条更简单：`lostPw = payload?.hasPw == false && pwNow.isNotEmpty()`。

**为什么要在乎这个**（注释原话）：

> 「已上传」这类状态不能只记在客户端：服务器 `data.json` 被删 / 回滚后，客户端还以为传过了，
> 就永远不再补，等到换手机才听到「这个身份没设过密码」。

**② 身份码「服务器那边把我当新账号」**：`SyncError.shouldResendCode(error)`。

```kotlin
fun shouldResendCode(error: String): Boolean =
    error.contains("身份码格式不对") || error.contains("身份缺少编号")
```

- **只认这两句精确子串，不用 `contains("身份码")`**：另一个带「身份码」的拒绝是
  「这个身份码已经被别人登记了」，那种情况下重带同一个码毫无用处，
  只会变成每次同步都重置一次的无效循环。
- 命中就把 `sentCode` 清成空串，下一轮重带一次，自愈，用户什么都不用做。
- **这条路现在基本走不到**（先协商 `apiVersion`，旧服务端每轮都带）。
  注释明确写了：`别再往里加判据了：该修的是协商，不是事后猜。`

---


### 2.8 `Update.kt` —— 检查更新（Well-1.0 去固定站点版）

**它解决什么问题**：让 App 去**使用者自己搭建的更新站点**问一句「有没有新版本」，
查到就下载，下完交给系统安装器。**和用户自己的数据服务器完全无关**——
那个站上只有版本清单、详情页与安装包，没有任务、打卡、身份码。

> **Well-1.0 起应用里不内置任何站点地址**：`UPDATE_BASE_URL`、`UPDATE_SHARE_CODE`、
> `UpdateReporter`（下载上报）、`UPDATE_FEEDBACK_PATH` 全部删除；`Update.kt` 只留
> 「路径约定 + 把使用者填的地址拼成请求 + 判新 + 下载」。没填就是未配置，一个请求都不发。

#### 2.8.1 地址：使用者填的，没有兜底

```kotlin
const val UPDATE_PRODUCTS_PATH = "/data/products.json"
const val UPDATE_DETAIL_PATH = "/well.html"

fun resolveUpdateBase(raw: String): String = raw.trim()
fun resolveFeedbackUrl(raw: String): String = raw.trim()
// updateUrl(path, base) / feedbackUrl(page, versionName, os) 见下
```

| 来源 | 存哪 | 生效值 | 语义 |
| --- | --- | --- | --- |
| 更新站点 | `AppData.updateBase`（默认 `""`） | `resolveUpdateBase(填的值)` | 完整站点前缀；**空 = 未配置** |
| 反馈页 | `AppData.feedbackPage`（默认 `""`） | `resolveFeedbackUrl(填的值)` | **完整网页地址**（不是站点前缀）；**空 = 不显示「问题反馈」入口** |

- 两个字段都**只在本机**（不随同步上传），在 `Store.kt` 的 JSON 里各自读写；
- `updateUrl(path, base)` **没有默认 `base` 参数**：所有调用点必须显式传站点，避免任何一处偷偷落回某个固定地址；`path` 或 `base` 为空返回空串；
- `feedbackUrl(page, versionName, os)`：`page` 为空返回空串；否则在完整地址后追加 `ver=` 与 `os=`（值只留字母数字与 `. - _`，已有 `?` 用 `&`）；
- `WellViewModel.wellFormedSiteUrl(v)`：非空必须 `http://` 或 `https://` 开头且 `URL()` 能解析；**空串合法**（= 清掉配置）。`setUpdateBase()` 与 `setFeedbackPage()` 各存各的、互不影响。

**自建更新站点按约定放两处文件**：

| 路径 | 内容 |
| --- | --- |
| `/data/products.json` | 版本清单（顶层数组，Well 一项带 `key: "well"`、`latest_version`、可选 `latest_code` / `latest_size` / `latest_date`、下载地址 `download_url`） |
| `/well.html` | 版本详情页（「看这一版改了什么」跳这里） |

**反馈页不要求与更新站点同站**：它是另一个选填字段，填完整网页地址即可；
留空时「我的」页根本没有「问题反馈」这一行。

#### 2.8.2 冷启动自动检查

```kotlin
fun shouldAutoCheck(autoOn: Boolean, hasBase: Boolean): Boolean =
    hasBase && autoOn
```

两条都满足才在冷启动发一次请求：
1. 填了更新站点地址（`hasBase`）；
2. 用户没关「自动检查更新」（`WellStore.autoUpdate`，缺键 = 开）。

每次打开 App 都查一次（**没有 6 小时节流，也没有「上次查过」时间戳**）；
自动查的失败与「已是最新」**静默**，只有 `Newer` 才弹窗。退到后台再回来不重查。

#### 2.8.3 判新口径（`Update.decide`）

按优先级三层：

| 层 | 规则 | 例子 |
| --- | --- | --- |
| 1 | **版本名逐段比数字**（主口径） | `Well-1.10 > Well-1.9`、`Well-2.0 > Well-1.99`、缺的段当 0 |
| 2 | **字面相同一律「已最新」**，哪怕 `latest_code` 更大 | 防「提示有新版本、下载到的却是同一个包」 |
| 3 | 名字**排位相同但字面不同**（`Well-1.0` vs `Well-1.0.0`）才用 `latest_code` 分高低 | `entry.versionCode > 0 && currentCode > 0 && entry.versionCode > currentCode` |

`compareNames()` 的两个细节：

- 先去掉开头的 `Well-` 前缀（忽略大小写），再去掉 `v` / `V`；
- **带非数字后缀的段算「预发布」**，比同数字的正式版低：`Well-1.0-beta2 < Well-1.0`。

为什么版本名是主口径：站点清单里只有 `latest_version` 是必填的，`latest_code` 可以没有。

#### 2.8.4 三道「装之前先认包」的闸

| 闸 | 函数 | 规则 |
| --- | --- | --- |
| ① 下载地址白名单 | `downloadUrlAllowed(url, base)` | **站点与下载地址都必须是 https**，**且主机名相同**；外站域名 / http / 乱七八糟的串一律整条拒掉 |
| ② 落盘文件名 | `apkFileName(versionName)` | 只留字母数字和 `. - _`，`trim('.')`，最多 32 字符；名称以 `Well-` 开头（忽略大小写）时规范成 `Well-<后缀>.apk`（`Well-1.0` → `Well-1.0.apk`），否则 `Well-v<版本>.apk`，空名 `Well-vnew.apk`。`../../databases/well.xml` 会被削成 `databaseswellxml` 之类 |
| ③ 包名与签名比对 | `UpdateCenter.verifyApk`（界面层） | 下完用 `PackageManager` 比对包名与签名，和本机签名不一致就**删包、不往系统安装器递** |

①的理由（注释原话）：站点一旦被改（或被劫持）给出 `http://别的域名/x.apk`，
App 就会照单全收地下载并递给系统安装器——**「检查更新」等于变成任意 APK 的入口**。
Well-1.0 起配置的站点本身也要求 https（见函数注释：「配置的站点是 http 时，这里一律返回 false」）。

##### 站点可配之后的三个边界

| 边界 | 规则 | 为什么不能放松 |
| --- | --- | --- |
| 保存地址时**不强制 https** | `setUpdateBase()` 只要求 `http://` 或 `https://` 开头且 `URL()` 能解析 | 使用者可能填内网的镜像站，浏览器打得开就该让 App 查得到 |
| **查询**允许 http | `UpdateChecker.check(base)` 只走 `updateUrl` + GET | 只是读一份版本清单 |
| **下载并安装**只认 https | `downloadUrlAllowed()` 要求站点与下载地址都是 https 且同主机；配置的站点是 http 时直接返回 false，`decide()` 给 `Failed("版本清单给的下载地址不是这个更新站点的 https 地址，这一版不敢装")` | 明文 http 下发的安装包路上能被换掉，中间人换一个包就等于静默升级成别人的 App |

**http 站点查到新版本之后会怎样**：弹窗里能看到「有新版本」，但「下载并安装」这条链路不可用
——用户得自己去那个站点下。这是有意的取舍：内网自建可以，但不能走 App 的自动安装。

#### 2.8.5 `Content-Length` 校验与 FileProvider

```kotlin
if (total > 0 && written != total) {
    dest.delete()
    return@withContext "安装包没下载完整（$written/$total 字节），再来一次"
}
```

**为什么必须校验**（注释原话）：站点那份 APK 有 9 MB，中途断流时 `HttpURLConnection`
**不会抛异常，只是提前 EOF**。不校验的话，交给系统安装器的是一个半截包，
用户看到的是「解析安装包失败」，完全不知道是没下完。

FileProvider（`<包名>.fileprovider`，只开 `updates/` 一层）把 `content://` URI 交给系统安装器；
安卓 8+ 要先允许「安装未知应用」（权限 `REQUEST_INSTALL_PACKAGES`），App 会引导到系统设置页。

#### 2.8.6 站点清单要什么

`data/products.json` 顶层是**数组**，Well 那条至少要有：

| 字段 | 必需 | 用途 |
| --- | --- | --- |
| `key` | ✅ | `"well"`（大小写不敏感），用来挑出这一条 |
| `latest_version` | ✅ | 判新的主口径（如 `Well-1.1`） |
| `latest_size` / `latest_date` | ✅ | 面板上显示「8.6 MB · 2026-12-01」 |
| `download_url` | ✅ | 过①的闸之后才能用 |
| `latest_code` | ❌ | 可选。有就参与第 3 层判定，没有就纯按名字比 |

小工具 `formatSize(bytes)`：用 `Locale.US` 固定小数点——某些系统语言下 `%.1f` 会给逗号（`8,6 MB`）。

#### 2.8.7 检查更新的失败文案分档

| 情况 | 文案 |
| --- | --- |
| 未配置更新站点 | `"还没配置更新站点：长按「我的 → 版本」打开服务器面板，在「更新站点地址」里填上你自己搭建的站点"`（一个请求都不发） |
| 清单里没有 Well 项 | `"更新站点的版本清单里没找到 Well 这一项"` |
| 版本名为空 / 下载地址为空 | `"版本清单里没写版本号"` / `"版本清单里没给下载地址"` |
| 下载地址没过闸 | `"版本清单给的下载地址不是这个更新站点的 https 地址，这一版不敢装"` |
| HTTP 403 | `"更新站点拒绝了这次请求（HTTP 403），检查一下站点配置"` |
| HTTP 404 | `"更新站点上没找到版本清单"` |
| HTTP 500–599 | `"更新站点出错了（HTTP $status），过一会儿再试"` |
| 其它非 2xx | `"更新站点回了个看不懂的回应（HTTP $status）"` |
| 超时 / 连不上 | `"连不上更新站点，可能是这会儿没网"` |
| 清单解析失败 | `"版本清单看不懂（站点格式可能变了）"` |

`Update` 的 `User-Agent` 是 `"$APP_VERSION (android)"`（即 `Well-1.0 (android)`），
请求头只带它，不携带任何账号或身份信息。

---


### 2.9 `Json.kt` / `PomodoroEngine.kt` / `PomodoroNotify.kt`

#### 2.9.1 `Json.kt`（47 行）

只做两件事：转义、拼接。

| 函数 | 行为 | 边界 |
| --- | --- | --- |
| `str(v)` | 加引号 + 转义 `" \ \n \r \t \b \f`，控制字符转 `\uXXXX` | 不用 `org.json`，输出可断言 |
| `num(Double)` | 整数写成整数（`2.0` → `"2"`） | 与 `SyncHash.num` 同口径 |
| `num(Int)` / `bool` | 直转 | |
| `nullableStr(v: String?)` | `null` → 字面 `null`，不是空串 | **服务器要区分「没有」和「空」** |
| `obj(fields)` | `{"k":v,...}`，键名也过 `str()` | 「键不要再套一层 `Json.str`」的坑就在这 |
| `arr(items)` | `[a,b,...]` | |

**注意 `obj` 会自己转义键名**——这就是 2.6.2 里 `share.partners` 那个坑。

#### 2.9.2 `PomodoroEngine.kt`（28 行）

**它解决什么问题**：番茄钟「到点就推进」的**唯一入口**。

```kotlin
fun advance(context: Context, now: Long = System.currentTimeMillis()): Pair<Pomo, Boolean> {
    val p = WellStore.loadPomo(context)
    val (next, finished) = pomoAdvance(p, now, todayStr(Date(now)))
    if (finished) {
        WellStore.savePomo(context, next)
        PomodoroNotify.finished(context, next)
    }
    return next to finished
}
```

调用方有两个，**都走这里**：

1. 前台服务 `PomodoroService`（每秒一次）；
2. 界面的 `viewModelScope` 循环（`WellViewModel.watchPomo`，每秒一次）。

**为什么必须只有一个入口**（工程约定 + 注释）：

> 分开写会出现「进度走了但通知没发」—— 谁先把 `running` 置 false，另一个就读到「已经停」，
> 收尾那一步永远不执行。

`pomoAdvance()` 自身是**幂等**的：走完一次后 `running = false`，第二次调用直接返回
`(原状态, false)`，所以两边同时每秒调也不会算成两个番茄。

只有 `finished == true` 才写盘：省掉每秒一次无意义的 SharedPreferences 写入。

#### 2.9.3 `PomodoroNotify.kt`（92 行）

**它解决什么问题**：走完一段时「响一下」——一条通知 + 一次震动。

| 项 | 值 / 做法 | 为什么 |
| --- | --- | --- |
| 为什么在数据层而不在服务里 | 到点可能由服务推进，也可能由界面循环推进；**只有先发现的那一个**会调到这里 | 放在推进函数旁边，才不会出现「服务发现已经有人推进过了，于是没响」 |
| 通知渠道 | `"pomo"`，**和前台服务共用** | 用户关掉这个渠道，倒计时和完成提醒一起关，符合直觉 |
| 通知 id | `NOTIF_DONE = 72`（固定） | 重复调用是同一条通知，不会堆 |
| 标题/正文 | 专注段结束 → 「一个番茄完成」/「去休息 N 分钟」；休息段结束 → 「休息结束」/「回来继续」 | |
| 点击 | `PendingIntent` 打开 `MainActivity`，`FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE` | |
| 震动 | SDK ≥ 31 用 `VibratorManager.defaultVibrator`，否则 `Vibrator`；`hasVibrator()` 为假就不震；SDK ≥ 26 用 `VibrationEffect.createOneShot(500, DEFAULT_AMPLITUDE)`，否则 `vibrate(500)` | 全部 `runCatching` 包住——震动失败不该让番茄钟崩 |
| 渠道创建 | SDK < 26 直接 return | `NotificationChannel` 是 API 26 才有的 |

**一个小陷阱**：`finished()` 里的 `val wasFocus = next.mode != "focus"`——
注意 `next` 已经是**切段之后**的状态，所以「刚走完的是专注段」等价于「新 mode 不是 focus」。
这是正确的，但变量名叫 `wasFocus` 容易读成「原本是专注」，改的时候别改错。

> 记住这条：**部分国产系统（如 vivo 的 Funtouch）新装 App 的通知默认是关的**，
> `pm grant POST_NOTIFICATIONS` 会报 `Unknown permission`（系统 base 低于 Android 13，
> 靠它自己的开关）。所以番茄钟面板做了「通知关着」的橙色提示条 + 一键跳系统设置，
> 不要指望权限申请能弹出来。

---


### 2.10 `TaskReminder.kt`（service 包，192 行）—— 任务快结束提醒的闹钟与系统通知

**它解决什么问题**：用户开了「任务快结束前提醒」后，到「任务截止 − 提前分钟数」时发一条系统通知，即使 App 在后台 / 息屏也能到。纯函数（谁该提醒、什么时候）在 `domain/Reminders.kt`（3.9），这里只负责 Android 侧：闹钟、通知、广播接收器；服务端一行未改。

| 入口 | 触发时机 |
| --- | --- |
| `TaskReminder.sync(context, data = null)` | 设置开关 / 档位 / 自定义分钟（`MeScreen` 6.4.2）、任务或打卡变化（`WellViewModel.commit`，提醒开着时传刚提交的 `next`，不等落盘）、App 回到前台（`MainActivity.onStart`）、闹钟到点（`TaskReminderReceiver`）、开机 / 更新安装 / 改时间 / 换时区 / 跨天（`TaskReminderBootReceiver`） |

`sync()` 做三件事：

1. **先取消旧闹钟**（固定 requestCode `9201` 的 `PendingIntent`，`ACTION = com.ruomu.well.action.TASK_REMIND_TRIGGER`）；开关关着直接返回。
2. 读当前账号数据（调用方传了 `data` 就用传入的），算 `effectiveSettleOf(data)`、提前分钟数、去重键（只保留日期 ≥ 今天的），调 `dueRemindersNow(...)` 把此刻已进入提前窗口、还没发过的提醒立刻发掉；**通知权限没给时不记去重键**（`post()` 返回 false），等允许后回 App 还能补发。
3. 调 `nextReminderTrigger(...)` 算下一次触发时刻，交给 `AlarmManager`：Android 12+ 且 `canScheduleExactAlarms()` 为假时退 `setAndAllowWhileIdle`，否则 `setExactAndAllowWhileIdle`；抛异常再退非精确（保证提醒还能到）。

| 项 | 值 / 做法 |
| --- | --- |
| 通知渠道 | `task_remind` / 「任务截止提醒」，`IMPORTANCE_HIGH` + 震动（API 26+ 才建） |
| 通知 id | `10_000 + (key.hashCode() and 0x7fffffff) % 1_000_000`——同一条任务同一天重复发也是同一条，不堆 |
| 图标 / 样式 | `R.drawable.ic_pomo`、`BigTextStyle`、`CATEGORY_REMINDER`、`PRIORITY_HIGH`、`setAutoCancel(true)` |
| 点击 | `PendingIntent` 打开 `MainActivity`（`NEW_TASK or CLEAR_TOP`），`FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE` |
| 权限 | 清单声明 `POST_NOTIFICATIONS`、`RECEIVE_BOOT_COMPLETED`、`SCHEDULE_EXACT_ALARM`、`USE_EXACT_ALARM`；Android 13+ 无 `POST_NOTIFICATIONS` 时 `post()` 返回 false、不发通知；`USE_EXACT_ALARM` 让 Android 13+ 自动获得精确闹钟 |
| 接收器 | `TaskReminderReceiver`（`exported=false`，只收自家闹钟）；`TaskReminderBootReceiver`（`exported=true`，监听 `BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` / `TIME_SET` / `TIMEZONE_CHANGED` / `DATE_CHANGED`，收到就 `sync`） |

> 提醒的开关 / 分钟数是**设备级**偏好（`Store.kt` 2.2.1），不跟着账号同步，也不上传服务器。

---

## 第 3 章 领域逻辑（纯函数）

这一章的全部文件都有三个共同点，改之前先接受这三条：

1. **不碰存储、不碰 Android API**。要读写盘就去 `data/`，要改状态就去第 4 章。
2. **「今天」「现在」都是参数**，不是内部取的。所以单测能把时间固定在 `2026-12-03T00:12` 验边界。
3. **同一个输入永远同一个输出**。有随机的（鼓励文案）用 `seed` 注入，有当前时刻的用 `Date` 注入。

单测 **396 条**（`app/src/test/java/com/ruomu/well/`，`grep -c "@Test"` 实测），绝大多数都在这一层。
跑的时候加 `--rerun-tasks`，否则可能命中 `FROM-CACHE` 等于没跑：

```
gradlew testDebugUnitTest --rerun-tasks
```

> 394 里还包括 `data/` 下的四个文件（`StoreLoadTest` 10 条、`UpdateTest` 43 条、
> `ServerAddressTest` 7 条、`ServerDefaultTest` 5 条），以及**两个源码级守护测试**
> （`ServerUrlGuardTest` 3 条、`PollQuietGuardTest`）。
> 「只测纯函数」这个说法仍然成立：工程没有 Robolectric，守护测试是**读源码文本**做断言的（见 0.5.1）。

---


### 3.1 `DateUtil.kt` —— 日期运算

**它解决什么问题**：在 `minSdk 24` 上做「本地日期 / 本地时分 / ISO 解析 / 日期选择器换算」，
不用 `java.time`。

**为什么不用 `java.time`**（注释原话）：`java.time` 要 API 26 或开 core library desugaring
（会引入额外依赖），而这里只需要本地时区的 `yyyy-MM-dd` / `HH:mm` 这几个动作，
`Calendar` 够用且零依赖。

**一个隐藏的线程安全问题**：`SimpleDateFormat` **不是线程安全的**，所以 `dateFormat()` /
`hmFormat()` 每次都新建实例。共享一个单例最容易在后台线程崩。

#### 3.1.1 「今天」与「截止」

| 函数 | 输入 | 输出 | 规则 / 边界 |
| --- | --- | --- | --- |
| `todayStr(d)` | `Date`（默认当前） | `"yyyy-MM-dd"` | **绝不能用 UTC**，否则早上 8 点前（东八区）会被算成前一天 |
| `nowHM(d)` | `Date` | `"HH:mm"` | |
| `tzMinutes(d)` | `Date` | 偏移分钟（北京 `480`） | 用 `TimeZone.getDefault().getOffset(t)`，跟随夏令时 |
| `isoNow(d)` | `Date` | `"2026-12-03T00:12:34.567+08:00"` | 带本地偏移，跨时区同步不丢信息 |
| `parseDate(s)` | `"yyyy-MM-dd"` | 本地零点 `Date?` | 失败返回 `null`（`isLenient = false`，`2026-02-30` 会失败） |
| `addDays(date, n)` | 日期字符串 + 天数 | 日期字符串 | **解析失败就原样返回**，不让坏数据把界面搞崩 |
| `daysBetween(a, b)` | 两个日期 | `Int` | `b - a`，正数表示 b 在后。**用毫秒差四舍五入**：夏令时那天只有 23 或 25 小时，直接除会得到 `0.958` 天 |
| `weekdayOf(date)` | 日期 | `0=周日..6=周六`，失败 `-1` | |
| `isScheduledToday(weekdays, date)` | 空列表 = 每天 | `Boolean` | `weekdays` 为空直接 `true`；`weekdayOf` 失败（`-1`）返回 `false` |
| `hmToMinutes(hm)` | `"HH:mm"` | 当天第几分钟 | **容忍 `"9:05"` 没补零**；解析失败按 0 |
| `isHmAfter(a, b)` | 两个时分 | `Boolean` | 按分钟比，**不用字符串比**——`"9:05" > "10:00"` 在字符串里是 `true` |
| `isPastDeadline(deadline, at)` | 截止时分 | `Boolean` | **严格大于才算过**。`23:59` 的截止在 `23:59` 那一刻还没过 |
| `parseIso(iso)` | ISO 串 | `Date?` | 按 `ISO_PATTERNS` 四条依次试：带毫秒+偏移 / 带偏移 / 带毫秒 / 不带。都失败则取前 10 位当日期 |
| `localDateOf(iso)` / `hmOf(iso)` | ISO 串 | 本地日期 / 本地时分 | 失败返回空串 |
| `prettyDate(date)` | 日期 | `"12月3日 周四"` | |
| `shortDate(date)` | 日期 | `"12/03"` | 用于「不是今天」的打卡时间前缀 |
| `greeting(d)` | `Date` | 文案 | `<6 还没睡 / <11 早上好 / <14 中午好 / <18 下午好 / 其余 晚上好` |

**具体边界举例**（这些在 `DateUtilTest` 里逐条跑）：

| 场景 | 结果 | 依据 |
| --- | --- | --- |
| `todayStr(Date("2026-12-03T00:12+08:00"))` | `"2026-12-03"` | 若误用 UTC 会得到 `"2026-12-02"` |
| `addDays("2026-02-28", 1)`（2026 非闰年） | `"2026-03-01"` | `Calendar.add(DAY_OF_MONTH, 1)` |
| `addDays("2024-02-28", 1)` | `"2024-02-29"` | 闰年 |
| `addDays("2024-02-29", 1)` | `"2024-03-01"` | |
| `addDays("2026-12-31", 1)` | `"2027-01-01"` | 跨年 |
| `daysBetween("2026-03-01", "2026-04-01")` | `31` | |
| `isPastDeadline("23:59", at = 23:59:30)` | `false` | 严格大于；`hhmmToMinutes` 相同 |
| `isPastDeadline("23:59", at = 次日 00:00)` | **`true`** | 调用方必须保证 `at` 是**同一归属日**内的时刻，否则会误判（见下） |

**`isPastDeadline` 的那个坑**：它只比「时分」，不比「日期」。所以「昨天 23:00 的截止，
现在 00:30」也会返回 `false`（因为 `00:30 < 23:00`）。**调用方负责先判日期**——
`Points.newMisses()` 里是这么做的：

```kotlin
val past = date < today || isPastDeadline(dl, now)   // 每日任务
val past = due < today  || (due == today && isPastDeadline(dl, now))  // 一次性待办
```

先判 `date < today`（严格更早 → 一定已过），只有「日期相同」才去比时分。**改这里要同时看两处。**

#### 3.1.2 42 格日历的日期运算

`monthGrid(year, month)` 在 `Calendar.kt` 里（见 3.5），`DateUtil` 只提供底层的日期加减。

**日期选择器为什么单独两个函数**：Compose 的 `DatePicker` 用的是「**UTC 零点毫秒**」。
直接拿本地零点去喂会差一天（东八区本地零点 = 前一天 16:00 UTC）。

| 函数 | 方向 | 做法 |
| --- | --- | --- |
| `dateToPickerMillis(date)` | `"2026-12-03"` → UTC 零点毫秒 | 取本地的年月日，再用 `TimeZone("UTC")` 零时零分零秒构造 |
| `pickerMillisToDate(millis)` | UTC 零点毫秒 → `"2026-12-03"` | 用 `TimeZone("UTC")` 拆年月日，再用 `Calendar` 本地构造，最后 format |

这两个函数是**成对**的：一个拆 UTC、一个建 UTC，中间不经过任何「本地零点」的换算，
所以无论手机在哪个时区都不会漂一天。单测在 `PickerDateTest`。

---


### 3.2 任务与打卡的分类：今日 / 以后要做 / 已完成

**这一节要小心**：**分组渲染在界面层**（`ui/screen/TodayScreen.kt`，本文不覆盖），
但**口径**有三个落点，都在本文范围内：

| 落点 | 位置 | 管什么 |
| --- | --- | --- |
| `isTodoForToday(t, today)` | `WellViewModel` | 「这笔待办该不该出现在今天的待办栏」 |
| `todayProgress(...)` | `Calendar.kt` | 「今天该做几件、做完几件」（概览卡与排行共用） |
| `tasksDueOn(tasks, date)` | `Calendar.kt` | 「那天该做什么」（日历面板、历史复盘用） |

#### 3.2.1 三栏的口径

**每日任务（Daily）**

该不该出现在今天 = 四条同时成立：

| 条件 | 代码 |
| --- | --- |
| 没归档 | `!t.archived` |
| 是每日任务 | `t.kind == TaskKind.DAILY` |
| 建任务那天 ≤ 今天 | `localDateOf(t.createdAt) <= today` |
| 今天在排期里 | `isScheduledToday(t.weekdays, today)`（`weekdays` 空 = 每天） |

**为什么要有「建任务那天 ≤ 今天」**：不然给「明天开始」建一条任务，
今天就会看到它——而它今天本来就不该做。

**今日待办（TODO，到期日已经到了）**

```kotlin
fun isTodoForToday(t: Task, today: String = todayStr()): Boolean {
    if (t.kind != TaskKind.TODO || t.archived) return false
    val due = t.dueDate ?: today          // 没有到期日的老数据当作今天到期
    return due <= today
}
```

**只有一条规则**：`due <= today`。注意它**不包含**「今天提前做完的未来任务」——
那条注释写得很明确：

> **不再包含「今天提前做完的未来任务」**：那种属于「以后要做」，
> 今天打勾只是提前做了，不该算进今天的待办数，也不该在栏里跳来跳去。

**以后要做（Future TODO）**

口径是 `dueDate > today`（含「今天提前打完勾」的）。**这与「昨天就到期、今天才打勾」不同**：
后者 `due <= today`，仍在今日待办栏里，只是按「已完成」沉底。

#### 3.2.2 为什么打勾后不跳走

用户在「以后要做」里给一笔未来待办打勾，**它仍留在「以后要做」栏里，只是沉到底部**。

理由是口径本身：分类只看 `dueDate`，不看「做完了没有」。
如果分类里掺进「做完了就移走」，会出现两个坏结果：

1. 用户想撤销（点错了）时找不到那一行——它已经跳到「今日待办」或消失了；
2. 每打一次勾整页重排，滚动位置跟着跳。

`TodayScreen.kt` 的注释写了这一条：「**今天打勾的以后任务仍留在『以后要做』里，
只是沉到底部**」，排序规则是「未完成在前；提前做完的沉底」。

#### 3.2.3 打卡的分类（`CheckIn` 的三种归属）

一条 `CheckIn` 有三个可能被误认为「日期」的字段，**它们不一定是同一天**：

| 字段 | 含义 | 补卡时会怎样 |
| --- | --- | --- |
| `date` | **这次打卡算在哪一天**（归属日） | 是**被补的那天**（比如 11/29） |
| `at` | 点下去的那一刻（ISO，带偏移） | 是**今天**（比如 12/03） |
| `makeup` | 是不是补的卡 | `true` |

`Points.isLateCheck()` 就是靠对比这两个日子判「补到别的日子」：

```kotlin
if (atDate != c.date) return true      // 每日任务：归属日与打卡日不同 = 晚
```

**所有「今天打了几条卡」的统计都用 `date`，不是 `at`**：
`Calendar.checkCountOn()` = `checkIns.count { it.date == date }`、
`Points.sumPoints()` 的今日得分也是按 `date` 筛。用 `at` 会让补卡算到补卡那一天。

---


### 3.3 `Points.kt` —— 积分规则

**它解决什么问题**：把「打勾值几分、漏做扣几分」写成一套可测的规则，
并且保证**任何地方都不出现写死的 2 分**（UI 只能引用 `DEFAULT_POINTS`）。

#### 3.3.1 分值表

| 情形 | 分值 | 代码 | 备注 |
| --- | --- | --- | --- |
| 按时打卡 | **+2** | `pointsForCheck(t, late=false)` = `DEFAULT_POINTS` | |
| 迟到打卡 | **+1** | `pointsForCheck(t, late=true)` = `1.0` | 满分的一半 |
| 补卡（`makeupScore = true`，默认） | **+1** | `WellViewModel.makeUpCheck`：`if (d.makeupScore) 1.0 else 0.0` | 补卡**一定是晚的** |
| 补卡（`makeupScore = false`） | **+0** | 同上 | 只影响**之后**补的卡 |
| 漏做（`deductScore = true`，默认） | **−2** | `newMisses()` 里 `points = DEFAULT_POINTS` | 负分在合计里 |
| 漏做（`deductScore = false`） | **不生成记录** | `settlePoints()` 第一行 `if (!d.pointsEnabled \|\| !d.deductScore) return` | 已有的保留 |

**总分可以负，不清零、不封顶**（`Points.kt` 顶部注释）。

#### 3.3.2 「晚」怎么判（`isLateCheck`）

四条判断，顺序不能反：

| # | 条件 | 结论 | 为什么 |
| --- | --- | --- | --- |
| 1 | `c.makeup` | **一定是晚** | 补卡本来就只给 1 分 |
| 2 | 找不到任务（任务已删） | **不判晚**（`false`） | 别拿看不见的规则扣人分 |
| 3 | 一次性待办 | 见下 | |
| 4 | 每日任务 | 见下 | |

**一次性待办**（`kind == TODO`）：

```
dueDate 为空            → false（没有到期日就没有「晚」）
atDate != due           → atDate > due   （晚于到期日=晚；早于到期日=不晚，提前做完不算迟到）
atDate == due           → isHmAfter(打卡时分, deadlineOf(t, settle))
```

**每日任务**：

```
atDate != c.date        → true           （打卡日 ≠ 归属日 = 补到别的日子，算晚）
否则                    → isHmAfter(hmOf(c.at), deadlineOf(t, settle))
```

`deadlineOf(t, settle)`：每日任务自己设了 `deadline` 就用它，否则跟**结算时间**；
一次性待办一律用结算时间。

**具体例子**（结算时间 `23:00`）：

| 任务 | createdAt 本地日 | 打卡 `at` | `date` | `makeup` | 判晚？ |
| --- | --- | --- | --- | --- | --- |
| 每日任务（无 deadline） | 12/01 | `12/03T22:59` | 12/03 | false | 否（22:59 < 23:00） |
| 每日任务（无 deadline） | 12/01 | `12/03T23:01` | 12/03 | false | **是** |
| 每日任务（无 deadline） | 12/01 | `12/03T23:59` | 12/03 | false | **是**（`23:59 > 23:00`） |
| 每日任务（无 deadline） | 12/01 | `12/03T00:05` | 12/03 | false | 否 |
| 每日任务，deadline `09:00` | 12/01 | `12/03T08:59` | 12/03 | false | 否 |
| 每日任务，deadline `09:00` | 12/01 | `12/03T09:00` | 12/03 | false | **否**（严格大于才算过） |
| 每日任务（无 deadline） | 12/01 | `12/03T00:05` | **11/29** | true | **是**（补卡） |
| 一次性待办 `due = 12/05` | — | `12/03T10:00` | 12/03 | false | 否（提前做完，`atDate < due`） |
| 一次性待办 `due = 12/05` | — | `12/06T10:00` | 12/06 | false | **是**（`atDate > due`） |
| 一次性待办 `due = 12/05` | — | `12/05T23:30` | 12/05 | false | **是**（同一天，比时分） |

> **注意上表第 3 行**：`23:59` 打卡、结算 `23:00` → 判晚。别被「23:59 打卡算今天」
> 这个说法误导——**归属日**是今天没错（`date = today`），但**分**是迟到分（+1）。
> 这两件事是两个字段在管：`date` 决定算在哪一天，`isLateCheck` 决定值几分。

#### 3.3.3 `pointsOfCheck()`：快照优先

```kotlin
fun pointsOfCheck(c: CheckIn): Double = c.points ?: (if (c.makeup) 1.0 else DEFAULT_POINTS)
```

**优先用 `CheckIn.points` 快照**，老数据没快照才按老规则推。
这样「之后改了结算时间 / 改了补卡分值」都不会改写历史分——`Model.kt` 的
`CheckIn.points` 注释叫它「打卡当时按规则算好的快照」。

> **代价**：`makeupScore` 从 `true` 改成 `false` 之后，**之前补的卡仍是 1 分**。
> 这是设计意图（改设置不该翻旧账），不是 bug。要「重算历史」只能删掉那些打卡重补。

#### 3.3.4 `newMisses()`：漏做怎么生成

**输入**：`tasks` / `checkIns` / `misses` / `now` / `settle` / `since`
**输出**：`List<PointMiss>`（**只有新增的**，不是全量）

六条设计（注释逐条列出，这里翻译成人话）：

| # | 规则 | 代码 |
| --- | --- | --- |
| 1 | **一次只算新增**：`misses` 里出现过的 `taskId@date` 不再重复扣 | `has = misses.mapTo(HashSet()) { "${it.taskId}@${it.date}" }` |
| 2 | **撤销打卡不会删 misses**（扣过就是扣过），所以以 `misses` 为唯一真相来源去重 | 同上 |
| 3 | 一次性待办过期**只扣一次**（按 `dueDate` 一条），不按天累加 | TODO 分支直接 `continue` |
| 4 | 建任务当天如果已经过了截止，**那天不算漏** | `bornAfterDeadline(t, date, dl)` |
| 5 | `since` 之前的日期一律不算 | 起点 = `max(since, 建任务那天)` |
| 6 | 已归档（`archived`）的任务不算 | `if (t.archived) continue` |

`since` 的健壮性处理（三行，全是边界）：

```kotlin
var from = if (DATE_REGEX.matches(since)) since else today    // 坏字符串退回今天
if (daysBetween(from, today) > 3660) from = addDays(today, -3660)  // 最多回看 10 年
if (from > today) return emptyList()                          // 未来起点：没有漏
```

**为什么要「最多回看 10 年」**：`pointsSince` 被改坏成一个很早的日期（或空串走到某个兜底），
逐天循环会跑成几万次 × 任务数，卡死界面。

`bornAfterDeadline(t, date, dl)`：

```kotlin
fun bornAfterDeadline(t: Task, date: String, dl: String): Boolean =
    localDateOf(t.createdAt) == date && isHmAfter(hmOf(t.createdAt), dl)
```

一句话：**建任务那天、且建的时候已经过了截止 → 那天不算漏。**
补卡清单也用它，否则「今天 22:00 建一条 deadline 09:00 的任务」立刻能在补卡清单里
白拿 1 分。

#### 3.3.5 `sumPoints()`：今日与累计

```
今日净分 = 今天归属( date == today )的打卡分 − 今天归属的扣分
累计净分 = 全部打卡分 − 全部扣分（可以为负，不清零不封顶）
```

**注意这里传进来的 `checkIns` / `misses` 已经是过滤过的**（见 3.3.6），
`sumPoints` 自己不知道「积分关着」这件事。

#### 3.3.6 `countedCheckIns()` / `countedMisses()`：唯一的过滤口

这两个是 `WellViewModel` 的 **private** 方法（不在 `Points.kt`，注意位置）：

```kotlin
private fun countedCheckIns(): List<CheckIn> {
    val d = data
    if (!d.pointsEnabled) return emptyList()                       // 积分关着 → 一条都不算
    val since = d.pointsSince
    return if (since.isBlank()) d.checkIns else d.checkIns.filter { it.date >= since }
}

private fun countedMisses(): List<PointMiss> {
    val d = data
    if (!d.pointsEnabled || !d.deductScore) return emptyList()     // 关积分 或 关扣分 → 一条都不算
    val since = d.pointsSince
    return if (since.isBlank()) d.misses else d.misses.filter { it.date >= since }
}
```

**为什么它们必须是唯一过滤口**：

> `countedCheckIns()` / `countedMisses()` 是唯一的过滤口，**别在界面里自己 filter**。

推理一遍就知道为什么：积分有三道闸（`pointsEnabled`、`deductScore`、`pointsSince`），
如果界面自己写一遍 `data.checkIns.filter { it.date >= since }`，那就必然漏掉前两道，
结果是「积分关着，统计页还显示总分」。所以所有对外出口都走这两个：

| 出口 | 用的是 |
| --- | --- |
| `pointsSummary(today)` | `sumPoints(countedCheckIns(), countedMisses(), today)` |
| `pointEntriesAll(limit)` | `pointEntries(countedCheckIns(), countedMisses(), …)` |
| `pointEntryCountAll()` | `countedCheckIns().size + countedMisses().size` |

> **`countedCheckIns()` 在积分关着时返回空列表**——注释明说了理由：
> 「界面本来就不显示，这里保持一致，免得别处偷偷算出来。」

#### 3.3.7 `deductionFrom()` 与 `pointsSince` / `deductSince` 的关系

```kotlin
private fun deductionFrom(d: AppData): String {
    val a = d.pointsSince; val b = d.deductSince
    return when {
        b.isBlank() -> a       // 没单独设扣分起点 → 跟积分起点
        a.isBlank() -> b
        b > a -> b             // 两个都有 → 取更晚的
        else -> a
    }
}
```

**取「更晚者」**，一路只在 `settlePoints()` 里用：

```kotlin
val added = newMisses(..., since = deductionFrom(d))
```

**为什么扣分要单独一个起点**：`pointsSince` 能一直往前挪（用户选「计算所有」），
但「扣分关过一段」这件事也得记住，否则重新打开扣分会把那段关着的日子**追溯扣回来**。
所以 `setDeductScore(true)` 把 `deductSince` 设成当天。

**两个日期的语义对照**：

| 场景 | `pointsSince` | `deductSince` | 判漏做从哪天起 |
| --- | --- | --- | --- |
| 首次打开积分，选「从今天」 | 今天 | 今天 | 今天 |
| 首次打开积分，选「计算所有」（最早打卡 10/01） | 10/01 | 10/01 | 10/01 |
| 之后关掉扣分三天，再打开 | 10/01 | 再打开那天 | 再打开那天（关着那三天不追扣） |
| 关掉扣分时 `deductSince` 不动 | 10/01 | 仍是上次的值 | 同左 |

**一处容易读错的细节**：`countedMisses()` 按 `pointsSince` 过滤，而 `newMisses()` 的起点是
`deductionFrom()`。这两个不是同一个值，**但不会互相矛盾**——因为 `deductSince` 永远
`>= pointsSince`（它要么等于 `pointsSince`，要么是「今天」这种更晚的日子），
所以生成出来的扣分记录必然 `date >= deductSince >= pointsSince`，
`countedMisses()` 按 `pointsSince` 过滤时不会漏掉它们。

> **改这里的人注意**：如果你让 `deductSince` 可能早于 `pointsSince`（比如允许手动往前填），
> 就会出现「扣分生成了但不计入总分」的静默不一致。要么保持这个不变式，要么把
> `countedMisses()` 也改成用 `deductionFrom()`。

#### 3.3.8 `setPointsEnabled(on, fromAll)` 的四件连带事

```kotlin
fun setPointsEnabled(on: Boolean, fromAll: Boolean = false) {
    val d = data
    if (on) {
        val since = if (fromAll) d.checkIns.minOfOrNull { it.date } ?: todayStr() else todayStr()
        commit(d.copy(
            pointsEnabled = true,
            pointsSince = since,
            deductSince = since,                       // ① 扣分从同一个起点
            share = d.share.copy(points = true),       // ② 顺手允许伙伴看积分
        ))
        if (fromAll && d.deductScore) settlePoints()   // ③ 立刻补历史漏做
    } else {
        commit(d.copy(pointsEnabled = false, share = d.share.copy(points = false)))  // ④ 关积分同时关共享
    }
}
```

| # | 连带动作 | 为什么 |
| --- | --- | --- |
| ① | `deductSince = since` | 选「从今天」就不该把昨天的漏做追着扣回来 |
| ② | `share.points = true` | 打开积分意味着「可以给伙伴看」，用户要单独关再去关 |
| ③ | `fromAll && deductScore` → 立刻 `settlePoints()` | 否则历史漏做要等下一分钟（每分钟结算一次）才补上 |
| ④ | 关积分同时 `share.points = false` | 任务进度照常共享，积分不再下发。**这也是为什么 `Wire.me` 不能只信存盘值** |

`pointsSince` 的两种取值（这就是任务书里那句「`pointsSince` = 今天 或 最早一条打卡日」）：

- `fromAll = false` → `todayStr()`（从今天）；
- `fromAll = true` → `d.checkIns.minOfOrNull { it.date } ?: todayStr()`（**最早一条打卡的 `date`**；
  没有任何打卡就退回今天）。

**「从今天」为什么不删历史记录**：`pointsSince` 就是过滤器，旧记录还在盘上、还在服务器上，
只是不进总分。所以这一步**不改任何一条 `CheckIn`**，可以随时改回来。

#### 3.3.9 `streakFor()` —— 连续天数怎么算

**输入**：`taskId`、`checkIns`、`today`
**输出**：`Streak(current, best)`

**规则**：

| 项 | 规则 | 代码 |
| --- | --- | --- |
| **分组** | **按 `taskId` 分组**，一条任务各自算连续 | `checkIns.filter { it.taskId == taskId }` |
| 日期集合 | 取 `date` 去重并排序（`toSortedSet()`） | 同一天两条打卡只算一天 |
| `current` 起点 | 今天有记录 → 从今天；今天没有 → **从昨天** | `var cursor = if (dates.contains(today)) today else addDays(today, -1)` |
| `current` 数法 | 从起点往前逐天检查，缺一天就停 | `while (dates.contains(cursor)) { current++; cursor = addDays(cursor, -1) }` |
| `best` 数法 | 排序后逐条看相邻间隔是否为 1 天，取最长 run | `if (daysBetween(prev, d) == 1) run + 1 else 1` |
| `best` 的下界 | **`best = maxOf(best, current)`** | 防止历史数据被删后出现 `best < current` 的怪值 |

**「今天还没打卡不算断」**：这是 `current` 起点用「昨天」的理由。
早上 8 点打开 App，昨天打了、今天还没打，显示的是「连续 5 天」而不是「0 天」。

**断点定义**：日期集合里出现一个缺失的 `yyyy-MM-dd` 就是断。
所以「昨天没打、前天打了」→ `current = 0`（从昨天开始就不 contains，
循环一次都不进）。`best` 仍然是历史最长。

**具体例子**（今天 `12/03`）：

| 打卡日期集合（同一任务） | `current` | `best` | 说明 |
| --- | --- | --- | --- |
| `{12/03, 12/02, 12/01}` | 3 | 3 | 含今天 |
| `{12/02, 12/01}` | 2 | 2 | 今天没打不算断 |
| `{12/03, 12/01}` | 1 | **1** | `12/02` 缺 → 今天起只连 1 天；`12/01` 与 `12/03` 之间隔着 `12/02`，两段各自的 run 都是 1，所以 `best` 也是 1。**注意这里 `best` 只数已有日期**，不会凭空补 |
| `{12/02}` | 1 | 1 | |
| `{12/01}` | **0** | 1 | 昨天没打 → 断 |
| `{}` | 0 | 0 | 提前 `return Streak(0, 0)` |
| `{12/03, 12/01, 11/30, 11/29}` | 1 | 3 | 当前 1（`12/02` 缺）；历史最长 `11/29–12/01` = 3 |

**跨月/跨年不需要特殊处理**：`addDays` 走 `Calendar`，`daysBetween` 走毫秒差，
`11/30 → 12/01` 与 `12/31 → 01/01` 都是间隔 1 天。

**为什么「按 taskId 分组」值得单独说**——
「伙伴连续天数改按任务分组」。以前把所有任务的打卡混在一起算，
用户有 3 个任务时「连续天数」会变成 3 倍，看着像作弊。

---


### 3.4 与 3.3 相邻的两个口径：`bestStreakAcross` 与「我的连续」

| 函数 | 位置 | 输出 | 用途 |
| --- | --- | --- | --- |
| `bestStreakAcross(tasks, checkIns, today)` | `Calendar.kt` | 所有**每日任务**（未归档）里 `best` 的最大值，没有任务返回 `0` | 统计页的「最长连续」 |
| `WellViewModel.myStreak()` | `WellViewModel` | 所有**每日任务**（未归档）里 `current` 的最大值 | 今日排行里我那一行 |

**两个都取最大，不是求和**（和网页版一致）。所以「有 3 个任务、都连续 5 天」
显示的是 5 天，不是 15 天。

`myStreak()` 用的是**未过滤的 `data.checkIns`**（不是 `countedCheckIns()`）——
连续天数是「打卡行为」，不是「积分」。积分关着的时候连续天数照常显示。

---


### 3.5 `Calendar.kt` —— 月历与补卡

**它解决什么问题**：把「一个月怎么摆成 42 格」「那天该做什么」「最近两周能补什么」
做成可测的纯函数，界面只负责画。

#### 3.5.1 固定 42 格、周一起始

```kotlin
const val CALENDAR_COLUMNS = 7
const val CALENDAR_ROWS = 6
const val CALENDAR_CELLS = 42
```

| 决定 | 理由（注释原话） |
| --- | --- |
| 固定 6 行 = 42 格 | 「翻月时卡片高度不跳，代价是月末可能多一行空白」 |
| 周一在第一列 | 网页版就是这个排法；`Calendar.DAY_OF_WEEK` 是 `1=周日..7=周六`，转成 `0=周一..6=周日` 的公式是 `(DAY_OF_WEEK - SUNDAY + 6) % 7` |

`monthGrid(year, month)`：

| 步骤 | 代码 |
| --- | --- |
| 参数校验 | `require(month in 1..12)` |
| 该月第一天 | `Calendar.clear(); set(year, month - 1, 1)` |
| 该月天数 | `first.getActualMaximum(Calendar.DAY_OF_MONTH)` |
| 第一格偏移 | `firstColumn = (DAY_OF_WEEK - SUNDAY + 6) % 7` |
| 每格 | `day = index - firstColumn + 1`，落在 `1..daysInMonth` 之外就是空格 `DayCell(null, 0)` |

**具体例子**：

| 月份 | 1 号是周几 | `firstColumn` | 第 0 格 | 第 1 格 |
| --- | --- | --- | --- | --- |
| 2026-12 | 周二 | 1 | 空 | 1 号 |
| 2026-11 | 周日 | 6 | 空 | 空（前 6 格空，第 6 格才是 1 号） |
| 2026-06 | 周一 | 0 | **1 号** | 2 号 |

`shiftMonth(year, month, delta)` 用 `Calendar.add(Calendar.MONTH, delta)` 翻月，**跨年自动进位**：
`(2026, 12, +1) → (2027, 1)`、`(2026, 1, -1) → (2025, 12)`。

#### 3.5.2 五档色阶与阈值

```kotlin
fun heatLevel(count: Int): Int = when {
    count <= 0 -> 0
    count == 1 -> 1
    count == 2 -> 2
    count in 3..4 -> 3
    else -> 4
}
```

| 档 | 打卡条数 | 含义 |
| --- | --- | --- |
| 0 | 0 | 那天没打卡 |
| 1 | 1 | 一条 |
| 2 | 2 | 两条 |
| 3 | 3–4 | 三条到四条 |
| 4 | ≥5 | 五条以上 |

`checkCountOn(checkIns, date)` = `checkIns.count { it.date == date }`——补的卡也算。

> **阈值只写在 `heatLevel()` 里**（工程约定）：调颜色不要动阈值。
> 单独抽成纯函数的理由（注释原话）：「让『3 条以上字变白』这类阈值有确定性单测，
> 不用靠截图肉眼判断颜色深浅。」

**今天描边、未来浅灰、待办小圆点**都在界面层（第 5–8 章），本文只确认两个数据来源：

| 视觉 | 数据来源 |
| --- | --- |
| 今天描边 | `todayStr()` 与格子的 `date` 相等（界面比） |
| 右下角待办圆点 | `hasPendingTodoOn(tasks, checkIns, date)`：那天有 `dueDate == date` 的未归档待办，且**没有任何打卡记录**（`it.id !in done`，注意 `done` 是「所有打卡的 taskId」，不按日期） |
| 未来浅灰 | 格子 `date > today`（界面判） |

#### 3.5.3 那天的清单（`dayItems`）

`tasksDueOn(tasks, date)` = **每日任务（那天之前建好 + 那天轮得到）** + **那天到期的待办**，
两段各自按 `createdAt` 排序，每日任务在前。

`dayItems()` 再给每一行算状态：

| `DayStatus` | 条件 | 含义 |
| --- | --- | --- |
| `DONE` | 有打卡记录（补的也算） | |
| `PLAN` | `date > today` | 未来，只是排期 |
| `MISSED` | `date < today` 且没记录 | 过去的日子，没做 |
| `OVERDUE` | `date == today` 且 `isPastDeadline(deadline)` | 今天，已过截止还没做 |
| `PENDING` | `date == today` 且没过截止 | 今天，还有时间 |

判断顺序不能反：先看 `date > today` / `date < today`，只有「就是今天」才去比时分。

**一次性待办的特殊口径**（注释原话 + 代码）：

> 只要有过打卡就算完成（**哪一天打的都算**），并把打卡日放在 `DayItem.checkedOn` 里，
> 界面上写「11/29 打的卡」。

```kotlin
val any = checkIns.filter { it.taskId == t.id }.maxByOrNull { it.at }   // 取最晚那条
checkedOn = any?.date?.takeIf { it != date }                           // 和当格不同才显示
```

**自定义打卡周期任务**：`tasksDueOn(tasks, date, cycleHistory, cycle)` 在每日与待办之外再并上
`cycleOccurrencesForDate(...)`（当天套用快照里开关开着、排到这一天、且任务建好于当天或更早的周期任务），
排序仍是「日常 → 周期 → 一次性」由 `planFirstOrder` 决定（`sortedBy { if (it.task.kind == TODO) 0 else 1 }`：一次性待办在前，其余在后）。
`dayItems` 对 `kind == CYCLE` 的行额外填 `DayItem.cycleDay` / `cycleTime`（这天的循环第几天与截止时间，日明细副标题写「第 X 天 · 截止 HH:mm」）；
状态：有卡按 `statusOfCheck`；窗口未结束（`now <= 截止 + 3h`）算「还没做」；否则未来日「还没做」、其余「超时」。
`makeupCandidates(..., now, cycleHistory, cycle)` 也补了周期任务：窗口已结束（截止 + 3h）还没卡的计划日可补（含今天的这次），建出来就过窗口的不补。

`dayStats(items)` 给「完成数 / 总数」：`DayStats(total, done)`，
派生 `missed = (total - done).coerceAtLeast(0)`、`percent = round(done * 100f / total)`（`total <= 0` 时 0）。

#### 3.5.4 今日完成率（`todayProgress`）

**这把尺子和今日页概览卡是同一把**（注释原话）：

```
分母 = 今天轮到的每日任务  +  todos
分子 = 今天有打卡的每日任务 + 有过打卡的 todos
todos 的入选条件：今天打过 OR 曾经打过 OR due <= today
```

逐条：

| 部分 | 代码 |
| --- | --- |
| `checkedToday` | `checkIns.filter { it.date == today }.mapTo(HashSet()) { it.taskId }` |
| `doneAny` | `checkIns.mapTo(HashSet()) { it.taskId }`（不管哪一天） |
| `daily` | 未归档 + DAILY + `localDateOf(createdAt) <= today` + `isScheduledToday(weekdays, today)` |
| `todos` | 未归档 + TODO + （今天打过 或 曾经打过 或 `due <= today`） |
| `total` | `daily.size + todos.size` |
| `done` | `daily` 里今天打卡的个数 + `todos` 里曾经打卡的个数 |

**为什么待办要「曾经打过」那一条**：一笔 12/05 到期的待办今天提前做完了，
今天的完成率应该 +1，否则「做完了完成率却不动」很怪。

#### 3.5.5 补卡候选（`makeupCandidates`）

**输入**：`tasks` / `checkIns` / `today` / `since` / `settle` / `days = 14`
**输出**：`List<MakeupItem>`（`task` + `date`），**按日期倒序**，同一天按任务 `createdAt`

| 规则 | 代码 |
| --- | --- |
| 只看**每日任务**，未归档 | `if (t.archived \|\| t.kind != TaskKind.DAILY) continue` |
| 过去 14 天，**不含今天** | `from = addDays(today, -14)`，`last = addDays(today, -1)` |
| 建任务之前的日子不算 | 起点 = `maxOf(from, sinceOk, born)` |
| `since` 之前的日子不算 | `sinceOk = if (YMD_REGEX.matches(since)) since else from` |
| 同一天同一任务已有记录的不出现 | `checked = checkIns.mapTo(HashSet()) { "${it.taskId}@${it.date}" }` |
| 建任务当天已过截止的也不算 | `!bornAfterDeadline(t, date, deadline)` |
| 那天轮得到才补 | `isScheduledToday(t.weekdays, date)` |

**为什么不含今天**（工程约定）：今天在今日页直接打勾，不混进补卡列表。
补卡只给 1 分（或 0 分），今天能打满 2 分，把它放进补卡清单等于诱导用户少拿分。

**边界举例**（今天 `12/03`）：

| 任务 | 情况 | 候选里有没有 |
| --- | --- | --- |
| 每日任务，`weekdays = []`（每天），12/01 建的 | 12/01 有打卡，12/02 没打 | 有 `12/02` |
| 同上，今天 12/03 | — | **没有**（不含今天） |
| 每日任务，`weekdays = [1,3,5]`（周一/三/五） | 窗口内只挑周一三五 | 只列那几天 |
| 12/02 23:00 建的任务，`deadline = 09:00` | 建的时候已过截止 | **没有 12/02** |
| 12/01 建的任务，11/30 那格 | 建任务之前 | **没有 11/30** |
| `pointsSince = 12/02` | 12/01 那格 | **没有 12/01**（补了等于白送分） |
| 已归档任务 | — | 不出现 |
| 一次性待办 | — | 不出现（待办没有「补卡」的概念） |

---


### 3.6 `Reports.kt` —— 统计页与数据面板

**它解决什么问题**：三块数据共用一套纯函数——趋势图、积分明细、每任务近 30 天完成率。

#### 3.6.1 趋势（`trendBars`）

```kotlin
fun trendBars(checkIns: List<CheckIn>, today: String, days: Int): List<TrendBar>
```

| 项 | 规则 |
| --- | --- |
| 两个跨度 | `TREND_DAYS_WEEK = 7`、`TREND_DAYS_MONTH = 30` |
| 输出长度 | **正好 `days` 根**，正序，最后一根是今天 |
| 起点 | `addDays(today, -(days - 1))` |
| **没打卡的日子也占一格**（`count = 0`） | 注释：「柱子跳过空白就看不出中断，而中断恰恰是这张图要告诉人的事」 |
| 参数非法 | `days <= 0` 或 `today` 不是 `yyyy-MM-dd` → `emptyList()` |

**为什么「空白也占格」重要**：如果只画有记录的日子，7 天里漏了中间一天，
图上会变成「6 根连续的柱」，看起来全勤。

#### 3.6.2 积分明细（`pointEntries`）

**四种来源**（`PointKind`）：

| `PointKind` | 什么时候 | `label(points)` 返回 |
| --- | --- | --- |
| `ON_TIME` | 没补卡、不晚、快照分 == 2 | `"按时完成"` |
| `LATE` | 不补卡但判晚（或快照分 < 2） | `"迟到完成 · 算一半"` |
| `MAKEUP` | `c.makeup` | `points > 0` → `"补卡 · 算一半"`；否则 `"补卡 · 不算分"` |
| `MISS` | 扣分记录 | `"没做 · 已扣分"` |

`PointKind.label(points)` 必须带参数，原因写得很清楚：

> 补卡的分值由用户自己选（1 分或不算分），所以不能固定写「算一半」——
> 按这条记录实际的分值说话。

**`checkKind()` 的第三层兜底**（容易漏的那个分支）：

```kotlin
fun checkKind(c: CheckIn, t: Task?, settle: String): PointKind = when {
    c.makeup -> PointKind.MAKEUP
    isLateCheck(c, t, settle) -> PointKind.LATE
    pointsOfCheck(c) < DEFAULT_POINTS - 1e-9 -> PointKind.LATE   // ← 任务已删时的兜底
    else -> PointKind.ON_TIME
}
```

第三条的理由（注释原话）：「任务已经被删（拿不到截止时间）时，用快照分兜底——
分只有 1 分那一定不是满分。不兜底的话，删掉的任务会显示成『按时完成 +1』，自相矛盾。」

**明细的排序与截断**：

| 项 | 规则 |
| --- | --- |
| 排序 | 按 `date` 倒序，同一天按 `at` 倒序（新的在上） |
| 截断 | `limit = POINTS_LIST_LIMIT = 100`；`limit <= 0` 表示不截断（测试与内部统计用） |
| 任务已删的标题 | `DELETED_TASK_TITLE = "（已删除的任务）"` |
| `points` 的方向 | 打卡为**正**、扣分为**负**（`points = -m.points`） |
| 显示 | `PointEntry.signed` 直接用 `signedPoints()`：正数带 `+`、负数带**全角减号** `−` |

**全角减号**：`MINUS_SIGN = "\u2212"`，不是 ASCII 的 `-`。跟网页版观感一致。

#### 3.6.3 「我的每个任务」（`taskLines`）

| 项 | 规则 |
| --- | --- |
| 排序 | `compareBy { it.archived }.thenBy { it.createdAt }`——**进行中的在前、归档的垫底**，各自按创建时间 |
| 每日任务的完成率 | `percent30 = round(done30 * 100f / expected30)`；`expected30 <= 0`（刚建 / 今天不是它的日子）→ `null`，界面写「—」 |
| `done30` | 该任务在**近 30 天窗口内**有打卡的**去重日期数**（`dates.count { it >= start && it <= today }`） |
| `expected30` | 从 `start` 走到 `today`，逐天判 `date >= born && isScheduledToday && !bornAfterDeadline` |
| 一次性待办的 `todoState` | 有任意打卡 → `DONE`；`dueDate < today` → `OVERDUE`；否则 `PENDING` |
| `overdueDays` | `OVERDUE` 时 `daysBetween(due, today)` |
| 待办的完成率 | **恒为 `null`**（算完成率没有意义） |
| 周期任务的连续 | `cycleStreakFor(task, cycleHistory, cycle, checkIns, end, now)`：只数开关开着的计划日（休息日跳过）、迟到卡算有卡、补卡不算、超时断连 |
| 周期任务的完成率 | `expected30` = 近 30 天里排到班、且 `bornMs <= windowEndMs` 的天数（建出来就过窗口的不算）；`done30` 同普通任务 |

**`expected30` 的口径必须和漏做判定一致**（注释原话）：建任务之前的日子不算、
建任务当天已经过了截止也不算。否则「建出来就已经错过」的那天会被算成没做。

#### 3.6.4 排期文案（`scheduleLabel`）

| 任务 | 输出 |
| --- | --- |
| 一次性、无到期日 | `"一次性"` |
| 一次性、`dueDate = 12/05` | `"一次性 · 12/05 到期"` |
| 自定义打卡周期 | `"自定义打卡周期"` |
| `weekdays = []` 或 7 天全选 | `"每天"` |
| `weekdays = [1,2,3,4,5]` | `"周一至周五"` |
| `weekdays = [1,3,5]` | `"周一 周三 周五"`（`weekdayLabel`：按周一→周日顺序、空格分隔、带「周」字） |

`weekdayLabel(weekdays)` 是这一口径的唯一实现（`WEEKDAY_MON_FIRST = listOf(1,2,3,4,5,6,0)`），日明细副标题、统计页「我的每个任务」、我的 → 数据 → 「本地任务 / 当前任务」都调它。
`days.distinct().sorted()`：存盘里的 `weekdays` 可能乱序或有重复，先规整再判。

#### 3.6.5 当前任务（`currentTasks`）

「我的 → 数据 → 当前任务」的纯函数，返回 `List<CurrentTaskItem(task, subtitle, overdue)>`：

| 项 | 规则 |
| --- | --- |
| 过滤 | `archived` 不列；日常 / 周期任务照列（周期任务今天休息也还在执行）；一次性待办有任意打卡就不列，过了到期日还没做的照列并标 `overdue = true` |
| 排序 | `DAILY(0) → CYCLE(1) → TODO(2)`，同类型按 `createdAt` |
| 副标题（日常） | `"周一至周五 · 截止 07:30"`（`weekdayLabel` + `deadlineOf`） |
| 副标题（周期） | `"7 天循环 · 今天是第 3 天 · 截止 23:00"`；今天休息 / 当天没槽位写 `"7 天循环 · 今天休息日"`；没有快照写 `"自定义打卡周期"` |
| 副标题（一次性） | `"一次性"` / `"一次性 · 12/05 到期"`，逾期追加 `" · 已逾期"`（界面用红字） |

纯展示，不改数据；点一条由界面打开同一个任务编辑面板（5.9.7.6）。

---


### 3.7 `Partners.kt` —— 伙伴那一套

**它解决什么问题**：未读、排序、状态、今日排行、同步合并、鼓励文案与冷却，
全部下沉成纯函数。**界面不许自己算「谁排前面」**（工程约定）。

> **命名注意**：任务书里写的是「许可 `TaskShare{global, partners}`」，
> 代码里实际的类名是 `PartnerShare`（`data/Model.kt`），字段一致。

#### 3.7.1 许可判定：三层顺序

```kotlin
fun forPartner(partnerId: String): Boolean = partners[partnerId] ?: global
fun isCustom(partnerId: String): Boolean = partners.containsKey(partnerId)
```

| 步骤 | 条件 | 结果 |
| --- | --- | --- |
| 1 | `partners` 里有这个人 | 按**单独设置**（可恢复：删掉键就回到跟随） |
| 2 | 没有单独设置 | 按 `global`（系统默认，默认 `false`） |
| 3 | 都没有 | `global` 的默认值 `false` → **不给看** |

**「可恢复跟随」怎么实现**：`setShareFor(partnerId, on = null)` 走的是
`data.share.partners - partnerId`（**删键**），不是写 `false`。
写 `false` 会变成「单独设置为不给看」，`isCustom()` 从此恒 `true`，
界面上再也回不到「跟随系统默认」。

> **绝对不要在界面里自己判断能不能看。** 工程约定：许可判定只在 `PartnerShare.forPartner()` 里；
> 服务器端还有一层 `shareOf()` / `canViewTasks()` 把关，客户端不要自己「猜」。

**这份设置是「由服务器拦截」的**：`Model.kt` 注释写明——没许可就不下发任务和积分，
**不是只在界面上藏起来**。

#### 3.7.2 看进度的人怎么排序（`sortedPartners`）

```kotlin
partners.sortedWith(compareBy({ it.tasksHidden }, { rateOf(it) }, { it.streak }, { it.nickname }))
```

| 键 | 方向 | 说明 |
| --- | --- | --- |
| `tasksHidden` | `false` 在前 | **未开放的一律垫底** |
| `rateOf(p)` | **从低到高** | 完成率最低的排最前面——想催谁一眼就看到 |
| `streak` | 从低到高 | 完成率一样时，连续天数少的在前（更需要催） |
| `nickname` | 字典序 | 最后一级，保证顺序稳定 |

**为什么不能直接拿 `rateOf` 的 `-1` 去排**（注释原话）：

> 没开放的没有可比性，一律垫底——所以先按「有没有隐藏」分组，再比完成率，
> 不能拿 -1 直接比（那样隐藏的会跑到最前面）。

`rateOf(p)`：`tasksHidden → -1`；`totalCount <= 0 → 0`；否则 `round(doneCount * 100f / totalCount)`。
**`0%` 和 `-1` 是两件事**：`0%` 是「真没做」，`-1` 是「看不了」。

#### 3.7.3 状态文案（`statusOf`）

判断顺序**不能反**：

| # | 条件 | 文案 | `PartnerTone` |
| --- | --- | --- | --- |
| 1 | `tasksHidden` | `"未开放"` | `HIDDEN` |
| 2 | `tasks.isEmpty()` | `"今天没有任务"` | `IDLE` |
| 3 | `doneCount >= totalCount` | `"今天全做完了"` | `DONE` |
| 4 | `lateCount > 0` | `"有 N 项已超时"` | `LATE` |
| 5 | 其余 | `"还差 N 个"` | `TODO` |

**为什么「未开放」必须优先于「没任务」**：

> 对方关掉许可时服务器不下发任务，如果先判空就会显示成「今天没有任务」，
> 那是两件完全不同的事。

注意第 3 条：`doneCount >= totalCount` 且 `totalCount == 0` 时不会走到这里
（第 2 条已经拦住了），所以「0 个任务」不会显示成「全做完了」。

#### 3.7.4 今日排行（`todayRanking`）

| 项 | 规则 |
| --- | --- |
| 行 | 每个伙伴一行 + **我自己一行**（`id = "me"`, `me = true`） |
| 排序 | `compareByDescending { percent }.thenByDescending { streak }`——**完成率高的在前**，一样就比连续天数 |
| 我的排名 | 从这张表里 `indexOfFirst { it.me }` 数出来（所以「第 N / 总人数」不需要另外算） |
| `pointsHidden` | 透传 `Partner.pointsHidden`，界面据此显示「未开放积分」 |

**注意方向**：伙伴**列表**是「低的在前」（想催谁），**今日排行**是「高的在前」（谁第一）。
两个方向相反是刻意的，别统一。

`RankRow.points` = `p.points ?: 0.0`——**`null` 当 0**。
所以「看不到积分」这种情况必须靠 `pointsHidden` 标记，不能靠 `points == null`。

#### 3.7.5 打气 / 夸奖的 30 + 30 文案与 30 秒冷却

```kotlin
val URGE_LINES = listOf( /* 30 句：前 8 句取自网页版原文，后 22 句为扩充句 */ )
val PRAISE_LINES = listOf( /* 30 句：前 6 句取自网页版，后 24 句为扩充句 */ )
const val URGE_COOLDOWN_MS = 30_000L
```

| 项 | 规则 |
| --- | --- |
| 选哪一组 | `partnerAllDone(p)` → `PRAISE_LINES`（30 句），否则 `URGE_LINES`（30 句）；两组都正向、不催不骂、不重复 |
| `partnerAllDone` | `!tasksHidden && tasks.isNotEmpty() && doneCount >= totalCount` |
| 随机 | `pickLine(allDone, seed)`：`((seed % size) + size) % size`。**`seed` 由调用方给**（真机用当前毫秒），单测传固定值 |
| 冷却时长 | 30 秒（服务端也用这个数再拦一次） |
| 上次时间 | `lastUrgeAt(data, partnerId)` → **按时刻取最大**（`maxByOrNull { timeOf(it.at) }`） |
| 还能等多久 | `urgeCooldownLeft` = `(last + 30000 - now).coerceAtLeast(0)`；`0` = 现在就能发 |

**为什么「按时刻取最大」而不是 `lastOrNull`**（注释原话，这条坑很深）：

> 同步合并后 `messages` 是**新的在前**，所以不能 `lastOrNull` 取末尾，要按时刻取最大。
> 另外两边格式不同（服务器给 `Z`、本机给 `+08:00`），也不能直接比字符串。

所以 `timeOf(iso)` = `parseIso(iso)?.time ?: 0L` 是所有时间比较的唯一入口。

`lastOutgoingWith` 还排除了 `kind == "result"`：申请结果那类消息不算「我发的鼓励」。

**文案的调性**（`URGE_LINES` 注释）：「全是正向表达，不催不骂。」

#### 3.7.6 未读三格（`unreadOf`）

| 格 | 条件 |
| --- | --- |
| `messages` | 伙伴发来的聊天：`chats.count { !it.mine && !it.read }` |
| `notices` | 打气 / 夸奖 / 申请结果：`messages.count { !it.outgoing && !it.read }` |
| `requests` | 还没处理的加伙伴申请：`requests.size` |

`total = 三者之和`，`any = total > 0`。**自己发出去的永远不算未读**
（`outgoing` 在自己发的消息上恒 `true`）。

配套两个「进页面就清」的：

| 函数 | 返回 | 用途 |
| --- | --- | --- |
| `chatIdsToRead(data, partnerId)` | 该伙伴未读聊天的 **id 集合** | 进聊天室清未读。返回 id 而不是整份数据，方便调用方原地改一批、不必重建列表 |
| `latestIncoming(data)` | 最新一条**收到的**通知（`maxByOrNull { timeOf(it.at) }`） | 通知面板里「最近收到的一条」；只有自己发的就 `null` |

#### 3.7.7 同步合并（`mergeSync`）

**这条规则值得单独记住**（和 3.8 的「恢复合并」不是一回事）：

| 内容 | 规则 | 为什么 |
| --- | --- | --- |
| `partners` / `requests` / `outgoing` | **整份以服务器为准** | 对方关许可、拒绝申请这些事只能由服务器说了算，本机不能自己猜 |
| `messages` / `chats` | **按 id 取并集，同 id 以本机为准** | 本机那份带着「已读」标记；服务器每次都把收到的标成未读，直接覆盖会让红点复活 |
| 解除伙伴之后 | 服务器不再带这个人，**本机的聊天也跟着收起来**（`filter { it.partnerId in partnerIds }`） | 不删任务和打卡 |
| `serverSince` | 只用新值（`payload.serverTime.ifBlank { data.serverSince }`） | 否则下一轮会把老消息再取一遍 |
| `token` | 只用新值 | |

两条裁剪上限（别让 JSON 无限长）：

| 常量 | 值 | 保留方向 |
| --- | --- | --- |
| `KEEP_CHATS` | 300 | 按时刻升序后 `takeLast(300)`（留最新的） |
| `KEEP_MESSAGES` | 200 | 按时刻降序后 `take(200)`（新的在前，留最新 200 条） |

**注意：`messages` 新的在前、`chats` 旧的在前**——这是两个相反的约定，
断言和取「最近一条」时都必须按 `timeOf(at)` 比时刻，不能假设位置。

---


### 3.8 `Merge.kt` —— 恢复时的并集合并

**它解决什么问题**：用户在新手机上用「身份码 + 密码」登录，服务器有一份数据、
这台手机上也可能已经记了一些（登录页期间记的，或者本来就是同一个账号离线期间的）。
两边怎么合？

**规则（写在文件头）**：

| # | 规则 | 代码 |
| --- | --- | --- |
| 1 | 任务、打卡、扣分三类**按 id 取并集** | `unionById(local.tasks, remote.tasks) { it.id }` |
| 2 | **同 id 以手机本地这份为准** | `unionById` 先遍历 `local`，`seen` 里有了就跳过后面的 |
| 3 | 服务器有、本地没有的**补进来** | 第二段 `for (item in remote)` |
| 4 | 本地有、服务器没有的**留着**，不会被「恢复」删掉 | 同上 |
| 5 | `pointsSince` **取更早的那天** | `earlierDate(local.pointsSince, remote.pointsSince, local.pointsSince)` |
| 6 | 身份信息：本地还没身份就整份接收；本地已有别的身份则以服务器为准，但**昵称还用本地改过的那个** | `sameIdentity = lp.id.isNotBlank() && lp.id == remote.id` |
| 7 | 周期设置：两端的 `cycleHistory + cycle` 按 `modeId + from` 去重（同一份留本机先到的那份）、按 `from` 升序；`ready` 才留；最近一份当 `cycle`，其余进 `cycleHistory` 并截到 200 份 | `distinctBy { it.modeId to it.from }` / `takeLast(CYCLE_HISTORY_MAX)` |

**周期设置的合并口径**：`Merge.kt` 里 `allCycles = (local.cycleHistory + local.cycle + remote.cycleHistory + remote.cycle).filter { it.ready }.distinctBy { it.modeId to it.from }.sortedBy { it.from }`，
`cycle = allCycles.lastOrNull() ?: CycleConfig()`、`cycleHistory = allCycles.dropLast(1).takeLast(CYCLE_HISTORY_MAX)`。
换手机恢复时本机没有的快照从服务器带回来；同一「模式 + 生效日」以本机为准。

**为什么 `pointsSince` 取更早**：取更晚的话，恢复之后那段旧账会被漏掉（`newMisses` 从更晚的
日期起算，中间那些天不算漏做）。

**`earlierDate()` 的三条边界**：

```
a 空   → b（b 也空 → fallback）
b 空   → a
都非空 → a <= b ? a : b
```

**`unionById()` 的两个细节**：

1. **没有 id 的记录不能互相覆盖**：`if (id.isNotBlank() && !seen.add(id)) continue`
   —— id 空串的记录**全部保留**，按出现顺序。（老数据、坏数据）
2. **`seen.add()` 的返回值就是判据**：`add` 返回 `true` 表示之前没有，`false` 表示重复。

**身份合并的细节表**（`lp.copy(...)` 那一段）：

| 字段 | 取值 |
| --- | --- |
| `id` / `code` / `phone` | `remote.x.ifBlank { lp.x }`——服务器有就用服务器的，没有保留本地 |
| `avatarColor` / `avatarEmoji` | 同上（头像跟着身份走，换手机恢复时带回来） |
| `nickname` | **同一身份**（`sameIdentity`）→ 用本地 `lp.nickname`；否则用 `remote.nickname.ifBlank { lp.nickname.ifBlank { fallbackName } }` |
| `settleTime` | `remote.settleTime.ifBlank { lp.settleTime }` |
| `useCustomSettle` | `if (remote.useCustomSettle) true else lp.useCustomSettle`——**只能往上开，不能关** |
| `password` | **保留本地的**。散列由调用方用刚刚输入的明文重算后写入 |

`useCustomSettle` 那条「或」很关键：服务器说「用了自定义」就照它，
但服务器说「没用」时不要因此清掉本地开着的设置——那是本地用户的偏好。

> **硬规矩**：恢复（登录）时的合并规则**只写在 `domain/Merge.kt`**：
> 按 id 取并集、同 id 以本机为准、`pointsSince` 取更早那天。**不要在 ViewModel 里另写一份。**

**`mergeRemote` / `mergeSync` / `mergePoll` 的分工**（三个都叫「合并」，最容易混）：

| | `mergeRemote`（本文件） | `mergeSync`（`Partners.kt`） | `mergePoll`（`Partners.kt`） |
| --- | --- | --- | --- |
| 什么时候 | **登录 / 恢复身份**时 | **每次 sync 成功**后 | **每次 poll 成功**后 |
| 合什么 | 任务 / 打卡 / 扣分 / 身份 / `pointsSince` | 伙伴 / 消息 / 聊天 / 申请 / token / `serverSince` | 消息 / 聊天 / 申请 / token / `pollSince` |
| 规则 | 按 id 取并集，同 id 本地为准 | 名单整份以服务器为准；消息按 id 取并集 | 只并聊天与通知；**绝不碰 `partners`** |
| 为什么不复用 | 数据来源、冲突方向都不同：恢复是「手机上的旧账 vs 服务器上的旧账」，同步是「谁删了谁、谁读了谁」 | | poll 的回包**没有伙伴视图**，走 `mergeSync` 那一行 `partners = payload.partners` 会喂进一个空列表，把用户所有伙伴和聊天一起清空 |

`PollReply` 刻意不复用 `SyncPayload`（`data/Net.kt`），就是为了让「顺手 mergeSync」这种错在**编译期**就编不过——类型分开比注释可靠。

---


### 3.9 `Quota.kt` —— 配额上限与暂停上传

**它解决什么问题**：旧版服务端在某一类记录超过上限时会直接 `throw`，
整个 `/api/sync` 失败——「打卡记录满了」把聊天、伙伴、通知、申请一起停掉，
用户看到的是「同步失败」，完全不知道是记录太多。

现在的做法：**服务端跳过超限的那几类**，把事实放进回包的 `quotas`；
客户端做两件事：

1. **告诉用户到底哪一类满了、上限多少**（不是笼统的「记录太多了」）；
2. **暂停上传这些类**（`AppData.quotaPaused`），等条数降下来再补传。

> **上限数字（5000 任务 / 5 万打卡 / 5 万扣分）不在客户端代码里**，是服务端
> `server.mjs` 的常量。客户端只是从回包读 `limit` 和 `current` 原样展示。
> 所以「改上限」只需要改服务端，客户端不用发版。

#### 3.9.1 字段名 → 人话

| `field`（服务器） | `quotaFieldName()` | 提示里建议怎么减 |
| --- | --- | --- |
| `tasks` | `"任务"` | 「先删掉一些任务再同步」 |
| `checkIns` | `"打卡记录"` | 「先删掉一些任务（**连带清掉旧记录**）再同步」 |
| `points` | `"扣分记录"` | 同上 |
| 认不出的 | `""`（返回空串，界面按「没这条提示」处理） | |

**为什么打卡/扣分满了也建议删任务**（注释原话）：打卡是任务的子记录，
**删任务会连带清掉它的打卡**（`WellViewModel.deleteTask` 里三处一起删），
所以「打卡满了」的出路同样是删任务——这也是用户在界面上唯一能做的。

#### 3.9.2 多类同时超限

```kotlin
fun quotaMessage(hits: List<QuotaHit>): String =
    hits.mapNotNull { quotaMessage(it.field, it.limit, it.current).takeIf { it.isNotBlank() } }
        .joinToString("\n\n")
```

**为什么是列表而不是单值**（注释原话）：

> 任务和打卡可能同时超限。只记一类的话，客户端按第 1 条暂停打卡、下一轮任务照常上行 →
> 服务器又报任务 → 客户端改停任务、打卡又上行……两类交替，每次同步重传几 MB，
> 提示还在两类之间横跳（R3 是 QA 实测出来的）。

#### 3.9.3 暂停状态机（`nextQuotaPause`）

```kotlin
data class QuotaPause(
    val paused: List<QuotaHit>,        // 下一轮开始不上行的
    val pendingUpload: Set<String>,    // 服务器还没收下的
)
```

| # | 规则 | 代码 |
| --- | --- | --- |
| 1 | 这轮服务器报了的 → 进暂停，条数和上限都用**这次报的** | `reported.values.forEach { paused += it }` |
| 2 | 上轮暂停、这轮被抑制（所以服务器没报）→ 各自看还该不该继续停 | 见下 |
| 3 | 其余（本来就没暂停）→ 不进暂停 | |

第 2 条的判据（**两个条件缺一不可**）：

```kotlin
val local = countOf(old.field)
val stillOver = local >= old.current || local > old.limit   // 解除条件是它的反面
if (stillOver) paused += old
```

也就是**解除暂停要求**：`local < old.current`（真删了东西）**且** `local <= old.limit`（降到上限以内）。

**为什么两个条件都要**（注释原话，这是 R3 的直接教训）：

> 只看「变少了」的话，用户每删一条都会触发一次几 MB 的重传，
> 而那一次必然还是超限、必然再失败——纯白传。

`pendingUpload` = `before`（这一轮被抑制的）∪ `paused`（下一轮仍抑制的）。
**两边都要算**，理由在 `pushOnce` 的注释里：

> 解除暂停那一轮 `pausedNext` 已经是空串，但这一轮确实没传上去，照旧记成当前指纹的话
> 下一轮就判定「没变化」、永远不再上传，那些记录会悄悄丢在服务器之外
> 。

配套的 `ackedX` 清空规则（`pushOnce`）：

```kotlin
ackedTasks    = if (FIELD_TASKS in pause.pendingUpload) "" else hashes.tasks,
ackedCheckIns = if (FIELD_CHECK_INS in pause.pendingUpload) "" else hashes.checkIns,
ackedPoints   = if (FIELD_POINTS in pause.pendingUpload) "" else hashes.points,
```

清成空串 → 解除暂停后 `hashes != ackedX` 自然成立，**整套重传一次，不用另加开关**。

#### 3.9.4 编码成字符串（`encodeQuotaHits` / `decodeQuotaHits`）

格式：`field:limit:current`，多条用 `,` 连接，例如
`tasks:5000:6000,checkIns:50000:60000`。

**为什么不用 JSON**（`Net.kt` 注释原话）：

> 这份东西要进 `AppData` 的整份 JSON 里，但解码那一步发生在启动读盘的最早期——
> 用自带的简单格式，解码是纯字符串运算，单测直接跑得动（`org.json` 在 JVM 上是桩，
> 真用 JSON 就没法在单测里覆盖这一层）。

**解码的容错**（宁可当「没暂停」，也不能让同步卡死）：
段数不是 3 的丢掉、`limit`/`current` 不是整数的按 0、字段名认不出的丢掉
（`quotaHitOf` 要求 `known && limit > 0 && current > 0`）。

以前用的是三个单值字段（`quotaField` / `quotaCurrent` / `quotaLimit`），现在**不再读**：
它们表达不了「两类同时超限」。读到旧字段也当没有——按「没暂停」处理，不会崩。

#### 3.9.5 `countOfField()` —— 判断「用户是不是真的删了」

| `field` | 返回 |
| --- | --- |
| `tasks` | `data.tasks.size` |
| `checkIns` | `data.checkIns.size` |
| `points` | `data.misses.size` |
| 认不出的 | `0` |

它和 `WellViewModel` 里 `countOf = { field -> countOfField(merged, field) }` 一起传进
`nextQuotaPause`。注意传的是 **`merged`（合并后的最新 data）**，不是发请求时那份。

---


### 3.10 `Pomodoro.kt` —— 番茄钟状态机

**它解决什么问题**：一个两段式计时器（专注 / 休息），**只计时，不绑任务、不算积分**。

**核心约定**（注释原话）：**用结束时间戳算剩余，不每秒减一。**
锁屏、切页面、进程被杀再回来，剩余时间都是准的。

#### 3.10.1 `Pomo` 的五个状态的字段

| 字段 | 含义 |
| --- | --- |
| `started` | 这一段有没有开始过（`false` 时显示整段时长） |
| `running` | 正在走（`true` 时以 `endsAt` 为准，`remainMs` 不参与） |
| `endsAt` | 结束时间戳（毫秒）。`running` 时有效 |
| `remainMs` | 暂停时停住的剩余毫秒 |
| `doneDate` / `doneCount` | 哪一天完成了几个番茄（**跨天自动归零**，只是不显示成昨天那几个，不清数据） |

`pomoDurationMs(p)`：`(if (mode == BREAK) breakMin else focusMin).coerceIn(1, 180) * 60_000L`。

#### 3.10.2 剩余与进度

```kotlin
fun pomoRemainingMs(p: Pomo, now: Long): Long {
    val total = pomoDurationMs(p)
    return when {
        p.running -> (p.endsAt - now).coerceIn(0L, total)   // 正在走：看结束时间戳
        p.started -> p.remainMs.coerceIn(0L, total)          // 暂停：看停住的剩余
        else      -> total                                   // 没开始：整段
    }
}
```

`pomoProgress(p, now)` = `(1f - remaining/total).coerceIn(0f, 1f)`，给圆环用。
`pomoClock(ms)`：剩余 → `"24:59"`，超过一小时写 `"1:02:03"`（`String.format(Locale.US, …)`）。
`pomoLabel(p)`：`running && break → "休息中"` / `running → "专注中"` / `started → "暂停中"` / 否则 `"还没开始"`。
`pomoHeaderText(p, now)`：`started` 才返回，剩余分钟**向上取整** `"$n′"`，最小 1。

#### 3.10.3 五个动作

| 动作 | 函数 | 规则 | 边界 |
| --- | --- | --- | --- |
| 开始 / 继续 | `pomoStart(p, now)` | `remain = if (started) pomoRemainingMs(now) else pomoDurationMs()`；`endsAt = now + remain` | 暂停中接着剩余走、没开始过从整段开始 |
| 暂停 | `pomoPause(p, now)` | **已经停了就原样返回**（`if (!running) return p`）；`remainMs` 记住剩余 | 幂等 |
| 归零 | `pomoReset(p)` | 回到当前段开头，停表：`started = false, running = false, endsAt = 0, remainMs = 0` | 模式不变 |
| 跳过 | `pomoSkip(p)` | **切到另一段 + 归零**，不自动开始 | |
| 改进度 | `pomoSetFocus` / `pomoSetBreak` | `minutes.coerceIn(1, 180)`；**计时中不允许改**（`if (running) return p`） | 「正在专注段且没开始时」改时长会立刻反映到显示上，所以把 `started` 也清掉 |

**预设值**：`POMO_FOCUS_PRESETS = [15, 25, 45, 60]`、`POMO_BREAK_PRESETS = [5, 10, 15]`；
范围 `POMO_MIN_MINUTES = 1` .. `POMO_MAX_MINUTES = 180`。

#### 3.10.4 走完一段（`pomoAdvance`）—— 状态机的核心

```kotlin
fun pomoAdvance(p: Pomo, now: Long, today: String): Pair<Pomo, Boolean> {
    if (!p.running || p.endsAt <= 0L || now < p.endsAt) return p to false
    val wasFocus = p.mode == POMO_FOCUS
    val done = pomoDoneToday(p, today) + if (wasFocus) 1 else 0
    val next = p.copy(
        mode = if (wasFocus) POMO_BREAK else POMO_FOCUS,
        started = false, running = false, endsAt = 0L, remainMs = 0L,
        doneDate = today, doneCount = done,
    )
    return next to true
}
```

| 规则 | 说明 |
| --- | --- |
| **没到点返回 `(原状态, false)`** | 可以每秒反复调用 |
| **`now >= endsAt` 才算走完** | `now < endsAt` 直接返回 |
| **切到另一段但不自动开始** | 注释：「免得休息结束又自己进专注把人按在椅子上」 |
| **只有专注段走完才 `+1`** | 休息段走完 `done` 不变，但 `doneDate` 会被写成今天 |
| **幂等** | 走完之后 `running = false`，第二次调用第一行就返回，**不会重复计数** |
| `pomoDoneToday(p, today)` | `if (p.doneDate == today) p.doneCount else 0` |

**为什么「幂等」这么重要**：前台服务和界面循环**都在每秒调它**（见 2.9.2）。
不幂等就会「一个番茄算成两个」。

#### 3.10.5 状态迁移图

```
        还没开始 (started=false, running=false)
             │ pomoStart
             ▼
        专注中 (running=true, mode=focus)
             │ pomoPause                 │ 到点 pomoAdvance
             ▼                           ▼
        暂停中 (started=true, running=false)   休息段 (started=false, running=false) ──pomoStart──▶ 休息中
             │ pomoStart                  ▲                                              │ 到点
             └───────────────────────────┘                                              ▼
                                    pomoReset / pomoSkip                        专注段 (started=false)
```

**「到点自动切段但不开始」** 是所有分支里最容易写错的一条：
切完之后 `started = false`，所以界面上显示的是「新那一段的整段时长」，而不是「0」。

---


### 3.11 `ThemeColors.kt` —— 主题色与对比度

**它解决什么问题**：换主题色时**只换强调色那一族**，并且保证
「品牌色当字用」「品牌色当底」这两种情况下文字都读得清。

**不跟着变的颜色**（注释原话）：正文黑、卡片白、成功绿、危险红一律固定。
打卡的绿和过期的红必须保持含义。

#### 3.11.1 8 个预设

```kotlin
val THEME_PRESETS = listOf(
    "#736EEC", // 品牌紫（默认，第一个）
    "#4F46E5", // 靛蓝
    "#0EA5E9", // 天蓝
    "#10B981", // 青绿
    "#16A34A", // 草绿
    "#F59E0B", // 琥珀
    "#EF4444", // 珊瑚红
    "#EC4899", // 玫红
)
```

**顺序固定**：界面按这个顺序画色块，改了顺序截图和老用户的选择都会变。

`DEFAULT_THEME = "#736EEC"`，与 App 图标同一套色。

#### 3.11.2 一个主色 → 6 个派生值（共 7 个字段）

`paletteOf(raw)` 返回 `ThemePalette`。表里 7 个字段中，`brand` 是主色本身，
其余 6 个都由它算出来：`dark`/`soft`/`mid`/`light` 走 HSL 推导，`text`/`onBrand` 是两处对比度修正。
（源码注释写「一个主色 → 整套 5 个」，那是把两个对比色算在外面的口径。）

| 字段 | 算法 | 用途 |
| --- | --- | --- |
| `brand` | 主色本身 | 强调色、头像底、按钮底 |
| `dark` | 色相、饱和度不变，HSL 明度 **−9%**（下限 0.18） | 浅底上的小字 |
| `soft` | 饱和度 **先 ×0.55、再夹到 ≤ 0.6**（顺序不能反：先夹后乘的话 `0.6×0.55=0.33`，高饱和色会差一倍）；明度固定 **95.5%** | 浅色胶囊底 |
| `mid` | 饱和度 **×0.95**，明度 **+7%**（上限 0.90） | 概览卡渐变 |
| `light` | 饱和度 **×0.85**，明度 **+14%**（上限 0.94） | 概览卡渐变 |
| `text` | `readableOnWhite(hex)` | **品牌色当文字用** |
| `onBrand` | `onColorFor(hex)` | 压在品牌色底上的字 / 图标 |

**默认紫单独写死**（注释原话）：

> 它是 App 现在的外观，靠公式算出来的浅底会偏灰，换主题功能不该顺手把默认观感改掉。

所以 `if (hex == DEFAULT_THEME)` 直接返回一组手写值：
`brand #736EEC` / `dark #5B56E0` / `soft #EEF0FF` / `mid #8B87F2` / `light #A5A2F6` /
`text #5B56E0` / `onBrand #FFFFFF`。

#### 3.11.3 WCAG 对比度怎么算

```kotlin
fun luminanceOf(hex: String): Double {          // 相对亮度（WCAG 定义）
    fun ch(v: Int): Double {
        val s = v / 255.0
        return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
    }
    return 0.2126 * ch(r) + 0.7152 * ch(g) + 0.0722 * ch(b)
}
fun contrastOnWhite(hex: String): Double = (1.0 + 0.05) / (luminanceOf(hex) + 0.05)
```

两步派生：

| 函数 | 目标 | 做法 |
| --- | --- | --- |
| `readableOnWhite(hex, target = 4.5)` | 在白卡上当**小字**读得清 | 已经 ≥ 4.5 就原样返回；否则保持色相饱和度，**明度每次 −0.02**，一直到 ≥ 4.5 或明度降到 0.12 |
| `onColorFor(hex)` | 压在品牌色底上的字 | `contrastOnWhite(hex) >= 3.0` → `#FFFFFF`，否则 `#1F2430`（近黑） |

**为什么文字要 4.5 而底上的字只要 3.0**（注释原话）：头像里那是 **16sp 以上的粗体字**，
按 WCAG 属于「大号文字」，标准就是 3:1。

**这一步是真修过的 bug**：

> 品牌亮色不能直接当文字色：`#FFB300` 这类亮色在 `#FFFFFF` 上对比度只有 2 点几。

具体到本文件注释：琥珀 `#F59E0B` 只有 **2.15:1**、青绿 `#10B981` 只有 **2.54:1**，
12sp 的字基本看不清。而靛蓝 `#4F46E5` 是 **6.29:1**，`readableOnWhite` 不动它。

#### 3.11.4 HSL 与「三条渐变滑条」

| 函数 | 方向 | 边界 |
| --- | --- | --- |
| `normalizeHex(raw)` | 任意串 → `"#RRGGBB"`（大写） | 去掉开头 `#`，必须正好 6 位十六进制，否则 `null` |
| `rgbOf(hex)` | → `Triple(r,g,b)` | 解析失败 `null` |
| `hexOf(r,g,b)` | → `"#RRGGBB"` | **越界自动夹到 0..255，不抛异常** |
| `hexToHsl(hex)` | → `(h 0..360, s 0..1, l 0..1)` | 灰度（`max == min`）→ `(0, 0, l)`；色相算出负数会 `+360` |
| `hslToHex(h,s,l)` | → `"#RRGGBB"` | 色相自动绕回 `0..360`；s / l 夹到 `0..1` |
| `hslOf(hex)` | → 三个 **0..100 的整数**（滑条初值） | 解析失败退回默认主题的 HSL |

**为什么 `hslOf` 返回整数 0..100**：它是自绘滑条的初值（色相 0..360、饱和度 0..100、
明度 0..100 取整）。**三条渐变滑条本身在界面层**（彩虹 / 灰→纯 / 黑→白，`Canvas` 自绘），
本文只确认 `ThemeColors` 提供 HSL 双向换算。

> M3 的坑（改滑条的人必看）：**M3 的 `Slider` 要画渐变得自己给 `track`**，
> 而且默认那个白点滑块在白底面板上等于隐形。要把 `thumb` 槽位置空、在 `track` 里用
> `Canvas` 画白圆 + 淡描边。`thumb` 收到的参数是 `SliderState`（不是
> `MutableInteractionSource`），别照老例子写。

---


### 3.12 `Notes.kt` / `TextUtil.kt` —— 随手记与按码点截断

#### 3.12.1 `Notes.kt`（44 行）

| 项 | 规则 |
| --- | --- |
| `NOTE_KEEP = 300` | 旧上限：现在 `addNote` 不再裁剪，随手记条数不设上限。常量与 `trimNotes` 保留给旧数据与单测 |
| `notesSorted()` | 按 `parseIso(at)` 的毫秒倒序；**解析不出来的一律排到最后**（用 `Long.MIN_VALUE`，不让坏数据插到「今天」上面） |
| `noteGroups(notes, today)` | 先 `notesSorted` → `groupBy { localDateOf(at) }` → 组和组里的条目都是新的在前 → 组按日期倒序（空日期 `Long.MIN_VALUE` 垫底） |
| `trimNotes(notes, keep)` | `notesSorted(notes).take(keep)` |

`noteDayLabel(date, today)` 的四种输出：

| 条件 | 输出 |
| --- | --- |
| `date == today` | `"今天"` |
| `date == addDays(today, -1)` | `"昨天"` |
| `date` 空 | `"更早"` |
| 同一年（`date.take(4) == today.take(4)`） | `"11 月 29 日"`（`trimStart('0')`，全零则写 `"0"`） |
| 其它 | 原样 `date` |

**为什么代码里会同时出现 300 和 2000 两个数**：原本是两个数管两头，现在只剩一头。
`NOTE_KEEP` 是历史常量（现已不生效，条数不设上限），2000 管**单条字数**（见 3.12.2）。

#### 3.12.2 `TextUtil.kt`（28 行）—— 按码点截断

```kotlin
fun String.takeCodePoints(max: Int): String {
    if (max <= 0) return ""
    val count = codePointCount(0, length)
    if (count <= max) return this
    return substring(0, offsetByCodePoints(0, max))
}
fun String.codePointLen(): Int = codePointCount(0, length)
fun String.firstCodePoint(): String = if (isEmpty()) "" else substring(0, offsetByCodePoints(0, 1))
```

**为什么必须按码点**（注释原话）：

> Kotlin 的 `String` 底层是 UTF-16，一个 emoji 占两个 code unit。
> - `take(1)` 取昵称首字，遇到「🐱小明」会截出高位代理，界面上显示成 `�`；
> - `take(200)` 截聊天，可能正好把最后一个 emoji 切成半个，存库上行后变乱码。

**各处的上限一览**（本文核对过全部调用点）：

| 内容 | 上限 | 在哪 |
| --- | --- | --- |
| 任务标题 | **30** 码点 | `ui/sheet/TaskSheet.kt`：`it.takeCodePoints(30)`（界面层） |
| 随手记 | **2000** 码点 | `WellViewModel.addNote`：`t.takeCodePoints(2000)`，另有 `ui/sheet/NotesSheet.kt` 输入时就截 |
| 聊天一条 | **200** 码点 | `WellViewModel.sendChat` 先校验 `codePointLen() > 200` 返回「一条最多 200 字」；`ui/screen/ChatScreen.kt` 输入时截 |
| 昵称 | **12** 码点 | `ui/screen/WelcomeScreen.kt` / `ui/sheet/AccountSheets.kt` |
| 头像 emoji | **8** 字符 | `WellViewModel.setAvatar`：`emoji.take(8)`——注意这里是 `take` 不是 `takeCodePoints`，因为服务端字段上限是 8 个**字符** |
| 反馈正文 | **500** 字符 | `WellViewModel.sendFeedback`：`if (t.length > 500) return "最多 500 字"`（用的是 `length`，不是码点；该入口已不供界面调用，保留接口兼容） |

**跨端的长度口径必须写在两边**：

> 客户端按码点（`takeCodePoints(200)`），服务端还在 `slice(0, 200)`（UTF-16 单元），
> 结果 200 个 emoji 发过去只剩 100 个，而且截断点落在代理对中间时末位是孤立代理，
> 接收端显示成方块。凡「两边都要遵守的规则」（长度、截断、字段可选性、版本号），
> 改完一边要回头看另一边。

> **两处不一致要如实说**：`setAvatar` 的 `take(8)` 和 `sendFeedback` 的 `length > 500`
> 都是**按 UTF-16 单元**算的，不是码点。前者是因为服务端字段上限按字符算，
> 后者是历史遗留（界面走使用者自己填的反馈页；`sendFeedback` 仅留作接口兼容）。
> 改这两处之前先确认服务端口径。

---

### 3.13 `SyncError.kt`（25 行）

**它解决什么问题**：同步被拒时，判断「是不是我这边少带了身份码」。

```kotlin
fun shouldResendCode(error: String): Boolean =
    error.contains("身份码格式不对") || error.contains("身份缺少编号")
```

| 规则 | 理由 |
| --- | --- |
| **只认这两句精确子串** | 另一个带「身份码」的拒绝是「这个身份码已经被别人登记了」，那种情况下重带同一个码毫无用处，只会变成每次同步都重置一次的无效循环。所以**不用 `contains("身份码")`** |
| 命中 → `sentCode` 清空 | 下一轮重带一次，自愈，用户什么都不用做 |
| **这条路现在基本走不到** | 客户端先看 `apiVersion`，对面是老服务端（`< 2`）时**每轮都带身份码**，根本不会省略，也就不会因为省略而被拒 |

注释最后一句是给后来人的告示：

> 这里的自愈只在「版本协商之前就已经踩进去」的那一轮（升级后第一次同步）还有用，
> 保留它是为了那一轮不至于卡死。**别再往里加判据了：该修的是协商，不是事后猜。**

单测在 `SyncErrorTest`（3 条），纯函数、不碰 Android。

---


### 3.14 `Cycle.kt` —— 自定义打卡周期（362 行）

**它解决什么问题**：任务多了第三种类型 `CYCLE`（按 N 天一循环排班，每天各自有时间与开关）。
文件头把规则写全了：循环 N 天（2..31），保存当天锚定「今天 = 第 anchor 天」；任意一天按天数差推算第几天；
修改从保存当天生效、过去按 `cycleHistory` 当时那份；显示与结算按「本次的截止时刻」（计划日 + 当天时间）比较，不按手机自然日：

```
 截止前 20h 起 → 出现在今日页，可提前打卡（记计划日，+2）
 (截止, 截止 + 3h] → 迟到完成 +1（标签冻结进 CheckIn.late）
 截止 + 3h 之后 → 从今日页移除，结算超时 −2（记计划日），之后只能补卡 +1（不算连续）
```

| 函数 | 作用 |
| --- | --- |
| `normalizeHm(raw)` / `localTimeMs(date, hm)` | `"HH:mm"` 规范化（非法兜底 00:00）；某天某时刻的本地毫秒时间戳 |
| `cycleDayAt(cfg, date)` | `date` 是循环第几天（1..days）；未配置 / 早于 `from` 返回 0。`floorMod((anchor-1) + daysBetween(from, date), days) + 1` |
| `cycleSnapshots(history, current)` | 全部 `ready` 快照按 `modeId + from` 去重（后者覆盖）、按 `from` 升序 |
| `cycleModesNow(history, current)` | 现在存在的模式（每个 `modeId` 取最近生效那份） |
| `cycleSnapshotForTask(history, current, taskId, date)` | 某任务在某天套用的快照：含该任务槽位、`from <= date` 的最近一份（多套模式互不影响） |
| `cycleConfigAt(history, current, date)` | 某天生效的快照（单套模式老口径用；多套按任务用上面那个） |
| `cycleOccurrencesOn(cfg, tasks, date)` | 某份设置下 `date` 的排班：`day` 匹配、开关开着、任务还在做且 `kind == CYCLE`、建任务当天及以后；同任务同天只留第一条；按截止时刻排 |
| `cycleOccurrencesForDate(history, current, tasks, date)` | 历史感知版：逐任务取 `cycleOccurrenceForTask` 再汇总排序 |
| `cycleOccurrenceForTask(history, current, task, date)` | 单任务的排班（`CycleOccurrence(task, date, day, time, deadlineMs)`；`windowEndMs = deadline + 3h`、`showFromMs = deadline − 20h`） |
| `cycleVisibleAt(history, current, tasks, now)` | 今日页此刻该显示的排班：看手机今天的前后一天，取 `showFrom ≤ now ≤ windowEnd` 的（提前窗口 20h < 24h，最多跨相邻一天） |
| `cycleLateAt(occ, nowMs)` / `cyclePointsAt(occ, nowMs)` | 严格晚于截止才算迟到；+2 / 迟到 +1 |
| `cycleNewMisses(history, current, tasks, checkIns, misses, now, since)` | 超时结算：按每个 `modeId` 的时间线、每份快照只管它生效那段日期；`now > windowEnd` 且没卡没扣分才生成 −2（`taskId@date` 去重，`since` 之前不判，建出来就过窗口的不追扣） |
| `cycleStreakFor(task, history, current, checkIns, today, now)` | 周期任务的 `Streak(current, best)`：只数有排班的日子（休息日跳过）；非补卡打卡才算有卡（迟到也算）；窗口未结束且没卡不算断；超时断 |
| `cycleSlotsOfDay(cfg, day)` | 某份设置里第 `day` 天的槽位（面板展示用） |

**谁在用**：`Calendar.kt`（`tasksDueOn` / `dayItems` / `todayProgress` / `makeupCandidates`）、`Points.kt`（`newMisses` 跳过 `CYCLE` 后调 `cycleNewMisses`）、
`Reports.kt`（`taskLines` / `currentTasks`）、`WellViewModel`（`toggleCycleCheck` / `applyCycleSetting` / `streakFor` 分派）。服务端 `server.mjs` 有一套同口径实现（6.4.5）。

`Points.kt` 的两处改动：`isLateCheck` 先看 `c.makeup` → 再看 `c.late != null` 直接返回冻结标签；`checkKind` 同理（`late == true` → 迟到、`late == false` → 按时，老记录 `null` 走原逻辑）。

---


### 3.9 `Reminders.kt` —— 任务快结束提醒的纯规则（173 行）

**它解决什么问题**：给定任务 / 打卡 / 周期设置 / 当前时刻，算出「哪天该提醒、现在该不该补发、下一次闹钟设在哪」，全部纯函数，不碰 Android，JVM 单测直接覆盖（`RemindersTest` 11 条）。

| 函数 | 作用 | 规则 |
| --- | --- | --- |
| `clampReminderMinutes(m)` | 提前量夹取 | `coerceIn(1, 720)` |
| `reminderKey(taskId, date)` | 去重键 | `"任务id|日期"`；`reminderKeyDate` 取日期段，用来丢掉昨天的旧键 |
| `reminderEventsOn(...)` | `date` 这天该提醒的任务 | 只看**日常**（`!archived`、`kind == DAILY`、当天排到班、今天还没打卡、截止时刻 > now）与**周期**（`cycleOccurrencesForDate`，休息日 / 已结束 / 当天开关关着不会出现）；一次性待办不提醒；每项 `triggerMs = 截止时刻 − 提前分钟数`；按 `distinctBy(key)` 去重、按截止时刻升序 |
| `dueRemindersNow(...)` | 此刻该立刻发的 | 看今天和明天（提前最多 12 小时，跨天），`triggerMs <= now`、未到截止、且不在已发集合里 |
| `nextReminderTrigger(...)` | 下一次闹钟时刻 | 看今天起三天，`triggerMs > now` 且未发过，取最小 |
| `reminderRemainText(ms)` | 通知里的剩余时间 | 向上取整到分钟（至少 1 分钟）；满 1 小时写「N 小时 M 分钟」，整点写「N 小时」，否则「N 分钟」 |
| `reminderNotifyTitle()` / `reminderNotifyText(e, nowMs)` | 通知标题 / 正文 | 「任务快结束了」/「『任务名』HH:mm 截止，还有 N 分钟，还没打卡」 |

|  |  |
| --- | --- |
**去重口径**：同一条任务同一天只提醒一次（`taskId|date`）。用户改提前分钟数后，已经发过的那条今天不会再发；还没发过的按新提前量重排。

**作用域**：是否提醒、哪些任务可提醒都在这里定；只有当前账号数据里、今天是排班日的任务才会被算到，所以当天没排班的日常 / 周期任务不会响。

---

## 第 4 章 状态中枢 `WellViewModel`

`WellViewModel`（**1852 行**）是**唯一的状态持有者**。`WellViewModel` 的类注释是这样描述职责的：

> 唯一的状态持有者：UI 只读 `data`、只调这里的方法。
> 所有写操作都走 `commit`：先更新内存里的 State（界面立刻变），再落盘。
> 优点是打卡不需要"保存"按钮、也没有中间态；代价是全量重写 JSON，
> 但数据量是几十条，SharedPreferences 完全扛得住。

**统计口径（供核对）**：本文用
`grep -c "^    \(suspend \)\?fun " domain/WellViewModel.kt` 数出 **82 个公开函数**
（其中 `suspend` 14 个），另有 **12 个 private 函数**（`commit` / `newId` / `countedCheckIns` /
`countedMisses` / `resumeLoops` / `pollOnce` / `pushOnce` / `restore` / `stopPomoForSwitch` /
`deductionFrom` / `applyPomo` / `watchPomo`）。4.2 的表**逐行列全 82 个**，与 grep 数量一致
（4.2.11 有一张逐组核对表）。

---


### 4.1 结构与约定

#### 4.1.1 `data` 怎么暴露

```kotlin
var data by mutableStateOf(AppData())
    private set
```

| 做法 | 效果 |
| --- | --- |
| `mutableStateOf` | Compose 的快照状态。`data` 一换，**所有读到它的 Composable 自动重组** |
| `private set` | **只有本类能改**。界面拿到的是只读视图，想改必须调方法 |
| 用 `by` 委托 | 读的时候写 `data.tasks`，不用 `data.value.tasks` |

**同一个模式用了 13 处**（`data` / `syncState` / `syncMessage` / `quotaNotice` / `busy` /
`accounts` / `currentId` / `kicked` / `brokenDataBackup` / `switchError` / `ui` / `pomo`），
全部带 `private set`。

**没有 `StateFlow`。** 这个工程从头到尾没用 `StateFlow` / `SharedFlow` / `Flow`
（grep 全工程为 0 命中），唯一的异步信号是内部的
`private val syncSignal = Channel<Unit>(Channel.CONFLATED)`——见 4.1.5。

> **要给这个 ViewModel 加 `StateFlow` 之前先想清楚**：现在「改一个字段 → 重组」的粒度是
> Compose 自己算的（只有读到该字段的 Composable 会重组）。换成单个 `StateFlow<AppData>`
> 是等价的，但如果拆成多个 `StateFlow` 就要自己保证它们之间的一致性，
> 而 `AppData` 是不可变整份替换的，天然一致。

有 5 个**只读计算属性**（`val ... get()`，不是 `mutableStateOf`）：

| 属性 | 计算 |
| --- | --- |
| `hasIdentity` | `currentId.isNotBlank() && data.profile?.id == currentId`——**两个条件都要**：只有 `currentId` 不够（切号中途可能不一致），只有 `profile.id` 也不够（登录页期间盘上还留着旧 profile） |
| `hasPassword` | `data.profile?.password?.isNotBlank() == true` |
| `currentSlot` | `accounts.firstOrNull { it.id == currentId }` |
| `orphan` | 没有 `profile.id` 且有任务/打卡时返回 `OrphanData(tasks, checkIns)`，否则 `null` |
| `unread` | `unreadOf(data)`（见 3.7.6） |

#### 4.1.2 `commit()` 做了什么

```kotlin
private fun commit(next: AppData, quiet: Boolean = false) {
    data = next                                        // ① 上屏，界面立刻变
    WellStore.save(getApplication(), next)             // ② 落盘（镜像 + acct_<id> + 索引）
    if (!quiet && next.profile?.code?.isNotBlank() == true) {
        syncSignal.trySend(Unit)                       // ③ 有身份才顺手推一次
    }
}
```

三步逐一：

| # | 动作 | 细节 / 条件 |
| --- | --- | --- |
| ① | `data = next` | 换成**全新的一份** `AppData`（`copy()` 出来的），不是原地改。这是 Compose 能察觉变化的前提 |
| ② | `WellStore.save()` | 同一个 editor 写 `data` 镜像 + `acct_<id>` + 同步索引里的昵称/头像（见 2.2.5）。**用 `apply()`，异步落盘** |
| ③ | `syncSignal.trySend(Unit)` | 三个条件：不是 `quiet`、有身份码、`Channel.CONFLATED` 所以重复信号不会排队 |

**为什么 ③ 要看 `profile.code` 而不是 `hasIdentity`**：`commit` 可能在身份刚生成、
`currentId` 还没落盘的瞬间被调到；`code` 是「能同步」的更直接判据。

**`commit` 是全类唯一的写入口**——`grep "data = " WellViewModel.kt` 会发现
除了 `init` / `restore` / `createIdentity` / `switchAccount` / `clearAllData` /
`deleteAccount` / `logout` 这几个「整份换」的地方，其余全部走 `commit`。

那几个例外为什么不用 `commit`：它们要**换的是「这台手机现在是哪个账号」**，
而不是「当前账号的数据变了」，跟着 `commit` 会误触发旧账号的同步信号。

#### 4.1.3 `quiet` 参数

`quiet = true` = **这次写盘不触发下一轮同步**。详细理由与全部出现位置见 **2.2.6**。

一句话记法：**「写的是同步自己的结果」或「写的是纯本机字段」→ `quiet = true`**。

#### 4.1.4 `busy` 防重入

```kotlin
var busy by mutableStateOf(false)
    private set
```

| 用它的方法 | 为什么必须 |
| --- | --- |
| `restore()`（`loginWithCode` / `loginWithPhone` 都走它） | `busy` 要在**算散列之前**举起来 |
| `createIdentity()` | 同上 |
| `setPassword()` | 调用期间置 `busy`：界面上拿 `!vm.busy` 当开关，不置 `busy` 按钮永远不会变灰 |
| `setPhone()` | 同上 |
| `clearAllData()` | 服务器清空期间不许再点 |
| `deleteAccount()` | 同上 |
| `addPartner()` / `respondRequest()` / `removePartner()` | 网络请求期间防连点 |

**「`busy` 要在算散列之前举起来」这条是真修过 bug 的**：

> 10 万轮 PBKDF2 要几百毫秒到几秒，这段时间按钮还没变灰的话，连点两下就会发两次登录、
> 两张通行证互相作废。

配套的第二条：**`suspend` 不等于切线程**。从界面按钮发起的协程还在主线程上，
所以散列一律 `withContext(Dispatchers.Default) { Identity.hashPassword(password) }`。
不切的话 10 万轮会卡住界面，严重的会被系统判成无响应。

标准的 `busy` 形状（每个方法都是这个结构）：

```kotlin
if (busy) return "正在处理，等一下"
busy = true
try { /* 干活 */ } finally { busy = false }   // finally 保证异常也能解锁
```

#### 4.1.5 同步循环：只在有信号时推

**改造前**是「有信号立刻推、没信号每 5 秒推一次」——那句 `withTimeoutOrNull(5_000)` 让本机什么都没改也要每 5 秒把指纹和整份数据发一遍。实测 2 个伙伴挂在前台 1 小时约 2.1 MB，一天约 10 MB。

**改造后**拆成两条通道：

| 通道 | 什么时候跑 | 拉什么 | 频率 |
| --- | --- | --- | --- |
| `/api/sync` | 进前台、退到后台、用户真改了数据 | 全部（含伙伴视图、三份指纹、许可） | 信号驱动，任意两次 ≥5 秒 |
| `/api/poll` | App 在前台 | 只拉聊天 / 通知 / 待处理申请 | 固定 5 秒 |

```kotlin
fun startSync() {
    if (syncJob?.isActive == true) return
    if (!hasIdentity) { syncState = SyncState.OFF; return }
    if (!hasServer)   { syncState = SyncState.OFF; return }   // 单机模式不起循环
    syncJob = viewModelScope.launch {
        while (syncSignal.tryReceive().isSuccess) { }        // 倒掉残留信号
        val now = SystemClock.elapsedRealtime()
        if (syncDelayMs(lastSyncAtMs, now) == 0L) {          // 首推也要过节流
            lastSyncAtMs = now
            runCatching { pushOnce() }
            lastSyncAtMs = SystemClock.elapsedRealtime()
        }
        while (isActive) {
            syncSignal.receive()                              // 不带超时：没信号就一直等
            val wait = syncDelayMs(lastSyncAtMs, SystemClock.elapsedRealtime())
            if (wait > 0L) delay(wait)                        // 距上次结束不足 5 秒就补足
            runCatching { pushOnce() }
            lastSyncAtMs = SystemClock.elapsedRealtime()
        }
    }
}
```

| 设计 | 理由 |
| --- | --- |
| `syncSignal.receive()` **不带超时** | 没有改动就一直挂起，一个请求都不发。这是省流量的根本，也是这次改造的全部意义 |
| `Channel.CONFLATED` | 只留最新一个信号。连点 10 次打卡不会排队 10 次，`delay` 期间来的信号互相覆盖 |
| `syncDelayMs` 是纯函数（`domain/SyncThrottle.kt`） | 「距上次**结束**够不够 5 秒」抽出来，毫秒级单测能钉住「刚推过 / 已过窗口 / 首次」三种边界 |
| 首推前倒空信号 | `stopSync` 只 `cancel` 不 `close`，桶里可能留着一个；不倒的话回前台会多推一次（P2-a） |
| 首推前过一遍节流 | 冷启动停在「消息」页时 `LaunchedEffect(tab)` 可能刚推过，避免同一帧两次请求（P2-b） |
| `runCatching { }` | `pushOnce` 自己说不抛异常，但循环里加一层，避免一次意外把整条循环打死 |
| 只在 App 打开着时跑 | `WellApp` 挂在 `ON_START` / `ON_STOP`；退到后台 `stopSync()` |
| 没填服务器地址就不起循环 | `if (!hasServer) { syncState = OFF; return }`。同一条守卫在 `startPoll()` / `syncNow()` / `syncNowIfStale()` 里各有一份，**四处缺一不可** |

**四处 `hasServer` 守卫的分工**：

| 位置 | 不加会怎样 |
| --- | --- |
| `startSync()` | 状态机会一直转圈，界面显示「正在同步」永不结束 |
| `syncNow()` | 每改一条数据（十几处调用它）都真发一次请求，回来把状态刷成红色失败 |
| `syncNowIfStale()` | 每次切前后台、切 tab 都白跑一次 |
| `startPoll()` | 5 秒一次的空转请求打到不存在的地址，费电还把状态行刷红 |

> **遗留的一处不一致（已核实，无用户可见影响）**：`stopSync()` 只有 `hasIdentity` 判断，
> 没有 `hasServer`。所以单机模式下退到后台，它会照常调一次 `pushOnce()`，被 `Net.post`
> 的空地址总闸拦下来，`syncState` 变成 `ERROR`、`syncMessage` 变成「还没填服务器地址…」。
> **界面不会显示红字**：`PartnersScreen` 那行字先判 `!vm.hasServer`，单机模式一律显示灰色的
> 「未配置服务器」。所以这是内部状态残留，不是用户能看到的问题——但你若在别处读
> `syncState` 判断「连没连上」，会读到 `ERROR`。**本文只在源码层面确认，未真机验证。**

**三条路径刻意不守 5 秒**：进前台首推、退后台补送、`syncNow()`（长按「已连接服务器」/ 保存服务器地址）。这三处都需要「立刻生效」，节流只约束「系统自己发起的推送」。所以「任意两次间隔 ≥5 秒」准确的口径是：**信号驱动的那条路严格守 5 秒，生命周期切换与用户手动操作不守**。

**poll 那一侧**：`startPoll()` 进前台立刻拉一次、之后每 5 秒一次，连续失败 3 次退避到 20 秒。它只带 `token` 和 `pollSince`，回包只有 `chats / messages / requests / outgoing / serverTime`——**没有伙伴视图**，所以一问一答约 500 B（大头是 HTTP 头，不是消息内容）。实测同场景 poll 273 B vs sync 524 B。

**`pollOnce` 里有一条红线**：写盘必须 `commit(merged, quiet = true)`。`quiet = false` 会让每次 poll 都给 `syncSignal` 发信号，sync 每 5 秒被叫醒一次，流量直接回到改造前。这条现在有源码级守护测试 `PollQuietGuardTest` 盯着（变异验证：改成 `quiet = false` 会精确变红）。

**poll 没新内容时完全不碰 `data`**：判据在 `domain/PollCursor.kt` 的 `shouldAdvancePollSince`——只有「真拿到新内容」「落后满 5 分钟」「重启后第一轮」才前进游标并写盘。否则每 5 秒一次 `data` 变化会让所有读它的 Composable 全量重组、还每 5 秒写一次 SharedPreferences。

`pushOnce` 的失败不会抛出，它返回**可以直接显示的原因字符串**，并写 `syncState` / `syncMessage`。`pollOnce` 的失败则**一律静默**：不改状态、不弹提示，老服务端 404 只是「这一轮没新消息」。

#### 4.1.6 `NonCancellable` 用在哪

**只有两处**：

| 方法 | 位置 | 为什么必须包 |
| --- | --- | --- |
| `sendChat(partnerId, rawText)` | `= withContext(NonCancellable) { ... }` | 界面用的是 `rememberCoroutineScope`，用户点完发送**立刻按返回离开聊天室**，那个 scope 就被取消了。取消点如果落在网络请求上，下面的**回滚分支不会执行**——那条乐观插入的消息会永久留在本机、显示成「已发出」 |
| `clearAllData()` | `= withContext(NonCancellable) { ... }` | 否则会出现「**服务器已清、本机没清**」——用户退页面就走了，本机那份还在，下次登录又全回来 |

**为什么不是三个网络方法都包**：`urgePartner` 也有「先上屏、失败回滚」，
但它的调用方是伙伴面板里的作用域，失败回滚**不依赖作用域存活**（它在同一个
`suspend` 函数体内、且没有 `rememberCoroutineScope` 的取消点落在中间）。
而 `sendChat` 那条路径实测被取消过，所以只有它加了。

> **改这里的人注意**：`NonCancellable` 会**让取消失效**——用户以为退出页面就停了，
> 实际上请求还在跑、还会写盘。所以只能用在「不写盘就会留下脏数据」的地方，
> 不能因为「怕失败」就随手包。

#### 4.1.7 `init` 里做了什么（启动顺序）

```kotlin
init {
    WellStore.bootstrap(app)                       // ① 单槽数据 → 多账号（只迁一次）
    accounts = accountsSorted(WellStore.accounts(app))
    currentId = WellStore.currentId(app)
    val savedUi = WellStore.readUi(app)
    ui = if (savedUi.account == currentId) savedUi else UiState()   // ② 界面状态归属校验
    val outcome = WellStore.read(app)              // ③ 三态读盘
    if (outcome is LoadOutcome.Broken) {
        viewModelScope.launch { brokenDataBackup = WellStore.quarantineBroken(app, raw) }
    }
    val base = if (stored == null) {
        AppData(profile = Profile("我", DEFAULT_SETTLE, false), pointsSince = todayStr())
    } else {
        stored.copy(profile = stored.profile ?: Profile(...), pointsSince = stored.pointsSince.ifBlank { todayStr() })
    }
    val migrated = base.copy(tasks = ... /* TODO 没 dueDate 的补成今天 */)
    data = migrated
    if (stored != null && migrated != stored) WellStore.save(app, migrated)  // ④ 只在读出来时回写
    if (pomo.running && currentId.isNotBlank()) { PomodoroService.startQuietly(app); watchPomo() }
}
```

| 步骤 | 关键点 |
| --- | --- |
| ① | `bootstrap()` 靠「`current` 键存不存在」判断是不是第一次跑新版 |
| ② | `savedUi.account == currentId` 才用，否则 `UiState()`——防止把 A 的聊天对象和草稿带进 B |
| ③ | `Broken` 时**留档挪到 IO 线程**（`viewModelScope.launch`）：这里在主线程，坏掉那份可能几百 KB，同步写会卡在「数据刚坏、最需要 App 打开」的时刻 |
| ③ | `pointsSince` 空 → 补成今天，「从今天起才判漏做」，不追算历史 |
| ③ | **老数据里没有 `dueDate` 的一次性待办**统一补成「今天到期」——否则那种任务在今日页三栏都不出现，等于建完就消失 |
| ④ | **只在 `stored != null` 时回写**。读坏的时候绝不能写：一写就把原文件覆盖了 |
| ⑤ | 上次退出时还在计时 → 接上前台服务 + `watchPomo()`。**在登录页（`currentId` 空）时不接**：番茄钟属于当前账号 |

#### 4.1.8 番茄钟那条独立循环

```kotlin
private fun watchPomo() {
    if (pomoJob?.isActive == true) return
    pomoJob = viewModelScope.launch {
        while (isActive) {
            delay(1000)
            val (next, _) = PomodoroEngine.advance(getApplication())
            if (next != pomo) pomo = next
            if (!next.running) break
        }
    }
}
```

它和前台服务**并行**地每秒推进一次，都走 `PomodoroEngine.advance()`（2.9.2）。
服务没起来（部分系统限制后台启动）时，这个循环自己也能补记完成，不会漏。
`if (next != pomo)` 才赋值——避免每秒无意义的重组。

---


### 4.2 公开方法清单（按功能分组；源码实测 96 个）

> **口径说明（别拿数字对不上当 bug）**：`grep -c '^    \(suspend \)\?fun '` 在源码实测 **96** 个
> 公开函数（含 `suspend`；`private` 因多了 `private ` 前缀不会命中）。
> 4.2.1–4.2.10 是按功能分组读的，另外单独列出了 11 个 `private` / 内部辅助方法供对照（4.2.11 写了是哪些）；
> 4.2.12 列图片与记录删除等 9 个公开方法；4.2.13 列周期任务、当前任务相关的 4 个。
> 完整名单与数量核对在 4.2.11。

**列说明**

- **会改哪些字段**：写「—」表示只读（不碰 `data`）；写字段名表示会 `commit` 或直接赋值。
- **会不会联网**：`否` / `是`（直接调 `Net.*`）/ `间接`（调 `pushOnce()`）/
  `信号`（只往 `syncSignal` 丢信号，由循环去发）。
- **二次确认**：**ViewModel 里几乎都没有**——二次确认在**界面层**（补卡面板、删除确认、
  清空数据、解除伙伴、随手记删除）。表里写「界面」，表示这一步的确认由界面负责，
  ViewModel 只做「已经确认过了」之后的执行。这是刻意的分工：
  纯函数与状态层不该掌管弹窗。

#### 4.2.1 界面状态与开关（5 个）

| 方法 | 作用 | 会改哪些字段 | 联网 | 二次确认 |
| --- | --- | --- | --- | --- |
| `ackBrokenData()` | 用户看过「本地数据读不出来」的提示了，只清内存状态 | `brokenDataBackup = ""` | 否 | 无 |
| `clearSwitchError()` | 清掉切号失败的原因 | `switchError = ""` | 否 | 无 |
| `rememberUi(next)` | 记住「停在哪」（tab / 聊天对象 / 草稿），退到后台时调一次 | `ui` + SharedPreferences 的 `uiTab`/`uiChat`/`uiDraft`/`uiAccount` | 否 | 无 |
| `setServerUrl(url)` | 换服务器地址。**留空 = 单机模式**。返回 `false` 表示地址不可用（格式不对 / 是手机自己的地址） | `serverUrl`、**`serverApiVersion = 0`**、**`quotaPaused = ""`**；落盘后若地址为空则停两条循环 | 否（`quiet = true`）；**地址非空且已有身份**时自己推一次 | 无 |
| `setUpdateBase(url)` | 换「更新站点地址」。**留空合法 = 未配置**；非空必须 `http://` 或 `https://` 且 `URL()` 能解析 | `updateBase`（只存本机，不同步） | 否（`quiet = true`） | 无 |
| `setFeedbackPage(url)` | 存「反馈页地址」（选填）。**留空合法 = 不显示问题反馈入口**；非空必须 `http://` 或 `https://` 且 `URL()` 能解析 | `feedbackPage`（只存本机，不同步） | 否（`quiet = true`） | 无 |

`setServerUrl` 的两个连带重置**必须一起做**（理由见 2.6.4）：不重置 `serverApiVersion`
会在新老服务端之间反复踩「成功一次、失败一次」；不重置 `quotaPaused`
会带着上一台机器的规矩继续暂停上传。

**`setServerUrl` 的三条行为**，改动时按顺序看：

1. **先校验原样输入**（`!isUsableServerUrl(raw)`），再做 `customServer()` 的存量迁移，最后才 `commit`。
   顺序反了就会出现「填了 `127.0.0.1` → 被吞成空串 → 校验看到空串（合法）→ 静默保存成功」。
   这条有**源码级守护测试**（`ServerUrlGuardTest`）钉着（测试说明见 0.5.1）。
2. **留空要真的停下来**：`syncJob` / `pollJob` 都 `cancel`，`syncState = OFF`，
   `syncMessage = "未配置服务器"`——写成「同步失败」会让用户以为自己网络坏了。
3. **地址非空时要占住时间戳**（`lastSyncAtMs = now`）再 `syncNow()`，
   否则 `startSync` 的首推会和它撞成两个请求。

`setUpdateBase` / `setFeedbackPage` 都**只落盘、不发请求、不动任何时间戳**：检查更新已无节流与「上次检查时间」键，下一次冷启动或手动点「检查更新」自然按新地址查询。

#### 4.2.2 查询类（18 个，全部只读、不联网）

| 方法 | 作用 / 返回 |
| --- | --- |
| `effectiveSettle(): String` | 实际生效的结算时间：`useCustomSettle && settleTime` 非空 → 用个人；否则小组 `settleTime`；再不行退回个人；最后兜底 `23:00` |
| `checkOf(taskId, date): CheckIn?` | 那一天那一任务的**最后一条**打卡（`lastOrNull`） |
| `isChecked(taskId, date = todayStr()): Boolean` | `checkOf(...) != null` |
| `todoDone(taskId): Boolean` | 一次性待办：**任意一条**打卡就算做过（补卡也算） |
| `lastCheckOf(taskId): CheckIn?` | 该任务所有打卡里 `at` 最大的那条（「上次做完是几号」） |
| `isTodoForToday(t, today): Boolean` | 该不该出现在今日待办栏（见 3.2.1） |
| `pointsSummary(today): PointSummary` | `sumPoints(countedCheckIns(), countedMisses(), today)`——**已按三道闸过滤** |
| `pointEntriesAll(limit): List<PointEntry>` | 积分明细（已过滤、已截断） |
| `pointEntryCountAll(): Int` | 明细总条数（截断时用来写「只显示最近 100 条」） |
| `streakFor(taskId): Streak` | 某任务的连续天数。**内部写全限定名 `com.ruomu.well.domain.streakFor`**——本类也有个同名方法，不写全限定会无限递归 |
| `deadlineFor(t): String` | `deadlineOf(t, effectiveSettle())` |
| `isLateNow(c, t): Boolean` | `isLateCheck(c, t, effectiveSettle())` |
| `checkCountOn(date): Int` | 那天打了几条卡（全限定名调 `domain.checkCountOn`） |
| `hasPendingTodoOn(date): Boolean` | 那天有没有到期的待办还没做（全限定名） |
| `itemsOn(date): List<DayItem>` | 那天的每一行 + 状态（日历面板用） |
| `makeupItems(today): List<MakeupItem>` | 最近两周能补的卡（不含今天） |
| `bestStreak(): Int` | 所有每日任务里历史最长连续 |
| `todayProgress(): DayStats` | 今日完成率（与概览卡同一把尺子） |

> **这 6 个「同名转发」方法**（`streakFor` / `checkCountOn` / `hasPendingTodoOn` /
> `itemsOn` / `todayProgress` / `bestStreak` 里的同类）**必须写全限定名**，
> 否则 Kotlin 会解析成本类自己的方法，变成无限递归。源码里有注释特意说了这件事。

#### 4.2.3 打卡与任务（7 个）

| 方法 | 作用 | 会改哪些字段 | 联网 | 二次确认 |
| --- | --- | --- | --- | --- |
| `toggleCheck(taskId, date = todayStr())` | **打卡 / 取消打卡**（同一个入口） | `checkIns`：有记录→**删掉该任务该日的全部记录**；没有→新增一条 `CheckIn(points = 快照)` | 信号 | 无（撤销不需要问） |
| `makeUpCheck(taskId, date)` | 补卡。已有记录**不覆盖**（`if (any) return`） | `checkIns` + 一条 `makeup = true, points = if (makeupScore) 1.0 else 0.0` | 信号 | **界面**（补卡清单二次确认） |
| `toggleTodo(taskId)` | 一次性待办勾选：有任意记录→**全删**（撤销）；否则新建今天的打卡 | `checkIns` | 信号 | 无 |
| `settlePoints(now = Date())` | **结算**：把「已过截止还没做」的补成扣分记录 | `misses = misses + added` | 信号 | 无 |
| `addTask(title, kind, color, weekdays, deadline, dueDate)` | 新建任务。标题 `trim()` 后为空直接 return | `tasks` | 信号 | 无 |
| `updateTask(id, title, kind, color, weekdays, deadline, dueDate)` | 编辑：**保留 `id` / `createdAt` / `archived`**，只改用户能改的几个字段 | `tasks` | 信号 | 无 |
| `deleteTask(id)` | 删任务：**连打卡和扣分一起清** | `tasks`、`checkIns`、`misses` | 信号 | **界面** |

四条细节：

1. **`toggleCheck` 取消时删「全部」同任务同日的记录**，不是只删第一条：
   历史数据里可能因为重复点击留下两条，只删一条会出现「点了没反应、要点两次」。
2. **取消打卡不删对应的 `PointMiss`**（注释原话）：
   「漏做记录一旦产生就是历史事实，否则『先扣 2 分再补卡』就能把扣分洗白，积分规则会被绕过。」
3. **`settlePoints` 没有新增就不写盘**：这个方法每分钟会被调一次（界面的定时器），
   空写会带来无意义的 IO 和重组。
4. **`addTask` 的 `dueDate` 兜底**：`TODO` 且 `dueDate` 空/空白 → `todayStr()`。
   和 `init` 里那条迁移同一个目的——**不让待办因为没到期日而「消失」**。

`settlePoints` 的三道早退：

```kotlin
if (!d.pointsEnabled || !d.deductScore) return    // 关积分 或 关扣分 → 不判漏做
val added = newMisses(..., since = deductionFrom(d))
if (added.isEmpty()) return                        // 没新增 → 不写盘
```

#### 4.2.4 同步（6 个）

| 方法 | 作用 | 会改哪些字段 | 联网 | 二次确认 |
| --- | --- | --- | --- | --- |
| `startSync()` | 起同步循环：进前台推一次，之后只在 `syncSignal` 有信号时推，两次之间 ≥5 秒；**没身份 / 没服务器地址直接 `OFF` 返回** | `syncState`（`OFF` 时）/ `syncJob` | 是 | 无 |
| `stopSync()` | 退到后台：停循环，**再补推一次** | `syncJob`、`syncState`、以及 `pushOnce` 改的全部字段 | 是 | 无 |
| `syncNow()` | 手动推一次（伙伴页长按状态行那种）。**`!hasServer` 时直接 return** | 同 `pushOnce` | 是 | 无 |
| `syncNowIfStale()` | 「切到消息页补一次」的入口：距上次请求结束不足 `SYNC_MIN_GAP_MS` 就**跳过**；**`!hasServer` 时连节流窗口都不占**。存在的理由：切 tab 会连点，`LaunchedEffect(tab)` 一秒能触发五六次 | `lastSyncAtMs`（先占窗口，防两次调用都读到旧时间戳）+ `syncNow()` 改的 | 间接（走 `syncNow` → `pushOnce`） | 无 |
| `startPoll()` | 进前台起 poll 循环：立刻拉一次，之后每 5 秒（连错 3 次退到 20 秒）；**`!hasServer` 时不起来** | `pollJob` | 是 | 无 |
| `stopPoll()` | 退到后台停 poll | `pollJob` | 否 | 无 |
| `pollOnce()` **（private，是为对照列在这里的）** | 拉一次并合并；**没新内容时完全不碰 `data`** | 见下面单独一张表 | 是（失败静默） | 无 |

> 这一节表里 **7 行 = 6 个公开方法 + `pollOnce()` 一个 private**。`pollOnce()` 之所以破例列进来，
> 是因为「拉」这一半只有它一个入口，不看它就读不懂 `startPoll()` 在循环什么。
> 它只是列在这里供对照，不是公开方法（数量核对时不计入）。

`pushOnce()` 是 private，但它改的字段最多，列在这里供对照：

| 字段 | 写入时机 |
| --- | --- |
| `token` / `serverSince` / `partners` / `messages` / `chats` / `requests` / `outgoing` | 成功时由 `mergeSync` 合并 |
| `ackedTasks` / `ackedCheckIns` / `ackedPoints` | 成功时写当前指纹；**被 `pendingUpload` 包含的类写空串** |
| `sentPhone` / `sentPw` / `sentCode` | 成功时写当前值；「服务器那边丢了」时写空串 |
| `serverApiVersion` | 成功时用回包的 `apiVersion` |
| `quotaPaused` | 成功时用 `encodeQuotaHits(pause.paused)` |
| `syncState` / `syncMessage` / `quotaNotice` | 每一轮都会设 |
| `kicked` / `accounts` | 只在 `kicked == true` 时 |

`pollOnce()` 只改这几个字段，而且**只在 `shouldAdvancePollSince` 为真时才写**（`domain/PollCursor.kt`）：

| 字段 | 写入时机 |
| --- | --- |
| `chats` / `messages` | 按 id 并集，同 id 本机优先（保住已读） |
| `requests` / `outgoing` | 整份以服务器为准 |
| `token` | 回包非空才覆盖 |
| `pollSince` | 拿到新内容 / 落后满 5 分钟 / 重启后第一轮 |

**不写 `partners`、不写 `serverSince`**——这是 `mergePoll` 和 `mergeSync` 的根本区别，也是这条通道不会清空伙伴的原因。

**`pushOnce` 的完整流程**（`4.2.4` 的补充，因为它是最复杂的一段）：

```
profile?.code 为空 → 直接 return ""（没身份，不发请求）
  ↓
syncState = SYNCING
  ↓
算三份指纹 + 读 quotaPaused，得出 suppressed 集合
  ↓
Net.sync(增量版) ──needFull?──→ Net.sync(全量版)
  ↓ ok
mergeSync(data, payload)                    ← 基于「此刻的 data」，不是发请求时那份
  ↓
lostPhone / lostPw 判定（服务器那边丢了就清 sentX）
  ↓
nextQuotaPause(before, hits, countOfField(merged))
  ↓
next = merged.copy(acked*/sent*/serverApiVersion/quotaPaused)
  ↓
if (next != data) commit(next, quiet = true)   ← 内容没变就不写盘
syncState = OK; syncMessage = ""; quotaNotice = quotaMessage(pause.paused)
  ↓ 失败
authFailed → 清 token；kicked → 停循环 + kicked = true + markNeedLogin（落盘）
shouldResendCode(error) → sentCode 清空（下一轮自愈）
```

**为什么 `mergeSync` 用「此刻的 data」而不是发请求时那份**：请求期间用户可能已经打了卡。
新指纹对不上下一轮自然整套传，不会丢。

#### 4.2.5 登录 / 身份 / 账号（11 个）

| 方法 | 作用 | 会改哪些字段 | 联网 | 二次确认 |
| --- | --- | --- | --- | --- |
| `loginWithCode(rawCode, password): String` | 身份码 + 密码恢复。`suspend`。返回空串 = 成功 | 走 `restore()` | **是** | 无 |
| `loginWithPhone(rawPhone, password): String` | 手机号 + 密码恢复。`suspend` | 走 `restore()` | **是** | 无 |
| `createIdentity(nickname, phone, password): String` | 第一次生成身份码并登记。`suspend` | `profile`（id/code/nickname/phone/password）、`currentId`、`accounts`、`data` | **是** | 无 |
| `setPassword(password): String` | 设置 / 修改密码。`suspend` | `profile.password` | **是**（改完立刻 `pushOnce()`） | 无 |
| `setPhone(phone): String` | 绑定 / 换绑 / 解绑（空串 = 解绑）。`suspend` | `profile.phone` | **是** | 无 |
| `logout()` | 回登录页（不再「是」当前账号）。**数据不删** | `currentId = ""`、`data`（换成空白）、`accounts`、`syncState`、`syncMessage`、`kicked`；**清番茄钟** | 否 | 无 |
| `switchAccount(id): Boolean` | 切到本机另一个账号。`suspend`。返回是否成功 | `data`、`currentId`、`ui`（清空）、`accounts`、`kicked`、`switchError` | 否 | 无 |
| `forgetAccount(id)` | 从这台手机移除账号（服务器不动） | `accounts`；若是当前账号先 `logout()` | 否 | **界面** |
| `acknowledgeKick()` | 被顶下线后点「知道了」 | `kicked = false` + `logout()` | 否 | 无 |
| `clearAllData(): String` | **清空这个账号的数据**（本机 + 服务器一起）。`suspend`，`NonCancellable` | 见下 | **是** | **界面**（二次确认） |
| `deleteAccount(password): String` | **注销账号**（服务器真删身份）。`suspend` | 见下 | **是** | **密码**（服务端核对） |

**`loginWithCode` / `loginWithPhone` 的本地预校验**（不用等服务器转一圈）：

| 校验 | 返回 |
| --- | --- |
| `Identity.isValidCode(normalizeCode(rawCode))` 为假 | `"身份码是 8 位字母或数字"` |
| `Identity.isValidPhone(phone)` 为假 | `"手机号格式不对（11 位）"` |
| `password.length < 6` | `"密码至少 6 位"` |

**`restore()` 的顺序**（这是登录真跑的那段，`suspend`）：

1. `if (busy) return "正在处理，等一下"`，`busy = true`；
2. `withContext(Dispatchers.Default) { Identity.hashPassword(password) }`——**先举 busy 再算散列**；
3. `Net.login(serverBase(data.serverUrl), Wire.loginBody(code, phone, password, hash))`；
4. **停掉当前账号的同步和番茄钟**（`syncJob.cancel()` + `stopPomoForSwitch()`）
   ——不停的话旧账号的循环可能把旧数据推到新账号头上去；
5. `existing = WellStore.loadAccount(app, remote.id)`：
   **本机已经有这个账号 → 和它自己那份合并**（`mergeRemote`，离线期间记的东西不能丢）；
   **本机没有 → 直接用服务器那份**（`base = AppData(profile = …, pointsSince = today, serverUrl = data.serverUrl)`）；
6. `next = merged.copy(profile = …copy(password = hash), token = …, serverApiVersion = r.apiVersion)`；
7. `WellStore.addAccount(app, next)`（写索引 + `acct_` + 镜像 + `current`）；
8. `pushOnce()`——**把本机多出来的记录也送上去，两端对齐**；
9. `startSync()`——登录前没身份，`startSync()` 那次是空转返回的，现在必须手动起循环。

**`createIdentity()` 为什么最多重试 5 次**：8 位身份码有 32⁸ 种，撞车极少，
真撞上了换个码再登记。失败时用 **`dropHalfAccount`（不是 `removeAccount`）**
摘掉半成品——后者会把镜像清成空白，连登录页期间记的任务/打卡一起抹掉。
只有「错误里带『身份码』」才重试，其它错误（比如连不上）直接返回。

**`switchAccount()` 的早退**：

| 情况 | 返回 | 说明 |
| --- | --- | --- |
| `id == currentId` | `true` | 已经是它了 |
| 索引里 `needLogin == true` | `false` | 通行证已作废，进去也同步不上。**留给登录页带它去密码登录** |
| `loadAccountOutcome` 为 `Broken` | `false` + `switchError` | 留档 + 一句能读懂的下一步（不再「点了没反应」） |
| 其它读不到 | `false` | |

**`logout()` 保留什么、清掉什么**：

| | 内容 |
| --- | --- |
| 保留 | 这个账号的 `acct_<id>` 完整数据（账号列表上还点得回来）、`accounts` 索引、**服务器地址** |
| 清掉 | `currentId`、镜像 `data`（写成空白 `AppData`）、番茄钟（`stopPomoForSwitch`） |

**`clearAllData()` 保留 / 清掉**（方法注释逐条）：

| | 内容 |
| --- | --- |
| 保留 | 身份码、昵称、手机号、密码、头像、**主题色**、**伙伴关系与许可**、服务器地址、`token` |
| 清掉 | 任务、打卡、扣分、积分、随手记、番茄钟记录、聊天、通知、申请 |
| 重置 | `pointsSince = todayStr()`（清完积分从今天重新算，旧账不再扣） |
| 额外 | `WellStore.purgeCorrupt(app)`——隔离副本里是整份明文，清空就当它一起清掉 |

**服务器先清**：`if (data.token.isNotBlank())` 时先 `Net.clear()`，**失败就整个中止**
（`remoteErr` 非空 → `startSync()` 后直接返回原因），本机一个字节都不动。
注释解释了为什么：手机上没了、服务器上还在，下次登录又全回来，比不清更让人糊涂。

**`deleteAccount()` 的三分支**由 `deleteScopeOf(data)` 决定（2.4.4）：

| 分支 | 做什么 |
| --- | --- |
| `ServerThenLocal` | `Net.deleteAccount(...)`，**失败就返回**（`authFailed` → 「登录已失效，先重新登录再注销」） |
| `NeedLoginFirst` | 直接返回「这个账号之前在服务器上同步过，这台手机现在没登录。先重新登录再注销，否则服务器上那份删不掉」 |
| `LocalOnly` | 什么都不做（`Unit`），继续往下删本机 |

删本机时还有一个**只有这里做的事**：`WellStore.resetPrivacyAgreed(app)`——
注销是「这个人从这台手机上消失」，下一个注册的可能是另一个人，不能继承上一个人的同意
。同时**不保留上一个账号的服务器地址**（`data = AppData(profile = Profile(...), pointsSince = "")`），
免得下一个人一登录就把数据推到别人那台机器上。

#### 4.2.6 伙伴（11 个）

| 方法 | 作用 | 会改哪些字段 | 联网 | 二次确认 |
| --- | --- | --- | --- | --- |
| `unreadChatsOf(partnerId): Int` | 某人发来的未读聊天条数（头像角标） | — | 否 | 无 |
| `partnerById(id): Partner?` | 查伙伴 | — | 否 | 无 |
| `myRate(): Int` | 排行里我那一行的完成率 = `todayProgress().percent` | — | 否 | 无 |
| `myStreak(): Int` | 排行用的连续天数 = 所有每日任务 `current` 的最大值 | — | 否 | 无 |
| `ranking(): List<RankRow>` | 今日排行（含我自己那一行） | — | 否 | 无 |
| `myRank(): Pair<Int, Int>` | （我的名次, 总人数） | — | 否 | 无 |
| `markNoticesRead()` | 通知面板打开时：收到的全部标已读 | `messages[*].read = true`（**`outgoing` 的不动**） | 否（`quiet`） | 无 |
| `markChatRead(partnerId)` | 进聊天室：这个人的未读清零 | `chats[*].read = true`（只改 `chatIdsToRead` 那批） | 否（`quiet`） | 无 |
| `addPartner(by, rawKey): ActResult` | 申请加伙伴。`by` 是 `"code"` 或 `"phone"`。`suspend` | 成功后 `pushOnce()` 会改一堆 | **是** | 无 |
| `respondRequest(requestId, accept): ActResult` | 同意 / 拒绝别人的申请。`suspend` | 同上 | **是** | 无 |
| `removePartner(partnerId): ActResult` | 解除伙伴。`suspend` | `partners`、`chats`（这个人的）、`share.partners` | **是** | **界面**（解除确认面板） |

**`addPartner` 的四步**：

1. **本地先查格式**：`phone` → `isValidPhone`；`code` → `normalizeCode` 后 `isValidCode`。
   不合格式直接 `ActResult(false, "…")`，不发请求；
2. `if (!hasIdentity) return ActResult(false, "先到「我的」生成身份码，才能加伙伴")`；
3. `Net.requestPartner(...)`，失败时 `authFailed` 顺手清 token；
4. `pushOnce()`，然后看回包 `accepted`：
   - `true` → `"$name 也向你发了申请，你们已经是伙伴了"`（`ActResult.accepted = true`）
   - `false` → `"已向 $name 发送申请，等对方同意"`

**`removePartner` 为什么先改本地再同步**：服务器成功之后**立刻**把本地那份也摘掉
（`partners` / `chats` / `share.partners` 三处），不等下一轮同步——用户点了解除，
界面上那个人应该马上消失。

**许可三个方法（在 4.2.7）、聊天与鼓励两个方法（在 4.2.8）。**

#### 4.2.7 聊天与鼓励（2 个）

| 方法 | 作用 | 会改哪些字段 | 联网 | 二次确认 |
| --- | --- | --- | --- | --- |
| `sendChat(partnerId, rawText): String` | 发一条聊天。`suspend`，**整段 `NonCancellable`**。返回空串 = 成功 | `chats`：先乐观插入一条 `mine = true, read = true`；失败则**按 `clientId` 撤掉** | **是** | 无 |
| `urgePartner(partner, seed): ActResult` | 发一句鼓励 / 夸奖。`suspend` | `messages`：先插入一条 `outgoing = true, read = true`；失败则撤掉；可能清 `token` | **是** | 无 |

`sendChat` 的三道本地校验（都在发请求之前）：

```kotlin
if (text.isEmpty()) return@withContext "写点什么再发"
if (text.codePointLen() > 200) return@withContext "一条最多 200 字"   // 按码点，不劈 emoji
```

`urgePartner` 的四步：

1. **本机先拦冷却**：`urgeCooldownLeft(data, partner.id, now) > 0` → `ActResult(false, "刚发过一句，过一会儿再说")`。
   服务端还会再拦一次；本机这一层是为了「连点不发两条」和「关掉重开冷却还在」。
2. 决定夸还是鼓励：`partnerAllDone(partner)` → `PRAISE_LINES`，否则 `URGE_LINES`（见 3.7.5）。
3. **乐观上屏**：`commit(..., quiet = true)` 插一条 `AppMessage(kind = "praise"/"urge", fromId = 对方 id, fromName = "你", outgoing = true, read = true)`，
   文案是「你夸了 X：…」/「你给 X 打了个气：…」。
4. `Net.urge(...)`；失败时**按 `clientId` 撤掉那条**（「不在记录里留一个『已发出』的假象」），
   `authFailed` 再清 token。

**`clientId` 的去重作用**：两条报文里都带它，网络超时重发时服务器按 id 认，
不会变成两条一样的消息。

**为什么 `urgePartner` 不用 `NonCancellable` 而 `sendChat` 要**：见 4.1.6 末尾的说明。

#### 4.2.8 许可与积分配置（9 个）

| 方法 | 作用 | 会改哪些字段 | 联网 | 二次确认 |
| --- | --- | --- | --- | --- |
| `setShareGlobal(on)` | 系统默认许可 | `share.global` | 信号 | 无 |
| `setShareFor(partnerId, on: Boolean?)` | 给某人单独开/关；**`on = null` 删掉单独设置、回到跟随** | `share.partners` | 信号 | 无 |
| `shareFor(partnerId): Boolean` | 实际生效的许可（`forPartner`） | — | 否 | 无 |
| `hasCustomShare(partnerId): Boolean` | 有没有被单独设置过（决定界面文案） | — | 否 | 无 |
| `setPointsEnabled(on, fromAll = false)` | **积分总开关**，打开时选起算 | `pointsEnabled`、`pointsSince`、`deductSince`、`share.points`（+ 可能 `settlePoints` 改 `misses`） | 信号 | 无 |
| `setMakeupScore(on)` | 补卡算不算分 | `makeupScore` | 信号 | 无 |
| `setDeductScore(on)` | 漏做扣不扣分 | `deductScore`、`deductSince = todayStr()`（**只在打开时**） | 信号 | 无 |
| `rankingVisible(): Boolean` | 「今日排名」显不显示 | — | 否 | 无 |
| `setRankShow(on)` | 手动开/关今日排名 | `rankShow = if (on) 1 else 0` | 否（`quiet`） | 无 |

前四个里的两个 setter 都做了「值没变就不写」的短路：

```kotlin
fun setShareGlobal(on: Boolean) { if (data.share.global == on) return; commit(...) }
fun setMakeupScore(on: Boolean)  { if (data.makeupScore == on) return; commit(...) }
fun setDeductScore(on: Boolean)  { if (d.deductScore == on) return; commit(...) }
```

`setPointsEnabled` / `setDeductScore` 的完整规则见 **3.3.8 / 3.3.7**。这里补两条**容易漏**的：

| 细节 | 代码 |
| --- | --- |
| `setPointsEnabled(on = false)` 同时把 `share.points` 关掉 | `commit(d.copy(pointsEnabled = false, share = d.share.copy(points = false)))` |
| `setDeductScore(true)` 只在**打开**时重置 `deductSince`；关闭时保留原值 | `deductSince = if (on) todayStr() else d.deductSince` |

`rankingVisible()` 的完整逻辑：

```kotlin
if (d.partners.isEmpty()) return false          // 没伙伴，无论怎么设都不显示
return if (d.rankShow < 0) d.share.global else d.rankShow == 1
```

**为什么「没伙伴一律不显示」**：只有自己一行的排行榜没有意义。
**为什么 `rankShow < 0` 要跟随 `share.global`**：没设置过的人默认行为应该和
「给不给伙伴看进度」一致，而不是突然冒出一个开关。

#### 4.2.9 外观与内容（7 个）

| 方法 | 作用 | 会改哪些字段 | 联网 | 二次确认 |
| --- | --- | --- | --- | --- |
| `setThemeColor(hex)` | 换主题色。**只存本机** | `profile.themeColor`（`normalizeHex` 失败落回 `DEFAULT_THEME`） | 否（`quiet`） | 无 |
| `setAvatar(color, emoji)` | 换头像（底色 + 一个 emoji）。**随同步上服务器** | `profile.avatarColor`、`profile.avatarEmoji`（`take(8)`） | 信号 | 无 |
| `addNote(text): Boolean` | 记一条随手记。空白不存；超 2000 码点截断。返回是否真记下 | `notes`（直接追加，条数不设上限；单条超 2000 码点截断） | 否（`quiet`，随手记不传服务器） | 无 |
| `deleteNote(id)` | 删一条随手记 | `notes` | 否（`quiet`） | **界面**（二次确认） |
| `sendFeedback(text): String` | 提交问题反馈。`suspend`。返回空串 = 成功 | 可能清 `token`（`authFailed`） | **是** | 无 |
| `setNickname(name)` | 改昵称。`trim().takeCodePoints(12).ifBlank { "我" }`；相同则不动 | `profile.nickname` | 信号（非 quiet） | 无（界面「改昵称」面板） |
| `updateProfile(nickname, settleTime, useCustomSettle)` | 改昵称与结算设置（旧入口，界面未调用） | `profile.nickname`/`settleTime`/`useCustomSettle` | 信号 | 无 |
| `updateGroup(name, settleTime)` | 改小组设置 | `group.name`/`settleTime` | 信号 | 无 |

**`sendFeedback` 已不被界面调用**（「我的 → 问题反馈」打开使用者自己填的反馈页，见 2.8.1；反馈页地址留空时该入口根本不显示）。它和 `/api/feedback` 留着：旧版客户端还在用，而且哪天要回到
「App 内提交」也不用重写报文格式。

它的前置动作值得记：**通行证为空时先 `pushOnce()` 换一张再发**，换不到就
`"连不上服务器：$err"`。因为 `/api/feedback` 走 auth，没通行证必然失败。

#### 4.2.10 番茄钟（6 个）

| 方法 | 作用 | 会改哪些字段（含 `well_pomo.xml`） | 联网 | 二次确认 |
| --- | --- | --- | --- | --- |
| `startPomo()` | 开始 / 继续。`if (pomo.running) return` | `pomo`：`started=true, running=true, endsAt=now+remain`；**起前台服务 + 起 `watchPomo`** | 否 | 无 |
| `pausePomo()` | 暂停。`if (!pomo.running) return` | `pomo`：`running=false, endsAt=0, remainMs=剩余`；**停服务 + 停循环** | 否 | 无 |
| `resetPomo()` | 归零（回到当前段开头，模式不变） | `pomo` | 否 | 无 |
| `skipPomo()` | 跳过（切到另一段 + 归零，**不自动开始**） | `pomo` | 否 | 无 |
| `setPomoFocus(minutes)` | 改专注时长（1..180）。计时中不生效 | `pomo.focusMin`（+ 若正在专注段且没开始，`started=false`） | 否 | 无 |
| `setPomoBreak(minutes)` | 改休息时长。规则同上 | `pomo.breakMin` | 否 | 无 |

这 6 个全部走同一个 private 出口：

```kotlin
private fun applyPomo(next: Pomo) {
    if (next == pomo) return                    // 没变就不写
    WellStore.savePomo(getApplication(), next)   // ① 写单独那个 prefs 文件
    pomo = next                                  // ② 上屏
    if (next.running) { PomodoroService.start(...); watchPomo() }   // ③ 起服务 + 起循环
    else { pomoJob?.cancel(); pomoJob = null; PomodoroService.stop(...) }
}
```

**三件事永远一起做**（写盘 / 上屏 / 起停服务），这是注释里的原话。
分开做会出现的经典 bug 是「界面在走、服务没起」，切到后台就停。

`pomo` 这个字段本身**不进 `AppData`**——它存在单独的 `well_pomo.xml`（2.2.1），
因为前台服务每秒读一次，混进那份大 JSON 会每秒连带任务和聊天一起重写。

#### 4.2.11 数量核对：96 个公开函数

| 分组 | 行数 | 备注 |
| --- | --- | --- |
| 4.2.1 界面状态与开关 | 5 | `ackBrokenData` / `clearSwitchError` / `rememberUi` / `setServerUrl` / `setUpdateBase` |
| 4.2.2 查询类 | 18 | 全部只读、不联网 |
| 4.2.3 打卡与任务 | 7 | 另有 `deleteCheckIn` / `deleteTaskCompletely` / `discardDraftImages` / `removeDayImage` 在 4.2.12 |
| 4.2.4 同步 | 6 | 公开 6 个（`startSync` / `stopSync` / `syncNow` / `syncNowIfStale` / `startPoll` / `stopPoll`）；表里另有一行 **private** 的 `pollOnce`，不计入；`pollNow` 在 4.2.12。`pushOnce` 也是 private，见该节附表 |
| 4.2.5 登录 / 身份 / 账号 | 11 | 含 6 个 `suspend` |
| 4.2.6 伙伴 | 11 | 含 4 个 `suspend` |
| 4.2.7 聊天与鼓励 | 2 | 都是 `suspend` |
| 4.2.8 许可与积分配置 | 9 | |
| 4.2.9 外观与内容 | 7 | 含 1 个 `suspend`（`sendFeedback`）；图片相关 4 个在 4.2.12 |
| 4.2.10 番茄钟 | 6 | |
| 4.2.12 图片与记录删除（补列） | 9 | `clearImageNotice` / `pollNow` / `deleteCheckIn` / `deleteTaskCompletely` / `discardDraftImages` / `removeDayImage` / `requestImage` / `importImage` / `importCameraImage` |
| 4.2.13 周期任务与当前任务（补列） | 4 | `taskLines` / `toggleCycleCheck` / `cycleOfTask` / `streakFor`（后两者为周期任务相关；`streakFor` 也在 4.2.2 表里） |
| **合计** | **96** | 与 `grep` 数一致 |

**核对命令**（可复现）：

```bash
# 源码里 4 空格缩进的公开函数总数（含 suspend；private 因多了 "private " 前缀不会命中）
grep -c "^    \(suspend \)\?fun " domain/WellViewModel.kt
# → 96
```

**口径**：4.2.1–4.2.10 的表里还夹着 11 个 `private` / 内部辅助方法（`commit`、`newId`、`countedCheckIns`、
`deductionFrom`、`resumeLoops`、`pollOnce`、`pushOnce`、`restore`、`stopPomoForSwitch`、`applyPomo`、`watchPomo`），
它们列出来是为了把链路讲通，**不计入 96**。除此之外，表中公开方法名 = 源码 96 个公开函数的全部。

#### 4.2.12 图片、记录删除与轮询（补列的 9 个公开方法）

| 方法 | 作用 | 会改哪些字段 | 联网 | 二次确认 |
| --- | --- | --- | --- | --- |
| `clearImageNotice()` | 清掉图片相关提示（如「图片太大」「上传失败」） | 内存状态 `imageNotice = ""` | 否 | 无 |
| `pollNow()` | 立刻拉一次 poll（进消息页 / 手动重连），受 `POLL_MIN_GAP_MS` 节流；没身份或没服务器地址直接返回 | 仅 `lastPollAtMs` 等内存时间戳 | 是（走 `pollOnce`） | 无 |
| `deleteCheckIn(id)` | 删除一条打卡记录（选择性删除）。写进 `deletedCheckIns` 墓碑（最多 5000 个），换机恢复不会被并回来 | `checkIns`、`deletedCheckIns` | 信号 | **界面**（删除确认） |
| `deleteTaskCompletely(id)` | 彻底删除任务：任务本身、它的打卡与扣分、它的全部图片文件都删；已传过的图进 `pendingImageDeletes` 让服务器删 | `tasks`、`checkIns`、`misses`、`pendingImages`、`pendingImageDeletes`、`deletedCheckIns` | 信号 | **界面**（删除确认） |
| `discardDraftImages(ids)` | 放弃新建 / 编辑任务面板里刚选、还没保存的图片草稿：删本机文件，不碰 `dayImages` | 本机图片文件、`imageVersion` | 否 | 无 |
| `removeDayImage(taskId, date, imageId)` | 删某任务某天的一张图：本机文件删掉；传过的排队让服务器删，没传过的从待传队列去掉；不动打卡记录 | `tasks[].dayImages`、`pendingImages`、`pendingImageDeletes`、`imageVersion` | 信号 | **界面**（删除确认） |
| `requestImage(id)` | 本机没有这张图时向服务器要（伙伴任务图 / 头像照片）；同一张 10 秒内失败过不重试，加载中去重 | 本机图片文件、`imageVersion` | 是（`/api/imageGet`） | 无 |
| `importImage(uri)` | `suspend`。从相册选图导入：压缩存成本机图片，返回图片编号；失败返回 `null` | 本机图片文件、`imageVersion` | 否 | 无 |
| `importCameraImage(file)` | `suspend`。把拍照得到的临时文件压缩存成本机图片，返回图片编号；失败返回 `null` | 本机图片文件、`imageVersion` | 否 | 无 |

**另外 12 个 private 函数不占行**，但它们是理解公开方法的前提，这里列全：

| private 函数 | 被谁调 |
| --- | --- |
| `commit(next, quiet)` | 几乎所有写操作（4.1.2） |
| `newId()` | 所有需要新 id 的地方（`UUID.randomUUID().toString()`） |
| `countedCheckIns()` / `countedMisses()` | `pointsSummary` / `pointEntriesAll` / `pointEntryCountAll`（3.3.6） |
| `resumeLoops()` | 身份到手 / 换账号 / 清空数据后**成对**接上 `startSync` + `startPoll`（只补 sync 的话，刚登录完朋友的消息要等下次切后台才出现） |
| `pollOnce()` | `startPoll` 的循环体（4.2.4） |
| `pushOnce(forceFull)` | `startSync` / `stopSync` / `syncNow` / 登录后 / 伙伴动作后（4.2.4） |
| `restore(code, phone, password)` | `loginWithCode` / `loginWithPhone`（4.2.5） |
| `stopPomoForSwitch()` | `logout` / `switchAccount` / `restore` / `clearAllData` / `deleteAccount` |
| `deductionFrom(d)` | `settlePoints`（3.3.7） |
| `applyPomo(next)` | 6 个番茄钟方法（4.2.10） |
| `watchPomo()` | `init` / `applyPomo`（4.1.8） |



---

#### 4.2.13 自定义打卡周期与当前任务

| 方法 | 作用 | 会改哪些字段 | 联网 | 二次确认 |
| --- | --- | --- | --- | --- |
| `taskLines()` | 统计页 / 数据面板的每任务统计：转调 `domain.taskLines(..., cycleHistory, cycle)` | — | 否 | 无 |
| `toggleCycleCheck(taskId, date)` | 周期任务按「计划日」打卡 / 取消：已有记录 → 删并写 `deletedCheckIns` 墓碑；没有 → `cycleOccurrenceOf` 找回这次排班，`cycleLateAt` 判迟到、`cyclePointsAt` 定分（+2 / +1），`late` 冻结进记录 | `checkIns`、`deletedCheckIns` | 信号 | 无 |
| `cycleOfTask(taskId)` | 某条周期任务今天生效的那份 `CycleConfig`（不是周期任务 / 未配置返回 `null`）；`TaskSheet` 编辑时预填 | — | 否 | 无 |
| `streakFor(taskId)` | 分派：周期任务走 `cycleStreakFor`，其余走 `domain.streakFor` | — | 否 | 无 |

配套改动（都是 `private`，不计入 96）：

- `addTask(..., cycle: CycleTaskSetting? = null)` / `updateTask(..., cycle: CycleTaskSetting? = null)`：`kind == CYCLE` 时调 `applyCycleSetting(d, taskId, setting, today)`。
- `applyCycleSetting`：把草稿整理成这条任务自己的 `CycleConfig`（`modeId = "t-<taskId>"`、`from = today`、`cleanCycleTaskSlots` 补齐 1..days 每天一条、缺省 23:00 开），并把它从老的共享模式快照里摘掉；`applyCycleSnapshot` 负责去重 / 截 200 份 / 最近一份放 `cycle`。
- `detachCycleTask`：任务从周期改成日常 / 一次性时，从今天起把它从周期设置里摘掉（过去快照不动）。
- 改名（`updateTask` 走「另起新任务」分支）且仍为周期类型：新任务按草稿（没传就沿用旧任务今天的快照）从今天起建自己的周期设置；旧任务历史排班留在旧快照。
- 今天的打卡入口：`toggleCheck` / `makeUpCheck` 写记录时都带 `late = ...`（补卡恒 `true`）；`newMisses` 调 `domain.newMisses(..., cycleHistory, cycle)`；`settlePoints()` 把 `data.cycleHistory` / `data.cycle` 一起传进 `domain.newMisses`。
- `itemsOn` / `makeupItems` / `bestStreak` / `todayProgress` / `myStreak`（周期任务也参与排行连续）全部带上 `cycleHistory` / `cycle`。


### 4.3 状态怎么流到界面

#### 4.3.1 实际用法：`mutableStateOf`，不是 `StateFlow`

**这个工程没有 `StateFlow`**（全工程 grep 0 命中）。状态流转是这样的：

```
WellViewModel
  var data by mutableStateOf(AppData())   private set
        │
        │  commit(next) { data = next }   ← 整份替换，不是原地改
        ▼
Compose 快照系统（读到 data 的 Composable 被标记为失效）
        │
        ▼
Composable 重组（只重组真正读了该字段的那部分）
```

**为什么用 Compose 状态而不是 `StateFlow`**：

| 理由 | 说明 |
| --- | --- |
| 少一层 | `collectAsState()` 或 `collectAsStateWithLifecycle()` 要处理生命周期、初始值、重订阅；`mutableStateOf` 直接就是「当前值」 |
| 整份替换天然一致 | `AppData` 是不可变的，`copy()` 出来的是新对象。不会出现「两个 `StateFlow` 一个更了一个没更」 |
| 与 `AndroidViewModel` 匹配 | `viewModelScope` 管协程，`mutableStateOf` 管状态，不需要额外引入 `Flow` |

**唯一暴露给界面的读法**：直接读 `vm.data.xxx`、`vm.accounts`、`vm.syncState`……
因为它们都是 `mutableStateOf` 委托的属性，Compose 能追踪到。

#### 4.3.2 一次典型的状态流动（打卡）

```
① 用户点圆圈
      ↓
② vm.toggleCheck(taskId)
      ↓
③ data.checkIns 多了一条（新对象）→ commit() → data = next
      ↓
④ Compose 察觉 data 变了
      ↓
⑤ 读了 data.checkIns 的 Composable 重组：
      - 今日页那一行（变绿、划线）
      - 概览卡的完成率（todayProgress() 重算）
      - 统计页的今日积分（pointsSummary() 重算）
      - 底栏消息红点？不会（它读的是 partners/messages/chats）
      ↓
⑥ WellStore.save() 已经写盘
      ↓
⑦ syncSignal 收到信号 → 同步循环推一次（没有信号就一直等，不空转）
```

第 ⑤ 步值得强调：**没有任何「刷新」调用**。读 `vm.data.checkIns` 的 Composable
自动重组，没读的不会。这就是「删掉 `Modifier.animateItem()` 后不跳」之外
另一个「为什么今日页用 `LazyColumn`」的间接理由——列表项要能独立重组。

#### 4.3.3 三组「不该混进 `data`」的状态

| 状态 | 存放处 | 为什么不进 `AppData` |
| --- | --- | --- |
| `ui`（`UiState`：tab / 聊天对象 / 草稿 / 归属账号） | SharedPreferences 的 4 个独立键 | `data` 那份 JSON 可能频繁重写，塞进去会连带重写；而且它不属于「账号的数据」，属于「界面停在哪」 |
| `pomo`（`Pomo`） | 单独的 `well_pomo.xml` | 前台服务每秒读写一次 |
| `busy` / `syncState` / `syncMessage` / `quotaNotice` / `kicked` / `brokenDataBackup` / `switchError` | 只在内存（`mutableStateOf`） | 都是**瞬时**状态，重启后不该恢复 |

**`kicked` 为什么不落盘**：它对应的持久事实是 `AccountSlot.needLogin`（已落盘，
见 2.4.3）。`kicked` 只是「现在该弹一层提示」这个瞬时标志。

**`brokenDataBackup` 为什么只清内存不落盘**：注释原话——
「下次真坏了还会说一次。」

#### 4.3.4 一条容易踩的线：界面不要自己过滤

| 不要这样写 | 要这样写 | 理由 |
| --- | --- | --- |
| `vm.data.checkIns.filter { it.date >= since }` | `vm.pointEntriesAll()` | 会漏掉 `pointsEnabled` / `deductScore` 两道闸 |
| `vm.data.misses.sumOf { it.points }` | `vm.pointsSummary().total` | 同上 |
| `vm.data.partners.sortedBy { … }` | `vm.ranking()` / `sortedPartners(...)` | 排序方向（低的在前 vs 高的在前）已经在 3.7.2 / 3.7.4 定死 |
| `vm.data.chats.count { !it.read }` | `vm.unread.total` | 未读是**三格之和**，漏了通知和申请 |
| `if (vm.data.share.global)` 自己判能不能看 | `vm.shareFor(partnerId)` | 单独设置优先于系统默认 |

这条线的本质是**第 1 章那条四层链路**：界面只读、只调、只画。
规则一旦在界面里重写一遍，就会出现「今日页 2 分、统计页 1 分」这种无法解释的分歧。

---


## 第 5 章 界面层

界面层（`well/app/src/main/java/com/ruomu/well/ui/`）总共 27 个 Kotlin 文件、9 813 行（其中 `ui/theme/` 3 个文件 157 行只放颜色常量与 `MaterialTheme`），
没有任何业务判断：**所有计算都在 `domain/`，界面只做三件事——把状态画出来、把点击转成一次方法调用、把结果说给用户听**。
`TodayScreen` 的类注释就是这句话的原始出处：「数据全部来自 `WellViewModel`，这个文件只负责『把状态画成 Web 版的观感』」。


### 5.0 本章的读法与术语

先统一四个词，本文全篇只用这四个：

| 词 | 指什么 | 代码里的对应物 |
| --- | --- | --- |
| **页面** | 占满整块内容区、带（或不带）底部导航的一屏 | `ui/screen/` 下 6 个 `@Composable fun XxxScreen()` |
| **面板** | 从底部滑入、盖住页面、带一层半透明遮罩的层 | `ui/sheet/` 下的 `@Composable fun XxxSheet()`，一律套 `AppSheet` 外壳（`TaskSheet` 例外，5.8.3） |
| **对话框** | 系统样式的居中弹窗 | `AlertDialog`，共 14 处（5.9.0 有清单） |
| **行/卡** | 页面里的一块内容 | `CardBox`（白底 16dp 圆角 + 2dp 阴影）、`DataRow`、`TaskRowCard` 等 |

**统计口径（供核对）**：`ui/` 共 34 个 `.kt`（`screen/` 6、`sheet/` 17、`common/` 7、`theme/` 7、`WellApp.kt` 1）。
**面板共 25 个**：24 个套 `AppSheet`（`grep -c "AppSheet(" sheet/*.kt` 得 20 个调用点，其中 `DataSheetFrame` 一个外壳被 5 个面板复用，
所以实际面板数比调用点多 5），加 1 个自绘外壳的 `TaskSheet`。清单见 5.9.0。

界面层有一条**贯穿全章的约定**，先写在这里，后文不再重复：

> **界面不判断业务，只判断「要不要显示」。**
> 例：`PointsSheet` 的开关写的是 `checked = d.pointsEnabled`——不是「用户刚拨了一下」，而是真实存储值；
> `PartnersScreen` 的积分显示写的是 `showPoints && !partner.pointsHidden`——两个条件都是别人（自己关积分 / 对方没共享）算出来的事实。
> 这条约定的反面案例见第 8 章第 3 条。

---


### 5.1 骨架 `WellApp`

`ui/WellApp.kt`（355 行）是全 App 唯一的入口 Composable，由 `MainActivity` 调 `setContent { WellTheme { WellApp() } }`。

#### 5.1.1 结构分块

| 块 | Composable / 代码 | 职责 |
| --- | --- | --- |
| 底部四个 tab 的枚举 | `enum class Tab(val label, val icon)` | `Today("今日", Home)` / `Partners("消息", Person)` / `Stats("统计", List)` / `Me("我的", Settings)` |
| 三个界面状态 | `tab` / `chatWith` / `draft`，都是 `remember { mutableStateOf(...) }` | 初始值来自 `vm.ui`（落盘的 `UiState`），见 5.1.3 |
| 生命周期挂钩 | `DisposableEffect(owner)` | `ON_START → vm.startSync()`；`ON_STOP → vm.stopSync()` + `vm.rememberUi(now.value)` |
| 切换账号 | `LaunchedEffect(vm.currentId)` + `var uiFor` | 换了账号就回今日页、清聊天与草稿 |
| 返回键 | `BackHandler { ... }` | 三级，见 5.1.2 |
| 全屏分支 ① 聊天室 | `if (chatPartner != null) { ChatScreen(...) ; ... ; return }` | 不套 `Scaffold`，**没有底部 tab** |
| 全屏分支 ② 未登录 | `if (!vm.hasIdentity) { WelcomeScreen(vm) ; ... ; return }` | 同上 |
| 主界面 | `Scaffold(bottomBar = NavigationBar)` + `when (tab) { 四个页面 }` | 内容区是 `Box(Modifier.padding(inner).fillMaxSize())` |
| 挂在骨架上的四个弹窗 | `KickedDialog` / `UpdateDialog` / `PolicyUpdateDialog` / `BrokenDataDialog` | 声明顺序即层级，见 5.1.4 |

四个页面**都不接收 `vm` 参数**：`TodayScreen()`、`PartnersScreen(onOpenChat)`、`StatsScreen()`、`MeScreen(onDataCleared)`，
各自在函数体第一行写 `val vm: WellViewModel = viewModel()`。同一 Activity 下 `viewModel()` 返回**同一个实例**，
所以这样写不产生第二份状态，好处是每个页面的依赖一眼可见（只拿到自己要的那几个回调）。

#### 5.1.2 返回键的三级

```kotlin
BackHandler {
    when {
        chatWith != null -> chatWith = null          // ① 先关聊天室
        tab != Tab.Today -> tab = Tab.Today          // ② 回到「今日」，不是回上一个 tab
        else -> activity?.moveTaskToBack(true)       // ③ 已经在今日页，退到桌面
    }
}
```

三条都写死在代码里，没有 `finish()`：第 ③ 级用的是 `moveTaskToBack(true)`，所以**返回键永远不会杀掉进程**，
下次点图标回来还在原地（页面状态另外靠 `UiState` 恢复）。`activity` 来自 `LocalActivity.current`，
注释写明了为什么不能从 `LocalContext` 强转（lint 的 `ContextCastToActivity` 是全工程唯一的 Error，会让 `gradlew lint` 失败）。

#### 5.1.3 为什么不用 `rememberSaveable`

```kotlin
var tab by remember { mutableStateOf(Tab.entries.getOrElse(vm.ui.tab) { Tab.Today }) }
```

注释原文：「只靠 `rememberSaveable` 不够——真机上杀掉进程再回来，它并没有恢复，页面还是回今日页、草稿也没了。」
于是改成 `UiState(tab, chat, draft, accountId)` 四个字段**落盘**，在 `ON_STOP` 时写一次：

```kotlin
val now = rememberUpdatedState(UiState(tab.ordinal, chatWith.orEmpty(), draft, vm.currentId))
...
Lifecycle.Event.ON_STOP -> { vm.stopSync(); vm.rememberUi(now.value) }
```

`rememberUpdatedState` 的作用是让 `DisposableEffect(owner)` 只注册一次观察者、却总能读到最新的 `tab`/`draft`；
不这么写要么每次重组都重注册，要么读到闭包里的旧值。

`Tab.entries.getOrElse(...)` 的兜底也不是装饰：`ui.tab` 是磁盘上的整数，降级安装或手改数据都可能越界，
`getOrElse` 让它落回 `Today` 而不是抛 `IndexOutOfBoundsException`。

#### 5.1.4 四个弹窗的声明顺序 = 层级

`WellApp` 末尾四行：

```kotlin
KickedDialog(vm)
UpdateDialog()
PolicyUpdateDialog()
BrokenDataDialog(vm)
```

**最后声明的画在最上层。** 注释写明「坏数据提示要压在政策弹窗上面：『你的记录读不出来』是必须马上看到的事，
被一张政策摘要盖住等于没说」。同理更新提示排在政策弹窗之前。

#### 5.1.5 可点元素清单（`WellApp` 本体）

| # | 控件（屏上写的字） | 触发 | 调用的函数 | 条件 / 生效范围 |
| --- | --- | --- | --- | --- |
| 1 | 底部「今日」 | 单击 | `tab = Tab.Today` | 恒可点 |
| 2 | 底部「消息」 | 单击 | `tab = Tab.Partners` | 恒可点；`unreadTotal > 0` 时图标右上角挂红点 |
| 3 | 底部「统计」 | 单击 | `tab = Tab.Stats` | 恒可点 |
| 4 | 底部「我的」 | 单击 | `tab = Tab.Me` | 恒可点；`tab != Tab.Me && !vm.hasPassword` 时挂 7dp 红点（**不带数字**） |
| 5 | 「知道了」（政策更新弹窗） | 单击 | `WellStore.setPrivacyAgreed(ctx, PRIVACY_VERSION)` + `agreed = true` | 只在政策版本没跟上时出现 |
| 6 | 「看全文」（政策更新弹窗） | 单击 | `reading = true` → 打开 `PrivacySheet` | 同上 |
| 7 | 「知道了」（本地记录读不出来） | 单击 | `vm.ackBrokenData()` | 只在 `vm.brokenDataBackup` 非空时出现 |
| 8 | 「知道了」（被顶下线） | 单击 | `vm.acknowledgeKick()` | 只在 `vm.kicked` 为真时出现 |

**合计 8 行。** 第 7、8 两处都是 `onDismissRequest` 和 `confirmButton` 调**同一个方法**——
这两个弹窗没有「取消」，点外面和点按钮效果一样。

#### 5.1.6 派生数据从哪来

| 屏上看到的 | 来源 | 说明 |
| --- | --- | --- |
| 「消息」tab 的红点数字 | `unreadOf(vm.data).total` | 聊天 + 通知 + 待处理申请三项之和，>99 写 `"99+"` |
| 「我的」tab 的小圆点 | `vm.hasPassword` | 没设密码就提醒；**只在用户不在「我的」页时显示**（`tab != Tab.Me`），已经在那一页就不用再提醒 |
| 选中色 | `BrandText`（不是 `Brand`） | 注释：琥珀主题下 `Brand` 写 12sp 字的对比度只有 2.15:1，看不出「选中」 |
| 未选中色 | `Faint` / `Muted` | 图标 `Faint`、文字 `Muted` |

#### 5.1.7 异常态

| 状态 | 界面表现 | 恢复方式 |
| --- | --- | --- |
| `vm.brokenDataBackup` 非空（本地数据读不出来） | 启动即弹「本地记录读不出来」，正文里带**留档文件路径**；当前界面是空白数据 | 点「知道了」。原始内容已在 `data.corrupt-<时间>` 里，没被覆盖 |
| `vm.kicked` 为真（另一台手机登录） | 弹「这个账号在另一台手机上登录了」，正文承诺「刚才没同步上去的打卡还在这台手机的账号里」 | 点「知道了」→ `vm.hasIdentity` 变假 → 落到 `WelcomeScreen` |
| `!vm.hasIdentity` | 整屏换成 `WelcomeScreen`，**不显示底部 tab** | 登录或生成身份码后自动回来 |
| 政策版本落后 | 弹摘要，`onDismissRequest = {}`（**点外面关不掉**） | 「知道了」或「看全文」；关全文即视为已同意（注释：「读完整份政策比只看这三行摘要的依据更足」） |

---


### 5.2 今日页 `TodayScreen`（1075 行）

#### 5.2.1 结构分块

| 块 | Composable | 内容 |
| --- | --- | --- |
| 根 | `TodayScreen()` | `Box` 里一个 `LazyColumn` + 右下角 `Fab` |
| 标题区 | `Header` | 「{问候语}，{昵称}」+ `prettyDate(today)`；右侧两个圆形入口 `PomoHeaderChip` / 随手记图标 |
| 积分胶囊 | `PointsPill` | 「今日 +4 · 累计 128」；`showPoints` 为假时**整颗不出现** |
| 概览卡 | `OverviewCard` | 紫渐变（135°，`Brand → #8B87F2 → #A5A2F6`）、白字、6dp 白进度条；文案三态：「还没有任务」/「今天全做完了」/「还差 N 个」 |
| 补卡横条 | `MakeupBanner` | 「最近两周有 N 条可以补 ⋯ 去补卡 ›」；`makeupCount == 0` 时不出现 |
| 三栏 | `LazyListScope.taskSection(...)` × 3 | 「每天要做的」`daily` / 「今日待办」`todo` / 「以后要做」`future`，栏标题右侧写「N 项」 |
| 一行 | `TaskRowCard` → `TaskRowView` | 色条 4×28 + 标题 + `metaFor()` 小字 + 可选「补」标签 / 连续天数 + 右侧 `CheckDot` |
| 勾选圆 | `CheckDot` | 视觉 26dp、热区 44dp；已完成填 `Ok` 绿并画对勾 |
| 空态 | `EmptyState` | `hasTask` 为假 → 「还没有任务」；为真 → 「今天没有安排」（5.2.4） |
| 悬浮按钮 | `Fab` | 56dp，`+`，右下角 |

**为什么逐行拆 item**：注释原文——「不能整栏包成一个 item——那样栏内换顺序就没有位移动画了。
这里把标题、每一行都拆成独立的 item，行上挂 `animateItem()`，勾选后 Compose 会按 key 把这一行从原位置平滑移到新位置（含淡入淡出）。」

#### 5.2.2 可点元素清单

| # | 控件（屏上写的字 / 图形） | 触发 | 调用的函数 | 条件 / 生效范围 |
| --- | --- | --- | --- | --- |
| 1 | 标题右侧番茄钟胶囊（`ClockGlyph` + 「25′」或「7′」） | 单击 | `pomoOpen = true` | 恒可点；计时中显示「还剩几分」 |
| 2 | 标题右侧随手记圆钮（铅笔图标） | 单击 | `notesOpen = true` | 恒可点 |
| 3 | 「最近两周有 N 条可以补 ⋯ 去补卡 ›」整条 | 单击 | `makeupOpen = true` | 仅 `makeupCount > 0` |
| 4 | 任务行**正文区**（色条 + 标题 + 小字） | 单击 | `editing = row.task; sheetOpen = true` | 每日 / 待办 / 以后三栏都生效 |
| 5 | 任务行右侧**勾选圆** | 单击 | 每日栏 `vm.toggleCheck(id, today)`；待办与以后栏 `vm.toggleTodo(id)` | 已完成再点 = 撤销 |
| 6 | 右下角 `+` | 单击 | `editing = null; sheetOpen = true` | 恒可点 |
| 7 | 空态里的「新建一个任务」按钮 | 单击 | `editing = null; sheetOpen = true` | 仅 `isEmpty` 且 `hasTask` 为假时出现的那一版 |

**合计 7 行。** 第 4、5 两个热区**故意分开**：注释写「点正文进编辑，点右侧圆圈才是打卡：两个热区分开，误触少」。

#### 5.2.3 派生数据从哪来

| 屏上看到的 | 来源 | 口径 |
| --- | --- | --- |
| 问候语 | `greeting(now)` | 纯函数，按 `now` 的小时数分档 |
| 今天是哪天 | `todayStr(now)` | 不是 `todayStr()`——页面自己持有一个每分钟刷新的 `now`，跨 00:00 时会自动翻页 |
| 三栏内容 | `dailyList` / `todoList` / `futureList` | 每日：`kind == DAILY && isScheduledToday(weekdays, today)`；待办：`vm.isTodoForToday(t, today)`；以后：`(dueDate ?: "") > today` |
| 每栏排序 | 先「未完成」后「已完成」 | 已完成按 `check?.at` 升序 —— 注释：「刚打完的排最末」 |
| 「以后要做」里提前做完的 | 也留在这一栏 | 注释：「不该算进今天的待办，也不该跳到上面那栏去」；跟随 `vm.todoDone(id)` |
| 一行右边的超时红字 | `overdue` | 每日：`c == null && isPastDeadline(deadlineOf(t, settle), now)`；待办：`(t.dueDate ?: today) < today` |
| 概览卡分子分母 | `todayDone / todayTotal` | `dailyList.size + todoList.size`（**不含「以后要做」**） |
| 「补」标签 | `row.check?.makeup == true` | 补来的卡在行上单独标 |
| 连续天数标签 | `vm.streakFor(id)`，`streak.current > 1` 才显示 | 为 1 时不显示，省一次读 |
| 积分胶囊 | `vm.pointsSummary(today)` | 今日与累计两个数 |
| 每分钟刷新 | `LaunchedEffect(Unit)` 里 `while (true) { delay(60_000); vm.settlePoints(); now = Date() }` | 注释：「这样『已过 23:00』和自动扣分不用用户手动下拉也能反映出来」 |

**自定义打卡周期任务**：`cycleRows = cycleVisibleAt(data.cycleHistory, data.cycle, active, now)` 追加进「每天要做的」栏，
与日常任务一起过 `orderTodayRows(rows = dailyRows + cycleRows, ...)`（未完成在前、已完成沉底、原位停顿规则相同）。
`TodayRow.cycle: CycleOccurrence?` 带这次排班（计划日 `date` / 截止时刻 / 循环第几天）；勾选调 `vm.toggleCycleCheck(id, occ.date)`（记计划日），普通任务仍是 `vm.toggleCheck(id, today)`。
小字由 `metaFor` 的周期分支写：未完成「截止 23:00 · 2 分」（跨天写 `12/23 23:00`）/「已过 12/23 23:00，还没做 · 2 分」；完成「08:05 打卡 · 得 2 分」。提前显示（今天看到明天的排班）就归明天。

#### 5.2.4 空态与异常态

| 状态 | 判据 | 界面表现 |
| --- | --- | --- |
| 一条任务都没有 | `isEmpty && !hasAnyTask` | 「还没有任务」+ 新建按钮 |
| 有任务但今天一条都没排上 | `isEmpty && hasAnyTask` | **另一套文案**（「今天没有安排」那版）。注释原文：「这种空不能喊『还没有任务』，否则人会以为任务丢了、再建一个重复的」 |
| 某栏为空 | `taskSection` 第一行 `if (rows.isEmpty()) return` | 整栏（含标题）不出现，不留空标题 |
| 积分关着 | `!vm.data.pointsEnabled` | 积分胶囊整颗不出现；行上的得分小字也不出现（`showPoints` 一路传下去） |
| 番茄钟计时中 | `vm.pomo.started` | 胶囊每**秒**刷新（`LaunchedEffect(vm.pomo.started)` 里 `delay(1000)`）；没在走就完全不空转 |
| 首次打开番茄钟且没给通知权限 | `SDK_INT >= 33 && !granted` | 在 `LaunchedEffect(pomoOpen)` 里弹系统权限框，**只问一次**（`askedNotify` 兜住） |

---


### 5.3 消息页 `PartnersScreen`（718 行）

#### 5.3.1 结构分块

| 块 | Composable | 内容 |
| --- | --- | --- |
| 根 | `PartnersScreen(onOpenChat)` | `Box` 里一个可滚动 `Column` |
| 标题区 | 内联 `Row` | 「消息」24sp；下一行是 `head` 摘要小字 + 右侧**连接状态一行字**；最右是「+」圆钮 |
| 邀请码卡 | `CodeCard` | 「我的邀请码」+ 24sp 等宽 8 位码 + 右侧「复制 / 已复制」 |
| 通知入口 | `NoticeRow` | 图标 + 「通知」+ 最近一条消息摘要 + 未读角标 + `›` |
| 未读三格 | `UnreadChips` | 「消息 N　通知 N　申请 N」+ 右侧「看通知 ›」；三样全 0 时整行不出现 |
| 等待段 | `SectionTitle("等对方同意")` + `OutgoingRow` × n | 只在 `data.outgoing` 非空时出现 |
| 空态 | `EmptyPartners` | 「还没有伙伴」+ 一段解释 + 「添加伙伴」按钮 |
| 伙伴列表 | `PartnerRowContent` × n | 头像（可点）+ 昵称 + 「连续 N 天」+ 积分 + 时间 + 状态字 + `ProgressBar` + 右列数字 |
| 页脚小字 | 内联 `Text` | 「你今天 3/5 项，还差 2 个」；`progress.total == 0` 时不出现 |
| 提示层 | `HintOverlay` | 底部深色轻提示，1.8 秒自消；**声明在所有面板之后**，注释：「提示要盖在面板上」 |

#### 5.3.2 可点元素清单

| # | 控件（屏上写的字 / 图形） | 触发 | 调用的函数 | 条件 / 生效范围 |
| --- | --- | --- | --- | --- |
| 1 | 右上「+」圆钮 | 单击 | `addOpen = true` | 仅 `partners.isNotEmpty()` 时出现（空列表时改用空态里的按钮） |
| 2 | 「已连接服务器 / 未连接服务器」那行字 | **长按** | `vm.syncNow()` + `hint = "正在重新连接…"` | 恒可长按；**单击不响应**（注释：避免看进度时误触） |
| 3 | 邀请码卡右侧「复制」/「已复制」 | 单击 | `copySensitive(ctx, code)`；`copied = true`；`hint = "邀请码已复制"` | 仅 `code.isNotBlank()`；`copied` 亮 2 秒后自动复位 |
| 4 | 「通知」整行 | 单击 | `noticeOpen = true`；`vm.markNoticesRead()` | 恒可点 |
| 5 | 未读三格右侧「看通知 ›」 | 单击 | `noticeOpen = true`；`vm.markNoticesRead()` | 仅 `unread.any` 为真时整行存在 |
| 6 | 伙伴行**头像** | 单击 | `avatarFor = p.id` → `PartnerAvatarSheet` | 恒可点 |
| 7 | 伙伴行**整行**（头像以外） | 单击 | `detailFor = p.id` → `PartnerDetailSheet` | 恒可点；右侧数字与进度条也归这一行 |
| 8 | 空态里的「添加伙伴」 | 单击 | `addOpen = true` | 仅 `partners.isEmpty()` |

**合计 8 行。**

#### 5.3.3 派生数据从哪来

| 屏上看到的 | 来源 | 口径 |
| --- | --- | --- |
| 伙伴排序 | `sortedPartners(data.partners)` | 在 `domain/Partners.kt` 里算，注释：「所有『谁排前面、算不算未读』都在 `domain/Partners.kt` 里算好，这里只负责画」 |
| 标题下摘要 `head` | 三态 | 没身份 → 「还没有身份，先在『我的』生成身份码」；没伙伴 → 「还没有伙伴」；否则「N 个人 · 今天 M 个已经做完 [· K 条未读]」 |
| 「已做完」的人数 | `partners.count { !tasksHidden && totalCount > 0 && doneCount >= totalCount }` | **三个条件都必要**：没开放任务的（`tasksHidden`）不算；今天没任务的（`totalCount == 0`）不算，否则「0/0」会被当成做完 |
| 连接状态字 | `vm.syncState` | `OK → 已连接`（`Ok` 绿）；`ERROR`/`OFF → 未连接`（`Danger` 红）；**`SYNCING` 不改字**——注释：「否则那行绿字每次同步红一下，比原来的横幅还晃眼」 |
| 通知角标 | `unread.notices + unread.requests` | 通知与申请合并成一个数，因为两者都在这一个面板里 |
| 伙伴行右列 | `partner.doneCount / partner.totalCount` | `tasksHidden` 时右列只写「—」 |
| 伙伴行积分 | `showPoints && !partner.pointsHidden` | `showPoints` 是自己的 `vm.data.pointsEnabled`，`pointsHidden` 是对方没共享。两个都真才显示，注释：「不写『0 分』这种假话」 |
| 伙伴行状态字 | `statusOf(partner)` | 返回 `PartnerTone`：`DONE`（绿）/`LATE`（红）/`HIDDEN`（浅灰）/其他（灰） |
| 「等对方同意」的标题 | `outgoing.nickname != UNKNOWN_PARTNER_NAME` | 服务器不在这一步下发昵称（见 6.5），所以标题在占位时改成「已发送申请」——注释：「否则一列条目全写着『对方』，看起来像数据坏了」 |

#### 5.3.4 空态与异常态

| 状态 | 判据 | 界面表现 |
| --- | --- | --- |
| 没有身份 | `!vm.hasIdentity` | 标题下写「还没有身份，先在『我的』生成身份码」；空态第三行文案改成「先去『我的』生成身份码，才能加伙伴」 |
| 没有伙伴、但已发出申请 | `partners.isEmpty() && outgoing.isNotEmpty()` | 空态第二行「等对方同意后，就会出现在这里」 |
| 没有伙伴、有身份 | `partners.isEmpty() && outgoing.isEmpty()` | 空态第二行「把邀请码告诉朋友，或者拿对方的身份码加一个」 |
| 邀请码为空 | `code.isBlank()` | 大字换成灰色的「还没有身份码」（15sp），**不显示「复制」** |
| 未连接 | `syncState == ERROR/OFF` | 右上角红字「未连接服务器」；****，若同时 `hasServer` 且 `syncMessage` 非空，那行下面再挂一行 12sp 红字写具体原因 |
| 对方没开放任务 | `partner.tasksHidden` | 状态行旁补一行「TA还没开放任务和积分」；进度条不画；右列「—」 |
| 自己关了积分 | `!vm.data.pointsEnabled` | 所有伙伴行都不显示积分（不只是自己那行） |

---


### 5.4 统计页 `StatsScreen`（896 行）

#### 5.4.0 今日排行开关放在哪里

顶部注释写得很客气：「『今日排行』用的是伙伴数据（实现在本文件后面的 rank 那段），没伙伴时显示『还没有伙伴』」。
代码里的写法说明了原因：

```kotlin
// 排名开关放在这里而不是排名卡里：关掉之后卡就没了，
// 开关跟着一起消失就再也打不开了
if (vm.data.partners.isNotEmpty()) { RankPill(on = rankOn) { vm.setRankShow(!rankOn) } }
```

这就是 5.0 那条约定的正面例子：**开关的存放位置必须独立于被开关控制的东西的可见性**。

#### 5.4.1 结构分块

| 块 | Composable | 内容 |
| --- | --- | --- |
| 标题行 | 内联 `Row` | 「统计」24sp + 右侧 `RankPill`（「今日排名 开 / 关」） |
| 摘要小字 | 内联 `Text` | 「今天 3/5 完成 · 累计打卡 42 次 [· 积分 128]」 |
| 三张数字卡 | `StatCard` × 3 | 今日完成 / 最长连续 / 今日排名；第三张 `if (rankOn)` |
| 趋势卡 | `TrendCard` | 标题「打卡趋势」+「7 天 / 30 天」两段 + 柱状图 + 点击开某天 |
| 日历卡 | `CalendarCard` | 月份标题 + 左右箭头 + 7 列 42 格 + 右下角五档色阶图例（「少 ▢▢▢▢▢ 多」） |
| 排行卡 | `RankingCard` | `if (rankOn)`；行含名次、昵称、完成数、（可选）积分 |
| 我的任务卡 | `MyTasksCard` | 可展开；每行用 `TaskLineRow(showRate = true)` |
| 积分卡 | `PointsCard` | `if (pointsOn)`；可展开；展开后用 `PointsList` |
| 底部留白 | `Spacer(120.dp)` | 给底部导航 |
| 两个面板 | `DaySheet` / `TaskSheet` | 点日历或柱子 → `DaySheet`；`DaySheet` 里点「给这天做一个规划」→ `TaskSheet`（5.9.5 / 5.9.1） |

#### 5.4.2 可点元素清单

| # | 控件（屏上写的字 / 图形） | 触发 | 调用的函数 | 条件 / 生效范围 |
| --- | --- | --- | --- | --- |
| 1 | 「今日排名 开 / 关」胶囊 | 单击 | `vm.setRankShow(!rankOn)` | 仅 `vm.data.partners.isNotEmpty()`（**没伙伴时连开关都不显示**） |
| 2 | 趋势卡「7 天」 | 单击 | `trendDays = TREND_DAYS_WEEK` | 恒可点 |
| 3 | 趋势卡「30 天」 | 单击 | `trendDays = TREND_DAYS_MONTH` | 恒可点 |
| 4 | 趋势卡**柱状图整块**（任意位置） | 单击 | `openDay = bars[idx].date` | `bars` 非空；按 x 坐标换算第几根 |
| 5 | 日历卡左箭头「‹」 | 单击 | `yearMonth = shiftMonth(y, m, -1)` | 恒可点，**不设上下限** |
| 6 | 日历卡右箭头「›」 | 单击 | `yearMonth = shiftMonth(y, m, +1)` | 同上 |
| 7 | 日历卡某一天格子 | 单击 | `openDay = date` | 空白格与 `date == null` 不响应 |
| 8 | 「我的每个任务」标题行 | 单击 | `tasksOpen = !tasksOpen` | 恒可点（含零条时） |
| 9 | 「积分」卡标题行 | 单击 | `pointsOpen = !pointsOpen` | 仅 `pointsOn` |

**合计 9 行。**

第 4 条为什么不逐列挂 `clickable`：注释原文——「30 天时每根柱子只有约 10dp 宽，单根可点会误点到隔壁那天。
改成整块按 x 坐标换算成第几根：柱子之间不留缝，点哪儿都算数」。

#### 5.4.3 派生数据从哪来

| 屏上看到的 | 来源 | 口径 |
| --- | --- | --- |
| 「今日完成」卡 | `vm.todayProgress()` | 没任务时数值写 `"—"`、提示写「还没有任务」，**不写 0%** |
| 「最长连续」卡 | `vm.bestStreak()` | 所有任务里的最大值，提示固定「所有任务里」 |
| 「今日排名」卡 | `vm.myRank()` → `Pair(第几, 共几人)` | 提示写「${total - 1} 个伙伴」；`rankOn` 为假时这张卡**整张不存在** |
| 柱状图 | `trendBars(vm.data.checkIns, today, trendDays)` | 纯函数；0 条的柱留 3dp 灰线（注释：「0 条也留一条细灰线：中断本身就是这张图要说的」） |
| 日历 42 格 | `monthGrid(yearMonth.first, yearMonth.second)` | 6 行 × 7 列，含前后补白 |
| 某天格子里的数字 | `vm.checkCountOn(date)` | 当天打卡条数，`heatLevel(count)` 分五档 |
| 某天格子的颜色 | `heatColor(level)` / `heatTextColor(level)` | 跟随主题色；未来日期一律 `0xFFF7F8FA` 浅灰 + 文字 `Faint` |
| 今天那一格 | `date == today` | 额外加 `border(1.5.dp, Brand)` + 粗体 |
| 格子底部小圆点 | `vm.hasPendingTodoOn(date)` | 4dp 圆点；**未来日期也画**——注释：「『提前安排了还没做』正是它要提示的情况」 |
| 月份总打卡数 | `cells.sumOf { vm.checkCountOn(it) }` | 只在标题里出现 |
| 「我的每个任务」行 | `taskLines(...)` → `TaskLineRow(showRate = true)` | 副标题「每天 · 近 30 天 40%」+ 第二行「共 12 次 · 最长 3 天」 |
| 积分明细 | `vm.pointEntriesAll()` / `vm.pointEntryCountAll()` | `pointsOn` 为假时**不调用**（`emptyList()` 与 `0`），省一次全量遍历 |
| 排行行 | `vm.ranking()` | `showPoints = pointsOn` 传下去，关了积分就不显示别人分数 |

#### 5.4.4 空态与异常态

| 状态 | 判据 | 界面表现 |
| --- | --- | --- |
| 今天没任务 | `progress.total <= 0` | 摘要写「今天还没有任务」；第一张卡数值 `"—"` |
| 趋势没数据 | `bars.isEmpty()` | 卡里写「今天还没有数据」并 `return@Column`，**不画空坐标系** |
| 没有伙伴 | `vm.data.partners.isEmpty()` | `RankPill` 不出现、排行卡不出现、三卡只剩两张 |
| 排行榜关着 | `!rankOn` | 排行卡与第三张卡都不出现；**开关仍在标题右边** |
| 积分关着 | `!pointsOn` | 积分卡整张不出现；摘要里不再拼「· 积分 128」；伙伴行也不显示分（传给 `PointsCard`/`RankingCard` 的 `showPoints`） |
| 跨月翻页 | 点箭头 | `yearMonthOf(today) ?: (2026 to 1)` 是初值——`remember(today)` 以今天为 key，跨 00:00 后日历自动跳回本月；`?: (2026 to 1)` 是解析失败时的兜底 |

---


### 5.5 我的页 `MeScreen`（1211 行）

#### 5.5.0 这一页刻意没有同步状态卡

这一节最好先看，否则会去找一张不存在的卡片。`MeScreen` 里有一段注释，原文：

> 同步状态卡已整块删除：连接状态只看伙伴（消息）页右上角那行字，
> 「配额超限」那条提醒挪进「通知」。这里不再有会自己出现 / 消失的卡片。

也就是说，**「我的」页现在没有任何会自动出现/消失的元素**。
那条红色同步卡原来的三个职责被拆到两处：

| 原职责 | 现在在哪 |
| --- | --- |
| 显示「连着没有 / 在同步 / 失败」 | 消息页标题下那行小字（5.3.3），状态变化时不改字 |
| 显示「有记录没传上去（配额超限）」 | 通知面板顶部第二条（`NoticeSheet` 里 `vm.quotaNotice.isNotBlank()` 那一块，5.9.8） |
| 手动「立即重连」 | 消息页那行字**长按** |

> 顺带一提：更新弹窗正文写的是「装之前建议先看一眼『消息』页顶部那行同步状态。」——
同步状态行确实在消息页顶部（5.3.3），文案与界面一致。

#### 5.5.1 结构分块

| 块 | Composable | 内容 |
| --- | --- | --- |
| 标题 | 内联 `Text` | 「我的」24sp + 副标题「身份、补卡、同步」 |
| 身份卡（有身份） | `IdentityCard` | 头像 + 昵称（旁带「改 ›」，点昵称开改昵称面板）+（手机号或「还没关联手机号」）+「换头像 ›」；身份码 26sp 等宽 +「复制」；「身份码密码」行；「手机号」行 |
| 身份空卡（没身份） | `IdentityEmptyCard` | 「还没有身份」+ 解释 +「生成我的身份码」按钮 +「我已经有身份码了」文字按钮 |
| 补卡行 | 内联 `CardBox` + `Row` | 「补」方章 +「补卡」+ 右侧「N 条 ›」或「暂时没有」 |
| 数据卡 | `CardBox` + `DataRow` × 5 | 当前任务 / 本地任务 / 打卡记录 / 积分 / 已绑定伙伴 |
| 共享 / 提醒卡 | `CardBox` + `Switch` × 2 | 上半块（仅 `hasIdentity`）「让伙伴看我的任务和积分」+ 小字说明；细线下方「任务快结束前提醒」开关 +（打开时）档位胶囊 5/10/15/30/60 + 「自定义」输入框 1–720 + 绿字生效 / 红字校验 + 键盘避让（6.4.2） |
| 外观卡 | `CardBox` + 两行 | 头像行、主题色行（左边是当前色的方块） |
| 设置卡 | `CardBox` + 多行 | 问题反馈（**仅 `vm.feedbackPage` 非空时出现**，右侧「去网站 ›」）/ 检查更新（整行可点查一次 + 右侧状态字 + 开关）/ 服务政策 / 版本（长按）/ 清空所有数据 |
| 账号卡 | `CardBox` + `Row` | 「账号」+ 当前昵称 +「切换 ›」 |
| 页脚 | —— | 我的页最底下没有 `Well $APP_VERSION` 页脚；版本号看设置卡「版本」行，登录页页脚仍在 |

#### 5.5.2 可点元素清单

| # | 控件（屏上写的字 / 图形） | 触发 | 调用的函数 | 条件 / 生效范围 |
| --- | --- | --- | --- | --- |
| 1 | 身份卡头像行「换头像 ›」 | 单击 | `avatarOpen = true` | 仅 `hasIdentity` |
| 2 | 身份码右侧「复制」/「已复制 ✓」 | 单击 | `copySensitive(ctx, code)`；`copied = true` | 仅 `hasIdentity`；`copied` 亮 2 秒 |
| 3 | 「身份码密码」行 | 单击 | `passwordOpen = true` | 仅 `hasIdentity`；右侧写「已设置 ›」或红字「还没设 · 换手机恢复不了」 |
| 4 | 「手机号」行 | 单击 | `phoneOpen = true` | 仅 `hasIdentity` |
| 5 | 「生成我的身份码」 | 单击 | `bindOpen = true` | 仅 `!hasIdentity` |
| 6 | 「我已经有身份码了」 | 单击 | `loginOpen = true` | 仅 `!hasIdentity` |
| 7 | 「补卡」整行 | 单击 | `makeupOpen = true` | 恒可点（没有可补的也能打开，面板里是空态） |
| 8 | 数据「本地任务」 | 单击 | `dataPanel = DataPanel.TASKS` | 恒可点 |
| 9 | 数据「打卡记录」 | 单击 | `dataPanel = DataPanel.CHECKS` | 恒可点 |
| 10 | 数据「积分」 | 单击 | `dataPanel = DataPanel.POINTS` | 恒可点；右侧值在积分关着时写「已关闭」 |
| 11 | 数据「已绑定伙伴」 | 单击 | `dataPanel = DataPanel.PARTNERS` | 恒可点 |
| 12 | 「让伙伴看我的任务和积分」开关 | 拨动 | `vm.setShareGlobal(it)` | 仅 `hasIdentity` |
| 12a | 「任务快结束前提醒」开关 | 拨动 | 开：Android 13+ 先 `notifyPermLauncher` 要通知权限，允许才 `setTaskRemindOn(true)` + `TaskReminder.sync`；关：写 false + `sync` | 恒可点（没登录身份也有）；设备级 |
| 12b | 档位胶囊（5 / 10 / 15 / 30 / 60 分） | 单击 | `clampReminderMinutes` → `setTaskRemindMinutes` + `TaskReminder.sync` + 飘「提前 N 分钟提醒」 | 仅 `remindOn` 时显示 |
| 12c | 「自定义」输入框 + 键盘「完成」 | 输入 / 失焦 | 只留数字最多 4 位；合法（1–720）立刻写盘 + `sync` + 绿字「已生效：提前 N 分钟提醒」；失焦合法飘「提前 N 分钟提醒」；非法红字且沿用上次值 | 仅 `remindOn` 时显示；聚焦时 `bringIntoView` 把整块滚到键盘上方 |
| 13 | 「头像」行 | 单击 | `avatarOpen = true` | 恒可点 |
| 14 | 「主题色」行 | 单击 | `themeOpen = true` | 恒可点；副标题写「现在是 #736EEC，只影响这台手机」 |
| 15 | 「问题反馈」 | 单击 | `UpdateCenter.openFeedback(ctx, vm.feedbackPage)`；返回 false 时 `fbErr = "这个反馈页打不开，检查一下地址和网络。"` | **仅 `vm.feedbackPage` 非空时显示**；**不经过自己的服务器** |
| 16 | 「检查更新」整行 | 单击 | `UpdateCenter.check(ctx, vm.updateBase)` | 恒可点；右侧字随 `UpdateCenter.ui` 状态变（有新版 / 已是最新 / 查一下 ›） |
| 17 | 「检查更新」行右侧开关 | 拨动 | `autoUp = it` + `WellStore.setAutoUpdate(ctx, it)` | 只切自动检查，不触发查询 |
| 19 | 「服务政策」 | 单击 | `policyOpen = true` | 恒可点 |
| 20 | 「版本」行 | **长按** | `serverOpen = true` | 恒可长按。注释：「服务器地址不再摆在界面上：普通用户没有服务器可改，看见只会困惑」 |
| 21 | 「清空所有数据」 | 单击 | `clearAsk = true` | 恒可点；红字 + 右侧「本机和服务器一起 ›」 |
| 22 | 「账号」行（右侧「切换 ›」） | 单击 | `accountOpen = true` | 仅 `hasIdentity` |

| 23 | 数据「当前任务」（数据卡第一行，副标题「N 条」） | 单击 | `dataPanel = DataPanel.CURRENT_TASKS` | 恒可点；面板里点一条任务再打开 `TaskSheet` 编辑 |

**合计 25 项。** 这是全 App 可点元素最多的一个页面。

#### 5.5.3 派生数据从哪来

| 屏上看到的 | 来源 | 口径 |
| --- | --- | --- |
| 「当前任务 N 条」 | `currentTasks(vm.data.tasks, vm.data.checkIns, today, settle, vm.data.cycleHistory, vm.data.cycle).size` | 进行中 / 计划中的任务（不含已结束、不含已完成待办；3.6.5） |
| 「本地任务 N 个」 | `vm.taskLines().size` | 与统计页「我的每个任务」同一份数据，**含已归档** |
| 「打卡记录 N 条」 | `vm.data.checkIns.size` | |
| 「积分 N 分 / 已关闭」 | `vm.pointsSummary(today).total` | `pointsEnabled` 为假时写「已关闭」，**不写 0 分** |
| 「已绑定伙伴 N 人」 | `vm.data.partners.size` | |
| 补卡副标题三态 | `!pointsEnabled → "…补一张不算分"`；`makeupScore → "…算 1 分"`；否则「不算分」 | 注意第一档优先：积分整体关着时，`makeupScore` 是什么都不影响文案 |
| 补卡右侧 | `makeupCount > 0 ? "$makeupCount 条 ›" : "暂时没有"` | `makeupCount = vm.makeupItems(today).size` |
| 手机号显示 | `maskPhone(phone)` → `138****8000` | 界面上不摆完整手机号 |
| 主题色副标题 | `normalizeHex(profile.themeColor) ?: DEFAULT_THEME` | `DEFAULT_THEME` 来自 `domain/` |
| 账号行右侧 | `vm.currentSlot?.nickname ?: "当前账号"` | |
| 任务提醒开关 / 提前分钟 | `WellStore.taskRemindOn(ctx)` / `taskRemindMinutes(ctx)`（缺省 15，夹 1–720） | 设备级偏好，初值只读一次；改时立刻写盘并 `TaskReminder.sync(ctx)` |
| 通知权限状态 | Android 13+ 查 `POST_NOTIFICATIONS` | 关着但开关开着时标题下红字提示；老系统恒视为有权限 |

**「当前任务」点一条去编辑**：`CurrentTasksSheet` 的 `onEdit` 把 `editTask` 置成那条任务，`MeScreen` 随后再挂一个 `TaskSheet(initial = editTask)`（保存 `vm.updateTask(..., cycle = draft.cycle)`、删除 `vm.deleteTask(id)`，成功后 `editTask = null` 并飘「已保存」/「已删除」）。
列表 `currentTaskItems` 与「N 条」同一帧刷新；面板本身不提供修改入口、也没有「本机 / 服务器」对照条（只在「我的」本机看）。

#### 5.5.4 空态与异常态

| 状态 | 判据 | 界面表现 |
| --- | --- | --- |
| 没有身份 | `!vm.hasIdentity` | 上半换 `IdentityEmptyCard`；共享卡上半块「让伙伴看」与「账号」卡**不出现**（两处 `if (vm.hasIdentity)`）；共享卡下半块「任务快结束前提醒」照常显示（本机功能） |
| 没设密码 | `!vm.hasPassword` | 「身份码密码」行右侧红字「还没设 · 换手机恢复不了」；底部 tab 上还有一个不带数字的红点（5.1.6） |
| 没绑手机号 | `phone.isBlank()` | 身份卡副标题「还没关联手机号，靠身份码进入」；手机号行「未绑定 ›」 |
| 清空中 | `clearing == true` | 对话框**关不掉**：`onDismissRequest = { if (!clearing) ... }`、confirm 与 dismiss 按钮都 `enabled = !clearing`，正文换成「正在等服务器确认…」。注释：「关掉就看不到结果，界面还会以为你放弃了」 |
| 清空失败 | `clearError` 非空 | 仍在对话框里，红字给出原因；**本机数据没动**——注释：「服务器没清成就不动本机：两边必须一致，否则下次登录又全回来了」 |
| 切账号失败 | `switchErr` 非空 | 弹「这个账号在本机进不去」+ 原因。注释：「说清是『本机这份数据坏了』，并给出下一步（别只弹回登录页让人猜）」 |
| 反馈页打不开 | `fbErr` 非空 | 弹「这个反馈页打不开；检查一下地址和网络」 |
| 没配置更新站点 | `UpdateCenter.ui.error` 非空 | 点「检查更新」时弹「没查到」+「还没配置更新站点：长按『我的 → 版本』打开服务器面板…」 |

---


### 5.6 登录页 `WelcomeScreen`（565 行）

#### 5.6.1 结构分块

| 块 | Composable | 内容 |
| --- | --- | --- |
| 根 | `WelcomeScreen(vm)` | `Box(background(Bg))` + 可滚动 `Column(imePadding())` |
| 品牌区 | 内联 | 「Well」32sp + 「把答应自己的事，一条条做掉。」 |
| 账号列表 | `AccountList` | 这台手机上用过的账号：头像 + 昵称 +（身份码 或 红字「在别的手机登录过，要重新登录」）+ 右侧「进入 › / 去登录 ›」 |
| 三态分支 | `when (mode)` | `CHOOSE`（两个大按钮）/ `REGISTER`（`RegisterForm`）/ `LOGIN`（`LoginForm`） |
| 同意提示 | 内联 `Row` | 未同意时红字「使用前需要先同意《服务政策》。」，**可点**
| 孤儿提示 | 内联 `Box` | 本机有没归属的旧记录时说明「生成身份码会把它们归到新账号；登录已有账号会把它们清掉」 |
| 页脚 | `Text` | `Well $APP_VERSION`，**长按**开服务器地址 |
| 三个弹窗 | `AlertDialog` × 2 + `PrivacySheet` | 服务器地址 / 隐私同意 / 政策全文 |

`AccountList` 的三种结尾字不是装饰：

| `slot.needLogin` | 显示 | 点下去 |
| --- | --- | --- |
| 假 | 等宽身份码 + 「进入 ›」（Brand 紫） | `vm.switchAccount(id)`，**不联网** |
| 真 | 红字「在别的手机登录过，要重新登录」+「去登录 ›」（红） | `prefill = slot.code; mode = LOGIN` |

#### 5.6.2 可点元素清单

| # | 控件（屏上写的字） | 触发 | 调用的函数 | 条件 / 生效范围 |
| --- | --- | --- | --- | --- |
| 1 | 账号列表某行（`needLogin == false`） | 单击 | `vm.switchAccount(id)` | 已同意；否则改弹同意框 |
| 2 | 账号列表某行（`needLogin == true`） | 单击 | `prefill = slot.code; mode = Way.LOGIN` | 已同意；否则改弹同意框 |
| 3 | 「生成身份码（第一次用）」 | 单击 | `mode = Way.REGISTER` | `!vm.busy && agreed`；未同意时按钮灰 |
| 4 | 「我已经有身份码了」 | 单击 | `mode = Way.LOGIN` | 仅 `agreed` |
| 5 | 「使用前需要先同意《服务政策》。」红字 | 单击 | `consentOpen = true` | 仅 `!agreed` |
| 6 | 页脚「Well $APP_VERSION」（即 Well-1.0） | **长按** | `serverOpen = true` | 恒可长按 |
| 7 | 注册表单「生成身份码」 | 单击 | `vm.createIdentity(nickname, phone, password)` | `!vm.busy && password.length >= 6 && password == confirm` |
| 8 | 注册表单「返回」 | 单击 | `mode = Way.CHOOSE` | 恒可点 |
| 9 | 登录表单「身份码」段 | 单击 | `byPhone = false; account = ""` | 恒可点 |
| 10 | 登录表单「手机号」段 | 单击 | `byPhone = true; account = ""` | 恒可点 |
| 11 | 登录表单「登录」 | 单击 | `vm.loginWithCode / loginWithPhone`（先判 `orphan`） | `!vm.busy && ready && password.length >= 6` |
| 12 | 登录表单「返回」 | 单击 | `mode = Way.CHOOSE; prefill = ""` | 恒可点 |
| 13 | 同意框「同意并继续」 | 单击 | `WellStore.setPrivacyAgreed(ctx, PRIVACY_VERSION)` + `agreed = true` | 恒可点 |
| 14 | 同意框「先不用」 | 单击 | `consentOpen = false` | 恒可点（**不记成拒绝**，下次启动还会问） |
| 15 | 同意框「查看政策全文」 | 单击 | `policyOpen = true` | 恒可点 |
| 16 | 服务器地址框「保存」 | 单击 | `vm.setServerUrl(value)`，成功才 `serverOpen = false` | 恒可点；失败时**框不关**，什么都不提示（5.6.4） |
| 17 | 服务器地址框「取消」 | 单击 | `serverOpen = false` | 恒可点 |
| 18 | 孤儿记录框「清掉并登录」 | 单击 | `go()`（真正登录） | 仅「本机有没归属记录 + 点过登录」时出现 |
| 19 | 孤儿记录框「先留着」 | 单击 | `askClear = false` | 同上 |

**合计 19 行。**

#### 5.6.3 派生数据从哪来

| 屏上看到的 | 来源 | 口径 |
| --- | --- | --- |
| 账号列表 | `accountsSorted(vm.accounts)`，用 `remember(vm.accounts)` 缓存 | `vm.accounts` 是 `AppData.accountSlots`，每台手机自己的列表 |
| 同意状态初值 | `WellStore.privacyAgreed(ctx)` | 记在**账号数据之外**的 prefs，注释：「换账号、清数据都不会让它重新弹」 |
| 同意框标题 | `WellStore.privacyVersion(ctx) > 0` | 大于 0 = 答应过旧版 → 标题写「服务政策有更新」；等于 0 = 第一次 → 写「服务政策」 |
| 孤儿记录 | `vm.orphan` | `OrphanInfo(tasks, checkIns)`；`hasAny` 为真才在登录时先问一句 |
| 键盘避让 | `WindowInsets.ime.getBottom(density) > 0` + `scroll.maxValue` | 见 5.6.4 |

#### 5.6.4 三处容易看漏的细节

**① 键盘弹起自动滚到底**

```kotlin
LaunchedEffect(keyboardOpen, mode, scroll.maxValue) {
    if (keyboardOpen && mode != Way.CHOOSE) scroll.animateScrollTo(scroll.maxValue)
}
```

依赖里为什么必须有 `scroll.maxValue`：注释原文——「输入法弹出时内容高度会变，只盯 `keyboardOpen` 会漏掉『键盘已经开着、
但可滚动范围刚变大』的情况，那样按钮还是停在键盘后面」。这是全工程唯一一处把 `maxValue` 写进 `LaunchedEffect` key 的地方，
值得单独记一笔（第 8 章第 9 条）。

**② 服务器地址框里的 `SheetField` 留空**

同意框和地址框都在 `WelcomeScreen` 里手写 `AlertDialog`，但输入框直接复用了 `AccountSheets.kt` 里的 `SheetField`。
地址框的 `placeholder = ""`，注释写「输入框里也不预填默认地址：没配过就应该是空的」。
**留空还有一层含义**：留空保存 = 切回单机模式，不是「清了个没用的字段」。

**③ 「保存」失败时什么也不说**

```kotlin
TextButton(onClick = { if (vm.setServerUrl(value)) serverOpen = false }) { Text("保存", color = Brand) }
```

`setServerUrl` 返回 Boolean，失败就只是**框不关**——没有红字、没有提示。
对比 `ServerSheet`（5.9.5 第 16 号面板）同一个动作失败时会写红字（`serverUrlErrorText(url)`，
「格式不对」与「填了手机自己的地址」分成两句）。
两处行为不一致，是本文发现的第 2 处不一致（第 8 章 8.1 第 2 条）。

---


### 5.7 聊天室 `ChatScreen`（325 行）

#### 5.7.1 结构分块

| 块 | Composable | 内容 |
| --- | --- | --- |
| 根 | `ChatScreen(partner, draft, onDraft, onBack)` | 全屏 `Box`，`windowInsetsPadding(WindowInsets.safeDrawing)` + `imePadding()` |
| 顶栏 | 内联 `Row` | 返回箭头 + 头像 + 昵称 + 「连续 N 天」（`tasksHidden` 时不显示） |
| 消息列表 | `LazyColumn` + `items(lines, key = { it.id })` + `Bubble` | 空时一行「还没聊过。说句话试试，比如约个时间一起打卡。」 |
| 气泡 | `Bubble` | 自己的靠右、`Brand` 底白字、右侧一个「我」圆章；对方的靠左、`Card` 白底、左侧头像；圆角只在自己的那一侧收窄（4dp） |
| 输入区 | `Row` + `OutlinedTextField` + 「发送」 | 输入框最多 4 行；发送钮在文字为空或发送中时变成 `Brand.copy(alpha = 0.35f)` 且不响应 |
| 提示层 | `HintOverlay` | 发送失败时把原因显示在底部 |

#### 5.7.2 可点元素清单

| # | 控件（屏上写的字 / 图形） | 触发 | 调用的函数 | 条件 / 生效范围 |
| --- | --- | --- | --- | --- |
| 1 | 左上返回箭头 | 单击 | `onBack()` → `chatWith = null` | 恒可点；返回键同样效果（5.1.2 第 ①级） |
| 2 | 输入框 | 输入 | `onDraft(it.takeCodePoints(200))` | 按**码点**截 200，不是 UTF-16 |
| 3 | 「发送」 | 单击 | `send()` → `vm.sendChat(partner.id, body)` | 仅 `text.isNotBlank() && !sending` |
| 4 | 软键盘的「发送」键 | IME action | `send()` | `KeyboardOptions(imeAction = ImeAction.Send)` |

**合计 4 行。**

#### 5.7.3 派生数据从哪来

| 屏上看到的 | 来源 | 口径 |
| --- | --- | --- |
| 消息列表 | `chatWith(vm.data, partner.id)` | 纯函数，按时间正序 |
| 「连续 N 天」 | `partner.streak` | `partner.tasksHidden` 为真时不显示（对方没开放，这个数也不该给） |
| 每条下面的时间 | `chatTimeText(m.at, today)` | 今天写「14:32」，不是今天写「12/02 14:32」 |
| 进了聊天室红点就没了 | `LaunchedEffect(partner.id, lines.size) { vm.markChatRead(partner.id) }` | key 里有 `lines.size` —— 注释：「只按 `partner.id` 触发的话，后面同步下来的消息一直是未读，退出去红点又亮起来」 |
| 新消息自动滚到底 | `LaunchedEffect(lines.size) { listState.animateScrollToItem(lines.lastIndex) }` | |

#### 5.7.4 草稿为什么在 `WellApp` 手里

`ChatScreen` 收到的是 `draft: String` 和 `onDraft: (String) -> Unit`，自己不持有状态。注释原文：

> 草稿由外面持有并落盘（见 `WellApp` / `UiState`）：进程被系统回收再回来，没发出去的字还在。
> 只放在这里用 `rememberSaveable` 实测不恢复，页面回来时是空的。

`WellApp.openChat` 里还有一条规则：**换人就清草稿，回到同一个人还在**。

```kotlin
fun openChat(id: String) { if (id != chatWith) draft = ""; chatWith = id }
```

注释：「避免把 A 没发出去的话当成跟 B 说的」。

#### 5.7.5 异常态

| 状态 | 界面表现 |
| --- | --- |
| 发送中 | `sending = true`，发送钮变灰不响应，但**输入框里的字还在**（先上屏、成功才清空） |
| 发送失败 | `hint = err` → `HintOverlay` 显示原因（`vm.sendChat` 返回的错误串）；输入框内容**保留**，可以直接重发。类注释：「发出去先上屏，失败就撤掉并说原因，不留『已发出』的假象」 |
| 消息为空 | 一行居中的灰字「还没聊过。说句话试试，比如约个时间一起打卡。」 |
| 对方刚解除伙伴关系 | 不会停在这里：下一轮同步把 `data.partners` 里那个人去掉 → `chatPartner` 变 null → `WellApp` 的 `if (chatPartner != null)` 不成立，自动回主界面 |

---


### 5.8 面板外壳 `AppSheet`

`ui/sheet/AppSheet.kt`（114 行）。这一个函数被 **20 处**调用（`TaskSheet` 不用它，见 5.8.3）。

#### 5.8.1 它做什么

```kotlin
fun AppSheet(
    onDismiss: () -> Unit,
    maxHeightFraction: Float = 0.85f,
    dismissEnabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
)
```

| 部分 | 实现 | 说明 |
| --- | --- | --- |
| 最大高度 | `LocalConfiguration.current.screenHeightDp.dp * maxHeightFraction`，然后 `heightIn(max = ...)` | 默认 85%；20 处里只有两处单独指定：`AddPartnerSheet` 用 `0.8f`、`PrivacySheet` 用 `0.92f` |
| 遮罩 | `Box(fillMaxSize).background(Color.Black.copy(alpha = 0.32f))` + `clickable(indication = null)` | 纯变暗、**没有水波纹**；点一下收起 |
| 进场 | `AnimatedVisibility(visible = true, enter = slideInVertically(tween(220)))` | **只有进场，没有退场**，原因见 5.8.2 |
| 底板 | `Surface(shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp), shadowElevation = 16.dp)` | 只有上面两个角是圆的 |
| 装饰条 | 顶部居中 36×4dp、`SheetGray`、全圆角 | **纯装饰，不接手势**（`TaskSheet` 里有一模一样的注释） |
| 键盘 | `Surface` 上的 `sheetImePadding()` | 放在 `Surface` 上而不是外层：整块面板被顶起来，底部按钮始终露在键盘上方；`sheetImePadding()` 会扣掉 Scaffold 底栏已让出的高度（`LocalSheetBottomInset`），不再多抬出 80dp 灰带。**「我的」页列表（`MeScreen`）也复用同一个 `sheetImePadding()`**：列表同样在 Scaffold 内容区里，用完整 `imePadding()` 会多抬一个底栏高度、输入框与键盘之间空出约 70–80dp |
| 返回键 | `BackHandler(enabled = dismissEnabled) { onDismiss() }` | 见 5.8.2 |

#### 5.8.2 两个刻意的取舍

**① 为什么不用 `ModalBottomSheet`**

`TaskSheet` 的类注释记得最完整：

> **不用 `ModalBottomSheet`**：它是独立的系统对话框窗口，在 Android 10 真机上键盘弹出会改窗口尺寸/焦点，
> 导致这个对话框窗口被系统收起、并且触摸坐标与绘制错位（点保存没反应）。
> 所以这里改成画在应用里的普通层：遮罩 + 从底部滑入的 `Surface`，触摸和键盘都和主界面处在同一个窗口里，不存在坐标错位。

一句话概括：**问题不在 API 好不好用，而在于它开的是另一个系统窗口**。同一个进程不等于同一个窗口，键盘一弹就露馅。

**② 为什么只有 enter 没有 exit**

注释原文：

> 只有进场：这个面板关掉时整棵子树会被移出组合，`AnimatedVisibility` 的 exit 永远来不及播。
> 别只看 exit 参数（还写着 `visible = true`），实际不会生效。

`visible = true` 是常量，面板一关外层 `if (open)` 就不成立、整棵子树直接消失，动画没有任何机会播完。
所以现在把 `exit` 参数**删掉**，代码与行为一致——这比留着一段永远不执行的动画代码更诚实。

**③ `dismissEnabled = false` 用在哪**

参数注释：

> 做「删了就不该回来」的操作时传 false：面板一关，里面的 `rememberCoroutineScope` 就被取消，
> 请求可能停在「服务器做完了、本机还没处理」的缝里。

全工程只有两处传 `false`：`DeleteAccountSheet`（`dismissEnabled = !vm.busy`）、`AddPartnerSheet`（未传，但它自己有 `sending` 关门）。
**这条约束的实质是：协程作用域的生命周期跟着组合走。** 面板消失 → 组合销毁 → scope 取消 → 进行到一半的网络请求被抛掉，
而服务器那边可能已经做完了。

#### 5.8.3 可点元素清单

| # | 控件 | 触发 | 调用的函数 | 条件 / 生效范围 |
| --- | --- | --- | --- | --- |
| 1 | 半透明遮罩（点面板外面） | 单击 | `onDismiss()` | 仅 `dismissEnabled`；`indication = null`，没有涟漪 |
| 2 | 系统返回键 | 返回 | `onDismiss()` | 仅 `dismissEnabled`（`BackHandler(enabled = ...)`） |

**合计 2 行。**

#### 5.8.4 哪些面板不用它

只有 `TaskSheet`（`ui/sheet/TaskSheet.kt`）。它自己写了一遍 `Box` + 遮罩 + `AnimatedVisibility` + `Surface`，
代码结构和 `AppSheet` 几乎一样，差别在两处：

| 差别 | `AppSheet` | `TaskSheet` |
| --- | --- | --- |
| 最大高度 | `heightIn(max = maxHeight)`，由参数算 | 同样 `heightIn(max = screenHeightDp.dp * 0.85f)`，算在函数体第一行 |
| 参数数量 | 3 个 | 7 个（`initial` / `defaultSettle` / `onSave` / `onDelete` / `defaultKind` / `defaultDueDate` 等） |
| 为什么不复用 | —— | 官方注释只写了「不用 `ModalBottomSheet`」的理由，**没有写为什么不套 `AppSheet`**。本文推断是时间顺序（`AppSheet` 是后来抽出来的，`TaskSheet` 早于它），**未确认** |

---


### 5.9 面板逐个

#### 5.9.0 清单与计数口径

`ui/sheet/` 下共 **14 个文件**：

```
AccountSheets.kt  AppSheet.kt      DataSheets.kt    DaySheet.kt
GlassSheet.kt     LookSheets.kt    MakeupSheet.kt   NotesSheet.kt
PartnerSheets.kt  PomodoroSheet.kt PrivacySheet.kt  TaskSheet.kt
TimeWheel.kt      UpdatePanel.kt
```

其中 `AppSheet.kt` 是外壳（5.8 已讲）；`TimeWheel.kt` 是两个滚轮对话框（`TimeWheelDialog` 时间、`CycleWheelDialog` 循环天数 / 今天第几天）；
`UpdatePanel.kt` 里是**对话框**不是面板（`AlertDialog` 五种形态，5.9.12）。
其余 11 个面板文件里共 **28 个面板**（`AccountSheets` 8、`DataSheets` 6（`CurrentTasksSheet`）、`PartnerSheets` 4、`LookSheets` 3（`AvatarSheet` / `NicknameSheet` / `ThemeSheet`）、`DaySheet` / `GlassSheet` / `MakeupSheet` / `NotesSheet` / `PomodoroSheet` / `PrivacySheet` / `TaskSheet` 各 1）。全表如下：

| # | 面板 | 文件 | 入口（哪个页面哪一处） | 外壳 |
| --- | --- | --- | --- | --- |
| 1 | `TaskSheet` | `TaskSheet.kt` | 今日页 `+` / 任意任务行正文 / `DaySheet` 里「给这天做一个规划」 | 自绘（5.8.4） |
| 2 | `MakeupSheet` | `MakeupSheet.kt` | 今日页「最近两周有 N 条可以补」横条 / 我的页「补卡」行 | `AppSheet` 0.85 |
| 3 | `NotesSheet` | `NotesSheet.kt` | 今日页标题右侧铅笔圆钮 | `AppSheet` 0.85 |
| 4 | `PomodoroSheet` | `PomodoroSheet.kt` | 今日页标题右侧番茄钟胶囊 | `AppSheet` 0.85 |
| 5 | `DaySheet` | `DaySheet.kt` | 统计页日历格 / 趋势柱 | `AppSheet` 0.85 |
| 6 | `CurrentTasksSheet` | `DataSheets.kt` | 我的页 数据·当前任务 | `DataSheetFrame` |
| 6A | `LocalTasksSheet` | `DataSheets.kt` | 我的页 数据·本地任务 | `DataSheetFrame` |
| 7 | `CheckLogSheet` | `DataSheets.kt` | 我的页 数据·打卡记录 | `DataSheetFrame` |
| 8 | `PointsSheet` | `DataSheets.kt` | 我的页 数据·积分 | `DataSheetFrame` |
| 9 | `PointsRuleSheet` | `DataSheets.kt` | `PointsSheet` 里拨开开关 / 点「怎么算」 | `DataSheetFrame` |
| 10 | `PartnersSheet` | `DataSheets.kt` | 我的页 数据·已绑定伙伴 | `DataSheetFrame` |
| 11 | `LoginSheet` | `AccountSheets.kt` | 我的页 身份空卡「我已经有身份码了」 | `AppSheet` 0.85 |
| 12 | `BindSheet` | `AccountSheets.kt` | 我的页 身份空卡「生成我的身份码」 | `AppSheet` 0.85 |
| 13 | `CodeSheet` | `AccountSheets.kt` | `BindSheet` 成功后自动接力 | `AppSheet` 0.85 |
| 14 | `PasswordSheet` | `AccountSheets.kt` | 我的页「身份码密码」行 / `DeleteAccountSheet` 的「先去设密码」 | `AppSheet` 0.85 |
| 15 | `PhoneSheet` | `AccountSheets.kt` | 我的页「手机号」行 | `AppSheet` 0.85 |
| 16 | `ServerSheet` | `AccountSheets.kt` | 我的页「版本」行**长按** | `AppSheet` 0.85（三个输入框 + 三个按钮，见 5.9.8.6） |
| 17 | `AccountSheet` | `AccountSheets.kt` | 我的页「账号」行 | `AppSheet` 0.85 |
| 18 | `DeleteAccountSheet` | `AccountSheets.kt` | `AccountSheet` 底部「注销这个账号（不可恢复）」 | `AppSheet`，`dismissEnabled = !vm.busy` |
| 19 | `AddPartnerSheet` | `PartnerSheets.kt` | 消息页右上「+」/ 空态「添加伙伴」 | `AppSheet` **0.8** |
| 20 | `PartnerAvatarSheet` | `PartnerSheets.kt` | 消息页 伙伴行**头像** | `AppSheet` 0.85 |
| 21 | `PartnerDetailSheet` | `PartnerSheets.kt` | 消息页 伙伴行**整行** | `AppSheet` 0.85 |
| 22 | `NoticeSheet` | `PartnerSheets.kt` | 消息页「通知」行 / 未读三格「看通知 ›」 | `AppSheet` 0.85 |
| 23 | `AvatarSheet` | `LookSheets.kt` | 我的页 身份卡头像行 / 「头像」行 | `AppSheet` 0.85 |

| 24 | `ThemeSheet` | `LookSheets.kt` | 我的页「主题色」行 | `AppSheet` 0.85 |
| 25 | `PrivacySheet` | `PrivacySheet.kt` | 我的页「服务政策」/ 登录页「查看政策全文」/ 政策更新弹窗「看全文」 | `AppSheet` **0.92** |

**另有 20 处 `AlertDialog`**（不是面板，但都在 `ui/` 里；`grep -rc "AlertDialog("` 合计 20，分布在 9 个文件）：

| 文件 | 处数 | 分别是什么 |
| --- | --- | --- |
| `WellApp.kt` | 423 | `PolicyUpdateDialog` / `BrokenDataDialog` / `KickedDialog` |
| `UpdatePanel.kt` | 533 | 没允许安装 / 正在查 / 有新版本（含下载中·已交安装器）/ 没查到 / 已是最新 |
| `MeScreen.kt` | 1213 | 反馈页打不开 / 这个账号在本机进不去 / 清空所有数据 |
| `WelcomeScreen.kt` | 565 | 服务器地址 / 隐私同意 / 本机还有没归属的记录 |
| `TaskSheet.kt` | 784 | 删除任务确认 / 时间与日期选择器（`DatePickerDialog` 另算） |
| `AccountSheets.kt` | 836 | 「移除账号」确认 |
| `MakeupSheet.kt` | 325 | 「补这张卡？」确认 |
| `NotesSheet.kt` | 239 | 「删除这条记录」确认 |
| `PartnerSheets.kt` | 848 | `RemovePartnerDialog` |

本节按「面板」计数（25 个），对话框只在必要处点名。

下面 5.9.1–5.9.12 按**文件**走，每个面板给一张五行表：
「入口 / 字段默认值 / 按钮 / 调用方法 / 关闭后结果」。

---

#### 5.9.1 `AppSheet.kt` —— 外壳（无面板）

见 5.8。注意它同时提供三个被 8 个面板复用的小件，都定义在 `AccountSheets.kt` 里：

| 小件 | 签名要点 | 被谁用 |
| --- | --- | --- |
| `SheetTitle(title, hint)` | 19sp 标题 + 6dp 间隔 + 13sp 灰字 | 登录 / 绑定 / 密码 / 手机号 / 账号 / 注销 / 添加伙伴 / 隐私 |
| `SheetField(label, value, onValueChange, placeholder, keyboardType, isPassword, monospace)` | `OutlinedTextField` 统一外观（12dp 圆角、聚焦 `Brand`、等宽可开） | 同上 + 登录页两个手写对话框 |
| `SheetFooter { ... }` | 一条 1dp 分隔线 + 12dp 间隔 + 内容 + 10dp | 同 `SheetField` |
| `PrimaryButton(text, enabled, onClick)` | 全宽 50dp、13dp 圆角；禁用时底色 `#D8DBE3` 白字 | 9 处 |
| `SegButton(text, selected, onClick)` | 11dp 圆角、选中 `BrandSoft` 底 `BrandDark` 字 | 添加伙伴、登录、绑定、积分规则、我的页空卡 |
| `SecondaryButton(text, onClick, danger)` | **只在 `PartnerSheets.kt` 里**，46dp、灰底或 `DangerSoft` 底 | 收起 / 解除伙伴关系 |

---

#### 5.9.2 `TaskSheet.kt` — 1 个面板

##### 5.9.2.1 `TaskSheet` —— 新建 / 编辑任务

| 项 | 内容 |
| --- | --- |
| **入口** | 今日页右下 `+`（新建）／点任意任务行正文（编辑）／统计页 `DaySheet` 的「给这天做一个规划」（新建，预选一次性 + 预填那天到期） |
| **字段默认值** | 标题 `""`（最多 30 码点）；类型 `initial?.kind ?: defaultKind`（默认 `DAILY`）；颜色 `TASK_COLORS.first()`；哪几天 `emptyList()`（**空 = 每天都做**）；截止时间 `initial?.deadline ?: defaultSettle.ifBlank { DEFAULT_SETTLE }`；到期日 `initial?.dueDate ?: defaultDueDate`；周期草稿：天数 `vm.cycleOfTask(id)?.days ?: 7`，今天第几天 = `cycleDayAt(initCycle, today)`（编辑）/ `1`（新建），槽位 = 编辑时带出该任务自己的槽位、新建时 1..days 全开 23:00 |
| **按钮** | 类型「日常 / 一次性 / 自定义打卡周期」；日常：七个星期圆点「日一二三四五六」+「截止时间」；一次性：「到期日」；自定义打卡周期：「循环天数」「今天是第几天」两个字段（点开 `CycleWheelDialog` 滚轮改）+「每天安排（这条任务）」列表（每天一行：`第 N 天`（今天是第几天那行加「· 今天」）/「截止 HH:mm」（点开 `TimeWheelDialog` 改）/ 开关，关掉写「休息日」）；6 个颜色圆；底部「删除」（仅编辑）+「保存」（标题为空时按钮禁用，旁边小字「先填任务名称才能保存」） |
| **调用方法** | 保存 → `vm.addTask(title, kind, color, weekdays, deadline, dueDate, images, cycle = draft.cycle)` 或 `vm.updateTask(id, ..., cycle = draft.cycle)`（今日页 / 统计页 / 当前任务三处调用点都传 `draft.cycle`）；删除 → `vm.deleteTask(id)`（先弹「删除这条任务？」确认） |
| **关闭后结果** | 保存：新任务立刻出现在对应栏（内存先变）；编辑：原地更新；删除：任务连同它的打卡与积分记录一起消失（确认框原文）。三条路都是 `sheetOpen = false; editing = null` |

三个容易被忽略的写法：

| 写法 | 为什么 |
| --- | --- |
| `dueDate` 的 `remember` **key 只用 `initial?.id`** | 注释：「`defaultDueDate` 是『今天』，面板开着跨过 00:00 会变，拿它当 key 会把用户已经选好的到期日重置掉」 |
| 时间用 `String.format(Locale.US, "%02d:%02d", ...)` | 注释：「阿拉伯语等地区 `String.format` 会输出本地数字（٠٩:٣٠），解析侧只认 ASCII 数字，那条任务会被当成 00:00 截止、从凌晨就开始扣分」 |
| 类型 / 颜色改了但**另一类型专属字段置空** | `deadline = if (kind == DAILY) deadline else null`；`dueDate = if (kind == TODO) dueDate else null` —— 不清掉的话，一个「一次性」任务会带着每日任务的截止时间进库 |
| 周期草稿只随 `kind == CYCLE` 交出去 | `cycle = if (kind == CYCLE) CycleTaskSetting(days, anchor = cycleTodayDay, slots = 1..days 补齐并 normalizeHm) else null`；改循环天数时 `resizeCycleSlots` 保留已有天数的设置、新增天数默认 23:00 开 |
| 编辑周期任务先 `vm.cycleOfTask(initial.id)` | 每份 `remember(initial?.id)` 按任务 id 取它今天生效的那份设置；面板里改的是草稿，保存才写快照（从保存当天生效，过去按旧快照） |
| 滚轮弹窗 `CycleWheelDialog`（`TimeWheel.kt`） | 两列并排：左「一个循环几天」（2–31，`format = "N 天"`）、右「今天是第几天」（1..天数，`key(d)` 让天数变小时重建列并夹到新范围）；确定才生效、取消不保存；`WheelColumn` 新加了 `width` / `selectedSize` / `normalSize` / `format` 参数（默认值保持原时间滚轮不变） |

标题上限 30 的原因也写在注释里：不限长时「一条长标题会一路存进服务器、还会参与每次同步的指纹计算；伙伴那边按 UTF-16 单元截断还会切出半个 emoji」。

---

#### 5.9.3 `MakeupSheet.kt` — 1 个面板

##### 5.9.3.1 `MakeupSheet` —— 补卡

| 项 | 内容 |
| --- | --- |
| **入口** | 今日页「最近两周有 N 条可以补 ⋯ 去补卡 ›」横条；我的页「补卡」行（右侧「N 条 ›」/「暂时没有」） |
| **字段默认值** | 唯一的局部状态是 `pending: MakeupItem? = null`（待确认的那一条）。列表本身由调用方传入：`vm.makeupItems(today)` |
| **按钮** | 每行右侧「补卡」；底部「收起」；确认框「补卡 / 取消」 |
| **调用方法** | 点「补卡」→ `pending = item`（不立即执行）；确认框点「补卡」→ `onMakeup(item)` → `vm.makeUpCheck(task.id, date)` |
| **关闭后结果** | 该条从列表消失（内存里的打卡记录多了一条 `makeup = true`），**不能撤回**；标题下那行说明按 `makeupScore` 写「补一张算 1 分」或「补一张不算分」 |

三点细节：

1. **`makeupScore` 只影响文案，不影响分值**。参数注释原文：「补卡算不算分（『我的 → 数据 → 积分』里设的）。只影响说明文字，实际分值在算分时定。」
   也就是说，这个面板自己不判断「该给几分」，它只是把用户的设置念出来。
2. **二次确认不是多余的**。类注释：「补上就固定 +1 分、条目立刻消失、不能撤回，误触一次就会在积分里留下一条假记录，所以这里宁可多问一句。」
   注意注释写的是「固定 +1 分」——**这与「积分关着时不算分」不冲突**：`makeupScore` 为假时这条根本不进积分，文案也不会说 1 分。
3. 空态是 `🌱` 36sp + 「最近两周没有漏掉的，保持住」。全 App 只有两处用 emoji 当空态插图（另一处是随手记的 `✍️`）。

---

#### 5.9.4 `NotesSheet.kt` — 1 个面板

##### 5.9.4.1 `NotesSheet` —— 随手记

| 项 | 内容 |
| --- | --- |
| **入口** | 今日页标题右侧铅笔圆钮（40dp、`BrandSoft` 底、`BrandDark` 图标） |
| **字段默认值** | `text = ""`；`expanded = false`（过去记录默认收起）；`flash = false`；`pendingDelete = null` |
| **按钮** | 大输入框（4–8 行）；「记下来」；「展开 / 收起」；每条右侧「删除」；底部「收起」；删除确认框「删除 / 取消」 |
| **调用方法** | 「记下来」→ `vm.addNote(text)`，返回 true 才 `text = ""; flash = true`；「删除」→ `vm.deleteNote(id)` |
| **关闭后结果** | 记下来：条目立刻进列表（默认收起状态看不到，要展开）、`flash` 显示「记下了」1.5 秒；删除：不可恢复 |

| 细节 | 值 / 原因 |
| --- | --- |
| 输入上限 | `takeCodePoints(2000)` —— 按码点截，「不吞掉也不切出半个 emoji」 |
| 「记下了」停留多久 | `delay(1500)` 后 `flash = false` |
| 「过去记录」计数 | 「共 N 条」，`notesSorted(vm.data.notes)` 的 size |
| 分组 | 展开后按天分组（`noteGroups(notes, today)`），组标题是一句人话（今天 / 昨天 / 12月2日） |
| 每条的时间 | `timeOfNote(note.at)`：今天的写 `14:32`，不是今天的写 `12/02 14:32` |
| 「只有你自己看得到」 | 副标题原文：「写什么都行，不用标题。只有你自己看得到，不会传到服务器。」——**`Wire` 里确实没有 notes**（第 2 章已核） |

---

#### 5.9.5 `PomodoroSheet.kt` — 1 个面板（+1 个常驻小件）

##### 5.9.5.1 `PomodoroSheet` —— 番茄钟

| 项 | 内容 |
| --- | --- |
| **入口** | 今日页标题右侧番茄钟胶囊（`PomoHeaderChip`）；走时胶囊上显示「还剩几分」 |
| **字段默认值** | 全部来自 `vm.pomo`（`Pomo` 存在**单独的** `well_pomo.xml`，不进 `AppData`，见 2.2.1）；局部状态只有 `now`（每 500ms 刷新）、`notifOn`（系统通知是否允许）、`flash`、`custom = ""` |
| **按钮** | 时长预设（专注 `15/25/45/60`，休息 `5/10/15`）；「自定义」输入框 + 「设定」（1–180 分钟，超了按 180 算）；主按钮「开始专注 / 继续 / 暂停」；「归零」；「跳过 · 去休息 N 分 / 跳过 · 开始专注」 |
| **调用方法** | `vm.setPomoFocus(m)` / `vm.setPomoBreak(m)` / `vm.startPomo()` / `vm.pausePomo()` / `vm.resetPomo()` / `vm.skipPomo()` |
| **关闭后结果** | **计时不受影响**：`pomo` 在 prefs 里、前台服务在跑，面板关掉只是不再重画。回来时剩余时间是准的（副标题原文：「计时的剩余时间存在手机里，关掉 App 也准」） |

四个刻意分开的细节：

| 细节 | 代码 | 注释里的原因 |
| --- | --- | --- |
| `flash` 与 `lastDone` 是**两个** effect | `LaunchedEffect(p.doneCount)` 只负责「出提示」；`LaunchedEffect(flash)` 只负责「4 秒后清掉」 | 「写在一个 effect 里时，4 秒内切了模式（专注 → 休息）会把 effect 取消重启，重启后走 else 分支，提示永远不消失」 |
| `notifOn` 用 `LifecycleEventEffect(ON_RESUME)` 重读 | 不是只在 `p.running` 变化时读 | 「提示条上的按钮会把人送到系统设置，只按 `p.running` 刷新的话，回来还是显示『没开通知』，用户以为白设了」 |
| 通知关着时一条橙色条 | `!notifOn` 时出现，整条可点 → `ACTION_APPLICATION_DETAILS_SETTINGS` | 「国内 ROM 上装完默认就是关的，必须明确告诉人一声，否则会以为计时坏了」 |
| 预设按钮 `clickable(enabled = !p.running)` | 走时全部变灰不可点 | 计时中改时长会让「已走多久」失去意义 |

**`PomoHeaderChip`（不是面板）**：标题右边那颗胶囊，用 `Canvas` 画了一个 `ClockGlyph` 而不是用 `⏱` emoji——
注释只写了「用 `ClockGlyph` Canvas 画而非 ⏱ emoji」，**没写具体理由**（本文推断是 emoji 在不同 ROM 上字重/基线不一致，**未确认**）。

---

#### 5.9.6 `DaySheet.kt` — 1 个面板

##### 5.9.6.1 `DaySheet` —— 那天清单

| 项 | 内容 |
| --- | --- |
| **入口** | 统计页点日历某一格 / 点趋势图某一根柱（两处都落到 `openDay = date`） |
| **字段默认值** | 无局部状态。四个入参：`date`（哪天）、`today`、`items = vm.itemsOn(day)`、`settle`、`showPoints = pointsOn`（`itemsOn` 已带周期设置，见 4.2.13） |
| **按钮** | 只读列表；「给这天做一个规划」（**仅未来**）；「收起」 |
| **调用方法** | 「给这天做一个规划」→ `onAddTodo()` → `addForDate = day` → 打开 `TaskSheet(initial = null, defaultKind = TODO, defaultDueDate = day)` |
| **关闭后结果** | 面板本身不写任何数据（**只读**），所以关掉不会发生任何事；新建任务走的是 `TaskSheet` 那条路 |

周期任务行的小字：有 `item.cycleDay` / `item.cycleTime` 时写「**第 X 天 · 截止 HH:mm**」，否则（未配置）写「自定义打卡周期」；是在 `subText` 的 `when (t.kind)` 里按 `DONE / CYCLE / TODO` 三分支算的。

**为什么过去的日子只读**：类注释原文——「过去和今天：只读，不提供改历史（补卡去补卡清单，那里要二次确认）」。
两处入口分开是为了让「补历史」这个有副作用的动作**永远经过一次确认**（5.9.3.1）。

头部与页脚的三段文案：

| 位置 | 内容 |
| --- | --- |
| 标题右侧 | 「今天」/「N 天后」/「N 天前」（`daysBetween`） |
| 页脚（空列表） | 空串（只有「收起」） |
| 页脚（未来） | 「这天共 N 项计划」 |
| 页脚（今天） | 「这天完成 x/y 项」 |
| 页脚（过去） | 「这天完成 x/y 项，漏了 z 项」 |

每行右侧是一个五态标签 `StatusTag`：已完成（`OkSoft`/`Ok`）/ 没做（`DangerSoft`/`Danger`）/ 还没做（`#F2F3F7`/`Muted`）/
已超时（`DangerSoft`/`Danger`）/ 计划（`BrandSoft`/`Brand`）。**「没做」与「还没做」是两种颜色**——
过去漏掉的用红的，今天还没到截止的用灰的，判据在 `DayItem.status`（`domain/` 算好）。

---

#### 5.9.7 `DataSheets.kt` — 6 个面板

这个文件里 5 个面板共用一个外壳（同文件的私有 Composable `DataSheetFrame(title, subtitle, onDismiss, dismissText = "收起", content)`）：
19sp 标题 + 右上 12sp 副标题 + 内容 + 居中「收起」文字按钮。所有面板**只看不改**，
文件头注释：「三块都只看不改——改名、加任务、改设置还是回各自的页面。」

> **四个明细面板（`LocalTasksSheet` / `CheckLogSheet` / `PointsSheet` / `PartnersSheet`）顶部统一多了一块 `ServerCopyStrip(vm, localText, serverText, same)`**（同文件私有 Composable；`CurrentTasksSheet` **没有**这一条——它只在「我的」本机看，不上传）：
> 左列「本机」+ 本机数字，右列「服务器」+ 服务器那份数字（无快照写 `—`）+ 一行状态字（`serverCopyStatus`，`OK`→绿 / `WARN`→红 / `INFO`→灰）。
> 四个面板的签名因此都加了 `vm: WellViewModel` 参数。服务器数字来自 `vm.data.serverCopy`（见 6.4.1）。

##### 5.9.7.1 `LocalTasksSheet` —— 本地任务

| 项 | 内容 |
| --- | --- |
| **入口** | 我的页 数据卡第一行「本地任务 N 个」 |
| **字段默认值** | 无状态。入参 `lines = taskLines(vm.data.tasks, vm.data.checkIns, today, settle)` |
| **按钮** | 只有「收起」 |
| **调用方法** | 无（纯展示） |
| **关闭后结果** | 什么都不变 |

副标题：`"$active 个进行中"` + 有归档时追加 `" · $archived 个已归档"`。每行用 `TaskLineRow(showRate = false)`，
所以右边是「连续 N 天」或待办标签，**不显示近 30 天完成率**（那是统计页的版本）。

##### 5.9.7.2 `CheckLogSheet` —— 打卡记录

| 项 | 内容 |
| --- | --- |
| **入口** | 我的页 数据卡第二行「打卡记录 N 条」 |
| **字段默认值** | 无状态。入参 `entries = vm.pointEntries[…]` 与 `total` |
| **按钮** | 只有「收起」 |
| **调用方法** | 无 |
| **关闭后结果** | 什么都不变 |

超过 100 条时表尾写「只显示最近 100 条」（`POINTS_LIST_LIMIT`）——**表尾与行数是同一个常量**，
注释里专门记了反面案例：「只按 `totalCount` 决定页脚、却把整份 entries 全画出来的话，会出现『上面 300 行、下面写只显示 100 条』」，
所以截断改在 `PointsList` 组件内部做（`entries.take(maxShown)`）。

##### 5.9.7.3 `PointsSheet` —— 积分

| 项 | 内容 |
| --- | --- |
| **入口** | 我的页 数据卡第三行「积分 N 分 / 已关闭」 |
| **字段默认值** | 唯一的局部状态 `rulePage = false`；其余全读 `vm.data`（`pointsEnabled` / `makeupScore` / `deductScore` / `pointsSince`）与 `vm.pointsSummary()` |
| **按钮** | 「积分计算」开关；「怎么算 ›」行（仅开启时）；事件列表本身不可点；「收起」 |
| **调用方法** | 开关**关** → 直接 `vm.setPointsEnabled(false)`；开关**开** → 只 `rulePage = true`（**不**立刻开）；「怎么算」→ `rulePage = true` |
| **关闭后结果** | 关掉开关：立刻停止算分，标题副标题变成「已关闭」，面板里只剩一段说明「关着的时候打卡照常记，只是不算分……」 |

**这一条的开关写法是全章最重要的一处**，注释原文（第 8 章第 3 条会再引一次）：

> 开关只反映**真实状态**：没开就是灰的、标题写「已关闭」。拨开的一瞬间进「规则页」，选完点「开始计算」才真的开。
> 不能为了让手指不「弹回去」就让开关在没生效时也显示成开——那样开关和标题会一个说开、一个说关，真机上当场就对不上。

对应代码就是一行：

```kotlin
onCheckedChange = { on -> if (on) rulePage = true else vm.setPointsEnabled(false) }
```

注意 `if (on)` 分支**没有任何写操作**——它只是翻一页。

##### 5.9.7.4 `PointsRuleSheet` —— 积分规则（开关拨开后的那一页）

| 项 | 内容 |
| --- | --- |
| **入口** | `PointsSheet` 里拨开开关（`opening = true`）/ 点「怎么算 ›」（`opening = false`） |
| **字段默认值** | `makeup = d.makeupScore`（`Model.kt` 里 `makeupScore` 默认 `true`）；`deduct = d.deductScore`（默认 `true`）；`fromAll = false` |
| **按钮** | 「补卡算不算分」→「算 1 分 / 不算分」；「漏做扣不扣分」→「扣 2 分 / 不扣」；「从哪天开始算」→「从今天开始 / 计算所有」**仅 `opening` 时出现**；底部「开始计算」（opening）/「保存设置」（非 opening）；`dismissText` = 「先不算」/「返回」 |
| **调用方法** | `vm.setMakeupScore(makeup)` → `vm.setDeductScore(deduct)` → `if (opening) vm.setPointsEnabled(true, fromAll)`（**顺序固定**） |
| **关闭后结果** | 开启路径：积分开始算，`PointsSheet` 回到主页面、开关变绿、出现累计/今日/明细；非开启路径：只改两条规则，起算日**不动** |

**为什么起算方式只在开启时能选**：注释原文——「起算方式只在『还没开』的时候选：开着以后再改会凭空改写历史分数，不做」。

**为什么选「计算所有」时下面那行字变红**：`color = if (fromAll) Danger else Faint`，文案也换成警告——
「历史里没做的会按上面的设置一次性扣分，可能一下变成很大的负数；不想补扣就把『漏做扣分』选成『不扣』」。
这是全 App 唯一一处用颜色提示「你可能后悔」的地方。

**规则本身写死在文案里**：「每条任务固定 2 分：按时完成 +2；迟到完成 +1；漏做 −2（每个任务每天只扣一次）。累计可以为负，不清零。」
注释也说了「分值不给改（用户口径：每条固定 2 分），能选的就三件」。

##### 5.9.7.5 `PartnersSheet` —— 已绑定伙伴

| 项 | 内容 |
| --- | --- |
| **入口** | 我的页 数据卡第四行「已绑定伙伴 N 人」 |
| **字段默认值** | 无状态。入参 `partners = vm.data.partners`、`showPoints = vm.data.pointsEnabled` |
| **按钮** | 只有「收起」 |
| **调用方法** | 无（注释：「只看不改：加人、解除、许可都在『消息』页」） |
| **关闭后结果** | 什么都不变 |

每行右侧两态：「未开放」（`tasksHidden`，灰）或「今天 x/y」；副标题三态：
|  |  |  |
| --- | --- | --- |
「TA 还没开放任务和积分」/「连续 N 天」/「连续 N 天 · 积分 X」。中间那档是 `!showPoints || p.pointsHidden`——
**自己的积分关着时，别人的分也不显示**（和消息页同一条规矩）。

---

##### 5.9.7.6 `CurrentTasksSheet` —— 当前任务

| 项 | 内容 |
| --- | --- |
| **入口** | 我的页 数据卡第一行「当前任务 N 条」 |
| **字段默认值** | 无状态。入参 `items = currentTasks(vm.data.tasks, vm.data.checkIns, today, settle, vm.data.cycleHistory, vm.data.cycle)`（3.6.5）、`onDismiss`、`onEdit: (Task) -> Unit` |
| **按钮** | 每行整行可点（色条 4×26 + 标题 + 副标题 + `›`）；空态「现在没有进行中或计划中的任务」；「收起」 |
| **调用方法** | `onEdit(item.task)` → `MeScreen` 置 `editTask` → 打开 `TaskSheet(initial = editTask)`（5.9.2.1）；保存 / 删除走 `vm.updateTask` / `vm.deleteTask` |
| **关闭后结果** | 面板本身不改数据；编辑保存或删除后列表与「N 条」同帧刷新 |

副标题 `overdue == true` 时用红色（`Danger`），其余 `Faint`；标题最多 1 行省略号。
`DataSheetFrame` 的副标题写「N 条」，空列表不写副标题。

#### 5.9.8 `AccountSheets.kt` — 8 个面板

##### 5.9.8.1 `LoginSheet` —— 用已有身份进入

| 项 | 内容 |
| --- | --- |
| **入口** | 我的页 身份空卡「我已经有身份码了」 |
| **字段默认值** | `byPhone = false`；`account = ""`；`password = ""`；`error = ""` |
| **按钮** | 「身份码 / 手机号」两段；两个输入框；「登录并恢复」 |
| **调用方法** | `vm.loginWithPhone(account, password)` 或 `vm.loginWithCode(account, password)`；返回空串才算成功 → `onSuccess()` |
| **关闭后结果** | 成功：`hasIdentity` 变真 → 我的页换成 `IdentityCard`，`WellApp` 若在未登录态也会自动进主界面；失败：红字留在面板里（例如「这个身份码或密码不对」「试太多次了，10 分钟后再试」） |

`enabled = !vm.busy && account.length >= (if (byPhone) 11 else 8) && password.length >= 6`——
长度闸在客户端就拦住，避免为一个 3 位密码白跑一次网络。

##### 5.9.8.2 `BindSheet` —— 生成我的身份码

| 项 | 内容 |
| --- | --- |
| **入口** | 我的页 身份空卡「生成我的身份码」 |
| **字段默认值** | `nickname = ""`（不填就叫「我」，上限 12 码点）；`phone = ""`（可选）；`password = ""`；`confirm = ""` |
| **按钮** | 四个输入框；「生成身份码」 |
| **调用方法** | `vm.createIdentity(nickname, phone, password)`；成功 → `onCreated(vm.data.profile?.code.orEmpty())` |
| **关闭后结果** | 成功：我的页立刻换成身份卡，**并且 `MeScreen` 紧接着打开 `CodeSheet` 把码摆到眼前**（`onCreated` 里 `codeOpen = true`）；失败：红字 |

`mismatch = confirm.isNotEmpty() && confirm != password` —— 只有**开始输第二遍**之后才提示「两次密码不一样」，
一进来就红字会显得像已经输错了。

##### 5.9.8.3 `CodeSheet` —— 我的身份码

| 项 | 内容 |
| --- | --- |
| **入口** | `BindSheet` 成功后自动接力（`MeScreen` 的 `onCreated`） |
| **字段默认值** | `copied = false` |
| **按钮** | 「复制身份码」/「已复制 ✓」；「我记好了」 |
| **调用方法** | 复制走 **Compose 的 `LocalClipboardManager`**（`clipboard.setText(AnnotatedString(code))`），**不是** `copySensitive` |
| **关闭后结果** | 只关面板，不改数据 |

**这里有一处不一致**：消息页和我的页复制身份码都走 `copySensitive`（会打上 `IS_SENSITIVE` 标记、Android 13 的复制预览会打码），
而 `CodeSheet` 用的是普通剪贴板 API，**没有敏感标记**。同一个身份码、三条复制路径、两种行为——
这是本文发现的第 3 处不一致（第 8 章第 8 条）。而 `CodeSheet` 恰恰是「最应该打码」的那一处：它出现的时机是刚建号、
用户最可能把码粘到聊天软件里发给朋友。

正文还写了一句边界：「密码不在这里显示。真忘了密码，只能在这台手机上重新设一个。」

##### 5.9.8.4 `PasswordSheet` —— 设 / 改身份码密码

| 项 | 内容 |
| --- | --- |
| **入口** | 我的页「身份码密码」行；`DeleteAccountSheet` 的「先去设密码」 |
| **字段默认值** | `password = ""`；`confirm = ""`；`error = ""` |
| **按钮** | 「新密码」「再输一次」；「保存」 |
| **调用方法** | `vm.setPassword(password)`；返回空串 → 直接 `onDismiss()` 关闭面板 |
| **关闭后结果** | 成功即自动关闭回到「我的」页（不留在面板里显示「密码设好了」）；失败红字留在面板里 |

标题与副标题随状态变：已设过 → 「改身份码密码」/「改完以后，用身份码登录就要新密码。」；
没设过 → 「设一个身份码密码」/「没有密码的身份，换手机就没法恢复了。现在就设一个。」

##### 5.9.8.5 `PhoneSheet` —— 手机号

| 项 | 内容 |
| --- | --- |
| **入口** | 我的页「手机号」行 |
| **字段默认值** | `phone = vm.data.profile?.phone.orEmpty()`（**预填当前值**，不是空） |
| **按钮** | 「手机号」输入框；「保存」 |
| **调用方法** | `vm.setPhone(phone)` |
| **关闭后结果** | 显示绿字「存好了」；清空输入框再保存 = **解绑**（`enabled = phone.isEmpty() \|\| phone.length == 11` 允许空串提交） |

注释把解绑路径说清了：「清空就是解绑。」

##### 5.9.8.6 `ServerSheet` —— 服务器地址 + 更新站点地址 + 反馈页地址

| 项 | 内容 |
| --- | --- |
| **入口** | 我的页「版本」行**长按**（界面上没有任何「服务器」字样） |
| **字段默认值** | `url = vm.data.serverUrl`；`urlError = ""`；`update = vm.data.updateBase`；`updateError = ""`；`feedback = vm.data.feedbackPage`；`feedbackError = ""`（三个都**只显示自己填过的**，没配过就是空，空 = 未配置） |
| **三个输入框** | ① 标题「服务器地址」+ label `"输入服务器地址"` + 「保存并同步」；② 标题「更新站点地址（可选）」+ label `"输入更新站点地址"` + 「保存更新站点地址」；③ 标题「反馈页地址（可选）」+ label `"输入反馈页地址"` + 「保存反馈页地址」；placeholder 均为 `""`（不预填示例） |
| **调用方法** | `vm.setServerUrl(url)` → true 就 `onDismiss()`；false → `urlError = serverUrlErrorText(url)`。`vm.setUpdateBase(update)` → true 就关；false → `updateError = "地址要写成 https://域名 的样子，比如 https://well.example.com"`。`vm.setFeedbackPage(feedback)` → true 就关；false → `feedbackError = "地址要写成 https://域名/页面 的样子，比如 https://well.example.com/feedback.html"` |
| **关闭后结果** | 成功：对应地址落盘（**只存本机、不同步**）；服务器地址非空时**立刻按新地址同步一次**；失败：面板不关，红字在对应输入框下面 |

**三个输入框与按钮的现状**：

| 项 | 文案 / 值 |
| --- | --- |
| 三段标题 | `"服务器地址"` / `"更新站点地址（可选）"` / `"反馈页地址（可选）"` |
| 三个 label | `"输入服务器地址"` / `"输入更新站点地址"` / `"输入反馈页地址"` |
| 三个 placeholder | 均为 **`""`**（不预填示例——预填会让人以为已经配好了） |
| 三个按钮 | `"保存并同步"` / `"保存更新站点地址"` / `"保存反馈页地址"` |
| `setUpdateBase` 失败提示 | 一句「地址要写成 https://域名 的样子…」（这里只校验格式，http/https 都收；下载安装另由 `downloadUrlAllowed` 要求 https） |
| `setFeedbackPage` 失败提示 | 一句「地址要写成 https://域名/页面 的样子，比如 https://well.example.com/feedback.html」 |

**三个 error 必须分开存**：

```kotlin
var url by remember { mutableStateOf(vm.data.serverUrl) }
var urlError by remember { mutableStateOf("") }
var update by remember { mutableStateOf(vm.data.updateBase) }
var updateError by remember { mutableStateOf("") }
var feedback by remember { mutableStateOf(vm.data.feedbackPage) }
var feedbackError by remember { mutableStateOf("") }
```

源码注释原话：「共用一个 error 会让『改上面那行』把下面那行的提示擦掉。」

**「可选」两字的含义**（Well-1.0）：应用不内置任何站点地址——更新站点留空就不查更新（手动点「检查更新」会提示先去填）；反馈页地址留空就**不显示**「我的 → 问题反馈」入口。两者互相独立：只填更新站点不会冒出反馈入口，只填反馈页也不会开始查更新。

这个面板只有标题、输入框、按钮，说明文字全部去掉了，源码里留着理由：

> 只留标题、输入框、按钮：说明文字全部去掉。
> 这个面板本身是给自建服务器的人留的入口（长按「我的 → 版本」），普通用户看不到，写一堆解释只会让人以为「要自己配一台电脑」。

> **这个面板现在不是「高级设置」那么边缘了**：`setServerUrl("")` 就是「切回单机模式」，
> 而填错地址的用户会在这里看到两种完全不同的提示（`serverUrlErrorText` 分两句）。
> 改它的文案时**不要合并这两句**，见 2.5.4。

##### 5.9.8.7 `AccountSheet` —— 账号

| 项 | 内容 |
| --- | --- |
| **入口** | 我的页「账号」行（右侧写当前昵称 + 「切换 ›」） |
| **字段默认值** | `removeAsk: AccountSlot? = null` |
| **按钮** | 每个账号一行（整行可点）；行内「移除」；「添加一个账号」；「退出当前账号」；「注销这个账号（不可恢复）」 |
| **调用方法** | 整行 → `onPick(slot.id)` → `vm.switchAccount(id)`；「移除」→ `onRemove(slot)` → `vm.forgetAccount(id)`（先弹确认）；「添加」→ `onAdd()` = 回登录页；「退出」→ `vm.logout()`；「注销」→ `onDeleteAccount()` = 打开 `DeleteAccountSheet` |
| **关闭后结果** | 切换：`tab` 回今日页、草稿清空（`WellApp` 的 `LaunchedEffect(vm.currentId)`）；移除：只删这台手机上的副本；退出：清「现在是谁」但账号仍在列表里；注销：**连人带记录一起删** |

每行右侧三态文字把三件事的差别摊开写：`正在用`（`Ok` 绿）/ `要重新登录`（`Danger` 红）/ `切过去`（`Brand` 紫）。

「移除」的确认框文案是全 App 最具体的一段：「只删这台手机上这一份，服务器上那个账号和它的数据都还在，
以后用身份码『XXXX』+ 密码还能登回来。这台手机上还没同步上去的打卡会一起没了。」

##### 5.9.8.8 `DeleteAccountSheet` —— 注销这个账号

| 项 | 内容 |
| --- | --- |
| **入口** | `AccountSheet` 底部红字「注销这个账号（不可恢复）」 |
| **字段默认值** | `password = ""`；`error = ""`；`localOnly = deleteScopeOf(vm.data) == DeleteScope.LocalOnly`；`needPwFirst = !vm.hasPassword && !localOnly` |
| **按钮** | 「会被删掉 / 不会动」两块清单；输入框（`isPassword = !localOnly`）；「永久注销」或「先去设密码」 |
| **调用方法** | `vm.deleteAccount(password)`；返回空串 → `onDeleted()`；`needPwFirst` 时按钮改成 `onSetPassword()`（开 `PasswordSheet`） |
| **关闭后结果** | 成功：本机这份身份与数据一起清掉、`hasIdentity` 变假 → 回到登录页；失败：红字留在面板里（例如「密码不对」） |

三种身份三种确认方式，代码里写得最细：

| 账号情况 | 判据 | 面板表现 |
| --- | --- | --- |
| 连过服务器 | `DeleteScope.Server` | 输入框「输入密码确认」、遮挡；由服务器核对 |
| 纯单机（一个字节都没出去） | `DeleteScope.LocalOnly` | 输入框「再次输入以确认」、**不遮挡**、提示「至少 6 位，随便填」；只要 6 位就放行 |
| 有服务器记录但没设过密码 | `!hasPassword && !localOnly` | **不显示输入框**，红框说明「这个账号还没设过密码……先在下面设一个，再回来注销」，按钮变「先去设密码」 |

`&& !localOnly` 不能少的原因（源码注释原文）：

> 纯单机 + 从没设过密码的账号原来会落进「先设一个密码再回来注销」那条路，可它根本不需要密码——政策第七节承诺的是随便输 6 位就能删。
> 也就是说，那条承诺在「典型场景」（单机用了半年、从没设过密码）里原来是不成立的。

---

#### 5.9.9 `PartnerSheets.kt` — 4 个面板

文件头注释把三件事一次说完：「全部套 `AppSheet` 外壳（应用内自绘），**不碰 `ModalBottomSheet`**：
那东西在 Android 10 上会把键盘顶掉、触摸坐标错位。面板里的开关、按钮都走 `WellViewModel`，这里不做任何业务判断。」

##### 5.9.9.1 `AddPartnerSheet` —— 添加伙伴

| 项 | 内容 |
| --- | --- |
| **入口** | 消息页右上「+」圆钮 / 空态里的「添加伙伴」 |
| **字段默认值** | `byPhone = false`；`key = ""`；`error = ""`；`sending = false`；`maxHeightFraction = 0.8f` |
| **按钮** | 「按身份码 / 按手机号」两段；一个输入框；「发送申请」 |
| **调用方法** | `vm.addPartner(if (byPhone) "phone" else "code", key)` |
| **关闭后结果** | 成功：`onHint(r.message)` 显示提示 + `onDone()` 关面板，消息页「等对方同意」多一行；失败：红字留在面板里（「没找到这个人。让对方先打开 App、连上服务器」） |

输入框的内容过滤按类型分流：手机号走 `raw.filter { it.isDigit() }.take(11)`，身份码走 `Identity.normalizeCode(raw)`
（自动转大写、去掉易混字符）。切类型会**清空输入框和错误**，避免拿 11 位手机号去当身份码校验。
「发送申请」的 `enabled` 是 `!sending && (if (byPhone) key.length == 11 else key.length == 8)` ——
长度够了才让点，省一次白跑的请求。

面板底部那段灰字说明了一个边界：「对方还没在这台服务器上登记过、或者码抄错了，都会提示『没找到这个人』。申请不会过期。」

##### 5.9.9.2 `PartnerAvatarSheet` —— 伙伴头像（快捷面板）

| 项 | 内容 |
| --- | --- |
| **入口** | 消息页 伙伴行**头像** |
| **字段默认值** | 无局部状态。派生：`unread = unreadChatsWith(...)`、`custom = vm.hasCustomShare(id)`、`allowed = vm.shareFor(id)`、`systemDefault = vm.data.share.global` |
| **按钮** | 「发消息 · N 条未读」；「看进度」；「TA 能看到我的任务和积分」开关；条件出现的「恢复跟随系统默认」；「收起」 |
| **调用方法** | 开关 → `vm.setShareFor(partner.id, on)`；「恢复跟随系统默认」→ `vm.setShareFor(partner.id, **null**)` |
| **关闭后结果** | 开关：立刻改这一条的许可并给提示（「已让 XX 看我的任务和积分」）；点「发消息」→ 关面板 + 进聊天室；点「看进度」→ 关面板 + 打开 `PartnerDetailSheet` |

三态副标题（**顺序不能换**）：

```kotlin
when {
    partner.tasksHidden -> "TA还没开放任务和积分"
    !vm.data.pointsEnabled -> "连续 N 天 · {最近打卡}"
    partner.pointsHidden -> "连续 N 天 · {最近打卡} · 积分未共享"
    else -> "连续 N 天 · {最近打卡} · 积分 X"
}
```

`!vm.data.pointsEnabled` 那一档要排在 `pointsHidden` 之前，注释说了原因：「自己的积分关着时不显示别人的分；
对方只开放任务时也不冒充 0 分」。

「恢复跟随系统默认」只在 `custom` 为真时出现，`setShareFor(id, null)` 传的是 `null` 而不是 `false`——**删掉这一条单独设置**，
而不是「设成 false」。这个区别决定了以后改系统默认时它会不会跟着变。

##### 5.9.9.3 `PartnerDetailSheet` —— 伙伴详情（看进度 + 发鼓励）

| 项 | 内容 |
| --- | --- |
| **入口** | 消息页 伙伴行**整行** |
| **字段默认值** | `sending = false`；`sentMsg: String? = null`；`lastOutgoing = lastOutgoingWith(vm.data, partner.id)` |
| **按钮** | 右上「发消息 · N」；未读时一条「TA 给你发了 N 条消息 ⋯ 去聊天 ›」；任务列表（只读）；底部「发句鼓励 / 夸他一句」；「解除伙伴关系」 |
| **调用方法** | 鼓励 → `vm.urgePartner(partner)`；解除 → `onRemove()` = 打开 `RemovePartnerDialog` |
| **关闭后结果** | 鼓励成功：`sentMsg = r.message`，面板里出现一块 `BrandSoft` 底的回执，并把刚发出去的原句引在下面（`lastOutgoing.text.substringAfter("：")`）；解除：走确认框那条路 |

分工很清楚：**「发鼓励」按钮的文案由对方的完成情况决定**——

```kotlin
text = when { sending -> "正在发…"; else -> if (allDone) "夸他一句" else "发句鼓励" }
```

`allDone = partnerAllDone(partner)`。相应地，任务区在全部做完时多一条绿色横条「XX 今天一项没漏，不用提醒了」，
底部**不给**「发句鼓励」按钮（`if (!partner.tasksHidden)` 里面那一段），只留「解除伙伴关系」。

`lastOutgoing` 为什么不能 `lastOrNull()`：注释原文——「同步合并后列表是新的在前，所以按时刻取最近一条，不能 `lastOrNull`」。

对方没开放任务时（`tasksHidden`），任务区换成一块灰底说明：「XX 没有允许伙伴看任务和积分，这里看不到 TA 的任务、进度和积分。
想让 TA 开放，可以直接发消息说一声。」——**把「不可能」翻译成「下一步做什么」**。

##### 5.9.9.4 `NoticeSheet` —— 通知

| 项 | 内容 |
| --- | --- |
| **入口** | 消息页「通知」整行 / 未读三格「看通知 ›」（两处都会先 `vm.markNoticesRead()`） |
| **字段默认值** | `handling = ""`（正在处理哪条申请） |
| **按钮** | 申请行「拒绝 / 同意」；其余只读；「收起」 |
| **调用方法** | `vm.respondRequest(req.id, false/true)` |
| **关闭后结果** | 同意：双方成为伙伴、对方收到一条「XX 同意了你的伙伴申请」；拒绝：申请人收到「对方没同意你的伙伴申请」（**不带拒绝者真名**，第 6 章）；`handling` 期间两个按钮都换成「处理中…」 |

内容自上而下六块：

| 块 | 出现条件 | 内容 |
| --- | --- | --- |
| ① 给我的提醒 | 恒在 | 四态：没任务（灰）/ 全做完（绿）/ 有过截止的（红）/ 还有 N 项没做（紫，带结算时间） |
| ② 「有记录没传上去」 | `vm.quotaNotice.isNotBlank()` | 红底 + 具体说明（从「我的」页原同步状态卡拆过来的，见 5.5.0） |
| ③ 伙伴申请 | `data.requests` 非空 | 每条「XX 想加你为伙伴」+ 拒绝/同意 |
| ④ 收到的 N 条 | 恒在（空时一句话） | 每条：类型章（夸/提/励）+ 正文 + 时间 |
| ⑤ 我发出的 N 条 | `sent` 非空 | 最多 20 条，灰色块，右侧时间 |
| ⑥ 一行小字 | 恒在 | 「提醒只在这个 App 里出现，不会推到手机通知栏。」——指上方伙伴申请 / 夸奖这些 App 内通知；「任务快结束前提醒」是另一套系统通知（2.10 / 3.9） |

②的「挪位置」是本章第 5.5.0 节的具体落实，也是「配额超限」这个只在服务端知道的事实在界面上的**唯一出口**（第 6 章 6.4）。

---

#### 5.9.10 `LookSheets.kt` — 2 个面板

##### 5.9.10.1 `AvatarSheet` —— 头像

| 项 | 内容 |
| --- | --- |
| **入口** | 我的页 身份卡头像行「换头像 ›」；我的页「头像」行 |
| **字段默认值** | `color = profile.avatarColor ?: AVATAR_COLORS.first()`；`emoji = profile.avatarEmoji`（**空 = 用昵称首字**） |
| **按钮** | 8 个底色圆（36dp，选中加 3dp 白边 + 白勾）；12 个表情格（44dp，**再点一次取消**）；「保存」 |
| **调用方法** | `vm.setAvatar(color, emoji)` 然后 `onDismiss()` |
| **关闭后结果** | 立刻生效并上屏；随同步上服务器，伙伴那边看到的是同一个（文件注释：「照片只能存本机、伙伴看不到，还要相册权限；emoji + 底色能直接随同步上服务器」） |

8 个底色是 `TASK_COLORS`（6 个）+ `#0F172A` + `#DC2626`。**为什么用 `FlowRow` 不用 `Row`**：

> 8 个色块一行 38dp 需要 374dp，360dp 的机器会挤出屏幕（点不到最后一个），所以用 `FlowRow`：宽就一行、窄就自动折行。

12 个表情按 `chunked(6)` 排两行——和底色不同，这里是 `Row` 不是 `FlowRow`，因为 6×44dp 在最窄的常见屏宽上仍放得下。

##### 5.9.10.2 `ThemeSheet` —— 主题色

| 项 | 内容 |
| --- | --- |
| **入口** | 我的页「主题色」行 |
| **字段默认值** | 当前色 `normalizeHex(profile.themeColor) ?: DEFAULT_THEME`，再拆成 `h/s/l` 三个整数；`preview = hslToHex(h, s/100, l/100)` |
| **按钮** | `THEME_PRESETS` 圆块（4 个一行）；「色相 / 饱和 / 明度」三条渐变滑条；「用这个颜色」 |
| **调用方法** | 点预设 → **立刻** `vm.setThemeColor(hex)`；拖滑条 → 只改本地 `h/s/l`；点「用这个颜色」→ `vm.setThemeColor(preview)` 然后 `onDismiss()` |
| **关闭后结果** | 点预设：整页马上换色（所见即所得）；拖滑条后不点按钮就关掉：**颜色不变**；点「用这个颜色」：落盘 |

**「点预设立刻生效、拖滑条要点按钮」这个不对称是有意的**（类注释原文）：

> 点预设**立刻生效**（整页马上换色，所见即所得）；滑条上拖的时候只改预览，点「用这个颜色」才写进设置，避免拖一下写几十次盘。

写盘代价有多大？`vm.setThemeColor` 走 `commit` 全量重写那份 JSON（第 4 章）。一次拖动会产生几十上百个 `onValueChange`，
所以必须把「预览」和「落盘」分开。

**为什么轨道要自己画**：

> 为什么不用默认轨道：默认轨道永远是主题色，拖「色相」时整条都是一个颜色，看不出往左往右会变成什么。

`GradientSlider` 里 `thumb = {}` 也是这个道理：注释写「M3 那个白点在白底上面等于隐形，只剩轨道被挖开一道口子」，
于是滑块和轨道都用 `Canvas` 自己画（白圆 + 1dp 半透明黑描边）。

---

#### 5.9.11 `PrivacySheet.kt` — 1 个面板

##### 5.9.11.1 `PrivacySheet` —— 服务政策全文

| 项 | 内容 |
| --- | --- |
| **入口** | 我的页「服务政策」行；登录页同意框；已登录遇到政策更新时从红点 / 该行打开 |
| **字段默认值** | 无状态。文本全部是**字面量**，只有版本号用插值：`APP_VERSION`、`PRIVACY_VERSION`（**1**） |
| **标题栏** | 标题「服务政策」，副标题「生效日期：2026-12-22 · 第 1 版 · 适用于 Well-1.0」（版本号来自 `PRIVACY_VERSION` 与 `APP_VERSION`，生效日期是字面量）；副标题下紧跟一行小字标明 **本服务政策文本由 AI 生成**（按当前实际做法整理，与法律法规强制性规定不一致时以法律法规为准） |
| **按钮** | 底部一个按钮：默认文案「我知道了」；`requireReadToEnd = true` 时（首次同意 / 政策更新）按钮是「我已看完，同意」，且必须滑到最底部才可点；内容一屏放得下时直接算看完 |
| **调用方法** | `onDismiss()`；确认按钮走调用方传入的 `onConfirm` |
| **关闭后结果** | 只点开 / 关闭不算同意。首次同意或政策更新时，必须滑到底点「我已看完，同意」才记 `WellStore.setPrivacyAgreed(ctx, PRIVACY_VERSION)`（已登录用户同时清掉红点）。普通查看（默认参数）关闭即可 |

正文开头有一个「先看结论」的底色框（一句话：默认单机、只有自己填了服务器才同步；应用不内置任何更新站点或反馈页地址；不放广告、不卖数据、不接统计或画像类 SDK），随后是 11 节：

| 节 | 标题 |
| --- | --- |
| 01 | 这份政策管什么 |
| 02 | 谁来处理你的信息 |
| 03 | 会处理哪些信息 |
| 04 | 信息用来做什么 |
| 05 | 信息存在哪里、保存多久 |
| 06 | 谁会看到你的信息 |
| 07 | 你的权利 |
| 08 | 我们如何保护信息 |
| 09 | 未成年人保护 |
| 10 | 政策更新与联系我们 |
| 11 | 其他说明 |

文件头注释解释了这份文本的定位：

> 写的是这个 App「实际怎么做」，不是通用模板：单机可用、零第三方 SDK、自建服务器时数据在部署者手里。
> 改代码时如果处理方式变了（比如以后加了崩溃上报、或者删数据的方式变了），这份文本必须跟着改——写在界面上却和实现对不上，比没有政策更糟。
> Well-1.0 第 1 版，文本由 AI 生成，按当前实现整理。

**当前第 1 版的要点**：

| 范围 | 现在的写法 |
| --- | --- |
| 数据在谁手里 | 默认只在本机；只有填了自己 / 朋友部署的服务器才会同步；开发者不运营任何服务器，也拿不到其中的数据 |
| 更新与反馈 | 应用不内置任何站点地址：填了「更新站点地址」才向该站点查版本（请求只带版本号与 `android` 标识）；「反馈页地址」单独选填，留空时「我的」页不显示「问题反馈」入口；打开反馈页时会附带 `ver` 与 `os` 参数 |
| 手机端凭据 | 通行证、密码散列、手机号、身份码用 AndroidKeyStore 的 AES-256-GCM 密钥加密后落盘（`AppCipher.kt`）；登录 / 注册 / 注销只允许 `https://` 或本机 `127.0.0.1` |
| 反馈与注销 | 提交到自建反馈页面的内容不在数据服务器上；注销只删数据服务器上的那份反馈 |
| AI 生成标明 | 标题副标题下与第十一节「其他说明」都写明本政策文本由 AI 生成 |

**收集范围**：按应用当前实现逐项列明（账号信息、记录数据、照片与相机、随手记与聊天、时间时区、你填写并主动提交的反馈、服务器上的网络来源 IP）；没有广告、统计或画像类第三方 SDK，也不会收集未列出的信息。
政策更新提醒：未登录时在登录页看到「服务政策有更新」，必须滑到底点「我已看完，同意」；已登录时不弹窗，只在「我的」页「服务政策」行和底部「我的」图标上亮红点，同样要滑到底点同意后红点才消失。

**一条硬规矩**：改政策正文必须同改 `PRIVACY_VERSION`（`data/Store.kt`）与标题栏的生效日期；版本号一变，`privacyAgreed()`（`privacyVersion >= PRIVACY_VERSION`）就会让所有用户重新确认一遍。（`PRIVACY_VERSION = 1`；旧值 `true` / `false` 一律按 1 计，不会把老用户挡在门外）。

**一处数字要分清**：第二、八节写的是客户端行为「PBKDF2-HMAC-SHA256，10 万轮迭代 + 16 字节随机盐」（`Identity.hashPassword`）；
**服务端接受写入的上限是 20 万轮**（`MAX_ITERATIONS = 200_000`，6.3），校验时最多按 200 万轮（`MAX_VERIFY_ITERATIONS`）算。
政策描述的是客户端算法，不是服务端允许的范围。

---

#### 5.9.12 `UpdatePanel.kt` — 0 个面板，5 种对话框 + 1 个单例

这个文件里没有面板，只有 `AlertDialog` 和一个**不在 ViewModel 里的状态单例** `UpdateUi`。单独讲它，是因为它是全工程唯一的
「界面状态不走 ViewModel」的例子。

##### 5.9.12.1 `UpdateUi` / `UpdateCenter`

`class UpdateUi` 里 10 个 `mutableStateOf` 字段：`show` / `checking` / `info` / `latestName` / `error` / `downloading` /
`progress` / `installError` / `needsPermission` / `handedOff`。为什么这么做，类注释原文：

> 放在一个单例里而不是 ViewModel：弹窗要同时挂在主界面（`WellApp`）、入口在「我的」页，两处隔得远，
> 走一个共享状态比往 ViewModel 里塞一堆临时字段更省事，也不会被切账号清掉。

`object UpdateCenter` 是编排者，持有 `private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)`。
三条硬规矩写在注释里，逐条都能在代码里找到：

| 规矩 | 代码位置 |
| --- | --- |
| ① 只在冷启动查一次（每次打开 App 一次，无节流） | `shouldAutoCheck(autoOn = WellStore.autoUpdate(app), hasBase = base.isNotBlank())`（纯函数、有单测）；由 `WellApp` 的 `LaunchedEffect(Unit)` 触发；没填站点或关了开关直接返回，**一个请求都不发** |
| ② 自动查的失败与「已最新」一律静默 | `when (r) { is Newer -> 弹；else -> Unit }` ——注释：「启动时弹一句『没查到』纯属添堵」 |
| ③ 下载完直接调系统安装器 | `handOff(app, dest)` 用 `FileProvider` 给 `content://` URI + `ACTION_VIEW` |

**「查哪个站」是参数**（`base: String = ""`，默认空 = 未配置；不再有内置站点）：

| 调用点 | 传的 base |
| --- | --- |
| `WellApp` 冷启动自动查 | `UpdateCenter.autoCheck(ctx, vm.updateBase)` |
| 我的页「检查更新」 | `UpdateCenter.check(ctx, vm.updateBase)` |
| 传参默认值 | `""`（空 = 未配置）——所有调用点都显式传 `vm.updateBase`，避免任何一处悄悄落回固定地址 |

`UpdateCenter` 还有一个 `private var lastBase: String = ""`：存「这次检查用的站点」，
给「看这一版改了什么」那个按钮用——它在弹窗里，拿不到 ViewModel。`openDetail` 在 `lastBase` 为空时直接返回；
没检查过之前不会去任何站点。

`autoCheck` / `check` 都不写「上次检查时间」、也没有 6 小时节流：`shouldAutoCheck` 只判断「配置了站点 + 用户开了自动检查」，两条都满足就在冷启动发一次查询；失败与「已最新」均静默。

##### 5.9.12.2 五态对话框

| 形态 | `when` 分支条件 | 按钮 |
| --- | --- | --- |
| 没允许安装 | `ui.needsPermission` | 「去设置」→ `ACTION_MANAGE_UNKNOWN_APP_SOURCES`；「知道了」 |
| 正在查 | `ui.checking` | 「知道了」（点了就关，后台继续查——**结果会丢**，见第 8 章第 10 条） |
| 有新版本 / 下载中 / 失败 | `ui.info != null \|\| ui.downloading \|\| ui.installError.isNotBlank()` | 「下载并安装 / 正在下载… / 再试一次」；「看这一版改了什么 ›」（`info != null` 且未下载时）；「以后再说」 |
| 没查到 | `ui.error.isNotBlank()` | 「知道了」；正文加一句「不影响你用：任务和打卡本来就不需要联网。」 |
| 已是最新 | `ui.latestName.isNotBlank()` | 「知道了」；正文按版本比较分两种说法（一样 / 「更新站点上是 X，不比你这台新」） |

##### 5.9.12.3 装之前先验签名

`UpdateCenter.verifyApk(app, file)` 做两件事：包名比对 + **签名比对**。注释原文：

> 光比对包名不够：别人可以做一个包名相同、签名不同的包。比对签名才挡得住「下载被换成一个改过的包」——
> 尤其是这条链路最后一步是交给系统安装器，用户看到系统界面时很容易直接点「安装」。

不过 `getPackageInfo(..., GET_SIGNATURES)` 和 `getPackageArchiveInfo(..., GET_SIGNATURES)` 都是**已废弃**的 API
（API 28+ 推荐 `GET_SIGNING_CERTIFICATES`），代码里用 `@Suppress("DEPRECATION")` 压住了警告。
这一段在 Android 13+ 上仍能工作，但**未确认**在未来的 targetSdk 上是否还有效——列入第 8 章第 11 条。

---


## 第 6 章 服务端 `server.mjs`

`server/server.mjs`，**3900 行**，零第三方依赖（只用 `node:http` / `node:fs` / `node:crypto` / `node:path` / `node:url` / `node:os`），`API_VERSION = 7`，`SERVER_VERSION = "Well-1.0"`（与客户端同号）。
同一个 `server/` 目录里还有两个启动脚本：

| 文件 | 行数 | 干什么 |
| --- | --- | --- |
| `server.mjs` | **3900** | 服务端本体（LF）。同目录多一个运行期 `images/` 目录放图片文件 |
| `启动服务器.cmd` | 44 | Windows 双击入口（GBK 编码；里面有「可选配置」段，见 6.1.5 闸门 1） |
| `start.sh` | 25 | Linux / macOS 启动脚本（先切到脚本所在目录，再 `exec node server.mjs`） |
| `data.json` | —— | 运行时数据。**`backups/` 是自动备份目录**（`DX_BACKUP_DIR` 默认） |

**当前阶段**（文件头原话）：默认 `DX_HOST=0.0.0.0`（`server.mjs` 文件头常量区），
也就是**绑全部网卡**——手机要能直接连，就不能只听 `127.0.0.1`。外网部署要么在前面挂 HTTPS 反向代理
并把 `DX_HOST` 收窄成 `127.0.0.1`，要么走「对外模式」（`DX_PUBLIC=1`，见 6.1.4）。

> **行号口径**：本章的 `server.mjs:行号` 只做「大概在哪一带」的参考，**定位以符号名为准**。文件是 **LF**。


### 6.1 启动与配置

#### 6.1.1 环境变量（核心 10 个 + 11 个运维开关 = 21 个）

> 下面拆成两张表：核心表（10 个）+ 运维表（11 个）。`server.mjs` 里读 `process.env.DX_*` 的地方有 24 处、
> 21 个不同的变量（`DX_PUBLIC_URL` 与 `DX_ADMIN_KEY` 被读了两次）。

**核心 10 个**

| 变量 | 默认 | 作用 | 要注意的地方 |
| --- | --- | --- | --- |
| `DX_HOST` | **`0.0.0.0`** | 监听地址 | 默认就对局域网开放。外网部署建议收窄成 `127.0.0.1` + 反向代理 |
| `DX_PORT` | `8787` | 端口 | |
| `DX_DATA` | 同目录 `data.json` | 数据文件路径 | 自检脚本靠它指到临时目录 |
| `DX_TRUST_PROXY` | 未设 | 置 `1` 才信 `X-Forwarded-For` | 注释：「这个头谁都能伪造，所以只在明确知道前面有自己搭的代理时才信」。**`DX_PUBLIC=1` 会等价打开它** |
| `DX_CORS_ORIGIN` | `''` | 填了才加 `Access-Control-Allow-*` 头 | 默认空 = **不加任何跨域头**，「否则任意网页都能拿你的服务器当探针」 |
| `DX_LOGIN_RATE` | `20` | 每来源每分钟登录次数 | 自检脚本会调高，避免用例互相挤掉 |
| `DX_DEBUG` | 未设 | 置 `1` 让拒绝日志带完整原因 | 默认**只记「拒绝」两个字**，原因里常带昵称 |
| `DX_PUBLIC` | 未设 | 置 `1` = 声明「这台机器对外」，触发三条强制闸门（6.1.4） | 不设也能跑，只是它会以为「只有本机能访问」，打印的地址和链接都是本机地址 |
| `DX_PUBLIC_URL` | 未设 | 对外地址，如 `https://well.example.com`；启动时打印、管理页绝对链接用它 | **不能是 `http://`**（对外模式下直接拒绝启动） |
| `DX_NO_ASK` | 未设 | 跳过启动时那个「要不要对外」的交互提问（给 systemd / 计划任务用） | 无人值守部署必须设，否则启动会停下来等输入 |

**为什么默认监听是 `0.0.0.0`**：数据线方案去掉之后，
手机只能通过网络连电脑；只听环回 = 手机永远连不上。代价是「装完就等于绑了全部网卡」，
所以启动日志会把每个网卡的「本机地址：http://…」都打出来（`lanAddresses()`，调用在 `:2772`），
让部署者能直接抄一个能用的地址——而不是在一堆 `192.168.x.x` 里猜。
注释原文（`:86-88`）还留了另一条口径：「现在前面一定有一层反代 / 隧道 / 容器端口映射，
默认值必须让那层转得进来，否则外面根本连不上。」

**11 个运维开关**（「全部有默认值，什么都不设就是最省事的那套」——头部注释）

| 变量 | 默认 | 作用 | 行 |
| --- | --- | --- | --- |
| `DX_BACKUP` | 开（`!== '0'`） | 置 `0` 关掉自动备份 | `:333` |
| `DX_BACKUP_DIR` | `<数据目录>/backups/` | 备份目录 | `:334` |
| `DX_BACKUP_INTERVAL_H` | `6` | 多久备一份；`0` = 每次写盘都备（测试用） | `:335` |
| `DX_BACKUP_KEEP` | `14` | 最多留几份，超了删最旧的 | `:336` |
| `DX_LOG` | 开（`!== '0'`） | 置 `0` = 日志不落文件（控制台照打） | `:224` |
| `DX_LOG_DIR` | `<数据目录>/logs/` | 日志目录（`server-YYYY-MM-DD.log`） | `:225` |
| `DX_LOG_KEEP_DAYS` | `14` | 日志留几天；`0` = 不清 | `:227` |
| `DX_ADMIN_KEY` | 未设 → 同目录 `admin-key.txt`，没有就自动生成 | 管理页口令 | 读入 `:399`；闸门 1 单独查环境变量 `:529` |
| `DX_ALLOW_CODES` | 未设 = 不限制 | 身份白名单，逗号分隔、大小写随意 | `:577` |
| `DX_CHAT_KEEP_DAYS` | `90` | 聊天和通知留几天；`0` = 不清理 | `:593` |
| `DX_PRUNE_INTERVAL_H` | `24` | 清理（聊天通知 + 过期日志）多久一次；`<=0` 按 24 小时算 | `:605` |

> 那 24 处读点里，`DX_PUBLIC_URL` 被读了 3 次（`:496` / `:497` / `:498`），
> `DX_ADMIN_KEY` 被读了 2 次（`:399` 取值、`:529` 闸门判定）——**这是有意的重复**，理由是闸门必须看
> 环境变量而不是看「已经解析出来的 `ADMIN_KEY`」（见 6.1.5）。别把它当冗余合并掉。

#### 6.1.2 写死在代码里的 20 个常量

| 常量 | 值 | 含义 | 行 |
| --- | --- | --- | --- |
| `URGE_COOLDOWN_MS` | `30_000` | 同一人对同一伙伴两次「鼓励 / 夸奖」的最小间隔 | 94 |
| `MAX_MESSAGES` | `2000` | 全库通知条数上限，超了丢最旧的 | 95 |
| `MAX_CHATS` | `5000` | 全库聊天条数上限 | 96 |
| `MAX_FEEDBACK` | `2000` | 反馈条数上限 | 98 |
| `TOKEN_TTL_MS` | `30 天` | 通行证有效期（每次使用续期） | 100 |
| `RATE_LIMIT` | `600 / 分钟` | 每来源全局限流 | 102（窗口 `RATE_WINDOW_MS` 在 103） |
| `PARTNER_RATE_LIMIT` | `10 / 分钟` | 「加伙伴」按**发起人**单独限流 | 112 |
| `MAX_USER_TASKS` | `5000` | 单账号任务条数上限 | 119 |
| `MAX_USER_CHECKINS` | `50_000` | 单账号打卡条数上限 | 120 |
| `MAX_USER_POINTS` | `50_000` | 单账号扣分记录上限 | 121 |
| `LOGIN_MAX_FAILS` | `10` | 同一「身份码 + 来源 IP」连错几次锁 | 125 |
| `LOGIN_LOCK_MS` | `10 分钟` | 锁多久 | 126 |
| `MAX_ITERATIONS` | `200_000` | **写入**散列时的迭代次数上限 | 134（注释 127–133） |
| `MAX_VERIFY_ITERATIONS` | `2_000_000` | **校验**散列时的迭代次数上限 | 148（注释 136–147） |
| `API_VERSION` | `7` | 接口版本（Well-1.0 一条接口未删未改；`/ping` 与登录/同步回包里的 `apiVersion` 仍是它） | 222 |
| `SERVER_VERSION` | `'Well-1.0'` | 服务端版本号，与客户端 `APP_VERSION` 同号；写入 `/ping` 回包 `version`、启动横幅「Well-1.0 · 服务器 已启动」、只读管理页副标题「服务端版本 Well-1.0 · 接口版本 7」 | 231 |
| `LOGIN_GLOBAL_MAX_FAILS` | `20` | 总账：合计错几次 | 1078 |
| `LOGIN_GLOBAL_MIN_SOURCES` | `2` | 总账：至少几个不同来源 | 1079 |
| `SAVE_RETRY_MS` | `5_000` | 写盘失败后多久重试 | 702 |
| `CRASH_WINDOW_MS` / `CRASH_MAX` | `60_000` / `10` | 60 秒内连出 10 次未捕获异常就退出 | 821 / 822 |
| `server.requestTimeout` | `60_000` | 单请求超时（Node 默认 300 秒太长） | 2667 |

> 这张表的行号是精读时记下的（`grep -n "^const …"`），后续有位移，以常量名为准。
> `LINGER_MS` / `LINGER_MAX_BYTES` 两个常量不在表里，见 6.6.6。

**两个迭代次数上限为什么必须不同**——这是本文要重点解释的一处：

| 常量 | 谁读它 | 回答的问题 |
| --- | --- | --- |
| `MAX_ITERATIONS = 200_000` | `strongEnoughHash()`（写入侧） | 「**别人**能不能让我算 200 万轮？」——他发什么我就算什么，所以必须封顶。注释给了实测：10 万轮 25ms、200 万轮 248ms，「改一下散列串里的数字就能让一个请求占住事件循环四分之一秒，几十个请求就把所有人的同步堵死」 |
| `MAX_VERIFY_ITERATIONS = 2_000_000` | `verifyPassword()`（校验侧） | 「**库里已经存着的**散列得能验出来」——轮数是历史事实。注释记了事故：两者耦合在同一个常量上时，把上限从 200 万降到 20 万**直接锁号**，库里 `v2.300000.…` 的账号用正确密码也登不上（QA 实测） |

一句话：**写入侧防放大，校验侧保兼容，两个数不能合并。**

#### 6.1.3 启动时干的三件事

```js
const db = emptyDb()      // { users: {}, messages: [], chats: [], requests: [], feedback: [] }
loadDb()                  // ① 读 data.json，读坏走 quarantineCorrupt        ← 模块加载期，:688
rebuildTokenIndex()       // ② 把 token → id 建进 Map（loadDb 之后立刻执行）  ← :975
server.listen(...)        // ③ 起 HTTP；启动日志打印监听地址、数据文件、已登记身份数、弱散列提示  ← :2879
```

> **这张图要补一句**：`listen` 前面还多了 `boot()` 那一段（问地址 → 三条闸门），
> 完整时序见 **6.1.6**。`loadDb()` / `rebuildTokenIndex()` 都在 `boot()` **之前**（模块加载期），
> 所以「闸门拦住启动」并不等于「数据没被读过」——闸门拦的是对外服务，不是碰数据盘。

`loadDb()` 里有一处必须单独挡的判断：

```js
if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) { quarantineCorrupt('内容不是一个 JSON 对象'); return }
```

注释：「`typeof [] === 'object'`、`![]` 也是假，所以数组必须单独挡一次。内容为 `[]` 时原来不进隔离分支，
原文件留在原地，150 毫秒后就被空库覆盖 —— 和 S1 要消灭的『静默覆盖』是同一个坑，只是入口换成了数组。」
自检里有三条断言专门验这个（`data.json` 内容为 `[]` → 改名留档、原位置不再有、留档内容是原样的 `[]`）。

#### 6.1.4 公网部署：服务器怎么知道「自己的地址叫什么」

**先说结论**：服务进程自己永远只看见明文 HTTP、只知道自己监听在 `HOST:PORT`——
域名、证书、DNS、TLS 全在它前面那扇门上。所以「我的对外地址是什么」**必须由部署者告诉它**，
否则启动打印和管理页链接全是本机地址。软件只做三件事（注释原文 `server.mjs:429-433`）：

> 1. 把部署者填进来的对外地址**校验 + 归一化**（填错了当场说清楚，别等他上线之后自己猜）；
> 2. 公网模式下强制几条不能省的底线（口令、https、真实来源 IP），过不了就**不启动**；
> 3. 把它打印成「手机请填：…」，让用户直接抄进 App。

而「不申请证书、不开 TLS、不碰 DNS」这一句是**刻意的边界**（`:430`），不是没做完。

**头部注释里这三个变量的原文**（`server.mjs:36-46`）：

```js
// 公网部署（域名 / 证书 / 反向代理由部署者自己做，软件负责把域名用起来）
//   DX_PUBLIC=1                    声明「这台服务器上公网了」。会强制三件事：
//                                    ① 必须显式设 DX_ADMIN_KEY（自动生成的 admin-key.txt 和口令在一个抽屉里）；
//                                    ② DX_PUBLIC_URL 必须是 https://（App 对 http + 域名是直接拒绝的）；
//                                    ③ 等价 DX_TRUST_PROXY=1（限流按 X-Forwarded-For 的第一段算，别让所有人共用一个额度）。
//   DX_PUBLIC_URL=https://域名      对外地址，启动时打印成「手机请填：<这个>」，并据此拼管理页链接。
//                                  只填它、不设 DX_PUBLIC 是允许的（只是想让打印出来的地址好抄一点）。
//   DX_NO_ASK=1                    启动时不要问「对外域名」那一句（systemd / Docker 里本来就自动不问）
// 只读管理页：…（没设 DX_PUBLIC 时启动会打印口令；
// 公网模式只打「管理口令：已设置（DX_ADMIN_KEY）」，口令就是你自己设的那串）。
```

| 变量 | 作用 | 不设会怎样 | 声明行 |
| --- | --- | --- | --- |
| `DX_PUBLIC=1` | 声明「这台机器对外」，触发三条强制闸门 | 它以为自己只服务本机，管理页链接、启动提示都写本机地址 | `:491` |
| `DX_PUBLIC_URL` | 对外地址（归一化后存进 `PUBLIC_URL`） | 窗口只显示「本机地址：…」，用户不知道手机该填什么 | 读环境变量 `:496-502` |
| `DX_NO_ASK=1` | 跳过启动时那句交互提问 | systemd / 计划任务里启动会挂在等输入上（见 6.1.6） | `:2713` |

**所有路径都先过 `normalizePublicUrl(raw)`（`server.mjs:452-469`）**，它是**纯函数**：只判断、
不打印、不退出（注释 `:440` 明写「单测靠它」）。六个边界各是什么行为：

| # | 边界 | 行为 | 依据 |
| --- | --- | --- | --- |
| 1 | 前后空白 | `raw.trim()` 掉。注释：「从 YAML、`.env`、聊天窗口里复制来的值经常带换行和空格」 | `:453` |
| 2 | 空串 / 非字符串 | 返回 `{ ok: true, url: '' }`——**空值不算错误**（没配域名就是这样），`url === ''` 表示「没设」 | `:453-454` |
| 3 | **尾部斜杠** | `src.replace(/\/+$/, '')` 全去掉（连着好几个也去）。留着的话拼管理页会变成 `https://a.com//admin` | `:456` |
| 4 | 解析不出 / 协议不对 / **没有域名** | 三种 `why`：`'parse'`（`abc`、`http://`）、`'protocol'`（`ftp://x`）、`'host'`（`http://` 后面是空） | `:458-465` |
| 5 | **端口** | **保留**。`:8443` 这种自建反代很常见，「抹掉就等于把用户指到别的服务上」 | `:466-468` 用 `u.host` 重拼 |
| 6 | 账号密码 / 路径 / 查询 | `https://u:p@host` 的 `u:p` **丢掉**（`u.host` 里没有它）；路径与查询保留但尾部斜杠去掉 | `:467-468` |

归一化后的拼法是 `` `${u.protocol}//${u.host}${path}${u.search}` ``（`:468`）——**域名统一小写**
（`URL` 解析器行为），`u.pathname === '/'` 时空串（`:467`）。**所有比较与拼链接都用归一化之后的值**，
不要拿原始环境变量直接拼。

非法时：`explainPublicUrl(why)`（`:472-476`）翻成一句人话，`rejectPublicUrl()`（`:483-488`）
打三行中文错误（哪里错 / 为什么 / 怎么改）然后 `process.exit(1)`。**走 `log()` 而不是 `console.log`**
的理由在注释里（`:480-481`）：「这类问题是**事后要复盘**的（『昨天它为什么自己退了』），日志文件里得有。」

> **手输错了不 exit，环境变量错了才 exit**：`rejectPublicUrl` 只在**模块加载期读环境变量**时用
> （`:496-498`）；交互提问那一支是「提示一句、照常启动」，理由写在 `boot()` 里（`:2866-2870`）：
> 「重启一次服务器不该由一次手滑决定」。这个区别改错了，就是「填错一个字母服务器再也起不来」。

#### 6.1.5 `DX_PUBLIC=1` 触发的三条强制闸门

`enforcePublicMode()`（`server.mjs:520-554`）。**第一行是总开关**：`if (!PUBLIC_MODE) return`（`:521`）——
所以这个函数无条件调用也是安全的，不设 `DX_PUBLIC` 时它是空操作。

| # | 闸门 | 判定 | 不满足 | 报错文案（`log` 出去的原文，节选） |
| --- | --- | --- | --- | --- |
| 1 | 必须**显式**设 `DX_ADMIN_KEY` | `!String(process.env.DX_ADMIN_KEY \|\| '').trim()`（`:529`）→ `exit(1)`（`:542`） | **拒绝启动** | `公网模式（DX_PUBLIC=1）但没有设 DX_ADMIN_KEY。` / `不设的话，口令会被自动生成到数据目录的 admin-key.txt（…）——` / `那等于把口令和钥匙放在同一个抽屉里…` |
| 2 | `DX_PUBLIC_URL` 不能是 `http://` | `PUBLIC_URL.startsWith('http://')`（`:545`）→ `exit(1)`（`:550`） | **拒绝启动** | `公网模式（DX_PUBLIC=1）但 DX_PUBLIC_URL 是 http:// 开头：…` / `App 对「http + 域名 / 公网 IP」是直接拒绝的（客户端 Net.kt:307）——填 http 的域名根本连不上，` |
| 3 | 等价开启 `DX_TRUST_PROXY=1` | `TRUST_PROXY = true`（`:553`） | ——（不拦，只强制打开） | 无 |

**闸门 1 的两个细节，改这里最容易改坏**：

1. **看的是环境变量，不是 `ADMIN_KEY`**（注释 `:522`）——因为 `ADMIN_KEY` 可能来自自动生成的
   `admin-key.txt`（`resolveAdminKey()` 在 `:425`，模块加载期就跑完了）。查 `ADMIN_KEY` 的话，
   「自动生成」和「你自己设的」分不出来，闸门等于没设。
2. **报错必须给「两条并列的改法」**（`:524-528`）：主路径之一是**双击
   `启动服务器.cmd`**，那些用户照做 `DX_ADMIN_KEY=$(openssl rand -hex 16)` 是做不到的——那是 bash 语法，
   cmd 里不认。所以文案里 Linux / Docker 一条（`:534-536`），Windows 一条指到**具体文件、具体那一行**
   （`:537-540`：记事本打开「启动服务器.cmd」找「===== 可选配置 =====」那段，删掉 `rem`），
   还补了 `setx` 那条必须「重开一个窗口」的坑（`:539-540`）。**这两条是并列的，不是备选**——
   删掉 Windows 那条，正是把已经修掉的那个断裂又装回去。

**闸门 2 只在「填了地址且是 http」时拦**（`:544` 注释）：没填 `DX_PUBLIC_URL` 时不拦，
那一档在启动打印里给警告（`:2775-2777`）。所以 `DX_PUBLIC=1` + 不填地址 是**允许启动**的。

**闸门 3 是把 `TRUST_PROXY` 从 `const` 改成 `let` 的唯一理由**（`:171-179`）。注释给了安全性论证：
「赋值发生在 `server.listen` 之前，而它只在**请求处理时**被读（`clientIp` / `requestProto`），
所以在这里改是安全的；`const` 改成 `let` 就是为了这一处。」

**白名单不阻断**（`:517-518`）：`DX_ALLOW_CODES` 为空**不是**闸门，只影响「谁能登记」。
公网模式下启动打印会警告（`:2814-2817`）：「公网环境下没设 DX_ALLOW_CODES：任何人都能在这台服务器上
登记一个新身份，把这里当他自己的后端用。」——**警告，不是拒绝**，因为有人就是要对朋友开放一台。

**`requestProto()` / `requestHost()` 的边界（最容易改坏的一处）**

```js
function requestProto(req) {          // :1208-1215
  if (TRUST_PROXY) {
    const p = String(req.headers['x-forwarded-proto'] || '').split(',')[0].trim().toLowerCase()
    if (p === 'https' || p === 'http') return p
  }
  // 直接在 Node 里终结 TLS 的部署（本项目不支持，但别在这里撒谎）
  return req.socket && req.socket.encrypted ? 'https' : 'http'
}

function requestHost(req) {           // :1222-1228
  if (TRUST_PROXY) {
    const fwd = String(req.headers['x-forwarded-host'] || '').split(',')[0].trim()
    if (fwd) return fwd
  }
  return String(req.headers.host || `127.0.0.1:${PORT}`)
}
```

| 事实 | 说明 |
| --- | --- |
| 只在 `TRUST_PROXY` 为真时读转发头 | 和 `clientIp()`（`:1189-1195`）**同一条纪律**：「这个头谁都能伪造，所以只在明确知道前面有自己搭的代理时才信」（`:1187`） |
| 取第一个逗号段 | 多级代理时 `X-Forwarded-Proto` 可能是 `https, http`，只认最左那段 |
| 取不到就按 `http` | `requestProto` 的兜底（`:1214`）就是「没有反代时这个默认值是对的」；`requestHost` 兜底成 `127.0.0.1:PORT`，**绝不留空**（空的话拼出来是 `https:///admin`，看着像 bug，`:1219-1221`） |
| **唯一的消费点** | 管理页那一行「本页地址」：`adminHtml(origin)` 形参（`:2272`）、模板里的 `${origin.proto}://${origin.host}/admin`（`:2369`）、调用点 `adminHtml({ proto: requestProto(req), host: requestHost(req) })`（`:2588`） |
| **绝不参与鉴权** | 注释 `:1219` 原话：「只用来拼管理页那一行『本页地址』，不参与任何鉴权判断」。来源判定仍然只走 `clientIp()`。**把这两个函数接进鉴权（比如「带了这个头就当内部请求」），等于给任何人开一条伪造通路** |

为什么非要有这一行（`:2260-2262`）：公网部署时用户是从 `https://域名/admin?key=…` 进来的，
页面里只写相对路径**复制不出来**一个能发给自己的链接；而写死 http 又会在「只有 443 开着」的域名上点不通。
`:2587` 的注释也点了一句：「公网部署里『本页地址』写成 http 会点不通」。

#### 6.1.6 启动顺序红线：先问地址 → 再校验 → 最后 `listen`

```js
async function boot() {                              // :2861-2880
  const asked = await askPublicUrl()                 // ① 问（不 TTY 就不问）
  if (asked.answer) {
    const parsed = normalizePublicUrl(asked.answer)  // ② 归一化
    if (!parsed.ok) {
      log(`  [提示] 「${asked.answer}」${explainPublicUrl(parsed.why)}，没有采用。`)   // :2870 手滑不 exit
    } else {
      PUBLIC_URL = parsed.url
      PUBLIC_MODE = true                             // 手输了域名 = 他显然要在外网用
    }
  }
  enforcePublicMode()                                // ③ 三条闸门（不通过 → exit(1)）
  server.listen(PORT, HOST, onListening)             // ④ 最后才监听  :2879
}
boot().catch((e) => { log(`[错误] 启动失败：…`); process.exit(1) })   // :2882-2887
```

注释原文（`:2857-2859`）：

> **顺序不能动：先问 → 再校验 → 最后 listen。**
> 校验必须在 listen 之前是硬要求：公网模式配错了（没口令 / 填了 http）要**起不来**，
> 而不是「起来了但所有人都连不上」—— 后者用户只会以为是 App 或手机的问题。

**为什么「起来了但连不上」比「起不来」糟**（`:435-437`）：症状是**App 一个请求都连不上**，
用户在手机上看到「未连接服务器」，然后去查 WiFi、重装 App、怀疑手机坏了。这个错必须在服务端当场拦住。

**完整的启动时序**——`loadDb()` 和 `rebuildTokenIndex()` **不在 `boot()` 里面**，
它们是**模块加载期**的顶层语句，早于提问：

```
模块加载（import 之后立刻跑）
  :90-179    读环境变量：HOST / PORT / DATA_FILE / TRUST_PROXY(let) / 各种运维开关
  :187-425   运维段（日志 / 备份 / 白名单 / resolveAdminKey）——必须在 loadDb 之前就绪（TDZ，:189-191）
  :496-502   若设了 DX_PUBLIC_URL：normalizePublicUrl → 非法就 rejectPublicUrl → exit(1)
  :688       loadDb()              ← 读 data.json，读坏走 quarantineCorrupt
  :975       rebuildTokenIndex()   ← 把 token → id 建进 Map
  ~:2667     server.requestTimeout = 60_000
  :2882      boot()                 ← 从这里才进入上面那段四步
```

**`loadDb()` 在闸门之前跑，这是有意的**：`enforcePublicMode()` 里那句「admin-key.txt 在数据目录的哪里」
要打印绝对路径（`:531` 用的是 `join(DATA_DIR, 'admin-key.txt')`，`DATA_DIR` 在 `:205` 由 `DATA_FILE` 推出来），
而数据目录、备份目录、日志目录都是模块加载期就绪的。
反过来说：**闸门拦不住已经读进来的数据**——它拦的是「不许对外服务」，不是「不许碰数据盘」。

**`process.stdin.isTTY` 为 undefined 时为什么不问**（`askPublicUrl` 的 skip 条件，`:2713`）：

```js
const skip = PUBLIC_MODE || !!PUBLIC_URL || process.env.DX_NO_ASK === '1'
             || !(process.stdin && process.stdin.isTTY)
```

注释把它列为「五条硬约束」的第 1 条（`:2701-2702`）：

> **非 TTY 一律不问**：systemd / docker / 自检脚本的管道里 `process.stdin.isTTY` 是 undefined。
> 这时候 readline 会一直等输入，服务**永远起不来**，而日志里一个字都没有。

其余四条（`:2703-2707`）：`DX_NO_ASK=1` 不问；已设 `DX_PUBLIC` / `DX_PUBLIC_URL` 不问（「他要表达的都表达完了」）；
**任何异常都只打一行提示然后照常启动**（这一问「不该有把服务器变成起不来的能力」）；
`readline` 的 `close` 也要接住（终端被关掉 / EOF 时不给回调，Promise 会永远悬着）。
`SIGINT` 也接住了（`:2734`）——「Ctrl+C 停在问答里：当『回车』处理。不接住的话它会把进程直接杀掉，
用户看到的就是『窗口一闪就没了』」。

**启动打印的分流**（`onListening()`）。地址这一块的注释就是
「一个服务器只有一个地址」的定稿口径：

| 情况 | 打印什么 | 行 |
| --- | --- | --- |
| 设了 `DX_PUBLIC_URL` | **只打一行** `手机请填：${PUBLIC_URL}`——「服务器只有一个地址，不给第二个」 | `:2773-2774` |
| 公网模式但没填地址 | `[注意] 公网模式但没设 DX_PUBLIC_URL：手机请填你自己的域名（https://…）` + 一行解释 | `:2775-2777` |
| 都不是（默认） | 每个网卡一行 `本机地址：http://<ip>:<port>   （网卡：<name>）`；找不到网卡就 `http://<本机 IP>:<port>`；末尾补一句「要让别人也能用，设 DX_PUBLIC_URL=…」 | `:2778-2787` |

> 不在 `DX_PUBLIC_URL` 那行后面再补「同一 WiFi 也可以填：http://192.168…」——
> 注释专门写了为什么（`:2765-2766`）：「那等于教用户走一条产品不支持的路径，而且在反向代理后面
> 那条地址其实根本连不上」。**别把它加回来。**
>
> 只听回环（`DX_HOST=127.0.0.1`）时**不打「本机地址」**（`:2769`、`:2771-2772`）——网卡地址连不上，那是假话。

**管理口令那一行：非公网打全串，公网只打「已设置」**

| 模式 | 打印 | 行 |
| --- | --- | --- |
| 公网 | `管理口令：已设置（DX_ADMIN_KEY）` + `管理页：<base>/admin（地址后面加 ?key=你的 DX_ADMIN_KEY）` | `:2833-2836` |
| 非公网 | `管理口令：${ADMIN_KEY}（打开 http://<host>:<port>/admin?key=${ADMIN_KEY}）` | `:2837-2840` |

它**故意走 `console.log` 不走 `log()`**（注释 `:2822-2825`）：口令是一把钥匙，而日志文件「是要被
打包、贴工单、发给别人看的东西」；控制台那一份关掉窗口就没了。**公网模式连口令一起不打印**（`:2827-2830`）：
「公网部署的控制台输出会被 `docker logs` / journald / 云主机的『查看实例日志』长期留存，
甚至被截进工单 —— 把钥匙主动写进去没有收益，只有风险。」需要点进去时自己去拼地址。

**改这里会坏哪里**

| 你想改 | 会连带坏 | 为什么 |
| --- | --- | --- |
| 把 `enforcePublicMode()` 挪到 `listen` 之后 | 配置错的进程会先占住 8787、对外可连几毫秒到几秒 | 那中间来一个请求就是一次用错配置的交互，而且部署者第一反应是去查「端口被占了」 |
| 把闸门降级成「警告」 | 等于替部署者签字同意「先这样上线」 | 和 `quarantineCorrupt` 同一条理由（6.6.2） |
| 删掉 `!process.stdin.isTTY` 这个判断 | systemd / docker / CI 里服务器**永远起不来**，日志里一个字都没有 | 这是「卡在启动界面不动」的经典事故 |
| 把 `requestProto` / `requestHost` 的结果接进鉴权或限流 | 任何人都能伪造一条通路 / 一个额度 | 这些头谁都能伪造；来源判定只能走 `clientIp()` |
| 把 `TRUST_PROXY` 改回 `const` | 闸门 3 直接报 TypeError（对 const 赋值）或静默不生效 | `DX_PUBLIC=1` 的唯一实现方式就是给它赋值 |
| 在「手机请填」后面补一句局域网地址 | 教用户走一条产品不支持的路径 | 客户端拒存 127/8（2.1.6）；反代后面那条地址根本连不上 |


### 6.2 接口清单

#### 6.2.1 全部 15 个接口

路由写法不是 `pathname === '/api/x'`，而是**先剥前缀再查表**：

```js
if (req.method !== 'POST' || !path.startsWith('/api/')) return send(res, 404, ...)
const name = path.slice(5)          // '/api/'.length === 5
const fn = api[name]
if (!fn) return send(res, 404, { ok: false, error: '没有这个接口' })
```

所以核对接口数要数 `api` 对象里的键，不是数 switch 分支。
`api` 对象一共 **15 个键**（`sync` / `poll` / `register` / `login` / `requestPartner` / `respondRequest` / `removePartner` /
`urge` / `chat` / `feedback` / `imageUpload` / `imageGet` / `imageDelete` / `clear` / `deleteAccount`），另有两个不需要通行证的 GET 地址（见下）。
下表「行」列是精读时记下的各接口函数**声明那一行**，后续版本有位移，**以接口名为准**。

| # | 接口 | 行 | 方法 | 要通行证 | 请求里必须的字段 | 回包要点 |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | `/api/sync` | 1710 | POST | 登记过的身份**必须**带 | `me{id,code?,nickname,…}`、`token?`、`tasks?`/`checkIns?`/`points?` + 各自 `*Hash`、`since?`、`today`/`now`/`tz`、`apiVersion?` | `token`、`partners[]`、`messages[]`、`chats[]`、`requests[]`、`outgoing[]`、`hashes{}`、`hasPw`、`hasPhone`+`phoneHash`、`apiVersion`、`serverTime`、`serverCopy{tasks,checkIns,pointsToday,pointsTotal,partners}`，必要时 `quota`/`quotas` |
| 2 | `/api/poll` | 1848 | POST | 要 | `token`、`since`（客户端传 `pollSince`） | **只有七样**：`token`、`chats[]`、`messages[]`、`requests[]`、`outgoing[]`、`serverTime`，加路由统一加的 `ok`。**没有 partners / hashes / hasPw / apiVersion / quota** |
| 3 | `/api/register` | 1875 | POST | **不要**（这就是建号的入口） | `me{id,code,nickname,…}`、`password` **明文**、`apiVersion?`、`tz?`、`pointsSince?` | `token`、`id`、`existed`、`apiVersion` |
| 4 | `/api/login` | 1931 | POST | 不要（这就是换证的入口） | `code` 或 `phone`，加 `password` 明文；`pw?`（客户端新算的散列） | `token`、`profile`、`tasks`、`checkIns`、`points`、`pointsSince`、`share`、`apiVersion` |
| 5 | `/api/requestPartner` | 2021 | POST | 要 | `by`（`code`/`phone`）、`key` | `requested`、`accepted`；互相同意时还带 `nickname` 与 `partner` |
| 6 | `/api/respondRequest` | 2055 | POST | 要 | `requestId`、`accept` | `accepted`、`nickname`；同意时还带 `partner` |
| 7 | `/api/removePartner` | 2084 | POST | 要 | `partnerId` | `nickname` |
| 8 | `/api/urge` | 2097 | POST | 要 | `toId`、`kind`（`praise`/`urge`）、`line`、`text`、`clientId?` | `at` |
| 9 | `/api/chat` | 2114 | POST | 要 | `toId`、`text`（≤200 码点）、`clientId?` | `id`、`at` |
| 10 | `/api/feedback` | 2133 | POST | 要 | `text`（≤2000 码点）、`version`、`platform` | `id`、`at` |
| 11 | `/api/clear` | 2164 | POST | 要 | 无（认的是 token） | `cleared: true`；积分起算日 `pointsSince` 重置为**服务器本地日期** `dayStr(new Date())`（北京时间 0–8 点不会再写成 UTC 的昨天） |
| 12 | `/api/deleteAccount` | 2192 | POST | 要 | `password` 明文 | `deleted: true`（同时删名下头像与任务图片） |
| 13 | `/api/imageUpload` | 2336 | POST | 要 | `id`（6~64 位字母数字下划线连字符）、`kind`（`avatar`/`task`）、`data`（JPG 的 Base64） | `id`、`kind`、`size`、`at`；只收 JPG、单张 ≤800KB、每账号 ≤60MB |
| 14 | `/api/imageGet` | 2394 | POST | 要 | `id` | `id`、`data`（Base64）、`at`；非本人按伙伴 + 任务查看许可 + 图片确实在对方任务里核权限，不满足统一「看不到这张图片」 |
| 15 | `/api/imageDelete` | 2424 | POST | 要 | `id` | `deleted: true`（幂等）；只能删自己的；删头像时清 `avatarImage` 并从任务 `images` 摘掉 |

`/api/sync` 与 `/api/poll` 共用两个函数：`sinceMsOf(body)`（游标解析，坏值 = 从头拉）和 `collectFanout(user, sinceMs)`（四份列表的收集）。**不许各写一份**——两套逻辑必然漂移，改一处忘另一处，表现是「同步能拿到消息、poll 拿不到」这种只在真机上才看得见的问题。

`/api/poll` 的限流和 sync 共用 `rateOk(ip)`（`600 次 / 60 秒 / IP`）。单设备稳态是 poll 12 次/分 + sync 最多 12 次/分 ≈ 24 次/分，占 4%；同一个 NAT 下约 25 台设备同时在前台才碰到上限。所以没有为 poll 单开一个额度。

另有两个**不需要 POST** 的地址：

| 地址 | 方法 | 行为 |
| --- | --- | --- |
| `/ping` 或 `/` | GET | 过全局限流后回 `{ ok: true, name: 'well-server', version: 'Well-1.0', time }`；**不回 users 数量** |
| 任意其他路径 | 任意 | 404 + `{ ok: false, error: '没有这个接口' }` |

`/ping` 那条注释值得抄下来：

> `ping` 也过限流，而且放在限流判断**之后**：以前它在限流之前就应答，等于留了一个免费、不计数、每次都写日志的探针。
> 顺便不再回 users 计数——「这台服务器上有多少个身份」不用对外说。
> Well-1.0 起回包多一个 `version: SERVER_VERSION`（`"Well-1.0"`），方便部署者一眼核对服务端跑的是哪一版；不涉及任何身份或数据。

#### 6.2.2 客户端与接口的一一对应

`Net.kt` 里正好 12 个函数，与上表严格一一对应：
`sync` / `poll` / `register` / `login` / `requestPartner` / `respondRequest` / `removePartner` / `urge` / `chat` / `feedback` / `clear` / `deleteAccount`。
`Net.kt` 的类注释写「只有两个接口：`/api/sync`（同步 / 第一次登记）和 `/api/login`（换手机恢复）」——
这句是**按重要性**说的，不是按数量，容易误读。实际是 12 个（第 8 章第 12 条）。
** `register` 才是「第一次登记」**，`sync` 不再是建号入口（只对老服务端还留着那条隐式建号路径）。

#### 6.2.3 统一回包与三种特殊标记

```js
send(res, 200, { ok: true, ...result })                                  // 成功
send(res, 200, { ok: false, error: msg, ...flags })                      // 业务失败
send(res, 413, { ok: false, error: tooBigMessage }, { Connection: 'close' })  // 包太大
```

**业务失败也回 200**，靠 `ok: false` 区分。这是全工程的一条约定：HTTP 状态只表示「服务器接到没有」，
`ok` 表示「这件事做成没有」。三种特殊标记由 `fail(msg, flags)` 带出来：

| 标记 | 含义 | 客户端反应 |
| --- | --- | --- |
| `auth: true` | 通行证无效 / 过期 / 被顶掉 | 清 token，要求重新登录 |
| `kicked: true` | 同一账号在别的手机登录了 | 弹「这个账号在另一台手机上登录了」（5.1.7） |
| `needFull: true` | 指纹对不上，需要整份重传 | 下一轮不带哈希、整份推上去 |

还有一条**永远回 200 但带 `quota`** 的路：某类记录超限时，服务器不写这一类、但照常回其它数据（6.4.3）。


### 6.3 身份、通行证与密码

#### 6.3.1 单设备登录：一次只留一张证

```js
const issueToken = (u) => {
  const t = randomBytes(24).toString('hex')          // 48 个十六进制字符 = 192 位
  const now = Date.now()
  u.tokens = [{ t, at: now, exp: now + TOKEN_TTL_MS }]   // 整份替换，不是 push
  tokenIndex.set(t, u.id)
  return t
}
```

注释原文：「**一个账号永远只留最新的一张**（单设备登录，这是有意的设计）：在另一台手机上登录，原来那张立刻作废——
那台手机的同步会收到 auth 失败 + kicked，界面上弹『这个账号在另一台手机上登录了』。
不做成多张并存，是因为两台手机同时在线会互相覆盖数据（谁最后同步谁赢），比『后登录的把前一个挤下去』更难解释。」

`userByToken` 走索引 + 回查两步，注释把「为什么索引不能当真相」写清了：

> **命中后仍然要回查 `u.tokens`**：索引只是一份缓存，真正的数据在用户对象上（另一台手机登录会整份换掉 tokens，注销会删掉用户，索引都可能滞后）。

#### 6.3.2 `sync` 的四种进门情况

| 情况 | 判据 | 结果 |
| --- | --- | --- |
| 全新身份 | `userById(id)` 为空 | 直接 `upsertUser` 登记 + 发新证 |
| 登记过、带了正确证 | `userByToken(body.token)` 命中 | 续期（`exp` 往后推 30 天），继续 |
| 登记过、没带证 / 证无效 | `userByToken` 为 null | **抛** `{ auth: true, kicked: true }`：「这个账号在另一台手机上登录了，请重新登录」 |
| 登记过、带的证属于**别人** | `byToken.id !== id` | 抛 `{ auth: true }`：「登录已失效，请重新登录」 |

第二行那条的注释解释了一个曾经的漏洞：

> 以前的写法对没设密码的老账号直接放行，而身份编号在伙伴之间是天然公开的（`partnerView` 里就带着），
> 等于任何人报上对方的编号就能把身份整个覆盖、再领走一张通行证。
> **也不能在这里「密码散列对得上就补发」**：否则被顶下线的那台手机自己又签一张，两台手机就会来回互踢，谁也停不下来。

#### 6.3.3 密码：三种格式、两侧上限、假散列

| 格式 | 结构 | 谁产生 | 现状 |
| --- | --- | --- | --- |
| `v1.<djb2 36进制>.<长度>` | 无盐、弱 | 早期客户端 | **只作为历史数据校验，永不接受写入**；`reportWeakHashes()` 在启动时数还剩几个 |
| `v2.<迭代次数>.<盐>.<散列>` | PBKDF2-HMAC-SHA256、32 字节、base64url | 当前客户端 | 唯一接受的写入格式 |

写入闸 `strongEnoughHash(s)` 四条全过才收：v2 四段齐全、`iter ∈ [100000, MAX_ITERATIONS]`、盐 ≥ 20 字符、散列 ≥ 40 字符。
注释把两个下限的理由写了：「`v2.100000.A.A` 这种糊弄串一旦写进库，这个账号从此永远登录不上（真密码用 1 个字符的盐算不出那个 1 字符散列），
而且客户端那边一点异常都看不出来——比『密码错』更难查。」

不合格**不抛错**，只保留服务器原值：「不抛错，别因为一个字段打断整次同步」。

`DUMMY_PW_HASH` 是一个**永远匹配不上**的假散列，用来给「查无此人」这条快路径**配平耗时**：

> 以前 `if (!u)` 几微秒就返回，而账号存在时要跑 10 万轮 PBKDF2（30-80 毫秒）。这点差异隔着网络也统计得出来，
> 于是 `/api/login` 又变回了「这个手机号 / 身份码有没有在用」的探针。

#### 6.3.4 登录失败的两本账

| 账 | 键 | 触发 | 为什么 |
| --- | --- | --- | --- |
| 单来源账 | `身份码\|来源IP` | 同一个 IP 对同一个身份错 10 次 → 锁 10 分钟 | 挡爆破 |
| 总账 | `*身份码` | **≥ 2 个不同来源**合计错 **20** 次 → 锁 10 分钟 | 挡「换 IP 继续试」 |

总账为什么必须同时要求「来源数 ≥ 2」和「次数 ≥ 20」，注释写得很清楚：

> 只按次数卡 10 次的话，**一个 IP 连错 10 次**就把总账填满，本人换到别的网络用自己的正确密码也进不去。
> 所以总账多两个条件：来源数 ≥ 2 且次数 ≥ 20。

还有一条白名单：「本人最近活跃过的那个 IP 只看单来源账，不受总账影响」（`isLoginLocked` 里 `owner.lastIp === ip` 直接返回 false）。

`noteLoginFail` 的顺序也是设计的一部分：「先看满没满，再记——这样『第 10 次』仍然回『密码不对』，第 11 次才提示锁定」。

三条失败路径回**同一句话**（`wrongMsg = "这个${label}或密码不对"`），而且都必须**真算一次假散列**：

| 分支 | 代码 | 为什么也要算 |
| --- | --- | --- |
| 查无此人 | `if (!u) { verifyPassword(DUMMY_PW_HASH, pw); ... }` | 配平耗时 |
| 没设过密码 | `if (!u.pw) { verifyPassword(DUMMY_PW_HASH, pw); ... }` | 配平耗时 + 「不能单独给它一句『这个号没设过密码』，那等于告诉对方『这个身份存在，只是没锁门』」 |
| 密码不对 | `if (!verifyPassword(u.pw, pw))` | —— |

而且第一条和第二条**失败计数也照记**：注释「不计的话，这种账号连试十几次都不锁，『永远不锁』本身就又成了一个『这个号存在但没设密码』的判据」。


### 6.4 同步：增量、指纹与配额

#### 6.4.1 `applyDelta` 的三分支

```js
function applyDelta(user, body, field, max, legacy = false) {
  const hash = str(body[`${field}Hash`], 64)
  if (Array.isArray(body[field])) {            // ① 带了数组 = 整份覆盖
    if (list.length > max) { ... }             //    超限走 6.4.3
    user[field] = list; user[`${field}Hash`] = hash
    return
  }
  if (hash && hash !== (user[`${field}Hash`] || '')) throw fail('数据版本对不上，需要完整同步一次', { needFull: true })  // ②
  // ③ 什么都没带 = 没变化，直接返回
}
```

| 分支 | 客户端发什么 | 服务器做什么 |
| --- | --- | --- |
| ① 整份覆盖 | `tasks: [...]` + `tasksHash` | 存数组 + 存指纹 |
| ② 只报指纹 | 只有 `tasksHash`（没数组） | 与库里的比：**对得上就确认没变；对不上就 `needFull`** |
| ③ 什么都没带 | 既不数组也不指纹 | 什么都不做 |

指纹是 **FNV-1a 64 位、16 位小写十六进制**，和客户端 `SyncHash.fnv1a` 是同一套算法（注释原文），
所以 `sync` 回包里的 `hashes` 可以被客户端直接比对。这个算法同时用来给手机号做指纹（`fnv1a('phone:'+phone)`），
注释：「用来给手机号做『能比较、但反推不回去』的指纹：同步回复里只回指纹，不回明文」。

#### 6.4.2 增量下发：`since` 的 1 秒回退

```js
const since = typeof body.since === 'string' ? Date.parse(body.since) : NaN
const sinceMs = Number.isNaN(since) ? -Infinity : since - 1000
```

`- 1000` 是必要的：`since` 用的是上一轮的 `serverTime`，如果两条消息落在同一毫秒，`Date.parse(m.at) < sinceMs`
会把刚好在边界上的那条漏掉。往回退 1 秒，代价是可能重复下发一两条，客户端按 `id` 去重（`items(lines, key = { it.id })`）。
`Number.isNaN` 时不设下界 = **从头带**，老客户端或坏数据都能工作。

#### 6.4.3 配额：跳过这一类，不拒绝整次

三个上限：任务 5000、打卡 50000、扣分记录 50000。超限后的行为**按对面是谁分成两条路**：

| 客户端 | 判据 | 行为 | 理由 |
| --- | --- | --- | --- |
| 新 | `clientVer >= 2` | 跳过这一类、`noteQuota(...)`，其余字段照常处理，回包带 `quota` + `quotas` | 「截断等于悄悄丢掉用户的记录（不可接受），而整次拒绝会让聊天、伙伴、通知一起停摆」 |
| 老 | `clientVer < 2` | **在动任何数据之前**抛 `LEGACY_OVER_QUOTA`，整包打回 | 见下 |

老客户端必须继续 `throw` 的理由（注释原文，这是全章最重要的一段之一）：

> 早期客户端的 `pushOnce` 成功分支无条件写 `ackedTasks = hashes.tasks`，它们又完全不知道 `quota`/`quotas` 这两个键 ——
> 给它们「跳过」的结果是：界面显示「同步成功」、那批记录**永远到不了服务器**、而且下一轮指纹对得上就不再重传
> （QA 实测：老客户端 × 新服务端，5 轮后服务器 `tasks = 0`）。那是把「看得见的失败」换成「看不见的丢数据」，方向反了。

而 `assertLegacyQuotaFits(body)` 必须在 `upsertUser(me)` **之前**调用，否则那句话说出去就是假的：

> `upsertUser(me)` 会先把昵称这些字段改进内存，然后 `applyDelta` 才抛错 —— 内存里那份改动会挂在那儿，
> 下一次任何请求触发的 150 毫秒延迟存盘就把它写下去了，于是「这次的内容都没有保存」变成假话（自检里实测过一次：昵称落了盘）。

`noteQuota` 为什么记**全部**而不是第一条：

> 以前只记第一条，结果是「两类同时超限」时客户端只能暂停一类：它按第 1 条暂停 `checkIns`，下一轮 `tasks` 照常上行 →
> 服务器又报 `tasks` → 客户端改停 `tasks`，`checkIns` 又上行…… 两类交替、每次同步重传几 MB，提示还在两类之间横跳。

配额事实怎么传到界面：`sync` 回包 `quotas[]` → 客户端 `SyncParser` → `quotaPaused` 编码成 `field:limit:current` →
`vm.quotaNotice` 一段人话 → **通知面板顶部那条红框**（5.9.9.4 的 ②）。这条链路横跨三章，是第 7 章 7.3 的一部分。

#### 6.4.4 过渡期的三个回声

服务端有**三处**专门为老客户端保留的兼容代码，都带「等下个大版本删掉」的注释：

| 位置 | 行为 | 什么时候能删 |
| --- | --- | --- |
| `phoneForLegacy` | `clientVer < 2` 且本人有手机号 → 每轮回包带**明文** `phone` | 旧版客户端淘汰后 |
| `login` 里的 `phone` 回声 | 同上，登录回包里也带 | 同上 |
| `outgoing` 不带昵称 | 这是**永久**规矩（安全），不是兼容 | 不删 |

第二处的判据为什么是「对面是谁」而不是「这次带没带」，注释写了一个 6 轮的实测：

> 只按「带了才回声」的话，老客户端收到回声 → 下一轮以为服务器已经有了、就不带 → 回包里又没有 `phone` →
> 它又判定「服务器上没有」→ 再发。实测 6 轮是 `SEND+ECHO / ---- / SEND+ECHO / ----`，只把重传频率减半。

#### 6.4.5 自定义打卡周期：`cycle` / `cycleHistory`（API 7）

服务端有一整套和客户端 `Cycle.kt` 同口径的实现（注释都写着「和客户端 xxx 同口径」），全部是纯函数，便于 `selftest.mjs` 逐条断言：

| 位置 | 函数 | 行为 |
| --- | --- | --- |
| 常量 | `CYCLE_MIN_DAYS = 2` / `CYCLE_MAX_DAYS = 31` / `CYCLE_EARLY_MS = 20h` / `CYCLE_LATE_MS = 3h` / `CYCLE_MAX_SLOTS = 2000` / `CYCLE_MAX_HISTORY = 200` | 与客户端同值（`CYCLE_MAX_SLOTS` 是服务端防超大包的额外上限） |
| 清洗 | `cleanCycleConfig(raw)` | `from` 必须 `YYYY-MM-DD`、`days` 整数且在 2..31，否则返回 `null`（= 未配置）；`anchor` 夹到 1..days；`modeId` 截 64；槽位只留 `day` 合法、有 `taskId` 的，`time` 坏值兜底 `00:00`，`enabled !== false`；同一 `day@taskId` 留第一条，最多 2000 条 |
| 清洗 | `cleanCycleHistory(raw)` | 逐份清洗、同一 `modeId + from` 留先到的、按 `from` 升序、截最后 200 份 |
| 同步 | `applyCycleConfig(user, body, clientVer)` | **只有 `clientVer >= 7` 才处理**（老客户端不认识这两个字段，不能因为老客户端同步一次就把服务器上的周期设置抹掉）；带了 `cycle` 就整份换（空 / 不合法 = 没配置，删掉），带了 `cycleHistory` 就整份换 |
| 推算 | `ownerCycleConfigs(u)` / `cycleConfigForTaskAt(configs, taskId, date)` / `cycleDayAt(cfg, date)` | 历史 + 当前去重排序；某任务某天套用的快照（含该任务槽位且 `from <= date` 的最近一份）；循环第几天（早于 `from` 为 0） |
| 排班 | `cycleOccurrencesOn(cfg, tasks, date, tz)` / `cycleOccurrenceForTask` / `cycleSlotFor` | 只算开关开着、`kind === 'cycle'`、未归档、建任务当天及以后；每日时间按登记时区 `tz` 换算 `deadlineMs` |
| 今日页 | `cycleVisibleAt(configs, tasks, today, tz, nowMs)` | 对方「今日页」此刻会显示的那几次排班：向前后各看一天，`deadline - 20h <= nowMs <= deadline + 3h`（和客户端 `cycleVisibleAt` 同口径） |
| 连续 | `cycleStreakOf(u, task, configs, today, tz, nowMs)` | 当前连续：只数开关开着的计划日，迟到卡算有卡，补卡不算，窗口未结束不算断，超时断 |
| 伙伴视图 | `cycleItem(occ, rec)` + 6.5.3 | `done` 按这次「计划日」有没有打卡算；`late = !done && nowMs > occ.deadlineMs`；`deadline` 今天写 `HH:mm`、别的日子写 `MM/DD HH:mm`；图片仍取今天上传的那组 |
| 登录 | `api.login` 回包 | `cycle: u.cycle ? cleanCycleConfig(u.cycle) : null`、`cycleHistory: cleanCycleHistory(u.cycleHistory)`（换手机恢复带回） |
| 清空数据 | `api.clear` | `delete me.cycle`、`me.cycleHistory = []`（周期设置属于任务侧内容） |

接入点是 `api.sync` 里 `applyDeletedCheckIns(...)` 之后那一行 `applyCycleConfig(user, body, clientVer)`（存盘前）；`login` / `sync` 回包带 `apiVersion: API_VERSION = 7`。


### 6.5 伙伴许可与伙伴视图

#### 6.5.1 许可的三种取值

```js
function shareOf(v) {
  const out = { global: s.global === true, points: s.points !== false, partners: {} }
  ...
}
const canViewTasks = (owner, viewerId) => {
  const s = shareOf(owner.share)
  return typeof s.partners[viewerId] === 'boolean' ? s.partners[viewerId] : s.global
}
```

| 字段 | 缺省 | 说明 |
| --- | --- | --- |
| `global` | `false`（**关**） | 总开关 |
| `partners[对方id]` | 不存在 | 单独设置过的按单独设置；没设过的落到 `global` |
| `points` | `true`（**开**） | 给不给伙伴看积分。缺省 true：没有这一项的旧客户端读到缺省也保持原来的行为（任务和积分本来同一个开关） |

`shareOf` 的写法有一处防御：`s.global === true` 而不是 `!!s.global`——库里存过 `"false"` 这种字符串时，
`!!"false"` 是 `true`，会把「关」读成「开」。

#### 6.5.2 `partnerView` 的四个出口

| 情况 | 返回 | 客户端看到 |
| --- | --- | --- |
| 没许可（`canViewTasks` 假） | `{ ...head, streak: 0, tasks: [], lastActive: '', tasksHidden: true }` | 「TA还没开放任务和积分」；**积分、连续天数、最近动态一概不给** |
| 许可见任务、不给积分（`points` 为假） | `{ ...head, pointsHidden: true, streak, tasks, lastActive }` | 「积分未共享」；`points` 键**整个不存在**（不是 0） |
| 许可见任务与积分 | `{ ...head, points: u.score.total, streak, tasks, lastActive }` | 正常显示 |
| 永远是 head 的部分 | `id` / `nickname` / `avatarColor` / `avatarEmoji` | —— |

`points` 不下发 0 的原因（注释原文）：「不下发 0 —— 0 会被显示成『TA 0 分』，那是假话。」

**身份码不下发**：`head` 里没有 `code`。注释：「它是登录凭据的一半，伙伴没必要知道。
要加一个人，让对方自己把码告诉你，而不是从伙伴列表里翻出来。」

#### 6.5.3 伙伴任务的三种筛选

`partnerView` 遍历 `u.tasks` 时按类型分两条：

| 类型 | 条件 | 说明 |
| --- | --- | --- |
| `todo` | `!t.dueDate \|\| t.dueDate > today` → **跳过**；且 `rec && rec.date !== today` → 跳过 | 只显示「到期日 ≤ 今天」且（没做或今天做过）的 |
| 其它（每日） | 有 `weekdays` 且不含今天是周几 → 跳过；`createdAt` 的本地日期 > 今天 → 跳过 | 后者防「未来才建的任务提前出现」 |
| 两种都 | `t.archived` → 跳过 | |
| `cycle` | 只发 `cycleVisibleAt(...)` 算出的「此刻在显示窗口里的那几次排班」（6.4.5），每次一条；休息日、没排班、窗口已过的一律不发；连续天数用 `cycleStreakOf` 取最大值 | 周期任务的 `done` 按计划日查 `taskId@date`，一条任务可能同时出现多行（跨天的提前 / 迟到窗口） |

每条的字段：`title`（`clip 60`）、`color`、`done`、`late`（`!done && nowMin > toMinutes(deadline)`）、`deadline`、`doneAt`。
注意 `late` 用的是**看的人**的钟（`clock.nowMin`）：客户端把自己的 `today`/`now`/`tz` 报上来，服务器拿它算超时。

#### 6.5.4 三个「不给真名」的出口

三个「不给真名」的出口是同一句话的三个落点：

| 出口 | 现在的行为 | 注释原文 |
| --- | --- | --- |
| `sync` 回包的 `outgoing[]` | 只有 `{ id, toId, at }`，**不带昵称** | 「发一条申请 → 再同步一次」就能把任意身份码 / 手机号换成真名，配合枚举就是一份通讯录 |
| `requestPartner` 的成功回包 | `{ requested: true, accepted: false }`，**不带昵称** | 「输一个号码，就能换一个真名」 |
| `respondRequest` 的**拒绝**通知 | 写 `fromName: '对方'` | 「申请人只要让目标点一下『拒绝』，就能把号码换成真名」 |

而**同意**之后可以给真名：「那时双方已经是伙伴，给真名是对的。」

`requestPartner` 被单独限流到 10 次/分钟，也是因为它是唯一「会如实告诉你这个号有没有人用」的入口：

> 而「找不到这个人」这句不能改成「申请已发出」——输错号的人会以为发出去了，白等一场。所以只能压速度。

#### 6.5.5 鼓励与聊天的四条约束

| 约束 | 代码 | 值 |
| --- | --- | --- |
| 必须是伙伴 | `if (!isPartner(me, to.id)) throw` | 两种接口都有 |
| 鼓励冷却 | 找 `db.messages` 里最后一条同方向的非 `result` 消息 | `URGE_COOLDOWN_MS = 30 秒` |
| 鼓励正文长度 | `line` 走 `str(200)`；`text`（拼好的整句）走 `clip(300)` | 码点 |
| 聊天正文长度 | `clip(body.text, 200)` | 码点，和客户端 `takeCodePoints(200)` 对齐 |

`clip` 与 `str` 的区别在第 2 章已讲（码点 vs UTF-16 单元）。这里补一句服务端的注释：

> `slice` 数的是 UTF-16 单元，emoji 占两个。客户端按码点放行 200 字，服务端要是按单元切 200，一条 150 个 emoji 的聊天会被砍成 100 个，
> 而且截断点落在代理对中间时末位是孤立代理（`U+D83D`），接收端显示成方块。


### 6.6 落盘与容灾

#### 6.6.1 四层

| 层 | 函数 | 做什么 | 失败时 |
| --- | --- | --- | --- |
| ① 立刻写 | `flushNow()` | `writeDb()` 直接写，返回 true/false | 返回 false，调用方回滚（只有注销用它） |
| ② 攒 150ms | `save()` | `setTimeout(attemptSave, 150)`，多次调用只排一次 | —— |
| ③ 一次尝试 | `attemptSave()` | 写成功就清 `saveFailed`；失败**5 秒后重试** | 「写盘异常绝对不能往外抛：这个回调跑在定时器里，抛出去就是未捕获异常，Node 会直接结束进程」 |
| ④ 原子写 | `writeDb()` | 写 `.tmp` → `renameSync` → `chmodSync 0600` | 抛给上层 |

`chmod 0o600` 在 Windows 上是**假的**，注释主动承认了：

> **Windows 上这一层等于没有**：`mode: 0o600` 和 `chmodSync` 在 NTFS 上都只影响只读位，
> 同机器的其他本地账号仍然能直接打开 `data.json` 读到全部明文。需要真隔离就把它放在单独的 Windows 用户下跑，或者用 BitLocker。
> 故意不去调 `icacls`：那会在别人的机器上改 ACL，出问题时比「没隔离」更难收拾。

#### 6.6.2 读坏了的处理链

```
loadDb() → JSON.parse 失败 / 不是对象 / 是数组
        → quarantineCorrupt(why)
        → renameSync(data.json → data.json.corrupt-<时间戳>)
             ├─ 改名成功 → 打两行警告，从空库启动
             └─ 改名失败 → 打三行错误，process.exit(1)   ← 拒绝启动
```

为什么「连改名都失败就拒绝启动」（注释原文）：

> 带着一个还能救的文件启动，等于替用户签字同意覆盖它。

#### 6.6.3 注销的「副本 + 回滚」

```js
const prev = db
db = JSON.parse(JSON.stringify(db))   // 改副本
... 删人、删引用、删聊天、删通知、删申请、删反馈 ...
if (!flushNow()) { db = prev; rebuildTokenIndex(); throw fail('服务器暂时写不进磁盘，账号还在，稍后再试一次') }
rebuildTokenIndex(); save()
```

注释解释了这个结构的必要性：

> 以前是直接改内存再写盘：写盘失败时内存里已经删干净了，而这个请求回的是「账号还在，稍后再试一次」——
> 从删完到失败返回之间那段时间，所有请求都以为这个人不存在（伙伴列表、聊天、申请全乱），而后台的重试定时器还会把这份坏内存写进磁盘。

**唯一用 `flushNow` 的接口就是 `deleteAccount`**，理由写在函数注释里：「注销不能只写内存：写不下去就得回失败，否则用户以为删了、重启又冒出来。」

#### 6.6.4 未捕获异常的熔断

```js
process.on('uncaughtException', (e) => {
  ...
  if (crashTimes.length >= CRASH_MAX) { console.log('60 秒内连出 N 次未捕获异常，内存状态不可信，退出。'); process.exit(1) }
})
```

注释里那句「用『不崩』换『静默写坏』」是全章最精炼的一句：

> 异常要是发生在 `db` 改到一半，内存就已经是不可信状态了，而后台的 `attemptSave` 会隔 5 秒把这份坏内存写进 `data.json`，
> 等于用「不崩」换「静默写坏」。所以口径是：短时间连续出错说明不是偶发，退出让外面的守护重启。

#### 6.6.5 请求体的两道闸

| 闸 | 判据 | 动作 |
| --- | --- | --- |
| 声明就超 | `content-length > limit` | **一个字节都不等**，立刻回 413 |
| 边读边数 | `size > limit` | 立刻回 413 |

回 413 的顺序不能反：先 `send(413, ..., { Connection: 'close' })`，再 `req.resume()` 把剩余数据读掉丢弃。
注释：

> 顺序不能反：先把响应写出去（`Connection: close`），再 `resume()` 把剩余数据读掉丢弃 —— 反过来先断流，
> 客户端只会看到 ECONNRESET，等于退回 R1 之前的毛病。

> **这两步之间还有第三步**：`send()` → **`lingerClose(req, res)`** → `req.resume()`
> （`server.mjs:2509-2519`）。只做「写完 + resume」还是会被 RST 吞掉，为什么见 **6.6.6**。

包体上限按接口给（`server.mjs:2619`，`name === 'sync' ? 24MB : 4MB`）：`sync` 24 MB，其余 4 MB。
24 MB 是算出来的（注释 `:2612-2618`）：「5 万条打卡 8.35MB + 5 千条任务约 1MB + 5 万条扣分约 5MB ≈ 14MB，
留到 24MB 才有余量」（原来 4MB，2.39 万条打卡就撞上）。

#### 6.6.6 `lingerClose()`：413 回包为什么还会丢

**症状**（自检里偶发的 `TypeError: fetch failed / ECONNRESET`，`/api/sync` 撞 24MB 上限之后
紧接着那一次 `/api/login`）。注释把现场数据抄在 `server.mjs:2424-2432`：

```
服务端 conn close: bytesRead=65348 bytesWritten=570 destroyed=true
客户端同一个请求:  bytesRead=280（整句 413 有 570 字节）sawResponse=false → ECONNRESET
```

**服务端写了 570 字节，客户端只读到 280 字节**，然后连接被重置。注释的总结（`:2434`）：
「也就是『人话已经写出去了，却被自己这一下 RST 吃了』。」

**机理一句话**：`Connection: close` 让 Node 在响应一刷出去就 `socket.destroySoon()`
（`:2426-2427`）——而这个时刻对端那 24MB 请求体才发出来 65KB（TCP 慢启动），
内核接收队列里全是没读的数据。**带着未读数据 `close()`，内核发的不是 FIN 而是 RST**；
RST 一到，对端内核会把还没被应用读走的那截响应一起丢掉（`:2427-2429`）。

`req.resume()` 想干的就是把剩余数据读掉，但「Node 在响应 `finish`
之后立刻 destroy，`resume()` 根本没机会把它读完」（`:2435-2437`）。毛病一直在，只是撞上的概率跟微秒级的时序有关。

**做法跟 nginx 的 `lingering_close`（2009 年就有）一样**（`:2439-2440`）：回完包不立刻关，
先把对端还在发的数据读掉丢走，撑过一小段时间窗再关。

| 常量 | 值 | 定义行 | 作用 |
| --- | --- | --- | --- |
| `LINGER_MS` | `2000` | `:2451` | 最多陪着读 2 秒（时间为主，先到先关） |
| `LINGER_MAX_BYTES` | `64 * 1024 * 1024` | `:2452` | 最多读掉 64 MB（字节为辅，先到先关） |

> **2000ms 不往下调的理由**（`:2448-2449`）：「自检探针证明 200ms 就足够让响应完整到达，
> 剩下的余量是留给慢链路的 —— 413 恰恰是最需要『用户看到一句人话』的那条路径，弱网下不能省。」

**`lingerClose(req, res)`（`:2461-2490`）怎么接管这一次关闭**：

```
res.end() 之后、响应 'finish' 之前同步调用（这是唯一来得及的窗口）
  ↓
const destroySoon = sock.destroySoon      // :2464 先把 Node 原来那个存起来
sock.destroySoon = () => {                // :2478 临时替换掉
  if (req.complete) return destroySoon.call(sock)   // :2480 请求体已读完 = 内核没未读数据 = 不会 RST，照旧立刻关
  timer = setTimeout(finish, LINGER_MS)             // :2481 时间上限
  req.on('data', c => { drained += c.length; if (drained > LINGER_MAX_BYTES) finish() })  // :2482-2485 字节上限
  req.once('end', finish)                 // :2486 对端把剩下的一次发完 → 立刻关
  sock.once('close', finish)              // :2487 对端先断了 → 收尾（否则计时器白挂着）
  req.resume()                            // :2488 开始排空
}
  ↓
finish()（:2469-2477）：幂等（closed 标志）→ 清 timer → 摘监听 → **还原 sock.destroySoon**
                         → 调原来那个 destroySoon.call(sock)
```

三个关键点：

| 点 | 为什么 |
| --- | --- |
| **只替换这一条连接的 `sock.destroySoon`** | 注释 `:2459`：「只影响这一条连接，别的连接一概不碰」。它是实例属性，不是原型上的 |
| **`req.complete` 快路径**（`:2479-2480`） | 请求体已经读完时内核里没有未读数据，不会出 RST，没必要陪 2 秒 |
| **`finish` 必须还原 `destroySoon`**（`:2475`） | 不还原的话，这条 socket 上如果还有后续（keep-alive 复用的极端情况）会一直走 linger 分支 |

**`rejectTooBig()` 里 413 之后的顺序（`:2509-2519`）：**

```js
const rejectTooBig = () => {
  tooBig = true
  chunks.length = 0
  send(res, 413, { ok: false, error: tooBigMessage }, { Connection: 'close' })  // ① 先回包
  lingerClose(req, res)                                                      // ② 再接管关闭
  req.resume()                                                               // ③ 再排空
  const err = new Error(tooBigMessage)
  err.code = 'BODY_TOO_LARGE'
  err.replied = true      // 响应已经写出去了，上层别再发第二遍
  settle(reject, err)
}
```

**顺序不能反**（`:2412-2416` 的原文）：先把响应写出去（`Connection: close`），再 `resume()` 把剩余数据
读掉丢弃 —— 但光是「写完 + resume」并不够（Node 在 `finish` 之后立刻 destroy），
所以这一处还要配 `lingerClose`，顺序仍然是「**先回包、再读掉、最后才关**」。
「反过来先断流，客户端只会看到 ECONNRESET，等于退回 R1 之前的毛病。」
（`err.replied = true` 是给上层看的：别再发第二遍响应，否则 `ERR_STREAM_WRITE_AFTER_END`。）

**两个入口都会立刻 413**（`:2522-2529`）：`Content-Length` **声明就超了**（一个字节都不等，
`rejectTooBig()` 直接在 `:2529` 调用），或者边读边数越过上限。
不等声明的理由：一个「报 30MB、写 10MB 就停住」的客户端永远走不到上限那一步，
只能挂到 `requestTimeout`（60 秒，`server.requestTimeout = 60_000` 在 `:2667`）——客户端一直收不到人话。

**容量边界（给以后改限流的人）**——注释 `:2443-2447` 原话：

> linger 期间一条超限连接最多再读 [`LINGER_MAX_BYTES`] 且最多 [`LINGER_MS`]，
> 也就是「一条连接最多多陪你耗 2 秒 / 多丢 64MB」。实际能同时挂起多少条，
> 并不由这两个常数决定，而是由 `rateOk(ip)` 的每分钟额度兜着 —— 同一个 IP 发不出多少条超限请求，
> 所以挂起数是有上限的，不需要额外的连接池。**若将来把限流放宽（或对 413 这条路径单独免限流），
> 这里要一起看**：那两个常数就是那时唯一的护栏，别只改限流不改这里。

`rateOk(ip)` 在 `:1147`，额度是 `RATE_LIMIT = 600 / 60_000ms`（`:102-103`）。

> **为什么不是简单地把 413 换成 200**：那条 413 是客户端唯一能拿到「记录太多」这个事实的通路
> （见 6.4.3 的配额链路）。丢掉它，用户看到的就是「同步失败，原因不明」。
> 另外「措辞按接口给」（`:2418-2419`，X3）：`sync` 说「记录太多 → 先清理再同步」，
> 登录 / 聊天 / 反馈 / 注销根本没有「记录」这个概念——对这些接口说「再同步」只会让人莫名其妙。

**改这里会坏哪里**

| 你想改 | 会连带坏 | 为什么 |
| --- | --- | --- |
| 把 `lingerClose` 挪到 `send()` 之前 | 413 又会被 RST 吃掉，退回「同步失败原因不明」 | `res.end()` 之后、`finish` 之前是唯一来得及接管 `destroySoon` 的窗口 |
| 删掉 `req.complete` 那条快路径 | 每个 413 都白陪 2 秒；正常请求的关闭也会被拖慢 | 请求体读完时不可能出 RST |
| 放宽 `rateOk` 或给 413 免限流 | 挂起连接数失去上限 | 这两个常数只是「单条连接的上限」，总条数靠限流兜着 |
| 把 `LINGER_MS` 调到 100ms 以下 | 弱网 / 慢链路上 413 又收不全 | 注释 `:2448`：200ms 只够正常链路，余量是给弱网的 |


### 6.7 对外暴露面与实测规模

#### 6.7.1 默认对局域网开放，外网要靠前面的门

| 项 | 默认值 | 谁能访问 |
| --- | --- | --- |
| 监听地址 | **`0.0.0.0`**（`server.mjs:90`，注释 `:83-89`） | **同一网络里的任何设备**（家里的手机、宿舍的电脑、咖啡馆邻桌） |
| 公网可访问？ | 不会自动发生 | 还要路由器端口转发 / 云主机安全组 / 反向代理，缺一层就进不来 |
| CORS 头 | 不加（`CORS_ORIGIN` 默认空，`:185`） | 浏览器页面读不到响应 |
| 跨域预检 | `OPTIONS` 一律 204 | 但没有 `Access-Control-*` 头，等于没开 |
| 外网部署的推荐姿势 | `DX_HOST=127.0.0.1` + HTTPS 反向代理，或 `DX_PUBLIC=1`（6.1.5） | |

> **这条改动的真实风险要写清楚**：早先「只监听 `127.0.0.1`」是一层**便宜的安全**
> ——装完什么都不用做，外网进不来。现在装完默认就绑全部网卡（同一网络里的设备都能敲到 8787）。
> 所以部署时要自己把「防火墙规则要用 `-Profile Any`」「不要在公共 WiFi 上直接开着」讲清楚，
> 代码这边能做的只有：启动时打印真实的网卡地址（`lanAddresses()`）、对外模式强制三条闸门。
> **注意 `DX_PUBLIC=1` 不会替你改 `DX_HOST`**——它只管「口令 / https / 真实来源 IP」三件事，绑哪个网卡仍然是你自己填的。

#### 6.7.2 日志里不留敏感信息

| 位置 | 做法 | 原因 |
| --- | --- | --- |
| 请求日志的「谁」 | `sync` 记 `mask(nickname, 1)`；`login` 记 `mask(code/phone, 2)` | 「日志不写完整的身份码 / 昵称：日志会被分享、贴进工单，那等于泄露一批账号」 |
| 拒绝原因 | 默认只写「拒绝」，**`DX_DEBUG=1` 才写全文** | 「原因里常带对方的昵称（『你和 张三 已经是伙伴了』）……那等于泄露一批人的伙伴关系」 |
| 反馈 | 只存 `by: me.id` | 「身份码和昵称属于个人信息，反馈里用不上，没必要存」 |

`mask` 的实现：保留前 `keep` 位，后面补最多 6 个 `*`。所以「张三丰」会记成「张****」。

#### 6.7.3 五处内存表的清理

服务端有 5 个只增不减的 `Map`，每个都有对应的清理策略：

| 表 | 内容 | 清理时机 |
| --- | --- | --- |
| `hits` | IP → 全局计数 | 60 秒定时器，超过 2 个窗口就删 |
| `loginHits` | IP → 登录计数 | 同上 |
| `partnerHits` | 用户 id → 加伙伴计数 | 同上 |
| `loginFails` | 两本失败账 | `setInterval(..., 60_000)`，条目过期就删 |
| `tokenIndex` | token → 用户 id | 60 秒定时器，`userById(id)` 为空或 `u.tokens` 里没有这张证就删 |

`tokenIndex` 那条注释记了一个具体的泄漏路径：「每个账号每次重新登录 / 换手机都签一张新证，旧那张虽然已经从 `u.tokens` 里被顶掉了，
但索引里的『token → 身份编号』还留着……于是键越攒越多，长期跑下去内存被慢慢吃掉。」

#### 6.7.4 规模数字（实测）

| 指标 | 数值 | 来源 |
| --- | --- | --- |
| 接口数 | 15（`api` 对象 15 个键）+ 2 个 GET 地址（`/ping`、其他路径 404） | 6.2.1 |
| 协议版本 | `API_VERSION = 7`；客户端 `CLIENT_API_VERSION = 7` | `server.mjs` / `Model.kt` |
| 服务端源码 | **3900 行**（LF，md5 `205cee1ef8f1a5b021915124dbaf923e`） | `wc -l` / `md5sum` 实测 |
| 第三方依赖 | 0 | 只用 `node:` 标准库 |
| 客户端主源码 | 73 个 `.kt`（data 13 / domain 23 / service 2 / ui 34 / MainActivity 1） | 源码包 |
| 客户端单测 | **535 条**（data 78 / domain 453 / ui 4） | 0.5.1 |
| 源码包 | 159 个文件（源码 + 构建文件 + 服务端 3 个运行文件 + 文档 3 份 + LICENSE） | 源码包根目录 |

---

## 第 7 章 六条关键链路

每条都按「谁触发 → 经过哪几层 → 哪里会失败 → 失败后用户看到什么」写。层与层的边界在第 1 章 1.3 那节已经列过，这里只走一遍实际路径。


### 7.1 冷启动 → 首页

```
点图标
 └─ MainActivity.onCreate → setContent { WellTheme { WellApp() } }
     └─ WellApp: viewModel() → WellViewModel.init
         ├─ WellStore.load(application)        ← 读 SharedPreferences（整份 JSON）
         │   └─ 结果三态：Ok / Empty / Broken
         │        └─ Broken：原始内容另存 data.corrupt-<时间>，data 用空值，brokenDataBackup 记路径
         ├─ AccountStore.current(application)  ← 「现在是谁」
         └─ 读 well_pomo.xml（番茄钟单独一份）
     └─ WellApp 组合：
         ├─ LaunchedEffect(Unit) → UpdateCenter.autoCheck(ctx, vm.updateBase)   ← 填了更新站点且自动检查开着才查
         ├─ DisposableEffect 注册 ON_START/ON_STOP
         ├─ tab/chatWith/draft 从 vm.ui 取初值
         └─ 分支：
             chatWith != null → ChatScreen
             !hasIdentity    → WelcomeScreen
             否则            → Scaffold + 四个页面
```

| 失败点 | 用户看到 |
| --- | --- |
| 本地 JSON 读不出来 | 空白数据 + 「本地记录读不出来」弹窗（带留档路径），且**不覆盖**原文件 |
| 没有身份 | 停在 `WelcomeScreen`，底部 tab 都不显示 |
| 番茄钟上次在跑 | `pomo.started` 为真 → 今日页标题右侧胶囊立刻显示剩余时间；`PomodoroService` 由 ViewModel 恢复 |
| 自动检查更新失败 | **什么都不显示**（注释：「启动时弹一句『没查到』纯属添堵」） |

注意这一步**完全没有网络**：`startSync()` 要等 `ON_START` 才触发，而 `hasIdentity` 为假时它直接把状态置 `OFF` 返回；
**还有第二个早退**——`hasServer` 为假（单机模式）同样直接 `OFF`，连 poll 循环都不起。
所以「装了没填地址」和「填了地址但没登录」这两种状态，启动时都是 0 请求。

**但「0 请求」不等于「0 流量」**：填了「更新站点地址」且开着「自动检查更新」时，冷启动会向**使用者自己填的更新站点**查一次版本清单（`User-Agent: Well-1.0 (android)`，不带任何账号信息）；没填站点就一个请求都没有。
这条和用户的数据服务器无关，也是服务政策第 1 版专门交代的那一句（5.9.11.1）。


### 7.2 一次打卡

```
点 CheckDot（44dp 热区，视觉 26dp）
 └─ TodayScreen 的 onToggle
     └─ 每日栏：vm.toggleCheck(task.id, today)   待办/以后栏：vm.toggleTodo(task.id)
         └─ toggleCheck：
             ├─ 已有记录 → 全部删掉（同一 task+date 可能有多条？→ 用 filterNot 一次删净）
             └─ 没有记录 → newId() + isoNow() + isLateCheck(...) → pointsForCheck(task, late)
                 └─ commit(data.copy(checkIns = checkIns + draft))
                     ├─ data = next                       ← ① 上屏（Compose 立刻重组）
                     ├─ WellStore.save(application, next)  ← ② 落盘（整份 JSON 重写）
                     └─ syncSignal.trySend(Unit)           ← ③ 叫醒同步循环（quiet 时不发）
```

| 细节 | 说明 |
| --- | --- |
| 为什么点一下就好 | `commit` 里先改内存再落盘，没有「保存」按钮，也没有中间态（第 4 章 4.1.1） |
| 撤销怎么做的 | 同一个 `toggleCheck`：已有记录就删。**没有单独的 `undoCheckIn`**（附录 B 已记） |
| 分是怎么算的 | `pointsForCheck(task, late)`；迟到判定是 `isLateCheck(draft, task, effectiveSettle())` |
| 界面怎么变 | `animateItem()` 按 key 把这一行从「未完成」区平滑移到底部「已完成」区（5.2.1） |
| 落盘失败会怎样 | `WellStore.save` 内部捕获，界面照常（内存是准的），下次成功时一起写 |
| 同步会不会立刻跑 | 会——`syncSignal.trySend(Unit)` 让那个 `withTimeoutOrNull(5_000) { syncSignal.receive() }` 立刻返回 |


### 7.3 一轮同步

```
syncJob 循环（startSync 起，ON_STOP 停）
 └─ while (isActive) { pushOnce(); withTimeoutOrNull(5_000) { syncSignal.receive() } }
     └─ pushOnce(forceFull = false)
         ├─ 算三个指纹 SyncHash.ofTasks / ofCheckIns / ofMisses
         ├─ 决定带不带数组：hashes.tasks != d.ackedTasks → 带，否则只带指纹
         ├─ 减掉 suppressed（撞过配额的类，连指纹都不带）
         ├─ Net.sync(base, Wire.syncBody(...))
         │    └─ POST /api/sync（连 5s / 读 8s 超时）
         ├─ 若 !ok && needFull && !forceFull → 整套重传一次（bodyOf(full = true)）
         └─ ok → mergeSync(data, payload)
             ├─ quiet = true（这次写入不再触发下一轮，防死循环）
             ├─ 记 ackedTasks / ackedCheckIns / ackedPoints
             ├─ 对 hasPw / hasPhone+phoneHash（服务器那份丢了要补传）
             └─ 处理 quotas：撞了就暂停，降了就解除（两个条件缺一不可）
```

| 失败点 | 界面 | 下一轮 |
| --- | --- | --- |
| 连不上 / 超时 | 消息页右上「未连接服务器」红字；`syncState = ERROR` | 5 秒后再试 |
| `auth: false` | 清 token + 要求重新登录 | 停 |
| `kicked: true` | 弹「这个账号在另一台手机上登录了」 | 停 |
| `needFull: true` | 用户看不到任何提示 | 立刻整套重传 |
| 撞配额 | 通知面板顶部红框「有记录没传上去」 | 暂停这一类；条数降下来且降到上限内才解除 |
| 老客户端撞配额 | 整次失败 + 「这个账号的记录太多了，先清理一些再同步（这次的内容都没有保存）」 | 一直失败，直到清理 |

三个防「自己把自己拖死」的设计：

| 设计 | 代码 | 防的是什么 |
| --- | --- | --- |
| `quiet = true` | `commit(next, quiet = true)` | 同步结果写回 `data` 时**不能再发一次 `syncSignal`**，否则一轮变两轮、两轮变四轮 |
| 暂停时连指纹都不带 | `suppressed` 传给 `Wire.syncBody` | 服务器「什么都没带 = 没变化」，不会回 `needFull`（`applyDelta` 的第三个分支），否则每轮都会触发一次整套重传 |
| 5 秒是**上限**不是间隔 | `withTimeoutOrNull(5_000) { syncSignal.receive() }` | 有改动立刻推、没改动才等 5 秒。写成 `delay(5000)` 会让「刚打完卡」最多晚 5 秒才同步 |


### 7.4 加伙伴 → 对方同意 → 互相可见

```
A 点「+」→ AddPartnerSheet → 填 B 的身份码 → 点「发送申请」
 └─ vm.addPartner("code", key) → POST /api/requestPartner
     ├─ 服务器：auth(A) → partnerRateOk(A) → findUser(B) → 不是自己 / 不是伙伴 / 没重复申请
     ├─ 记一条 requests{ from: A, to: B, status: 'pending', fromName: A.nickname }
     └─ 回 { requested: true, accepted: false }   ← 不带 B 的昵称
 └─ A 的通知面板「我发出的」里看到一条；消息页「等对方同意」出现一行（标题「已发送申请」）

B 打开消息页 → 红点 → 点「通知」
 └─ NoticeSheet 显示「A 想加你为伙伴」→ 点「同意」
     └─ vm.respondRequest(id, true) → POST /api/respondRequest
         ├─ 服务器：把两人之间所有 pending 都置 accepted → addPartnerBoth → pushNotice 给 A
         └─ 回 { accepted: true, nickname: B.nickname, partner: partnerView(B, clock, A) }

下一轮同步（A 和 B 各一次）
 └─ sync 回包 partners[] 里出现对方 → partnerView 按 shareOf 决定给不给任务 / 积分
```

| 谁的信息在什么时候可见 | 依据 |
| --- | --- |
| 申请阶段：A 看不到 B 的昵称 | `outgoing` 只有 `{ id, toId, at }` |
| 申请阶段：B 能看到 A 的昵称 | `requests[].fromName` —— 「申请人的名字本来就是他自己送上门的」 |
| 同意之后：双方都能看到昵称、头像 | `partnerView` 的 `head` |
| 同意之后：任务与积分**仍默认看不到** | `shareOf` 的 `global` 默认 `false` → `tasksHidden = true` |
| 要看到任务：被看的那一方主动打开开关 | 我的页共享开关 / 伙伴头像面板单设 |

**「解除」是对称的**：`removePartner` 两边同时删、给对方的单独许可一并清掉（`removePartnerBoth`），
对方收到一条「XX 解除了和你的伙伴关系」，旧聊天不再下发（`sync` 里 `chats` 按 `partnerIds` 过滤）。
而 `A` 那台手机**不会停在聊天室里**：下一轮同步后 `partner` 从 `data.partners` 消失 → `chatPartner` 变 null → 自动回主界面（5.7.5）。


### 7.5 换手机登录（并顶掉旧机）

```
新手机 → WelcomeScreen → 「我已经有身份码了」→ LoginForm → 身份码 + 密码 → 「登录」
 └─ vm.loginWithCode(code, password) → POST /api/login
     ├─ 服务器：按 code 找人 → isLoginLocked? → verifyPassword（10 万轮 PBKDF2）
     ├─ 成功：clearLoginFails(code) → issueToken（**整份替换 tokens**）→ u.lastIp = ip
     └─ 回 token + profile + tasks + checkIns + points + pointsSince + share + apiVersion
 └─ 客户端：把整份数据落盘、hasIdentity 变真、立刻 pushOnce

旧手机（下一个 5 秒）
 └─ POST /api/sync（带着已经作废的 token）
     └─ 服务器：userById 命中 but userByToken 为 null → throw { auth: true, kicked: true }
         └─ 客户端：清 token、kicked = true → KickedDialog → 确认后回登录页，账号仍在列表里、标「在别的手机登录过，要重新登录」
```

| 关键点 | 为什么这么设计 |
| --- | --- |
| 只留一张证 | 两台手机同时在线会互相覆盖数据，谁最后同步谁赢——比「后登录的挤掉前一个」更难解释（6.3.1） |
| 被顶掉的那台**不能自己补一张** | 「否则被顶下线的那台手机自己又签一张，两台手机就会来回互踢，谁也停不下来」 |
| 登录成功要回 `apiVersion` | 否则换手机之后客户端拿不到版本，仍会在老服务端上省略身份码（第 6 章 6.4.4） |
| 密码对不上时也回同一句话 | 「这个身份码或密码不对」，不让这个接口变成「这个号存不存在」的探针 |
| `lastIp` 的作用 | 这台设备成了「常用出口」，登录锁的总账对它放行（6.3.4） |


### 7.6 注销账号（两侧）

```
我的 → 账号 → 注销这个账号（不可恢复）→ DeleteAccountSheet
 └─ 按 deleteScopeOf(vm.data) 分三条路（5.9.8.8）
     ├─ LocalOnly（纯单机）：随便填 6 位 → 只删本机
     ├─ Server 且已设密码：输入密码 → POST /api/deleteAccount
     └─ Server 但没设密码：不给输入框，先「先去设密码」
 └─ 服务器 deleteAccount：
     ├─ auth → 必须有 pw → verifyPassword（密码不对就抛）
     ├─ db = 深拷贝 → 删 id 相关的一切 → flushNow()
     │    ├─ 写盘失败 → db = prev; rebuildTokenIndex(); 抛「服务器暂时写不进磁盘，账号还在」
     │    └─ 写盘成功 → rebuildTokenIndex(); save()
     └─ 回 { deleted: true }
 └─ 客户端：清本机这份账号 → hasIdentity 变假 → 回登录页
```

删什么、不删什么，两侧口径必须一致，否则会出现「本机说删了、服务器还留着」：

| 项 | 服务器 `deleteAccount` | 客户端 |
| --- | --- | --- |
| 身份 / 密码 / 头像 / 手机号 | 删（整个 user 对象） | 删这份 `acct_<id>` |
| 任务 / 打卡 / 扣分 / 积分 | 删（随 user 一起） | 删 |
| 双方的聊天与通知 | 删 | 删 |
| 未处理的申请 | 删 | 删 |
| 别人 `partners[]` 里对我这条引用 | 删 | 无从知道（下次同步拉到新列表） |
| 别人对我的单独许可 | 删 | 同上 |
| 我提交过的反馈 | 删（`f.by !== id`） | —— |
| **别人的任务和打卡** | **不动** | —— |

最后一行的理由写在函数注释里：「不动的：别人自己的任务和打卡（那是别人的数据）。」
而客户端 `DeleteAccountSheet` 的界面上也写着同一句：「注销是删掉你这个人，不是删掉别人的账本。」

---


## 第 8 章 代码里写死的边界与坑

这一章是一张表。每一行都是「代码里已经写死、后人改动时最容易踩回去」的东西。
**表格按严重程度排序**：前 12 条是会直接造成数据错误或功能失效的；后 12 条是会造成体验倒退或误导的。

| # | 坑 / 边界 | 写死在哪 | 现象（如果不这么做） | 现在的做法 |
| --- | --- | --- | --- | --- |
| 1 | **不能用 `ModalBottomSheet`** | `TaskSheet.kt` 顶部注释、`AppSheet.kt`、`PartnerSheets.kt` 文件头 | Android 10 真机：键盘弹出时面板被系统收起，触摸坐标与绘制错位——**点保存没反应** | 应用内自绘 `Box` + 遮罩 + `AnimatedVisibility` + `Surface`，和主界面同一个窗口 |
| 2 | **不能用 `rememberSaveable` 记页面状态** | `WellApp.kt` 第 86 行、`ChatScreen.kt` 第 93 行 | 真机杀掉进程再回来，`rememberSaveable` **没有恢复**：回到今日页、草稿也没了 | `UiState(tab, chat, draft, accountId)` 落盘，`ON_STOP` 写一次 |
| 3 | **积分开关必须只反映真实状态** | `PointsSheet` 的 `onCheckedChange` | 若为了让手指不「弹回去」让开关在没生效时也显示成开 → **开关和标题一个说开、一个说关**，真机上当场对不上 | `checked = d.pointsEnabled`；拨开只 `rulePage = true`，真开要等「开始计算」 |
| 4 | **`animateItem` 与 `clip+background` 不能混用** | `TaskRowCard` | `animateItem` 把子内容录进一层 layer，`clip` 变了这层不重录 → **圆角停在旧状态，卡片看着被切断** | 用 `background(Card, shape)` 直接按形状画白底，不经 layer |
| 5 | **分隔线必须永远占 1dp** | `TaskRowCard` | 首/末行标记翻转导致行高变化 → 动画里那一次重新测量让圆角/白底停在旧状态 | 首行也画线，只是颜色 `Transparent` |
| 6 | **`quiet = true` 不能漏** | `commit(next, quiet)`、所有同步写回处 | 同步结果写回 `data` 会再发一次 `syncSignal` → **自己触发自己**，一轮变两轮、指数放大 | 同步路径一律 `quiet = true` |
| 7 | **暂停配额时连指纹都不能带** | `Wire.syncBody(..., suppressed)` | 带了指纹而服务器没存 → 指纹永远对不上 → 每轮都 `needFull` 整套重传几 MB | `suppressed` 里的类完全不出现在请求体里（「什么都没带 = 没变化」） |
| 8 | **老客户端撞配额必须 `throw`** | `applyDelta` / `assertLegacyQuotaFits` | 给它 `quotas` 它不认识 → 界面显示「同步成功」、记录永远到不了服务器（QA 实测 5 轮后 `tasks = 0`） | `clientVer < 2` 走整包打回，且在 `upsertUser` **之前**判 |
| 9 | **`assertLegacyQuotaFits` 必须在 `upsertUser` 之前** | `api.sync` | 先 `upsertUser` 改了内存、再抛错 → 150ms 后延迟存盘把昵称写下去，「这次的内容都没有保存」变成假话（自检实测过一次） | 判据摆在所有写入之前 |
| 10 | **写入上限 ≠ 校验上限** | `MAX_ITERATIONS`(20 万) / `MAX_VERIFY_ITERATIONS`(200 万) | 耦合时把上限降到 20 万 → 库里 `v2.300000.…` 的账号**用正确密码也登不上**（QA 实测：30 万轮 → 「密码不对」） | 两个常量分开，各自带注释说明问的是两个不同问题 |
| 11 | **PBKDF2 迭代次数在三个地方是三个数** | 客户端 `Identity.hashPassword` 10 万；服务端写入上限 20 万；校验上限 200 万；政策文本写「10 万轮」 | 读者容易把政策里的「10 万轮」当成安全上限，或把 20 万当成能写进去的最大值 | 政策描述的是**客户端行为**；写入上限回答「别人能让我算多少」；校验上限回答「老散列还能不能验出来」 |
| 12 | **服务端默认对局域网开放了，不能当成「只本机能访问」来部署** | `server.mjs` 文件头 + `DX_HOST` 默认值 | 宿舍 / 咖啡馆的同一个 WiFi 里，别人也能敲到 8787；没有 HTTPS 时密码散列和全部明文记录可被嗅探 | 外网必须 `DX_HOST=127.0.0.1` + HTTPS 反代，或 `DX_PUBLIC=1`（强制三条闸门）。**本地随手试用可以，别在公共网络上开着** |
| 13 | **`AppSheet(dismissEnabled = false)`** | `DeleteAccountSheet`（`!vm.busy`） | 面板一关，里面的 `rememberCoroutineScope` 就被取消 → 请求停在「服务器做完了、本机还没处理」的缝里 | 关键操作执行期间不给关 |
| 14 | **`AnimatedVisibility` 的 exit 永远来不及播** | `AppSheet.kt` | 写 `exit` 参数只会让注释骗人（`visible = true` 是常量，关的时候整棵子树直接消失） | `exit` 参数删掉，只留 enter |
| 15 | **`dueDate` 的 `remember` key 只能用 `initial?.id`** | `TaskSheet.kt` | `defaultDueDate` 是「今天」，面板开着跨过 00:00 会变 → **把用户已经选好的到期日重置掉** | key 只认任务本身 |
| 16 | **时间格式化必须指定 `Locale.US`** | `TaskSheet.kt` 的时间选择器 | 阿拉伯语等地区 `String.format` 输出本地数字（`٠٩:٣٠`），解析侧只认 ASCII → 那条任务被当成 **00:00 截止，从凌晨就开始扣分** | `String.format(Locale.US, "%02d:%02d", h, m)` |
| 17 | **所有长度上限按码点算** | `takeCodePoints` / 服务端 `clip` | 按 UTF-16 单元截会切出孤立代理（`U+D83D`），接收端显示成方块；一条 150 个 emoji 的聊天被砍到 100 字 | 两侧都用码点；服务端只有「短标识」才用 `slice` |
| 18 | **`LaunchedEffect` 的 key 里要有 `scroll.maxValue`** | `WelcomeScreen.kt` | 只盯 `keyboardOpen` 会漏掉「键盘已经开着、但可滚动范围刚变大」→ **按钮还停在键盘后面** | `LaunchedEffect(keyboardOpen, mode, scroll.maxValue)` |
| 19 | **头像字号要按像素算，不能跟系统字体缩放** | `Avatar` | 圆是固定 dp，系统字体放大到 1.5× 时字会溢出圆被裁掉 | `with(density) { (size.toPx() * 0.4f).toSp() }` |
| 20 | **字色要按底色亮度选** | `Avatar` 的 `onColorFor(color)` | 琥珀/青绿这类亮底配白字只有 2.2:1，会糊掉；`BrandText` 也是同一个原因 | `hexToColor(onColorFor(color))` |
| 21 | **`typeof [] === 'object'`** | `loadDb()` | 内容为 `[]` 的 data.json 不进隔离分支 → 原文件留在原地 → 150ms 后被空库覆盖 | `!parsed \|\| typeof parsed !== 'object' \|\| Array.isArray(parsed)` |
| 22 | **`db.users['__proto__']` 会改原型** | `upsertUser` / `userById` | 身份编号是客户端提供的，直接当键写会换掉整张用户表的原型链 | `ID_RE` 白名单 + `RESERVED_IDS` 三个键名挡掉 + `hasOwnProperty` 读 |
| 23 | **Windows 上 `chmod 0600` 等于没有** | `writeDb()` 注释 | 同机器其他本地账号仍能直接读 `data.json` 明文 | 代码不改（不去碰 `icacls`），文档如实写明，要求单独用户/BitLocker |
| 24 | **更新弹窗里的提示必须指向现在的位置** | `UpdatePanel.kt` | 同步状态卡已从「我的」页删掉，状态行在**消息页顶部**（`PartnersScreen`）——文案若还写「去『我的』看同步状态」就指不到任何东西 | 弹窗正文写「装之前建议先看一眼『消息』页顶部那行同步状态。」 |


### 8.1 本表之外的不一致（都还没修）

| # | 位置 | 不一致 | 影响 |
| --- | --- | --- | --- |
| 1 | `WelcomeScreen` 与 `ServerSheet` | 同一个 `vm.setServerUrl` 失败：登录页那个框 `if (vm.setServerUrl(value)) serverOpen = false`，**什么都不说**，只是不关；`ServerSheet` 会写红字（`serverUrlErrorText(url)`，两句之中的一句） | 在登录页改错地址（尤其是填了 `127.0.0.1`）用户不知道为什么点「保存」没反应 |
| 3 | `CodeSheet` 与另两处 | 复制身份码有三条路：消息页/我的页走 `copySensitive`（打 `IS_SENSITIVE` 标记），`CodeSheet` 走普通 `ClipboardManager`（**不打标记**） | Android 13 的复制预览不打码、输入法可能记住——而这里恰恰是刚建号时最会把码发出去的地方 |
| 4 | `Net.kt` 类注释 | 写「只有两个接口：`/api/sync` 和 `/api/login`」 | 实际 12 个（`sync`/`poll`/`register`/`login`/`requestPartner`/`respondRequest`/`removePartner`/`urge`/`chat`/`feedback`/`clear`/`deleteAccount`）。按数量读会漏 |
| 5 | `privacyPolicy` 第二节 | 写「PBKDF2-HMAC-SHA256，10 万轮」 | 与服务端「写入上限 20 万 / 校验上限 200 万」不是同一个数，容易读成矛盾 |
| 6 | `TaskSheet` vs `AppSheet` | 两者代码结构几乎相同（`Box` + 遮罩 + `AnimatedVisibility` + `Surface`），但 `TaskSheet` 没复用 `AppSheet` | 两处改面板外观要改两遍；且 `TaskSheet` 的注释**没写为什么不复用** |


### 8.2 未确认项

| # | 问题 | 为什么确认不了 |
| --- | --- | --- |
| 1 | `PomoHeaderChip` 为什么用 `Canvas` 画时钟而不用 `⏱` emoji | 源码只有「用 `ClockGlyph` Canvas 画而非 ⏱ emoji」这句陈述，没写理由。本文推断是 emoji 在不同 ROM 上字重/基线不一致，**未验证** |
| 2 | `TaskSheet` 为什么不复用 `AppSheet` | 同上，没有注释。推断是抽取顺序造成的，**未验证** |
| 3 | `UpdateCenter` 的「正在查」对话框点「知道了」之后，查到的结果是否会丢 | 代码里 `ui.checking` 转假后 `ui.info`/`ui.latestName` 已经写进单例，但 `ui.show` 已被设为 false，所以**用户看不到结论**；下次点「检查更新」会重新查。是否算 bug 取决于产品口径，本文按「会丢」记录 |
| 4 | `GET_PACKAGE_ARCHIVE_INFO(..., GET_SIGNATURES)` 在更高 targetSdk 上是否仍可用 | 已 `@Suppress("DEPRECATION")`；当前 targetSdk 36 可用，未来不确定 |
| 5 | 日历翻页无上下限，能否翻到公元 1 年 | `shiftMonth` 只做年月加减，`monthGrid` 也不设边界；实际会翻到多远没试 |
| 6 | 服务端 `corsOrigin` 填了之后，`OPTIONS` 是否带 `Access-Control-Allow-Origin` | `OPTIONS` 走 `send(res, 204, {})`，会带上 `send` 里统一加的那三个头；但没有任何地方校验 `Origin` 是否等于配置值——等于**任何来源都能通过预检**。本项**未确认**是否被有意接受 |
| 7 | 换一台机器重跑这 535 条单测的结果 | 本文的 535 条来自发布前的构建记录（`testDebugUnitTest --rerun-tasks` 全过）；不同 JDK / 构建环境影响请以实际运行结果为准 |

---