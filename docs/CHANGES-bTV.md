# bTV 修改与验证记录

## 2.2.0

- 首页移除续播行，观看进度保留在「我的 → 历史」。游客可以直接看本机记录，已登录账号可以在本机和云端之间切换。推荐首行按上直接到「换一批」。
- 首页增加「兴趣」。按账号选择分区，从历史中按视频去重统计常看 UP 主。可查看投稿、合集和系列。修复加载期间切换合集、请求失败后翻页和返回原焦点。
- 视频、番剧和影视详情使用封面背景，减少快速移动焦点时重复的缩放动画，按界面分辨率和可用内存调整封面及视图缓存。
- 在「更多 → 影音输出」查看片源、解码器输出、屏幕模式和音频直通能力。Android 14 及以上若系统提供 HDR/SDR 亮度比也一并显示。不能据此确定外部面板或功放的最终模式。
- 点播支持按帧率请求相同分辨率的显示模式。Android 11 及以上默认请求无缝切换。点播与直播均支持调整音画同步。增加雷鸟和坚果解码策略及兼容音轨回退。
- 218 项单元测试通过，包含帧率匹配、解码回退、音画偏移、兴趣分区与封面尺寸的回归测试。
- 在 Android TV API 34 模拟器检查首页焦点、本机历史、兴趣分区、常看 UP 主投稿、合集返回焦点、视频详情、播放诊断和音画同步操作。4K 模拟显示器使用系统分配的 1080p 界面。未验证原生 4K 界面、具体品牌固件、HDR 面板、功放及多刷新率 HDMI 链路。

## 2.1.1

- 播放中长按遥控器右键临时 2 倍速，松开、失去焦点或换源后恢复原速。短按保持快进。
- 统一片头片尾和连播提示。读取播放接口与对应剧集的显式标记，暂停、后台或菜单打开时不执行跳过。顺序播放、推荐连播和稍后观看队列在有下一项时显示可取消的倒计时。
- 点播与直播的「更多」增加画面比例入口。点播支持字幕字号、颜色、位置预览及本机保存。
- 依据直播、点播和内存条件设置 Media3 缓冲目标。弹幕控制器按播放位置保留相邻分段，关闭弹幕时释放分段数据。快进结束后释放预览图引用，退到后台停止进度轮询。
- 204 项单元测试通过，Lint 为 0 个错误、232 个警告，R8 正式构建通过。使用 API 34 Android TV 模拟器检查从 2.1.0 覆盖升级、临时倍速与松手恢复、短按快进、4:3 画面、字幕颜色预览、返回取消连播和自动进入下一条推荐。片头片尾标记使用模拟数据测试。未在实体电视上进行长时间内存或弱网对比测试。

## 2.1.0

- 首页增加继续观看，分别记录各账号和游客的分 P、单集及完播进度。登录后合并最近的云历史。首页长按卡片可管理本机推荐规则。
- 增加可选收藏夹、新建私密收藏夹、稍后观看队列与已看完清理。历史支持日期和关键词筛选。
- 点播支持按缓冲及估算带宽调整自动画质，尝试备用地址和兼容编码，保留手动选档。新增实时播放诊断、快进预览、多语言字幕和字幕时间偏移。
- 影视、番剧增加作品详情、追剧、本机收藏、选集及已看提示。超高清页分别标注原片尺寸、已核实的片源规格及待核实的搜索结果。
- 直播播放栏隐藏时可按上下键换台，确定键呼出播放栏。在更多菜单内选台、查看关注和切换线路。常看置顶和最近直播保存在本机。关注开播提醒为可选的前台检查。
- 视频搜索增加时长、分区、日期筛选。支持 BV、AV、UID、作品编号和哔哩哔哩分享链接。短链接仅使用独立的未登录客户端请求固定域名，校验跳转后按内容编号打开。
- 修复账号失效后列表未更新、分 P 或剧集续播位置错误、切换收藏夹后旧卡片残留、解码失败跳回高画质和直播无权限时反复重连等问题。稍后观看批量清理只处理平台已完播且本机无未完进度的单分 P 视频，顺序播放加载失败可按确定重试。
- 192 项单元测试通过，Lint 报告 0 个错误、232 个警告，R8 正式包构建通过。2.1.0 与 2.0.2 的签名证书一致。使用 API 34 Android TV 模拟器验证签名包安装与再次覆盖后的续播记录、BV 号直达、游客点播、快进缩略图、退出后续播和焦点、诊断、影视详情、电影试看、超高清浏览、直播换台与手动切换 HLS / FLV。未用实际账号执行收藏、追剧、删除或付费操作。实机 HDR、杜比和跨设备同步仍需验证。

## 2.0.2

- 点播控制栏的画质按钮显示实际档位，聚焦时同时显示音轨。按确定查看当前片源的可选画质和独立音轨。移除播放设置里的全局默认画质、默认音轨。
- 默认按屏幕、解码器与平台实际提供的流选择画质和音轨。只有会员标志、缺少有效播放地址的音轨不会列为可选。单一播放地址的片源按实际返回的画质显示。
- 手选画质与音轨互不覆盖，切换保留进度和暂停状态。选集后恢复自动选择。请求失败时保留原片源。
- 167 项单元测试通过。在 API 34 Android TV 模拟器上验证了从 2.0.1 正式版覆盖升级、游客点播、切换音轨与画质、暂停进度、选集和电影试看。高画质和高级音轨选择使用模拟数据测试，尚未用真实大会员账号、4K 电视或杜比音响验证。

## 2.0.1

- 播放栏第二项直接显示实际画质。点播按片源列出可用画质与登录、大会员提示。切换时保留位置和暂停状态，关闭画质菜单时焦点回到原按钮。
- 默认精简为六项，选集按需出现。播放器设置、播放顺序等放入「更多」。按上键展开视频详情。
- 影视推荐按作品链接区分季号和单集号，避免跳到同编号的其他内容。播放器根据平台的试看标记提示观众。播放接口通过会话 Cookie 认证，移除网址中重复传递的登录信息。
- 关注页从右边视频按左返回时按 UID 定位之前选中的 UP 主。搜索移至「我的」下方。
- 恢复账号时重新确认会员状态。首选音轨缺少地址时回退到可用音轨。切换画质期间保留分集信息，片尾按原有设置连播或退出。
- 162 项单元测试通过。在 API 34 Android TV 模拟器上从 2.0.0 正式版覆盖升级，验证了普通视频和影视试看的画质切换、选集、直播画质菜单与搜索位置。关注页焦点使用模拟数据验证。尚未通过真实大会员账号或实体电视验证高画质播放。

## 2.0.0 · 2026-12-30

- 新增深夜蓝主题、统一的线性图标和电视焦点样式。提供普通、圆形、自适应图标与 Android TV 横幅。保留原有主题与遥控器操作。
- 首页推荐可以连续换批。封面左下角展示播放量和弹幕数，时长靠右。焦点缩放与统计行分离。
- 直播关注、回到实时、刷新线路和播放状态提示。设置中手动查询 roy2651/bTV 正式版，用手机扫码打开发布页，无需电视安装权限。
- 从 2.0 开始使用独立签名。测试包可与正式版并存。GitHub Actions 对 PR 和主分支执行验证，版本标签触发签名和 Release。
- 本地验证通过 149 项单元测试。在 API 34 Android TV 模拟器上检查了首页、换批、翻页、搜索、设置、点播和直播控制，检查了 720p、1080p 和 4K 布局。4K 解码、长时间播放、多账号和实体电视仍需实机验证。

## 1.0.0

2026-12-29 基于 beidouchangxi/BBLL-Revive 提交 418ff706c246cbb76af34dd4894d2d37005fe013 二次开发。沿用 GPL-2.0，保留原项目的版权与许可声明。此版本没有与上游共用包名、签名或更新通道。

### 本次修改

- 应用标识、电视横幅、中文导航、深色默认主题和按应用窗口缩放的尺寸。发布版与调试版并存。普通 Android 桌面及电视桌面均提供入口，触屏、Wi-Fi、Leanback 均可选。
- 首页默认推荐，可改为直播。直播支持遥控器房间号输入、短号解析、HLS 与 FLV、备用线路和常见错误提示。默认关闭局域网投屏接收。
- 关闭原项目自动更新和安装包权限，禁用账号偏好备份，隐藏登录参数，切换账号时重新加载页面并清理默认收藏夹缓存。改进二维码刷新、搜索空结果和选集焦点处理。
- 保留上游的推荐、热门、动态、弹幕、评论、账号和点播功能。增加解码回退、系统后台暂停和 Android 5.x 的超出能力保护。
- 按当前 Android Studio 支持范围使用 AGP 8.6.0、Gradle 8.7、JDK 17、SDK 35。修改图标路径，增加直播解析与权限边界测试。

### 验证结果

| 环境 | 结果 |
| --- | --- |
| 工程与签名 | 项目 Wrapper 构建 debug、release 成功。101 项 JVM 测试通过。lintDebug 为 0 错误，275 条警告，主要为文字尺寸、国际化和资源维护建议。安装包通过 v1、v2 签名验证 |
| Google TV API 34 x86 模拟器 | 实测推荐、热门、搜索结果、分区、普通视频、评论抽屉、弹幕、直播列表、房间号直达和真实直播画面。关注页可进入扫码等待状态。验证 1280×720、1920×1080 布局 |
| Android 5.0.2 API 21 x86 模拟器 | 签名包可安装启动并加载首页。系统无法解码测试直播的 H.264 档位，早期构建触发系统解码器崩溃。最终版在同一测试中显示切换画质提示，可返回 |
| 尚未验证 | 雷鸟及坚果 N1S 4K 实机、4K 播放、声音输出、实际登录后的关注内容、两账号来回切换、长时间直播和断网恢复 |

### 实机检查顺序

1. 在电视和投影仪上分别安装同一签名 APK，确认桌面入口和四向键导航。
2. 先播放普通视频和一个公开直播间。打开弹幕、评论和画质菜单，切换可用画质，按返回键退出。
3. 扫码登录账号 A，检查关注和收藏。添加账号 B 后再切回 A，检查关注列表、头像与默认收藏夹是否正确，取消添加账号后应恢复原登录状态。
4. 如出现卡顿或黑屏，查看设备信息，先用 AVC 和较低画质测试。确认设备及账号支持后再选择 HEVC 和更高画质。

## 本次相对上游新增或修改的文件

以下变更均属于 2026-12-29 的 bTV 版本。上游 README 已归档至 docs/UPSTREAM_README.md。

- `.gitignore`
- `README.md`
- `app/build.gradle.kts`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/java/tv/bbll/revive/AppController.kt`
- `app/src/main/java/tv/bbll/revive/AppState.kt`
- `app/src/main/java/tv/bbll/revive/cast/CastManager.kt`
- `app/src/main/java/tv/bbll/revive/cast/CastTcpServer.kt`
- `app/src/main/java/tv/bbll/revive/cast/CastXmlTemplates.kt`
- `app/src/main/java/tv/bbll/revive/data/prefs/AppPreferences.kt`
- `app/src/main/java/tv/bbll/revive/network/BiliExtApi.kt`
- `app/src/main/java/tv/bbll/revive/network/LivePlayback.kt`
- `app/src/main/java/tv/bbll/revive/network/NetworkManager.java`
- `app/src/main/java/tv/bbll/revive/ui/MainAccountSessionController.kt`
- `app/src/main/java/tv/bbll/revive/ui/MainActivity.kt`
- `app/src/main/java/tv/bbll/revive/ui/dialog/EpisodePickerDialog.kt`
- `app/src/main/java/tv/bbll/revive/ui/dialog/LiveRoomDialog.kt`
- `app/src/main/java/tv/bbll/revive/ui/fragment/LiveFragment.kt`
- `app/src/main/java/tv/bbll/revive/ui/fragment/SearchFragment.kt`
- `app/src/main/java/tv/bbll/revive/ui/fragment/SettingsFragment.kt`
- `app/src/main/java/tv/bbll/revive/ui/fragment/SettingsSectionBuilder.kt`
- `app/src/main/java/tv/bbll/revive/ui/fragment/SignInFragment.kt`
- `app/src/main/java/tv/bbll/revive/ui/fragment/VideoFeedFragment.kt`
- `app/src/main/java/tv/bbll/revive/ui/player/PlayerMediaSourceBuilder.kt`
- `app/src/main/java/tv/bbll/revive/ui/player/PlayerMetadataController.kt`
- `app/src/main/java/tv/bbll/revive/ui/player/PlayerStreamLoader.kt`
- `app/src/main/java/tv/bbll/revive/ui/player/VideoPlayerFragment.kt`
- `app/src/main/java/tv/bbll/revive/ui/view/TabBarView.kt`
- `app/src/main/java/tv/bbll/revive/util/AppLog.kt`
- `app/src/main/res/drawable-xhdpi/ic_launcher_tv.png`
- `app/src/main/res/drawable/icon_comment.xml`
- `app/src/main/res/drawable/icon_list.xml`
- `app/src/main/res/drawable/room_action.xml`
- `app/src/main/res/layout/activity_main.xml`
- `app/src/main/res/layout/fragment_live.xml`
- `app/src/main/res/layout/view_tab_bar.xml`
- `app/src/main/res/mipmap-nodpi/ic_launcher.png`
- `app/src/main/res/mipmap-nodpi/ic_launcher_round.png`
- `app/src/main/res/mipmap-nodpi/ic_launcher_tv.png`
- `app/src/main/res/raw/debug_console.html`
- `app/src/main/res/values/dimens.xml`
- `app/src/main/res/values/strings.xml`
- `app/src/main/res/xml/data_extraction_rules.xml`
- `app/src/test/java/tv/bbll/revive/network/LivePlaybackParserTest.kt`
- `build.gradle.kts`
- `docs/CHANGES-bTV.md`
- `docs/MAINTAINER_GUIDE.md`
- `docs/UPSTREAM_README.md`
- `gradle.properties`
- `gradle/wrapper/gradle-wrapper.properties`
- `scripts/verify.sh`
- `settings.gradle.kts`
