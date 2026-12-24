# Well · 1.0

Well 是一个开源的安卓客户端 + 独立中转服务端项目。应用内**不内置任何站点地址**：服务器地址、更新站点地址、反馈页地址都由使用者自行填写；留空的入口不会发起请求。

## 功能简介

一款每日任务打卡 + 好友互助的安卓应用：

- **任务打卡**：自定义任务与打卡周期，点圆圈完成/取消，图片记录，支持迟到判定与补卡。
- **积分与统计**：完成任务累计积分，查看打卡趋势、打卡日历、今日排名和积分明细。
- **伙伴互助（需自建服务器）**：用邀请码添加伙伴，可向伙伴共享自己的任务和积分、一起加油，并支持一对一聊天。
- **小工具**：内置番茄钟、随手记。
- **单机或联网**：不填服务器地址即为单机模式，多人可凭身份码登录自建服务器同步数据；长按「我的」「版本」可配置服务器IP。

- 版本：`Well-1.0`（`versionCode = 1`；`CLIENT_API_VERSION = 7` / `API_VERSION = 7`）
- 客户端：Kotlin + Jetpack Compose（包名 `com.ruomu.well`）
- 服务端：`server/server.mjs`（Node.js，默认端口 `8787`）
- 许可证：[MIT](LICENSE)，Copyright (c) 2026 RuoMu

## 直接下载安装包

仓库根目录的 `Well-1.0.apk` 为 Well-1.0 正式安装包，可直接点击下载后安装到安卓手机。安装后需自行填写服务器地址才能使用；服务器需由部署者另行搭建。

## 目录结构

```text
├── Well-1.0.apk              # Well-1.0 安卓安装包
├── LICENSE                   # MIT 许可证
├── app/                      # Android 客户端源码与单元测试
├── server/                   # 服务端程序与启动脚本
│   ├── server.mjs
│   ├── start.sh
│   └── 启动服务器.cmd
├── docs/                     # 使用说明、程序说明、连接原理
├── gradle/                   # Gradle wrapper
└── settings.gradle.kts
```

## 编译客户端

环境要求：JDK 17+（工程用 JDK 21 验证）、Android SDK（`platforms;android-36`、build-tools）、工程自带 Gradle wrapper（`8.14.3`）。

正式 release 构建需要工程根目录的 `keystore.properties` 与 `.jks` 签名密钥库，**这两个文件不包含在本仓库中，切勿提交**。没有它们时 `assembleRelease` 会被构建脚本主动拦下，不会产出无法安装的包。

```powershell
.\gradlew.bat assembleRelease --no-daemon
# 产物：app\build\outputs\apk\release\app-release.apk
```

仅本机调试可用 `assembleDebug`（debug 包不可对外分发）。`keystore.properties` 的字段写法见 `docs/Well-1.0-程序说明.md` 第 0.5 节。

## 启动服务端

```bash
cd server
node server.mjs
```

默认监听 `0.0.0.0:8787`，数据保存在同目录 `data.json`。服务只提供明文 HTTP，**对外部署必须放在 HTTPS 反向代理之后**，不要直接把明文 HTTP 端口开到公网。常用环境变量（`DX_PUBLIC=1`、`DX_PUBLIC_URL`、`DX_HOST`、`DX_PORT`、`DX_ADMIN_KEY`、`DX_DATA` 等）及安全说明见 `server/server.mjs` 头部注释与 `docs/Well-连接原理-APK与后端.md`。

服务端运行会生成 `data.json`、`admin-key.txt`、`backups/`、`logs/`，这些文件已写入 `.gitignore`，不要提交或公开。

## 文档

- [Well-1.0-使用说明.md](docs/Well-1.0-使用说明.md) — 面向使用者，按界面按钮说明怎么点
- [Well-1.0-程序说明.md](docs/Well-1.0-程序说明.md) — 面向开发者，代码结构与逻辑
- [Well-连接原理-APK与后端.md](docs/Well-连接原理-APK与后端.md) — 客户端、部署者与服务器之间的连接原理
