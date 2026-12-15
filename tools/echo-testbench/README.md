# Echo Testbench (`tools/echo-testbench`)

用于测量端到端 RTT 与隧道各分段处理开销（协议栈绕行、客户端封装/解封装、代理端 TUN 读写开销）的配套回显基准工具。

## 目录结构

- `Server/`：Java 轻量级 UDP/TCP 回显业务服务端（默认监听 UDP `18883`，切换 isUDP 后可使用 TCP `18884`，主入口 `com.neu.server.Send`）。
- `TestGame/`：Android 探测发包客户端（包名 `com.neu.testgame`，已在三个阶段的多路径客户端 `AppAdapter` 白名单中预置）。

## 构建与使用

1. **启动回显服务端**（建议部署在独立测试服务器或代理主机上，放行 `UDP 18883`）：
   ```bash
   cd tools/echo-testbench/Server
   mvn -B package
   java -Decho.udp.port=18883 -cp target/classes com.neu.server.Send
   ```
2. **配置并构建 `TestGame` 客户端**：
   从仓库根目录进入 TestGame，使用 JDK 11 和 Android SDK 33。默认目标是隧道网关 10.0.0.1，独立部署时将参数改为回显服务器地址。
   ```bash
   cd tools/echo-testbench/TestGame
   ./gradlew :app:assembleDebug -PechoHost=10.0.0.1
   ```
3. **注意事项**：跨设备时间戳（如手机与云服务器的 `System.nanoTime()`）属于不同时钟域，不可直接相减计算单向时延；无时钟同步条件下应在同一终端基于发送与回显接收时间差统计端到端 RTT。
