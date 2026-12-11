# Capacitor 9 升级资料（Capacitor 8 → 9）

本目录是 Capacitor 官方 9.0 升级文档的中英对照版本，外加一份自己整理的更新概要与升级方法。

## 文件清单

| 文件 | 内容 | 规模 | 适合谁 |
| --- | --- | --- | --- |
| `capacitor-9-vs-8-summary.zh.md` | Capacitor 9 相对 8 的更新概要、门槛对照、逐平台迁移方法、自检清单、常见坑速查 | 376 行 | 先读这一份，快速建立全局认识 + 当 checklist 用 |
| `updating-9-0.bilingual.md` | 官方《Updating to 9.0》全文的中英对照（应用升级指南） | 1130 行 / 33 段代码 | 实际动手升级时逐节执行 |
| `updating-plugins-9-0.bilingual.md` | 官方《Updating plugins to 9.0》全文的中英对照（插件作者迁移指南） | 541 行 / 20 段代码 | 维护自有插件，或应用里有自定义原生代码需要对照被移除的 API |

## 阅读约定（双语文件）

- **引用块（`>`）内是英文原文**，其后的普通段落是对应中文译文——逐段对照，不合并、不省略。
- **代码块只出现一次**，保持与官方原文逐字一致（diff、shell、gradle、swift 等均不翻译）。代码块内若有关键英文注释，块下方会补一行中文说明。
- 章节标题采用 `英文原文 / 中文译名` 双写，方便与官方文档检索对应。
- 站内跳转链接已改写为 `capacitorjs.com` 的完整地址，可直接点开核对原文。

## 来源与版权

- 原文：Capacitor 官方文档 <https://capacitorjs.com/docs/updating/9-0> 与 <https://capacitorjs.com/docs/updating/plugins/9-0>
- 原始 Markdown：[capacitor-docs 仓库](https://github.com/ionic-team/capacitor-docs) `docs/main/updating/9-0.md`、`docs/main/updating/plugins/9-0.md`
- 抓取日期：2026-12-11；对应 Capacitor Docs v9（main 分支），当时 npm 最新版为 `@capacitor/core@9.1.1`
- 英文原文版权归 Ionic / OutSystems 所有，此处仅作中英对照参考与个人留存之用；如官方文档后续更新，以官网为准。

## 维护提示

官方文档仍在演进（`cap migrate` 覆盖范围、插件依赖版本等会随小版本调整）。重新核对时以 `https://capacitorjs.com/docs/updating/9-0` 为准，本目录内容对应 2026-12-11 的快照。
