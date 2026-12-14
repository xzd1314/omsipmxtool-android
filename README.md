# omsipmxtool 手机版（Android）

把 [splDANHENG/omsipmxtool](https://github.com/splDANHENG/omsipmxtool) 的 PMX → OpenOMSI 人物转换流程移植到 Android：
Kotlin 重写转换内核，界面用 Jetpack Compose Material 3，目标 Android 15（targetSdk 35），最低 Android 8.0（minSdk 26）。

包名 `top.xzd1314.omsimod`，版本 `0.6-mobile1`。

源码仓库：<https://github.com/xzd1314/omsipmxtool-android>（AGPL-3.0-only）。

## 0.6.1 修复

- **安装层级**：人物包根目录是 `Humans/<角色>/…`，直接复制到 `Humans/OMSIMod_<id>` 会套成
  `Humans/OMSIMod_<id>/Humans/<角色>/`，而 drivers.txt 指向 `Humans\OMSIMod_<id>\driver.hum`，
  游戏找不到司机，进车后座位上没人。现在只取内层角色目录，并校验 `driver.hum` 是否存在。
- 已装过旧版的设备，重新点一次「安装并应用到所选地图」即可覆盖，之后重启游戏。

## 功能

| 页面 | 作用 |
| --- | --- |
| 转换 | 选 PMX（或整个模型文件夹）→ 解析 → 生成人物包；显示身高、网格分段、贴图数与警告 |
| 映射 | 13 部位骨骼自动识别结果，可手动覆盖某个部位 |
| 角色库 | 已生成人物包列表、详情、导出 ZIP、导出给 MT、删除记录 |
| 游戏 | 选择 openOMSI 内容根、扫描地图、安装人物、逐图写 `drivers.txt`、恢复原司机、MT 手动安装指引 |
| 关于 | 版本、激活状态、开源许可、已知限制 |

转换内核与桌面版保持同样的规则：13 部位 SLOTS、日/英骨骼别名、D 腿变形骨、T-pose 烘焙、按身高缩放、
O3D v1 写入、贴图 diffuse 烘焙与去重、`model.cfg` / `driver.hum` / `bodytoggle.json` / `conversion-report.json` / `INSTALL.txt`、
按 dominant slot 掩码拆分网格并写入 body marker。

## 构建

需要 JDK 17、Android SDK platform 36 + build-tools 36（compileSdk 36，targetSdk 35）。

```bash
export JAVA_HOME=$HOME/.buildtools/jdk-17
bash scripts/build-apk.sh :app:assembleDebug
bash scripts/build-apk.sh :app:assembleRelease   # 使用 keystore/omsimod-release.jks 签名
```

产物在 `app/build/outputs/apk/{debug,release}/`。Release 已开启 R8 full mode + 资源压缩，
`app/build/outputs/mapping/release/mapping.txt` 是混淆映射，务必留存以便还原崩溃栈。

## 游戏目录（Android 版 openOMSI）

openOMSI 在 Android 上把内容放在共享存储：

```
/storage/emulated/0/openOMSI/OMSI 2/
  Humans/                      ← 人物
  maps/<地图名>/drivers.txt    ← 每图司机列表
  Vehicles/
```

应用通过 SAF（`ACTION_OPEN_DOCUMENT_TREE`）让用户选中 `OMSI 2` 目录并持久化授权，不需要 `MANAGE_EXTERNAL_STORAGE`：

- 安装：把人物包 `Humans/<角色>` 复制为 `Humans/OMSIMod_<编号>`，并写 `.omsimod-install.json` 标记；
- 应用：把 `Humans/OMSIMod_<编号>/driver.hum` 插入目标地图 `drivers.txt` **首行**，保留其余行；
- 编码：识别并保留 UTF-8（含 BOM）、UTF-16LE/BE；纯 ASCII 新文件按 ASCII 写，避免旧版解析问题；
- 安全：写入前比对上次写入的哈希，发现文件被外部改动就拒绝覆盖；原始内容以 hex 备份在应用内；
- 恢复：按备份还原，空文件会直接删除而不是留 0 字节。

`drivers.txt` 语义与 openOMSI 的 `omsi-map/src/ailists.rs`、`omsi-scene/src/driver.rs` 一致：逐行 trim、忽略空行、
路径相对内容根、按 `pick % len` 选司机。改动只在游戏重启后生效，新增地图需要再次应用。

## MT 管理器适配

导出按钮会把 ZIP 写到 **`下载/omsipmxtool/`**（API 29+ 走 MediaStore，无需存储权限），MT 管理器打开「下载」即可看到：

- ZIP 根目录就是 `Humans/...` 层级，解压到 `OMSI 2` 即可，不需要手工挪目录；
- 包内附 `MT管理器-安装说明.txt`（UTF-8 带 BOM，MT 文本查看器中文正常）与 `drivers-追加行.txt`（可直接复制到 `drivers.txt`）；
- 说明里强调保存编码与 BOM 的处理，因为 MT 可以指定编码保存，这是它比其他管理器稳的关键；
- 其他文件管理器（系统「文件」、ES、Solid 等）也能用，但常默认改写编码或丢 BOM，导致游戏读不到司机，所以文档把 MT 标为适配最好。

## 加固实现（0.6）

- **JNI 保护层**：`app/src/main/cpp/shield.cpp` 编译成 `libshield.so`（arm64-v8a / armeabi-v7a / x86_64），
  里面保存 `driver.hum`、`model.cfg` 模板与格式常量、`bodytoggle.json` 的 policy 文案、release 签名指纹；
  Kotlin 侧只调用 `Native.driverHum(...)` / `Native.cert()`，反编译看到的只是 JNI 方法名。
- **字符串保护**：`core/Obf.kt` 把授权名单的主机名、域名、证书指纹以异或整数数组存放，运行时解码；
  `Allowlist` 的 URL 全部由解码结果拼接，dex 里搜不到明文。
- **符号与资源**：R8 full mode + `-repackageclasses 'o'` + 自建混淆字典（`app/obfuscation-dictionary.txt`，
  4000 个短名）+ 资源压缩 + 移除 Log。
- **完整性**：签名证书 SHA-256 由 native 返回，release 与内置值不一致即拒绝转换；调试器检测保留。
- 混淆映射 `app/build/outputs/mapping/release/mapping.txt` 打包时归档到 `artifacts/mapping-<版本>.txt.gz`，**不要公开**。

重新编译 native 库（NDK 27）：

```bash
NDK=$HOME/Android/Sdk/ndk/27.0.12077973/toolchains/llvm/prebuilt/linux-x86_64/bin
$NDK/aarch64-linux-android26-clang++ -shared -fPIC -O2 -s -o app/src/main/jniLibs/arm64-v8a/libshield.so app/src/main/cpp/shield.cpp
$NDK/armv7a-linux-androideabi26-clang++ -shared -fPIC -O2 -s -o app/src/main/jniLibs/armeabi-v7a/libshield.so app/src/main/cpp/shield.cpp
$NDK/x86_64-linux-android26-clang++ -shared -fPIC -O2 -s -o app/src/main/jniLibs/x86_64/libshield.so app/src/main/cpp/shield.cpp
```

## 混淆与授权

**加固**

- R8 full mode、`-allowaccessmodification`、`-repackageclasses 'o'`（类名压成单字母）、移除 `Log`、资源压缩；
- 签名证书 SHA-256 校验（release 指纹写死在代码里），重签名的包会在转换前被拦下；
- 调试器检测（`Debug.isDebuggerConnected` + `/proc/self/status` 的 `TracerPid`）、root / 模拟器提示。

**设备名单（当前方案）**

授权名单是一份公开文本：`https://raw.githubusercontent.com/xzd1314/xzd1314.github.io/main/jihuo.txt`，
一行一个设备码（`#` 注释、空行忽略）。应用每次启动按顺序尝试（实测于 2026-12-14，探针提交后每 10s 轮询）：

| 源 | 可用 | 延迟 | 新内容生效 |
| --- | --- | --- | --- |
| raw.githubusercontent.com | ✅ | 0.26s | 约 100s |
| gh-proxy.com/<raw> | ✅ | 1.0s | 跟随 raw |
| ghfast.top/<raw> | ✅ | 2.8s | 跟随 raw |
| cdn.jsdelivr.net + purge | ✅ | 0.9s | 缓存 >240s；先调 purge.jsdelivr.net 刷新后**立即**拿到 |
| raw.gitmirror.com | ❌ 本机 502 | — | — |
| ghproxy.net | ❌ 超时 | — | — |

命中设备码 → 启动弹窗提示“授权通过”；拉到名单但没有本机 → 弹窗提示找作者授权，列出设备码与复制按钮；
全部源失败 → 弹窗提示“连接服务器失败”。转换前会再校验一次状态，未授权不放行。

- 加人：编辑 `jihuo.txt` 追加一行设备码，提交即可，不需要服务器和数据库；
- 查设备码：应用「关于 → 授权」或首次转换被拦时弹出的对话框；
- 边界：名单是明文，拿到源码的人可以改客户端绕过；它挡的是普通用户，不是有心人。

`server/` 里的 Worker + D1 是把同一套逻辑搬到服务端、做成“每码 2 次”的版本，暂未接入客户端，留作后续可选升级。
`tools/license-tool.py` 是旧的离线 RSA 激活码签发脚本，同样保留备查。

## 关于「读完三个链接」

`m3.material.io`、`cs.android.com/androidx/platform/frameworks/support` 在当前网络下不可达（curl 超时，代理同样失败），
`github.com` 可达。因此规范取值改用官方同源镜像：

- androidx GitHub 镜像（与 cs.android.com 同源）的 material3 源码与 tokens：形状 4/8/12/16/20/28/48dp、高度 0/1/3/6/8/12dp、动效 50–1000ms、`Typography()` 默认字阶；
- `google/material-design-icons` 仓库的 `symbols/android/.../materialsymbolsoutlined/*_24px.xml`，共 24 个图标，直接放进 `res/drawable`。

`material-design-icons` 单仓库上百万文件、AndroidX 数百万行，逐字通读不现实；实际交付依据是这三处规范中决定成品的部分
（组件 API、颜色/字体/形状/动效 token、实际使用的图标源文件）。

## 许可

应用主体 AGPL-3.0-only（与上游一致），PMX 读取部分源自 MMD Tools，保留 GPL-3.0-or-later。
**AGPL 要求向分发对象提供对应源码**：混淆可以让逆向更贵，但不能用来规避源码提供义务；收费分发时请随包提供本仓库源码或书面要约。
软件许可不授予第三方模型的使用或分发权限，转换前请核对原模型的配布页面与 Readme。