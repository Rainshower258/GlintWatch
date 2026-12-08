# Third-Party Notices & Provenance

GlintWatch 自有源码采用 Apache License 2.0（见 `LICENSE`）。本文件记录仓库中涉及的第三方组件、公开注册表事实与协议资料出处：

## 1. 构建与框架依赖

- **Gradle Wrapper**（`gradlew`、`gradlew.bat`、`gradle/wrapper/`）：Apache License 2.0，保留原始版权声明。
- **AndroidX / Jetpack Compose、Kotlin 标准库、Kotlin Coroutines 与 Serialization**：通过 Gradle 依赖解析，遵循各自 Apache License 2.0 条款。
- **传递依赖**：Release 运行时还解析 JetBrains Annotations、Guava ListenableFuture 和 JSpecify。这些组件的 Maven 许可声明均为 Apache License 2.0。APK 中保留了 AndroidX 附带的 Apache 许可文本。
- **LeakCanary**（`debugImplementation`）：仅参与 `debug` 构建用于本地开发期内存泄漏检测，**不会打入 `release` 发布包**，Apache License 2.0。

## 2. 公开事实数据与协议参考

- **IEEE MA-L OUI 注册表**（`app/src/main/java/com/glintwatch/core/OuiData.kt`）：
  - 来源：IEEE Standards Association Public OUI Registry（[IEEE 注册机构](https://standards.ieee.org/products-programs/regauth/oui/)）。
  - 说明：MAC 地址前 3 字节 OUI 归属属于公开登记事实；仅用于辅助标注设备芯片/厂商登记信息，不构成设备用途或行为断言。
- **常见摄像头发现协议魔数与端口**（`app/src/main/java/com/glintwatch/core/VendorProbe.kt`、`LanProbeEngine.kt`）：
  - ONVIF WS-Discovery（UDP 3702）、SSDP（UDP 1900）、mDNS（UDP 5353）用于发现同网设备。协议参考见 [ONVIF Core Specification](https://www.onvif.org/specs/core/ONVIF-Core-Specification.pdf) 和 [Multicast DNS（RFC 6762）](https://www.rfc-editor.org/rfc/rfc6762)。
  - Hikvision SADP（UDP 37020）与 PPPP/iLnkP2P（UDP 32108）基于公开协议文档与安全公告的独立 Kotlin 实现。
  - Dahua DHIP / Legacy、Vivotek、Foscam 的公开端口与发现魔数参考了公开协议文档及开源工具研究（如 [UniversalScanner](https://github.com/julienblitte/UniversalScanner)，许可见该项目，仅参考协议端口与魔数字节事实，未复制其源代码）。
- **服务横幅关键词**（`OuiData.kt`）：
  - 仅收录公开 HTTP/RTSP Server 头与厂商手册可见标识，独立编写正则表达式，未整库打包第三方 `nmap-service-probes` 数据库文件。

## 3. 商标与纠错

- 文中提及的各厂商名称及品牌标识均归其各自权利人所有，仅用于客观说明公开硬件/协议标识特征。
- 若发现指纹归属错误、过时或版权疑义，欢迎通过仓库 Issue 联系，将在核实后及时修正或移除。
