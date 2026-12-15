# 贡献指南 (Contributing Guide)

感谢关注与参与本项目的开发和实验改进！为保证协议兼容性与实验可复现性，提交 Pull Request 前请遵循以下规范：

## 1. 协议与阶段边界

- **明确改动所属阶段**：
  - `01-single-redundancy` 与 `02-single-aggregation` 使用 **26 字节 `HonHdr`**；
  - `03-d2d-mesh` 使用 **30 字节 `HonHdr`（含 `groupId`）**。
- 修改任何 `HonHdr` 字段、报文枚举或 ACK 语义时，必须同步更新对应阶段的 `Client` 与 `ProxyServer`，并补充双端编解码交叉测试。

## 2. 配置与隐私安全红线

- **严禁提交真实服务器公网 IP、SSH 凭据、私有签名密钥（`.jks` / `.keystore`）、`keystore.properties`、`local.properties` 或第三方云平台 `agconnect-services.json` / `google-services.json`**。
- 文档与默认代码统一使用 RFC 5737 示例地址段（如 `203.0.113.10`）作为占位符。
- 严禁提交编译产物（`.apk`、`.so`、`.class`、`.jar` 依赖副本）或含个人隐私数据的 `.pcap` 抓包文件。

## 3. 实验结论与测试要求

- 提交代码变更前，请确保对应模块的单元测试全部通过：
  - 服务端：`mvn -B test`
  - 客户端：`./gradlew :app:testDebugUnitTest`
- 报告性能或调度改进时，请如实绑定实验条件（终端机型、Android 版本、网络限速/弱网参数、负载大小、样本轮数），同时报告 **均值、P95/P99 时延、恢复时间与额外流量开销**，明确区分本地单测通过与真机网络实测结论。
