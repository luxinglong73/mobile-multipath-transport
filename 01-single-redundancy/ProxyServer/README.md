# Full-Redundancy ProxyServer (`01-single-redundancy/ProxyServer`)

Linux 用户态 TUN/UDP 双路全冗余代理服务端（26 字节 `HonHdr`）。

## 主要组件

- `com.neu.acceleration.RunDownlink`：全冗余代理主启动入口（校验并输出 `protocol=26, downlink=redundant, uplink=shared-dedup` 启动信息）。
- `com.neu.acceleration.thread.UplinkRecvRunnable`：监听 Wi-Fi（`18881`）与蜂窝（`18882`）UDP 端口，执行短包/非法包过滤、会话映射更新与 65,536 包滑动窗口去重，并将首达报文写入 `tun0`。
- `com.neu.acceleration.Downlink`：从 `tun0` 读取回程 IPv4 包，统一分配序号后双路复制下发。
- `com.neu.acceleration.thread.PingRunnable`：基于不可变会话快照的辅助连通性探测线程（已消除重连竞态）。
- `com.neu.tun.TunDevice`：Linux `/dev/net/tun` JNI 读写封装，支持 `-Dtun.lib.path`、`TUN_LIB_PATH` 或当前目录相对路径动态加载 `tunDevice.so`。

## 测试与启动

```bash
mvn -B test package dependency:copy-dependencies -DincludeScope=runtime
bash ../../scripts/build-jni.sh .
sudo bash start-redundant.sh
```
