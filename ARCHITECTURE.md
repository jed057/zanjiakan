# YYPlayer 架构方案 · 父母专用适老化媒体播放器

> 版本 v1.0 ｜ 2026-12-28 ｜ 目标：Android 单 APK，手机 + 电视双端，接入百度网盘指定目录，音视频在线播放 + doc/PDF 大字查阅

---

## 0. 结论先行

| 问题 | 结论 |
|---|---|
| 百度网盘开放接口支持在线直接播放吗？ | **支持**，且不止一条路径。核心是 `GET https://pan.baidu.com/rest/2.0/xpan/file?method=streaming`，返回可直接交给播放器的 M3U8 文本；另有 `dlink` 原文件直链与官方 Android SDK 两条路。 |
| 为什么文档里找不到？ | 独立的「获取音视频流」接口页已从现行文档目录和 `sitemap-0.xml` 移除；其完整定义仍残留在《[播单下音频播放](https://pan.baidu.com/union/doc/基础网盘服务/播单能力/播单下音频播放/)》（2026-09-02 重写）、《视频播放-FAQ》与《获取分享链接音视频文件流数据》中。 |
| 能访问父母网盘里任意指定目录吗？ | **能，但必须走 2026-11-30 新版「目录授权」**（授权页加 `show_dir=1`），用户自选「指定目录授权」或「全盘授权」，服务端换取 token 后返回 `authorized_paths`。2026-06-03 后新建应用的部分老接口默认仅允许 `/apps/{appname}`，目录授权是当前唯一合规扩容方式。 |
| 最新 APP 适老化国家标准？ | **GB/T 47523-2026《移动互联网应用程序适老化技术规范》**，2026-04-30 发布、**2026-11-01 实施**，推荐性国标，工信部归口。 |
| 架构怎么最轻？ | **1 个原生 Android APK + 1 个只换 token 的云函数**。云函数不碰任何媒体字节；播放器直连百度网盘；PDF 用系统 `PdfRenderer`、docx 用 zip+XML 轻解析，零重量级依赖。 |
| 最大坑是什么？ | ① `SecretKey` 绝不能进 APK；② 非会员 `streaming` 会返回 `errno=133` 强制广告，与适老化国标「严禁广告」冲突，必须降级；③ 未审核应用只有 **10 次/小时、10 个用户**的配额。 |

---

## 1. 百度网盘在线播放能力核实

### 1.1 三条可行路径

#### 路径 A：`method=streaming` 云端转码流（官方"在线播放"接口）

```http
GET https://pan.baidu.com/rest/2.0/xpan/file
    ?method=streaming
    &access_token=<ACCESS_TOKEN>
    &path=%2Fapps%2F<APP_NAME>%2F%E8%AF%BE%E7%A8%8B%2F01.mp4
    &type=M3U8_AUTO_720
Header: User-Agent: xpanvideo;netdisk;client
```

| 项目 | 说明 |
|---|---|
| `type` 视频 | `M3U8_AUTO_144` / `M3U8_AUTO_480` / `M3U8_AUTO_720` / `M3U8_AUTO_1080` |
| `type` 音频 | `M3U8_MP3_128` / `M3U8_HLS_MP3_128` |
| 成功响应 | `Content-Type: application/x-mpegURL`，正文为 `#EXTM3U` 开头 M3U8 文本，直接交给 ExoPlayer HLS 播放 |
| 分片有效期 | 8 小时；含 `#EXT-X-ENDLIST` 表示转码完成，否则需轮询 |
| 失败响应 | JSON：`errno=133`（非会员需看广告，带 `adTime`/`ltime`/`adToken`）、`-6`（token 失效）、`31066`（文件不存在） |
| UA 规范 | FAQ 明确要求按 `xpanvideo;$appName;$appVersion;$sysName;$sysVersion` 规范填写，不传当前可用但不保证后续策略 |
| 限制 | 字幕为网盘主端能力，此接口不返回主端字幕；FAQ 建议移动端用 VLC/播放器播放 M3U8 |

> 文档依据：《播单下音频播放》完整列出 `streaming` 的请求/响应/错误码；《视频播放-FAQ》列出 `type` 与清晰度、UA、字幕限制；《获取分享链接音视频文件流数据》是分享外链场景的同名 `method=streaming` 变体（需付费开通分享服务 + HMAC-SHA1 签名，**本项目不用**）。

#### 路径 B：`dlink` 原文件直链（无广告、最可控）

```text
① GET https://pan.baidu.com/rest/2.0/xpan/file?method=list&dir=<授权目录>&access_token=...
   → 取 fs_id / path / size / server_filename
② GET https://pan.baidu.com/rest/2.0/xpan/multimedia?method=filemetas&dlink=1&fsids=[<fs_id>]&access_token=...
   → 取 dlink
③ GET <dlink>&access_token=<ACCESS_TOKEN>
   Header: User-Agent: pan.baidu.com
   Header: Range: bytes=0-        (可选，断点/拖动)
```

| 项目 | 说明 |
|---|---|
| 有效期 | `dlink` 8 小时，过期用 `errno=31360` 重试刷新 |
| 防盗链 | 必须 `User-Agent: pan.baidu.com`、`access_token` 拼在 query、完整保留签名不可截断；`errno=31326` 即防盗链、`31362` 即签名错 |
| 302 | 服务端可能 302 跳转，客户端需跟随并保留鉴权参数 |
| 速度 | 与用户网盘会员等级一致（非会员限速） |
| 50MB | 浏览器禁下 >50MB，原生 App 不受限 |
| 适配 | MP4/MP3/M4A 等 Android 原生格式可直接喂给 ExoPlayer；MKV/AVI/RMVB 等需路径 A 转码或本地缓存 |

#### 路径 C：官方 Android SDK（aPaas，不推荐用于本项目）

- 依赖 `aPaasBase-oauth` + `aPaasVideo-oauth` + `videosdk-oauth-2.0.2.9` + `aPaasPreview-oauth` 等多个 AAR，手工集成，包体积大。
- 提供 `PreviewVideoRequest` / `PreviewAudioRequest` / `previewDocument` 与「音视频内核（不带播控 UI）」`OnlineResolutionType`（`M3U8_AUTO_480/720/1080`、`M3U8_HLS_MP3_128`），可自定义播控。
- 优点：对齐网盘主端播放体验、支持 AI 字幕/倍速/画质增强等付费能力；缺点：重、需要商务开通、UI 不可控程度高，与「轻量化 + 适老化自定义交互」目标冲突。**保留为备选**。

### 1.2 授权与目录边界（关键前置）

现行推荐「目录授权（原快速授权）」，2026-11-30 更新：

```text
① 授权页：
https://pan.baidu.com/union/oauth/authorize
  ?client_id={AppKey}&redirect_uri={URL_ENCODED}&state={RANDOM}&show_dir=1
  用户在授权页选「指定目录授权」或「全盘授权」

② 回调：{redirect_uri}?code={code}&state={state}  （code 10 分钟一次有效）

③ 服务端换 token：
POST https://pan.baidu.com/xpan/oauth/code2token   (Content-Type: application/json)
{ "client_id": AppKey, "client_secret": SecretKey, "code": code, "redirect_uri": ... }
返回 access_token / refresh_token / expires_in(30天) / scope / authorized_paths

④ 服务端刷新：
POST https://pan.baidu.com/xpan/oauth/refreshtoken  (refresh_token 单次有效，必须覆盖保存)
```

**权限与配额（2026-07-03 更新）**：

- 未通过上线审核：接口频率 **10 次/小时**、最大 **10 个用户**；错误码 `20011`（超用户数）、`20012`（超频控）、`20013`（无接口权限）。
- 上线审核后：按需白名单分配配额。
- 2026-06-03 后创建的应用，`/rest/2.0/xpan/file?method=download`、`/rest/2.0/xpan/multimedia?method=listall`、`method=meta`、`method=move`、`method=precreate` **仅支持 `/apps/{appname}`**；目录授权 `show_dir=1` 可让用户主动扩展到自选目录。
- 必须校验每次访问的 `path` 是否在 `authorized_paths` 内。

### 1.3 文档能力核实

- `lodocpreview` / `docpreview` 字段**已下线**（《获取文档列表》2026-09-02 明确标注「不要作为新业务依赖」）。
- 「文档处理服务」（PDF/Word/PPT 极速预览、格式转换）需发邮件 `ext_mars-union@baidu.com` 商务开通付费，**不适合个人轻量项目**。
- 因此 doc/PDF 必须**自研端上渲染**：下载原文件 → 端上大字浏览。

---

## 2. 轻量化总体架构

```text
┌──────────────────────────────────────────────────────────────┐
│              父母手机 / 安卓电视（同一 APK）                    │
│  Kotlin + Jetpack Compose + Media3(ExoPlayer) + PdfRenderer   │
│                                                              │
│  ┌────────────┐   ┌─────────────┐   ┌──────────────────────┐ │
│  │ 适老化 UI  │   │ 本地索引缓存 │   │ 媒体/文档渲染器       │ │
│  │ 手机/电视  │   │ (目录+进度) │   │ ExoPlayer / PdfRenderer│ │
│  └─────┬──────┘   └──────┬──────┘   └──────────┬───────────┘ │
│        └─────────────────┴─────────────────────┘             │
│                          │ Repository (BaiduRepo)            │
└──────────────────────────┼───────────────────────────────────┘
                           │ HTTPS 直连（不经过云函数）
       ┌───────────────────┼────────────────────┐
       ▼                   ▼                    ▼
  xpan/file?list     xpan/file?streaming   dlink + access_token
  xpan/multimedia    (M3U8，无广告优先)    (User-Agent: pan.baidu.com)
       └───────────────────┼────────────────────┘
                           │
                  pan.baidu.com（百度网盘）

┌─────────────────────────────────────────┐
│ 极薄云函数（仅 2 个接口，不中转任何文件）  │
│  POST /oauth/token   ← code / refresh    │
│  仅此处持有 SecretKey（环境变量）          │
│  → 返回 access_token/refresh_token/paths │
└─────────────────────────────────────────┘
```

**为什么必须有一个云函数**：`code2token` 与 `refreshtoken` 都需要 `client_secret`。把 SecretKey 放进 APK 等于公开（`studyjourney/lib/data/cloud/baidu_cloud_provider.dart` 在 2026-11-16 安全整改中已专门把 SecretKey 移到云函数 `baidu.oauthToken`，这是现成教训）。云函数可以用 CloudBase / 单文件 Node.js，代码量 <100 行，只做 OAuth 交换，无带宽成本。

**技术选型（本机已具备 `D:\Android\SDK`，platforms 36/37、build-tools 36、Gradle 9.3.1、JDK 25）**：

| 层 | 选型 | 理由 |
|---|---|---|
| UI | 原生 View + Kotlin（实际实现，零 Compose / appcompat 依赖） | 一套代码双形态，APK 仅 5.2MB；TV 用 `StateListDrawable` 焦点框 + D-pad 导航 |
| 播放 | `androidx.media3:media3-exoplayer` + `media3-hls` | 原生支持 HLS M3U8、自定义 HTTP Header、SurfaceView 硬解 |
| 文档 | 系统 `PdfRenderer`（API 21+）+ `java.util.zip` + `XmlPullParser` 解析 docx | 零重量级第三方库，可控缩放/大字 |
| 网络 | OkHttp（跟随 302、自定义 UA、缓存控制） | dlink 302 与防盗链处理最稳 |
| 本地数据 | Room 或简单 JSON 文件 + `EncryptedSharedPreferences` 存 token | 目录索引缓存，减少 API 调用（应对 10 次/小时） |
| 最低版本 | `minSdk 26`（覆盖 2017 后电视盒子与手机），`targetSdk 35/36` | 兼顾老电视盒子 |

### 2.1 播放链路（广告零容忍 + 三级降级）

```text
用户点文件
  ├─ 读取本地缓存进度
  ├─ 手机端：优先 dlink 直链 → ExoPlayer（MP4/MP3/M4A 原生硬解，无广告）
  │          若格式不支持 → 走 streaming M3U8
  ├─ 电视端：优先 streaming M3U8（转码兼容性好、秒开、可选 480/720/1080）
  │          └─ 若 errno=133（广告）→ 立即放弃 streaming，降级 dlink
  └─ 都失败 → 后台静默缓存当前一个文件到私有目录 → 本地播放
              （进度页只显示大字提示，不弹任何广告/诱导）
```

**ExoPlayer 关键实现点**：

- 用 `DefaultHttpDataSource.Factory().setDefaultRequestProperties(mapOf("User-Agent" to "pan.baidu.com"))` 请求 dlink；M3U8 文本由 App 先经 OkHttp 携带规范 UA 拉取，再以 `data:` 或本地代理 URL 交给 ExoPlayer（避免 ExoPlayer 拉 M3U8 时 UA 不合规）。
- 电视盒子务必用 `SurfaceView`（`PlayerView` 默认 `'surface'`），参考 `basefit/docs/tv.md` 实测：TextureView 在 Amlogic 等芯片上会触发 `OMX.google.h264` 软解导致卡顿。
- 播放页 `FLAG_KEEP_SCREEN_ON`，防盒子屏保遮挡。

### 2.2 文档阅读器（字体放大为核心）

| 格式 | 方案 | 放大实现 |
|---|---|---|
| PDF | `PdfRenderer` 逐页渲染到 `Bitmap` → `Canvas` 按缩放比绘制 | 按钮「A− / A+」+ 双指捏合（**不依赖三指手势**），缩放 100%~400%，支持「适合宽度 / 适合整页」，字号档位持久化；翻页用大按钮 + 遥控器 ◀▶ |
| DOCX | `ZipInputStream` + `XmlPullParser` 提取 `word/document.xml` 段落文本 | 大字排版：默认 24sp、可放大至 48sp，行距 ≥1.3，段距 ≥1.3×行距，高对比度 |
| DOC（老格式） | MVP 不支持，提示「请让子女转成 PDF 或 DOCX」 | — |

> 注意：`PdfRenderer` 渲染的是页面位图，放大到 400% 时按视口分块渲染（`Matrix` + `Rect` 裁剪）避免 OOM；电视上单页自适应显示，遥控器 OK 进入放大/还原。

---

## 3. 适老化国家标准与落地对照

### 3.1 现行标准体系（2026-12 核实）

| 标准 | 编号 | 发布 / 实施 | 性质 |
|---|---|---|---|
| **移动互联网应用程序适老化技术规范** | **GB/T 47523-2026** | 2026-04-30 / **2026-11-01** | 推荐性国家标准（工信部归口，中国信通院等起草），含可感知性、可操作性、可理解性、兼容性、安全性 + 测试方法 |
| 政务服务平台适老化服务建设指南 | GB/T 47797-2026 | 2026-04-30 / 2026-11-01 | 推荐性国标 |
| 移动终端适老化技术要求和测试方法 | YD/T 6614-2025 | 2025-12-17 / 2026-04-01 | 通信行业标准（显示/音频/语音/远程辅助/应急） |
| 读屏软件技术要求 | GB/T 36353-2026 | 2026-11-28 / 2027-02-01 | 推荐性国标，替代 2018 版 |
| 信息技术 互联网内容无障碍可访问性技术要求与测试方法 | GB/T 37668-2026 | 2026-11-28 / 2027-02-01 | 推荐性国标，替代 2019 版 |
| 移动互联网应用(APP)适老化通用设计规范 | 工信部 2021-04-07 | 2021 | 部门规范（部分量化指标更严，可作为加严依据） |

### 3.2 GB/T 47523-2026 硬指标 → YYPlayer 设计值

| 条款 | 国标要求 | YYPlayer 落地（取严） |
|---|---|---|
| 4.2.1 字号 | 宜无衬线；可随系统或应用内调整；适老版默认主要文字 **≥18dp/pt** | 默认 **22sp**，应用内 3 档（22 / 26 / 32sp），跟随系统字体缩放；最大档主要文字 ≥30sp |
| 4.2.2 行距 | 行距 **≥1.3 倍**，段距 **≥1.3×行距** | 正文行距 1.5 倍，段距 2.0 倍 |
| 4.2.3 对比度 | **≥4.5:1**；字号 ≥18dp/pt 时 **≥3:1** | 全App **≥7:1**：米白 `#FAF8F3` + 深墨 `#1A1A1A`（约 15:1），主按钮暖橙 `#C2410C` + 白字（约 5.2:1） |
| 4.2.4 颜色用途 | 颜色不作为唯一提示 | 状态一律「图标 + 文字 + 语音提示」，不用纯红/绿区分 |
| 4.2.5 验证码 | 非文本验证码需提供文字/语音替代 | 本项目不设图形验证码；百度授权页由百度提供，引导子女协助 |
| 4.3.1 焦点尺寸 | 适老版首页主要组件 **≥48×48dp**，其他页 **≥44×44dp**（工信部 2021 规范适老版主要组件 **≥60×60dp**） | 全App主操作 **≥64×64dp**，TV 焦点框 3px 高对比描边 + 放大 1.05 + 底色提亮，3 米可见 |
| 4.3.2 手势 | 手势结果需反馈；避免 ≥3 指手势 | 全部操作用单击/大按钮，进度拖动用「±15 秒」大按钮；缩放支持按钮 + 双指，不用三指 |
| 4.3.3 操作时间 | 非必要不设限时 | 无自动登出、无自动跳页、无超时关闭 |
| 4.4 可理解性 | 安装时引导；显著入口；「长辈版」标准功能名及别名 | 应用本身即长辈版，名称含「长辈版」；设置内保留切换入口 |
| 4.5 兼容性 | 不限制读屏等辅助技术 | TalkBack 全控件 `contentDescription`，焦点顺序按阅读顺序；播放/翻页均可用读屏操作 |
| 4.6.1 广告插件 | 适老版严禁广告及插件、无诱导按键 | **零广告、零弹窗广告、零内购、零第三方 SDK 统计**；`errno=133` 直接降级不展示 |

### 3.3 超越国标的「极致适老」细节

- **首页只有 3 个大卡片**：「看视频」「听戏/听书」「看文件」，加一个大「设置」；无文件夹树、无搜索框、无红点、无信息流。
- **记忆与续播**：每个文件保存播放位置与文档页码，首页置顶「接着看《xxx》」大卡片。
- **遥控器防误退**：返回键在播放页弹「要退出吗？」确认框，默认焦点在「继续看」；首页按返回需再按一次才退出（参考 `basefit/docs/tv.md` 的 `_exitDialogOpen` 防重入与焦点抢夺修复）。
- **错误说人话**：`errno=31360`→「连接过期了，点这里重新连」；`errno=20012`→「网盘忙一会儿，歇半分钟再试」；绝不显示错误码。
- **语音引导（可选 TTS）**：首次进入播报「点屏幕中间的大按钮开始看」；长按文件名朗读标题。
- **单一授权引导页**：大字 3 步图 + 子女可扫码远程协助；授权后把指定目录固定为根，父母永远看不到其他文件。

---

## 4. 与三个参考项目的复用关系

| 项目 | 复用点 |
|---|---|
| `D:\Works\shizang` | 原生 Android 工程骨架（`minSdk 24 / targetSdk 34`、`AndroidManifest.xml`、`build.sh`、纯 Java/Kotlin + 轻依赖风格）；HTTP/JSON 工具的轻量写法 |
| `D:\Works\studyjourney` | `lib/data/cloud/baidu_cloud_provider.dart`：OAuth 授权码模式、`scope=basic,netdisk`、`xpan/file?method=list`、`xpan/multimedia?method=filemetas&dlink=1`、dlink 拼 `access_token`、`errno=-6` 刷新重试、**SecretKey 只放云函数 `baidu.oauthToken`** 的安全架构 |
| `D:\Works\basefit` | `docs/tv.md`：TV 焦点可见性、D-pad 导航交接、防误触/防屏保、`SurfaceView` vs `TextureView` 硬解实测结论、零时长页面转场防闪黑；`LEANBACK_LAUNCHER` + `android:banner` 配置 |

---

## 5. 落地步骤与验证清单

> **实施状态（2026-12-28）**：MVP 已编码完成并编译通过；极薄 OAuth 云函数 `yyplayer-oauth` 已部署至 CloudBase（端点 `https://jd-env-1-d2gji8shned0b13a5.service.tcloudbase.com/yyplayer-oauth`）；已通过无线 adb `192.168.1.45:5555` 安装到家里电视（A4111 / Android 11 / leanback_only），首屏、焦点、D-pad 导航、授权码输入与错误提示链路验证通过。电视内置浏览器加载百度授权页失败，授权须在手机完成。待完成真实 code 授权后的播放与文档端到端验收。

1. **开放平台侧（先做，决定可行性）**
   - 确认 AppID `125142362` 的审核状态、可访问目录权限与 `show_dir=1` 目录授权是否生效；个人自用也建议提交上线审核以解除 10 次/小时、10 用户限制。
   - 云函数部署（仅 `code2token` / `refreshtoken`），`client_id` / `client_secret` 存环境变量，**不写入 APK、不写入日志**。
2. **MVP 开发（单 APK）**
   - OAuth 目录授权 + `authorized_paths` 校验 + token 自动刷新
   - 目录列表缓存 + 3 大卡片首页
   - ExoPlayer 播放（dlink 优先 / streaming 降级 / 无广告）
   - PdfRenderer + docx 大字阅读
   - TV D-pad 焦点与防误退
3. **真机验收（手机 + 电视盒子各一台）**
   - 分别用普通账号与 SVIP 账号测 `streaming` 与 `dlink`，确认 `errno=133` 时能静默降级
   - 测试 `dlink` 过期（8h）、`access_token` 过期（30 天）、断网重连
   - 用系统最大字体 + TalkBack 走查全部页面；TV 用 3 米距离看焦点是否一眼可见
   - 核对 GB/T 47523-2026 第 5 章测试方法与本方案对照表逐项通过

---

## 6. 文档出处

- 百度网盘开放平台：https://pan.baidu.com/union/doc/
  - 《播单下音频播放》`/基础网盘服务/播单能力/播单下音频播放/`（含 `method=streaming` 完整定义）
  - 《视频播放-FAQ》`/faq/视频播放/`
  - 《下载》`/基础网盘服务/下载/`
  - 《查询文件信息》`/基础网盘服务/获取文件信息/查询文件信息/`
  - 《获取文档列表》`/基础网盘服务/获取文件信息/获取文档列表/`
  - 《权限与配额》`/使用入门/权限与配额/`
  - 《目录授权》`/使用入门/接入授权/目录授权/`
  - 《文档处理服务》`/网盘特权服务/文档处理服务/`
  - 《Android SDK 使用入门模板》`/sdk/android/sdk使用入门模板/`
  - 《音视频内核模块（不带播控ui）》`/sdk/android/音视频内核模块-无ui/`
  - 《文档中心更新日志》`/更新日志/文档更新日志/`
- 全国标准信息公共服务平台：GB/T 47523-2026 `https://std.samr.gov.cn/gb/search/gbDetailed?id=511EBC5967BF9318E06397BE0A0AFBD5`
- 工业和信息化部《移动互联网应用(APP)适老化通用设计规范》：`http://wza.isc.org.cn/bztx/bzjd/mobile`
