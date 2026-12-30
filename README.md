# bTV

用于 Android 电视、投影仪和电视盒子的第三方哔哩哔哩客户端。可直接在大屏上点播、观看直播和查看弹幕，不需要手机投屏。手机只在选择扫码登录、手机辅助输入等功能时使用。

## 安装

1. 将签名版 bTV APK 复制到 U 盘，接入雷鸟电视、坚果 N1S 4K 或其他支持安装 APK 的安卓设备。
2. 通过设备的文件管理器打开 APK。若系统提示，请在确认文件来源后只授权本次使用的安装工具。个别固件限制第三方安装，菜单名称及许可范围以实际系统为准。
3. 从应用列表打开 bTV。兼容普通 Android 桌面及 Android TV 桌面。没有内置 Google Play 服务的系统也可使用。

| 项目 | 说明 |
| --- | --- |
| 系统 | Android 5.0 至今的安卓系统为兼容目标，最低 API 21。需要横屏、OpenGL ES 2.0 和联网能力 |
| CPU | 通用 APK 含 armeabi-v7a、arm64-v8a、x86、x86_64 |
| 网络 | 有线或无线均可，直播与点播由电视访问 B 站及其 CDN |
| 画质 | 默认点播首选 AVC。设备支持时，可在设置内选 HEVC 或 AV1。4K 可用性取决于片源、平台返回、账号和硬解能力 |
| 非安卓系统 | 不支持仅运行其他应用格式的电视系统。设备需允许安装第三方 APK |

## 遥控器

- **侧栏**　上下选择栏目，停留约 0.3 秒可预览。按右键直接进入内容，无需先按确定。普通网格的第一列按左键回到对应栏目。打开播放器或详情后，按返回键逐层退出。
- **翻页**　在推荐、热门、搜索结果、直播等列表中持续按下，接近底部时自动加载下一页。加载失败时，移到最后一行再按下，选中提示后按确定重试。排行榜和稍后观看显示接口返回的整份列表。
- **首页**　在推荐视频第一行按 ↑ 选中右上角「换一批」，按确定获取下一批。可连续按确定，按 ↓ 进入视频，按 ← 回到「推荐」标签。左右选择热门、番剧或影视后按确定打开。再次确认当前栏目也可刷新。
- **焦点**　顶部的短下划线标记当前栏目，紫色高亮跟随遥控器焦点。
- **搜索**　可用 T9、全键盘、系统输入法或热词，结果支持视频、番剧、影视、直播和用户分类。
- **关注**　登录后查看关注的 UP 主与投稿动态。**我的** 可查看历史、收藏夹及稍后观看等内容。
- **账号**　用手机哔哩哔哩 App 扫码并确认。已登录后选择账号头像 → 切换账号 → 添加新账号。再次进入该菜单即可切换。会话失效需重新扫码。家庭共用设备上的其他人也能切换到已保存账号。
- **点播**　播放时按下方向键呼出控制栏，选择对话气泡看评论，选择“弹”切换弹幕。控制栏隐藏时左右键快进、快退。
- **找直播**　登录后进入直播默认显示「我的关注」，只列出正在开播的 UP 主。连续查完 3 页都没有开播房间时，如果还有更多关注，按页面提示继续查找。未登录时默认显示「推荐」。在第一行按上键可切换分区，选中当前分区再按确定可刷新。也可以选「输入房间号」直接进入直播间。
- **看直播**　按确定暂停或继续。暂停后继续播放可能有延迟，按下键呼出控制栏，选择「回到实时」追上当前进度。卡顿或线路异常时选「刷新直播」重新连接。用菜单键或齿轮切换画质。
- **设置**　在通用设置里可将默认启动页面改成直播。投屏接收默认关闭。设备不支持当前流时可降低画质或切换编码。部分旧系统仅能播放硬件支持的内容。

本机账号会话使用应用私有存储，已关闭系统备份并排除偏好设置迁移。请只在可信设备上登录。转让设备前移除所有账号并清空应用数据。请勿提交会话数据、日志或签名文件。

## 构建与调试

使用 Android Studio 打开工程根目录，Gradle JDK 选 17，Gradle 使用项目 Wrapper。采用 Android Gradle Plugin 8.6.0、Gradle 8.7、Kotlin 2.0.21 和 Android SDK Platform 35。compileSdk / targetSdk 为 35，minSdk 为 21。Android Studio 中修改构建版本后执行 Sync Project with Gradle Files。

### macOS

在 Mac 的本地磁盘解压工程，用 Android Studio 打开包含 `settings.gradle.kts` 的目录。首次同步需要联网下载依赖。Android Studio 会按本机 SDK 的位置生成 `local.properties`。

在项目根目录运行以下命令。示例假设已安装 JDK 17，并使用默认的 Android SDK 路径。

```bash
export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
export ANDROID_HOME="$HOME/Library/Android/sdk"
chmod +x gradlew scripts/verify.sh
./gradlew testDebugUnitTest assembleDebug
```

运行 `./scripts/verify.sh` 可进一步检查源码、运行测试和 Android Lint，并构建安装版。直接从 Windows 复制时，请保留隐藏的点文件，并让 Mac 重新生成 IDE 配置和构建缓存。

### Windows

以下 PowerShell 示例使用 Android Studio 自带 JBR 17 的默认安装位置。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleRelease
```

### 构建产物

| 类型 | 包名 | 产物 |
| --- | --- | --- |
| 调试 | io.github.roy2651.btv.debug | app/build/outputs/apk/debug/app-debug.apk |
| 安装版 | io.github.roy2651.btv | app/build/outputs/apk/release/app-release.apk |

两种包可并存，应用数据相互独立。当前开发机的正式签名文件保存在项目根目录的 `signing/`，该目录已被 Git 忽略。请离线备份整个目录，用同一签名升级。其他电脑构建时如未配置 `signing/keystore.properties` 会使用调试签名，无法直接覆盖本机签名的版本。配置项为 storeFile、storePassword、keyAlias、keyPassword，storeFile 按 app 模块的相对路径解析。不要在公开仓库或安装包中包含密钥。

## Git 与首次提交

Mac 迁移包内已初始化空的 `main` 分支，`origin` 指向 `git@github.com:roy2651/bTV.git`。在新目录解压后运行 `git status -sb` 和 `git remote -v` 确认分支和远端。首次提交前显示大量未跟踪文件是正常的。如果使用纯源码包，需先确认目录没有现有仓库，再初始化 Git 或将源码复制到已克隆的空仓库中。

准备好后，可在 Mac 本地执行以下命令。提交前检查暂存列表，确保包含 `gradle/wrapper/gradle-wrapper.jar`，并确认没有签名文件、密钥、个人配置和构建产物。

```bash
git add -- .
git diff --cached --stat
git ls-files --stage gradlew scripts/verify.sh
```

两个脚本的文件模式应为 `100755`。如果显示 `100644`，执行 `git update-index --chmod=+x gradlew scripts/verify.sh`。检查完成后可执行 `git commit -m "首次提交 bTV Android 电视客户端"`。提交保存在本地，上传时机由你决定。

## 来源和维护

本项目基于 [BBLL Revive 418ff70](https://github.com/beidouchangxi/BBLL-Revive/tree/418ff706c246cbb76af34dd4894d2d37005fe013) 修改，保留上游代码命名空间和 GPL-2.0 许可。详见 [LICENSE](LICENSE)、[修改清单](docs/CHANGES-bTV.md) 和 [上游说明](docs/UPSTREAM_README.md)。如分发二进制，请按许可一并提供对应版本完整源码、构建脚本和许可说明。不得包含私有签名材料。

[哔哩哔哩开放平台文档](https://open.bilibili.com/doc) 是官方开放能力的查询入口。[bMuisc 的 API 参考](https://github.com/roy2651/bMuisc/blob/94e252a/README.md#L132) 区分了开放平台和社区资料。bTV 沿用上游的部分网页接口，响应和画质可能随平台策略改变。仅使用本人有权访问的内容。bTV 与哔哩哔哩、雷鸟和坚果均无官方关联。

开发位置以 `app/src/main/java/tv/bbll/revive` 为根目录。

| 模块 | 主要文件 |
| --- | --- |
| 电视布局、导航、登录切换 | ui/MainActivity.kt、ui/MainAccountSessionController.kt、ui/fragment/SignInFragment.kt |
| 首页、搜索、关注 | ui/fragment/HomeFragment.kt、SearchFragment.kt、DynamicFragment.kt |
| 遥控器与翻页 | ui/view/TabBarView.kt、ui/view/GridFocusRecyclerView.kt、ui/view/GridPaging.kt、ui/fragment/PageRequests.kt |
| 直播、关注开播与房间号 | ui/fragment/LiveFragment.kt、network/FollowingLive.kt、ui/dialog/LiveRoomDialog.kt |
| 直播取流及解析 | network/BiliExtApi.kt、network/LivePlayback.kt |
| 播放、弹幕、评论 | ui/player/VideoPlayerFragment.kt、PlayerMediaSourceBuilder.kt、PlayerDanmakuController.kt、PlayerCommentsController.kt |

直播优先采用平台返回的 HTTPS HLS AVC，按可用性尝试其他容器和 CDN。受限、未开播和加密房间会提示相应状态。直播地址含时效参数，使用时获取，避免保存在日志或文档中。
