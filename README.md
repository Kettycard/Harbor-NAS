# 港湾 NAS · Android 1.0.1

港湾 NAS 是面向群晖 DSM 的第三方 Android 客户端。应用需要 Android 8.0 或更高版本，推荐连接运行 DSM 7.x 的设备。

## 安装与连接

1. 在 Android 手机上安装签名 APK `Harbor-NAS-1.0.1.apk`。如果系统询问安装来源，只给正在打开 APK 的应用授予本次安装所需权限。
2. 打开应用，输入 DSM 根地址，例如 `https://nas.example.com:5001`。默认使用 HTTPS，应用验证主机名并接受 Android 信任的系统 CA 和用户安装的 CA。在可信局域网或 VPN 中，可开启登录页的「兼容连接」：
   - 仅提供 HTTP 的 DSM：填写完整地址，例如 `http://192.168.1.10:5000`。HTTP 会明文传输账号、密码和会话数据。
   - 使用自签名或不受信任的 HTTPS 证书：填写 HTTPS 地址，核对应用显示的 SHA-256 指纹后选择「信任并连接」。信任仅适用于本次会话及确认的证书。
3. 输入 DSM 账号和密码。使用 TOTP 的账号可以展开「使用两步验证码」并填写动态码。容器功能还需要已安装的相关套件，以及访问该套件的账号权限。
4. 可以用「进入演示」离线查看界面和试用操作。演示中的改动在退出演示后清除。

APK SHA-256 校验值

```text
8c8c14e622bade762205fbcb65b54bd177c1732947877543918adf0e6b284bbc
```

此安装包使用独立发布证书。用源码自行构建时可以使用自己的签名。Android 覆盖升级要求签名一致。源码包不含发布私钥。

## 功能

| 页面 | 可用功能 |
| --- | --- |
| 概览 | NAS 型号、DSM 版本、运行时间、系统温度、处理器及内存占用、网络收发速率、网口详情与 IP、多存储卷容量及硬盘状态，以及容器运行数量与远程重启/关机 |
| 文件 | 共享目录浏览、分页、排序、递归搜索、收藏、文件上传和下载、新建文件夹、重命名、复制、移动、删除 |
| 预览与分享 | 图片、UTF-8 文本、PDF 分页预览，其他格式可交给 Android 兼容应用。创建 File Station 分享链接，支持密码和有效期 |
| 容器 | 容器列表筛选与搜索、容器详情（端口/挂载/环境变量/资源）、启动/停止/重启/删除、日志搜索刷新与导出分享。本地镜像筛选/拉取/删除。Compose 项目详情与启停 |
| 设置 | 浅色、深色或跟随系统，连接信息，以及打开 DSM 浏览器页面 |

搜索展示前 200 条匹配结果。内置文本预览最多读取 1 MiB，图片、PDF 和交给其他应用的临时文件最多 32 MiB。更大的文件可通过 Android 文件选择器直接下载。操作期间保持应用运行。应用保存上一次连接地址、账号名称、收藏及外观设置，密码和会话凭据不写入配置。

概览在前台显示时，每 10 秒更新处理器与内存占用和网络收发速率。网口信息、存储卷与硬盘状态在打开概览或手动刷新时更新。监控及电源控制功能取决于 DSM 版本和当前账号权限。

当前版本使用 DSM 直连，文件操作使用 File Station Web API。QuickConnect 中继、Secure SignIn 推送审批、后台备份或同步、群晖 Photos 和 Drive 功能未实现。容器功能使用 DSM 套件公布给 Web 客户端的内部接口，具体功能取决于套件版本及权限。启动、停止和拉取的结果以 DSM 返回的状态为准。遇到错误或超时，请刷新检查服务器状态再重试修改操作。

## 构建与测试

用 Android Studio 打开本目录，或使用 JDK 17、Android SDK Platform 35、Android SDK Build Tools 35.0.1 和 Gradle Wrapper。

```bash
./gradlew :app:assembleDebug
```

调试 APK 位于 `app/build/outputs/apk/debug/`。独立签名构建可以使用 `tools/package-apk.sh`。用 `ANDROID_HOME` 指定 Android SDK，`HARBOR_KEYSTORE` 指定 PKCS12 或 JKS 密钥库，`HARBOR_KEY_PASSWORD_FILE` 指定密码文件，`HARBOR_KEY_ALIAS` 默认为 `harbornas`。构建脚本最后检查 APK 签名和对齐。

接口集成测试通过本地模拟 DSM 服务器覆盖 HTTP 开关、自签名证书确认、API 发现、登录、文件请求、传输、容器和错误处理。准备 Maven 依赖 `org.json:json:20250107` 的 JAR 后运行以下命令。

```bash
HARBOR_JSON_JAR=/path/to/json-20250107.jar ./tools/test-api.sh
```

接口文档见 [群晖 DSM 登录 Web API](https://kb.synology.com/en-uk/DG/DSM_Login_Web_API_Guide/3)、[群晖 File Station API](https://global.download.synology.com/download/Document/Software/DeveloperGuide/Package/FileStation/All/enu/Synology_File_Station_API_Guide.pdf)和[社区 Container Manager 接口参考](https://n4s4.github.io/synology-api/docs/apis/classes/docker_api)。
