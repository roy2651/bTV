<p align="center">
  <img src="docs/brand/hero.png" width="100%" alt="bTV，用遥控器，在大屏看 B 站。" />
</p>

<p align="center">
  <a href="https://github.com/roy2651/bTV/releases/latest"><img alt="最新正式版" src="https://img.shields.io/github/v/release/roy2651/bTV?label=Release&amp;color=7455e3"></a>
  <a href="https://github.com/roy2651/bTV/releases"><img alt="下载量" src="https://img.shields.io/github/downloads/roy2651/bTV/total?color=257963"></a>
  <a href="https://github.com/roy2651/bTV/actions/workflows/android.yml"><img alt="Android 构建" src="https://github.com/roy2651/bTV/actions/workflows/android.yml/badge.svg?branch=main"></a>
  <a href="LICENSE"><img alt="GPL-2.0" src="https://img.shields.io/badge/license-GPL--2.0-61598d"></a>
</p>

<p align="center">
  <strong><a href="https://github.com/roy2651/bTV/releases/latest">下载 APK</a></strong>　·　
  <a href="https://roy2651.github.io/projects/btv.html">项目主页</a>　·　
  <a href="#安装">安装</a>　·　
  <a href="#遥控器">遥控器</a>　·　
  <a href="https://roy2651.github.io/articles/btv.html">开发笔记</a>
</p>

**bTV** 是面向 Android 电视、投影仪和电视盒子的第三方哔哩哔哩客户端。用遥控器挑视频、追番、看关注的直播，电视直接播放。支持弹幕、倍速、评论、多账号和手机辅助输入。

## 界面预览

| 首页推荐 · 上键换一批 | 直播选台 · 关注与分区 |
| --- | --- |
| ![首页焦点与封面统计](docs/brand/home.jpg) | ![直播分区和房间号入口](docs/brand/live.jpg) |
| **直播播放 · 回到实时** | **搜索 · T9 与全键盘** |
| ![直播控制栏](docs/brand/player.jpg) | ![搜索键盘](docs/brand/search.jpg) |

截图来自 Android TV 模拟器，封面及视频内容归相应权利人所有。

## 安装

在 [最新正式版](https://github.com/roy2651/bTV/releases/latest) 的 **Assets** 中下载 `bTV-v版本号.apk`，例如 `bTV-v2.0.0.apk`。同页提供校验文件 `SHA256SUMS` 和对应源码。

> **从 1.0 测试包升级**　2.0 开始使用独立的长期正式签名。如果系统提示签名冲突，请先确认能重新登录，再卸载旧版安装。卸载会移除本机设置和账号会话。之后使用同一签名的版本可覆盖升级。

1. 将签名版 bTV APK 复制到 U 盘，接入雷鸟电视、坚果 N1S 4K 或其他支持安装 APK 的安卓设备。
2. 通过设备的文件管理器打开 APK。若系统提示，请在确认文件来源后只授权本次使用的安装工具。个别固件限制第三方安装，菜单名称及许可范围以实际系统为准。
3. 从应用列表打开 bTV。兼容普通 Android 桌面及 Android TV 桌面。没有内置 Google Play 服务的系统也可使用。

| 项目 | 说明 |
| --- | --- |
| 系统 | Android 5.0 至今的安卓系统为兼容目标，最低 API 21。需要横屏、OpenGL ES 2.0 和联网能力 |
| CPU | 通用 APK 含 armeabi-v7a、arm64-v8a、x86、x86_64 |
| 网络 | 有线或无线均可，直播与点播由电视访问 B 站及其 CDN |
| 画质与音轨 | 每条点播视频自动选择设备可播放的画质和音轨。可在播放栏手动切换，支持的档位取决于片源、账号和设备 |
| 非安卓系统 | 不支持仅运行其他应用格式的电视系统。设备需允许安装第三方 APK |

## 遥控器

- **侧栏**　上下选择栏目，停留约 0.3 秒可预览。按右键直接进入内容，无需先按确定。普通网格的第一列按左键回到对应栏目。打开播放器或详情后，按返回键逐层退出。
- **翻页**　在推荐、热门、搜索结果、直播等列表中持续按下，接近底部时自动加载下一页。加载失败时，移到最后一行再按下，选中提示后按确定重试。排行榜和稍后观看显示接口返回的整份列表。
- **首页**　在推荐视频第一行按 ↑ 选中右上角「换一批」，按确定获取下一批。可连续按确定，按 ↓ 进入视频，按 ← 回到「推荐」标签。左右选择热门、番剧或影视后按确定打开。再次确认当前栏目也可刷新。
- **焦点**　顶部的短下划线标记当前栏目，浅紫色描边标记当前视频，播放量和弹幕数在封面左下角，时长在右下角。
- **搜索**　入口在侧栏「我的」下方。可用 T9、全键盘、系统输入法或热词，结果支持视频、番剧、影视、直播和用户分类。
- **关注**　登录后选择 UP 主查看投稿，在视频第一列按 ← 回到刚选中的 UP 主。**我的** 可查看历史、收藏夹及稍后观看等内容。
- **账号**　用手机哔哩哔哩 App 扫码并确认。已登录后选择账号头像 → 切换账号 → 添加新账号。再次进入该菜单即可切换。会话失效需重新扫码。家庭共用设备上的其他人也能切换到已保存账号。
- **点播**　按 ↓ 呼出控制栏。播放键右边依次是当前画质、倍速、弹幕、评论和「更多」。有分集或合集时会多出「选集」。在「更多」里调整播放顺序或打开播放器设置。控制栏隐藏时按 ↑ 展开详情，按左右键快退、快进。
- **画质与音轨**　播放时依次按 ↓、→、确定，打开当前片源的列表。「自动最佳」旁显示实际画质，灰色项会提示登录、大会员或设备限制。有独立音轨时，选「音轨」可单独切换音质。画质和音轨可以分别恢复自动，切换时保留进度和暂停状态。换视频或换集后重新自动选择。
- **找直播**　登录后进入直播默认显示「我的关注」，只列出正在开播的 UP 主。连续查完 3 页都没有开播房间时，如果还有更多关注，按页面提示继续查找。未登录时默认显示「推荐」。在第一行按上键可切换分区，选中当前分区再按确定可刷新。也可以选「输入房间号」直接进入直播间。
- **看直播**　按确定暂停或继续。暂停后继续播放可能有延迟，按下键呼出控制栏，选择「回到实时」追上当前进度。卡顿或线路异常时选「刷新直播」重新连接。用菜单键或选中当前画质按钮切换画质。
- **设置**　在通用设置里可将默认启动页面改成直播。投屏接收默认关闭。设备不支持当前流时可降低画质或切换编码。部分旧系统仅能播放硬件支持的内容。

本机账号会话使用应用私有存储，已关闭系统备份并排除偏好设置迁移。请只在可信设备上登录。转让设备前移除所有账号并清空应用数据。请勿提交会话数据、日志或签名文件。

## 常见问题

**如何更新？** 在「设置 → 通用 → 检查更新」手动查询 GitHub 正式版。发现新版后，可在电视上查看变更并用手机扫码打开下载页。也可在电脑上下载后用 U 盘安装。

**播放黑屏或卡顿怎么办？** 先切换到较低画质。点播可在播放设置里选择 AVC，直播可尝试「刷新直播」。画质受账号、片源、网络和设备解码能力影响。

**大会员可以直接看吗？** 在「账号」登录有观看权限的账号后，点开作品就会按平台返回的片源播放。「会员特价」的影片可能需要单独购买。平台标明只能试看时，标题旁会显示「试看」。

**能播放 4K 和杜比吗？** 「自动最佳」从当前账号实际拿到的片源中，结合屏幕和解码器能力选择画质。片源提供时可选择 4K、HDR、杜比视界、杜比音频或 Hi-Res 无损。若最高可用的是 1080P，且电视支持，就会自动选到 1080P。杜比全景声的实际输出还取决于电视、功放和连接方式。自动选择不会随网速实时调整，卡顿时可在播放栏降低画质。

**找不到关注的直播怎么办？** 先在「账号」确认登录状态。列表只显示正在开播的房间，关注人数较多时可按提示继续查找。

反馈问题时请在 [Issues](https://github.com/roy2651/bTV/issues) 写明版本、设备型号、Android 版本和重现步骤。请遮挡登录二维码、账号标识和私密信息。

## 构建与发布

使用 JDK 17、Android SDK 35 和项目自带的 Gradle Wrapper。先在 Android Studio 配置 SDK，或设置 `ANDROID_HOME`。

```bash
./gradlew assembleDebug
./scripts/verify.sh
```

- **测试包** 位于 `app/build/outputs/apk/debug/app-debug.apk`，包名为 `io.github.roy2651.btv.debug`，与正式版独立。不同机器或云端构建的调试签名可能不同。
- **正式包** 使用 `io.github.roy2651.btv`。验证脚本运行单元测试、Lint 和 R8。没有私有签名配置时只生成 `app-release-unsigned.apk`。本地签名配置为 `signing/keystore.properties`，包含 `storeFile`、`storePassword`、`keyAlias`、`keyPassword`。路径按 app 模块解析。请妥善备份密钥并保持私密。
- **GitHub Actions** 对 PR 运行验证。推送 main 或手动运行 [Android 工作流](https://github.com/roy2651/bTV/actions/workflows/android.yml) 后，可在 Artifacts 下载测试包。版本标签与应用版本一致时，独立发布任务使用受限的 release 环境签名，核对证书后发布 APK、源码和 SHA-256 校验文件。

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
