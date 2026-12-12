/**
 * 「Linux 客机 <-> App 原生层」双向 TCP 示例的 JS 侧装配。
 *
 * 原生侧代码见：
 *   - Android: android/app/src/main/java/com/myapp/testionic/LinuxNativeBridgeDemo.java
 *   - iOS:     ios/App/App/AppDelegate.swift（LinuxNativeBridgeDemo）
 *
 * 这个文件只做两件事：
 *   1. 用现有插件 API 把客机里的「小服务」启动起来（监听 + 主动连原生）；
 *   2. 设置一条端口转发，让原生可以连到客机的小服务。
 *
 * 插件**没有**为此新增任何 API：数据面就是普通 TCP。
 */
import { Capacitor } from '@capacitor/core';
import { Linux } from 'capacitor-linux';

export const LN_DEMO = {
  /** 原生侧监听的端口（客机 -> 原生）。 */
  nativePort: 29999,
  /** 端口转发的宿主端口（原生 -> 客机）。 */
  hostPort: 28999,
  /** 客机侧小服务监听的端口。 */
  guestPort: 19999,
  /** 客机收到原生 ACK 后写到这个文件，JS 读出来做断言。 */
  guestAckFile: '/tmp/ln-guest-ack.txt',
  nativeRequest: 'NATIVE_TO_GUEST hello-from-native',
  guestRequest: 'GUEST_TO_NATIVE hello-from-guest',
  nativeAck: 'NATIVE_ACK hello-from-guest',
  guestAck: 'GUEST_ACK hello-from-native',
};

/**
 * 客机要连的「宿主地址」：
 * - Android：QEMU/SLIRP 的 10.0.2.2 会被翻译成宿主 127.0.0.1；
 * - iOS：客机 socket 就是宿主 socket，直接用 127.0.0.1。
 */
export function linuxNativeGuestHost() {
  return Capacitor.getPlatform() === 'ios' ? '127.0.0.1' : '10.0.2.2';
}

/**
 * 在客机里启动小服务，并设置端口转发。
 *
 * 客机小服务做两件事：
 *   - 监听 `guestPort`，对每个连接读一行；`NATIVE_TO_GUEST ...` -> 回 `GUEST_ACK ...`；
 *   - 主动连 `宿主:nativePort`，发 `GUEST_TO_NATIVE ...`，把收到的 ACK 写进 `guestAckFile`。
 *
 * 前置：`await Linux.start()`。
 */
export async function setupLinuxNativeDemo() {
  const host = linuxNativeGuestHost();
  const lines = [
    "cat > /tmp/ln-handler.sh <<'LN_HANDLER'",
    '#!/bin/sh',
    'read -r line',
    'case "$line" in',
    '  NATIVE_TO_GUEST*) echo "GUEST_ACK ${line#NATIVE_TO_GUEST }" ;;',
    '  *) echo "GUEST_UNKNOWN $line" ;;',
    'esac',
    'LN_HANDLER',
    "cat > /tmp/ln-agent.sh <<'LN_AGENT'",
    '#!/bin/sh',
    `nc -lk -p ${LN_DEMO.guestPort} -e /tmp/ln-handler.sh &`,
    'i=0',
    'while [ $i -lt 240 ]; do',
    `  ack=$(printf 'GUEST_TO_NATIVE hello-from-guest\\n' | nc -w 2 ${host} ${LN_DEMO.nativePort})`,
    '  if [ -n "$ack" ]; then',
    `    printf '%s\\n' "$ack" > ${LN_DEMO.guestAckFile}`,
    '    echo "GUEST_GOT [$ack]"',
    '    break',
    '  fi',
    '  i=$((i+1))',
    '  sleep 0.5',
    'done',
    'wait',
    'LN_AGENT',
    'chmod +x /tmp/ln-handler.sh /tmp/ln-agent.sh',
    'sh /tmp/ln-agent.sh >/tmp/ln-agent.log 2>&1 &',
    'echo LN_AGENT_STARTED',
  ];
  await Linux.exec({ command: lines.join('\n'), timeoutMs: 30000 });
  await Linux.setPortForward({ hostPort: LN_DEMO.hostPort, guestPort: LN_DEMO.guestPort });
}

/**
 * 轮询客机里的 ACK 文件（原生回给客机的 `NATIVE_ACK ...`）。
 * 返回空串表示超时。
 */
export async function readLinuxNativeGuestAck(timeoutMs = 30000) {
  const deadline = Date.now() + timeoutMs;
  let last = '';
  while (Date.now() < deadline) {
    const result = await Linux.exec({
      command: `cat ${LN_DEMO.guestAckFile} 2>/dev/null || true`,
      timeoutMs: 15000,
    });
    last = (result.stdout || '').trim();
    if (last) return last;
    await new Promise((resolve) => setTimeout(resolve, 500));
  }
  return last;
}
