# 澄流 APK · GitHub 编译说明

作者：无聊

这是在朋友版匹配的 NekoBoxYF custom 源码基线上的独立改动。代理核心、VpnService、节点数据库、协议编辑器保留；新增 `ChengliuDiagnosticsActivity`、`assets/chengliu.html` 和侧边栏“网络体检”。包名 `com.wuliao.chengliu`，版本 `0.1.0-chengliu`。

## 编译

把源码包内容上传到自己的 GitHub 仓库，推送 `chengliu` 分支，运行 Actions 中的 **Build Chengliu APK**。工作流会在 Ubuntu runner 上安装 Java 17、Go 1.25、API 35、Build Tools 35.0.1、NDK 25；拉取 `hev-socks5-tunnel`；构建 geo 资源和 libcore；用一次性 CI 密钥签名 arm64 APK；执行 apksigner、资源存在和 SHA-256 检查，并上传 `chengliu-apk` artifact。

源码目录的 `.github/workflows/build-chengliu.yml` 来自本交接目录的 `build-chengliu.yml`；如果上传源码包后没有该文件，把它复制到 `.github/workflows/`。

CI 密钥每次临时生成，不携带朋友版或维护者的发布密钥。新 APK 不能覆盖安装朋友版，因为包名和签名不同；两者可以并存。

## 真实检测

用户主动点击“网络体检”后，原生模块采集：网络传输类型、系统 DNS、Private DNS 可见状态、IPv4/IPv6 出口、HTTPS 响应时间、1 MiB 下载采样和 IPPure 来源结果。移动网络不自动上传测速数据；下载有固定上限。

DNS 没有权威 nonce 探针时显示“证据不足”，不会把解析器地址差异当作泄露。IPv6、应用内 DoH、分应用排除和递归 DNS 需要后续真实探针与真机矩阵。IPPure 字段属于外部来源，不显示“100%纯净”。

## 当前证据

本地静态检查已通过：Manifest、菜单、strings、快捷方式、图标 XML；HTML 脚本语法；诊断按钮和原生桥接各一个；关键配置中旧包名无残留；原 release.keystore 已移除。

本地未生成 APK：Minis 是 Alpine aarch64，Android CLI 的 x86_64 glibc 运行器无法直接执行。目标构建路径是 GitHub Ubuntu Actions。当前不能把源码包称作已经编译的 APK；Actions 成功前，offline/live/device 都是未知。

## 许可证与回滚

源工程及依赖许可证需要随分发履行，请保留 LICENSE、源码和修改。源码包不包含用户节点、订阅、Cookie、Token 或私钥。删除 GitHub 分支或 artifact 即可回滚；安装测试包时卸载 `com.wuliao.chengliu` 不影响朋友版 `com.nb4a.llyufeng`。
