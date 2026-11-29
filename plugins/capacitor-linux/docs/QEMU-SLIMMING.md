# QEMU 精简筹划（Android 侧）

> 目标：把 APK 里的 QEMU 从 **68.8MB**（29.5MB 二进制 + 37.8MB 依赖库 + 1.5MB 其它）砍到
> 尽可能小，同时**不能牺牲"能启动、能跑 apk/python/node"这条底线**。
> 若评估下来复杂度太高或收益不划算，就维持现状（当前 85.5MB 总 runtime 是可用的）。

## 1. 现状（已经是最省的"拿来主义"）

| 项 | 大小 | 来源 |
|---|---|---|
| `qemu-system-aarch64` | 29.5MB | Termux `qemu-system-aarch64-headless 1:11.1.3`（bionic/arm64，已 strip） |
| 依赖库闭包 | 37.8MB | 由 `DT_NEEDED` 自动计算（glib/pixman/zlib/… 共 69 个） |
| 内核 | 10.4MB | Alpine `linux-virt` 的 `vmlinuz-virt` |
| rootfs.cpio + rootfs.tar | 6.3 + 6.3MB | Alpine minirootfs + 13 模块 + e2fsprogs |

结论：**二进制本身并不离谱**，真正的大头是 **glib/pixman 这组依赖库**（Termux 版的 glib 带了很多用不到的特性）。

## 2. 三条可选路线（按性价比排序）

### 路线 A：用 termux-packages 的 recipe 自己编，加 `--disable-*`（推荐）

Termux 官方就有 `qemu-system-aarch64-headless` 的构建脚本，**它已经处理好了 bionic 兼容与 headless 化**
（我们现在的二进制就是它编的）。我们只需要在它的 `build.sh` 里加更多 `--disable-*`。

WSL2 完全够用，而且不需要自己搭 NDK 交叉编译环境——官方提供 Docker 镜像：

```bash
# WSL2 (Ubuntu) 里
git clone --depth 1 https://github.com/termux/termux-packages
cd termux-packages
# 把我们的精简开关加进 qemu-system-aarch64-headless/build.sh（见下）
docker run --rm -v "$PWD:/home/builder/termux-packages" \
  -w /home/builder/termux-packages \
  termux/package-builder ./build-package.sh -a aarch64 -f qemu-system-aarch64-headless
# 产物：output/qemu-system-aarch64-headless_*.deb
```

然后在 `build.sh` 的 `TERMUX_PKG_EXTRA_CONFIGURE_ARGS` 里追加：

```
--disable-spice --disable-spice-protocol
--disable-vnc --disable-vnc-jpeg --disable-vnc-sasl
--disable-curl --disable-ssh
--disable-usb-redir --disable-smartcard
--disable-libiscsi --disable-libnfs --disable-glusterfs --disable-rbd --disable-cephfs
--disable-gtk --disable-sdl --disable-opengl --disable-curses --disable-cocoa
--disable-vde --disable-netmap --disable-l2tpv3 --disable-slirp-smbd
--disable-capstone --disable-docs --disable-tools --disable-guest-agent --disable-plugins
--disable-tcg-interpreter  # 保留 TCG（我们必须要）
--target-list=aarch64-softmmu
```

预期：**二进制 29.5MB → 约 12–16MB**。
风险点：`--disable-slirp` 不能加（我们用 user-mode 网络）；`--disable-tcg` 不能加（没有 KVM）。

### 路线 B：连 glib 一起精简（收益最大，但麻烦）

37.8MB 依赖里 glib 占大头。要重编 glib（`--disable-*` + 只留必要模块）并让 QEMU 链过去，
需要维护一套 `libglib-2.0.so` 的 ABI 兼容。**不推荐**：容易在运行时炸（gio 模块、locale 等），
且 Termux 的 glib 已打过 bionic 补丁。

### 路线 C：换更小的模拟器（不推荐）

- `qemu-system-aarch64` 是唯一能跑"完整 Linux 内核"的选择；
- `qemu-linux-user`（user-mode）需要 chroot/exec，我们在 Android 上做不到；
- 其它模拟器（Unicorn 等）不是系统级模拟器。

## 3. 验证清单（改完后必须过）

1. `elf-readelf -d` 闭包仍完整（脚本已自动化：`fetch-linux-runtime.py` 会重算 `DT_NEEDED`）；
2. 真机 `start()` 能到 `capinux: ready`（banner）；
3. `apk update && apk add python3` 成功（这是最能暴露"砍多了"的用例）；
4. `forwardPorts` 用例：客户机 `python3 -m http.server 8000`，宿主 `curl 127.0.0.1:8080` 拿到页面；
5. `rootfsMode:'disk'` 仍能 `mkfs.ext4` + 持久化。

## 4. 收益 / 风险小结

| | 大小 | 工作量 | 风险 |
|---|---|---|---|
| 现状 | 68.8MB | 0 | 无 |
| 路线 A | ~45–50MB（省 ~20MB） | 半天（WSL2 + Docker 一次跑通） | 中低：配置开关可能连带关掉用到的功能，需要按上面清单回归 |
| 路线 B | ~30MB | 数天 | 高：glib ABI/模块问题 |

**建议**：如果要做，只做路线 A，并且**保留"回退到 Termux 官方 deb"的开关**——
把自定义 deb 的 sha256 写进 `runtime.lock.json`，`fetch-linux-runtime.py` 支持
`qemu.provider = "termux" | "custom"`，出问题一条配置切回去。

## 5. 现在就可以做的一小步（零风险）

`fetch-linux-runtime.py` 目前会把闭包里的**所有** `DT_NEEDED` 都打包。可以先加一个
`--prune-unused` 检查：对每个库用 `llvm-readelf -d` 反查"是否真的被其它库/QEMU 引用"，
把从未被引用的库剔除（预计能省 1–3MB，属边角收益，但零风险）。

> 注：真正的体积优化需要重编，属于"可选优化"；当前 85.5MB 的 runtime 在真机上已验证可用，
> 不影响功能交付。
