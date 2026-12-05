# capacitor-my-plugin

一个用于学习/演示的最小 Capacitor 插件（Android + iOS + Web），提供 `hello` 方法。

## 安装

```bash
npm install ./plugins/capacitor-my-plugin
npx cap sync
```

## 用法

```ts
import { MyPlugin } from 'capacitor-my-plugin';

const { message } = await MyPlugin.hello({ name: 'jack' });
console.log(message);
```

> 参数必须传**对象**（`{ name }`）。Capacitor 的桥只接受对象形式的 options，
> 直接传 `hello('jack')` 原生侧会读不到参数（会使用默认值 `world`）。

## API

| 方法 | 参数 | 返回 | 说明 |
| --- | --- | --- | --- |
| `hello(options)` | `{ name?: string }`，默认 `world` | `{ message: string }` | 返回问候语 |

## 平台支持

| Android | iOS | Web |
| --- | --- | --- |
| ✅ `HelloPlugin.java` | ✅ `MyPlugin.swift` | ✅ `MyPluginWeb` |

## 构建

```bash
cd plugins/capacitor-my-plugin
npm install
npm run build      # tsc → dist/esm
```

然后回到项目根：

```bash
npx cap sync
npm run android:deploy -- -Device <id>
# iOS：推 CI 或 Xcode 构建
```

### 验证状态

> **验证状态（2026-12-05）**：Android 在**真机**（Redmi K30S / Android 10 / API 29）与
> **模拟器**（Pixel 6 / Android 16 / API 36）上通过完整 autotest + smoke；
> iOS 由 CI 在每个 push 上编译验证（除 `capacitor-linux` 外，iOS 运行时行为没有在本项目 CI 中执行）。


## 已知限制 / 暂不修复（iOS）

- 这是学习/骨架插件，只有 `hello()`；没有生产级错误处理、权限、生命周期。
- iOS 只验证编译（CI）与模拟器基本调用，没有真机回归；复制后请按自己的业务补测试。
