# CommonJS

A KubeJS 7 addon for Minecraft 1.21.1 (NeoForge) that adds a shared `kubejs/common_scripts/` directory, enhanced script header directives, single-file multi-side code blocks, real network-synced arrays and objects, synced server-to-client configs, and a rate-limited RPC channel bridge.

**Documentation / Wiki:** [English Wiki](https://github.com/hp3081925122/CommonJS/wiki) | [简体中文 Wiki](https://github.com/hp3081925122/CommonJS/wiki/Home-zh)

## Features

- **`kubejs/common_scripts/` Shared Directory**: Automatically executed in `startup`, `server`, and `client` script environments (before native script folders by default, or after with `// order: after`).
- **Enhanced File Header Directives** (works in `common_scripts` and all native script folders): `// only:`, `// exclude:` / `// except:` / `// not:`, `// dist: client | dedicated_server`, `// conflicts:`, `// requires: !modid`, `// priority_startup:` / `// priority_server:` / `// priority_client:`, and `// order: before | after`.
- **Single-File Multi-Side Blocks (`Common`)**: `Common.side`, `Common.isStartup`, `Common.isServer`, `Common.isClient`, `Common.isDedicatedServer`, `Common.isPhysicalClient`, plus `Common.onStartup(...)`, `Common.onServer(...)`, `Common.onClient(...)`, and `Common.onSide(...)`.
- **Managed Synced Arrays & Objects (`SyncArray`, `SyncObject`, `SyncValue`, `SyncPlayerArray`, `SyncPlayerObject`)**: Native Rhino `ScriptableObject` wrappers with tick-batched NeoForge S2C network sync, nested mutation dirty tracking, client read-only mirrors, `onChange` callbacks, and optional `{ persist: true }` world `SavedData` / player persistent NBT storage.
- **Synced Shared Configs (`CommonConfig`)**: Define once in `common_scripts`, auto-generate/update `config/commonjs/<name>.json`, and automatically sync server values to clients.
- **Lightweight Cross-Side RPC (`CommonNet`)**: Single-declaration C2S/S2C channels with automatic serialization and built-in per-player server rate limiting.
- **Commands & ProbeJS Support**: `/commonjs reload`, `/commonjs dump [key]`, `/commonjs list`, `/commonjs_client reload`, and bundled `docs/commonjs.d.ts`.

## License

[MIT License](LICENSE)

---

# CommonJS（简体中文）

面向 Minecraft 1.21.1（NeoForge / KubeJS 7）的公共脚本与跨端同步开发附属模组：新增 `kubejs/common_scripts/` 三端共享目录、增强文件头指令、单文件分端代码块、基于真实网络同步的托管数组/对象、服务端同步共享配置与轻量跨端 RPC。

**完整文档：** [简体中文 Wiki](https://github.com/hp3081925122/CommonJS/wiki/Home-zh) | [English Wiki](https://github.com/hp3081925122/CommonJS/wiki)

## 核心功能

- **`kubejs/common_scripts/` 三端加载**：公共脚本会在 `startup`、`server`、`client` 三个脚本环境自动执行，默认早于原生目录加载（`// order: after` 可放到原生目录之后）。
- **增强文件头指令**（全脚本目录通用）：`// only:`、`// exclude:` / `// except:` / `// not:`、`// dist: client | dedicated_server`、`// conflicts:`、`// requires: !modid`、`// priority_startup:` / `// priority_server:` / `// priority_client:` 与 `// order: before | after`。
- **单文件分端代码块（`Common`）**：支持 `Common.isStartup` / `isServer` / `isClient` / `isDedicatedServer` 与 `Common.onStartup(...)` / `onServer(...)` / `onClient(...)` / `onSide(...)`，可在一个文件内集中完成物品注册、配方与客户端提示。
- **托管同步数组与对象（`SyncArray` / `SyncObject` / `SyncValue` / `SyncPlayerArray` / `SyncPlayerObject`）**：服务端直接修改（含嵌套对象/数组与 `ItemStack`），同 tick 合并批处理经真实 NeoForge 网络包同步至客户端；客户端为实时只读镜像并支持 `onChange` / `$onChange` 监听；支持 `{ persist: true }` 自动持久化到世界 `SavedData` 或玩家持久 NBT。
- **服务端同步共享配置（`CommonConfig`）**：自动读写 `config/commonjs/<name>.json` 并将服务端权威配置同步至客户端。
- **轻量跨端 RPC（`CommonNet`）**：一次声明通道名，双端自动编解码常见 JS/MC 类型，内置服务端每玩家滑动窗口限流。
- **命令与 ProbeJS 类型提示**：提供 `/commonjs reload`、`/commonjs dump [key]`、`/commonjs list`、`/commonjs_client reload`，内置 `docs/commonjs.d.ts`。
