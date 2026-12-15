# 让 AI 安装移动多路径传输实验平台

在能执行终端命令的 AI 编程助手里复制下面的提示词。它会分别在 Linux 代理机和连接手机的电脑上执行脚本。只有源码和电脑也能先跑构建测试。

```text
请从 https://github.com/luxinglong73/mobile-multipath-transport 获取源码，已有目录就复用并保留本地改动。先读 AGENTS.md、AI_INSTALL.md 和 SECURITY.md。
我要安装【单机冗余 / 上行聚合 / D2D 协同】。代理机使用【已有 SSH 别名或本机】，手机可达的代理 IPv4 是【填写地址】，目标手机是【adb devices -l 中选定的设备】。缺少信息时集中问我，不要猜设备或索取密码。
请核对双端版本和环境，使用仓库脚本安装依赖、测试、启动代理、编译并安装客户端。涉及管理员权限、网络变更或覆盖已有 App 时先说明影响，按我的授权执行。没有服务器或手机时只做可用的构建测试。
最后分别报告单测、代理就绪、APK 路径、手机安装、实际双路流量和停止回滚方法。没有实测的项目请明确标注。
```

## 选模式和环境

| 模式参数 | 目标 | 构建 JDK | Android SDK 平台 | 手机最低 API |
|---|---|---:|---:|---:|
| `redundancy` | 单机 Wi-Fi 与蜂窝双发 | 11 | 30 | 24 |
| `aggregation` | 单机上行聚合 | 11 | 30 | 24 |
| `mesh` | Wi-Fi Direct 多机协同 | 17 | 34 | 26 |

两端都从仓库根目录运行。新机器先执行以下命令，已有工程用 `git status -sb` 检查工作区。用 `git rev-parse HEAD` 核对两端提交。SSH 登录地址可能与手机可访问的代理地址不同。

```bash
git clone https://github.com/luxinglong73/mobile-multipath-transport.git
cd mobile-multipath-transport
git rev-parse HEAD
```

## Linux 代理机

仅使用受控实验网络中的专用主机。隧道没有身份认证和载荷加密。开始前将 UDP 18881、18882 的入站访问限制到实验客户端，确认可使用 `/dev/net/tun`。脚本不会代改云安全组。参见[安全说明](SECURITY.md)。

Debian / Ubuntu 首次部署用下面一条命令。把 `redundancy` 换成选定的模式。以普通用户执行，安装系统依赖和启动代理时会调用 sudo。保持这个终端打开，另开终端处理客户端。

```bash
bash scripts/install.sh redundancy --deps --run
```

- `--deps` 使用 apt-get 更新索引并安装 OpenJDK 17、Maven、g++、iproute2、iptables 和 procps。已有工具可省略。其他发行版先自行准备同类工具，JDK 11 或 17。若 Maven Central 限流，追加 `--mirror` 使用仓库 CI 的 Google 镜像。
- `bash scripts/install.sh redundancy --check` 检查工具、TUN、路由和端口，不安装依赖。缺少依赖时可先运行带 `--deps` 的构建。仅构建用 `bash scripts/install.sh redundancy`，会清理对应模块的 Maven target、编译 JNI、运行测试、打包并复制运行依赖，不需要 TUN。
- `--run` 在构建后启动，`--start` 复用已构建的同模式产物。代理固定使用 tun0、10.0.0.1/24、MTU 1320。已有 tun0、冲突路由、残留状态或 UDP 端口占用时停止，换用干净实验机或先查明冲突。不要在运行期间重新构建同一模块。
- 启动会临时启用 IPv4 转发，添加 TUN、FORWARD 及 NAT 规则。出现 `READY` 表示代理进程已绑定两个本地 UDP 端口。可另用 `ip -4 addr show tun0`、`sudo ss -lunp` 检查。外部连通性还需手机实测。

**停止与恢复**　在启动终端按 Ctrl+C。脚本会停止代理、撤销本次新增的规则和接口，并恢复原转发值。依赖包和构建结果会保留。若进程被强制终止，先核实代理已停，状态目录确实来自本次启动，再执行以下命令。不要在代理运行时清理，也不要删除其他服务的规则。

```bash
sudo env STATE_FILE=/run/multipath-install/state bash scripts/teardown-tun-nat.sh
sudo rmdir /run/multipath-install
```

## 连接手机的电脑

准备 Python 3.9+、所选 JDK、Android SDK 和 USB 调试授权。Windows 用 `python`，Linux/macOS 可换成 `python3`。设置 `ANDROID_HOME` 和对应的 `JAVA11_HOME` 或 `JAVA17_HOME`，也可用匹配版本的 `JAVA_HOME`。以下路径仅作示例。

```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:JAVA11_HOME = "C:\Java\jdk-11"
$env:JAVA17_HOME = "C:\Java\jdk-17"
& "$env:ANDROID_HOME\platform-tools\adb.exe" devices -l
```

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export JAVA11_HOME=/usr/lib/jvm/java-11-openjdk-amd64
export JAVA17_HOME=/usr/lib/jvm/java-17-openjdk-amd64
"$ANDROID_HOME/platform-tools/adb" devices -l
```

若 SDK 组件不齐，在 Android Studio SDK Manager 中安装表中的平台、Build Tools 30.0.3 和 Platform Tools。也可先装 Command-line Tools (latest) 和 JDK 17，在构建命令上加 `--sdk` 让脚本调用 sdkmanager，许可提示由本人处理。首次下载 Gradle 和依赖需要联网，已有完整缓存可加 `--offline`。Windows 中文目录会临时映射空闲盘符，正常退出后释放。

**先检查或只构建**　示例 IP 仅用于构建演示，无法连通。脚本会运行 app 单测，生成 Debug APK 并打印准确路径。已有 `local.properties` 时确保 sdk.dir 与 ANDROID_HOME 一致。已有 keystore.properties 会沿用项目签名设置。

```bash
python scripts/install_android.py redundancy --host 203.0.113.10 --check
python scripts/install_android.py redundancy --host 203.0.113.10
```

**构建并安装**　将下面的地址换成手机可达的真实代理 IPv4，将 SERIAL 换成选定手机的序列号。首次连接时在手机上确认 USB 调试授权。Mesh 模式为每台手机分别执行同一条命令，更换 SERIAL。

```bash
python scripts/install_android.py redundancy --host 192.168.1.20 --device SERIAL
```

- 不传 `--device` 不会安装。可加 `--check` 只检查设备状态、API 和同名包。三个模式共用 `com.neu.acceleration`，已有应用时默认停止。仅在明确同意覆盖后加 `--replace`。签名冲突或版本降级时停止，保留原有数据。
- 安装后以 `adb -s SERIAL shell pm path com.neu.acceleration` 返回包路径为准。`unauthorized` 时解锁手机确认授权，`offline` 时检查 USB 连接。脚本不会自动点击 VPN 同意框。

## 验收

1. 真机同时打开 Wi-Fi 和移动数据。Mesh 还需按[组网指南](docs/d2d-mesh-networking.md)建立 Wi-Fi Direct 邻居连接并授予相关权限。
2. 打开客户端，选择目标应用，按 START 并在系统提示中同意 VPN。用[回显工具](tools/echo-testbench/README.md)或已授权的目标应用产生测试流量。
3. 对照客户端路径计数、服务端收发和业务响应，确认两条路径都有预期流量。只有端口监听或握手不能证明业务转发。故障时依次排查代理地址、入站限制、模式、VPN 授权和实际出口。记录实验时参考[评测指南](docs/reproduction-and-evaluation.md)。
4. 结束时断开手机 VPN，停止代理，核对 tun0、转发值和规则恢复情况，并收回临时入站授权。
