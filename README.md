# OptimizeCore

面向 **Minecraft 26.3 / NeoForge 26.3.x / Java 25** 的轻量优化模组。客户端与服务端可以分别安装：客户端负责实体渲染剔除和粒子上限，服务端负责掉落物合并和远处生物 AI 降频。

| 项目 | 信息 |
| --- | --- |
| 模组 ID | `optimizecore` |
| 版本 | `1.1.0` |
| Minecraft | `26.3` |
| NeoForge | `26.3.x` |
| Java | `25` |
| 许可 | MIT |

## 功能

### 客户端

- **实体渲染剔除**：在 `LevelExtractor#extractVisibleEntities` 的实体来源处过滤超距实体，默认 64 格。使用惰性迭代，不每帧新建大数组。
- **粒子上限**：在粒子创建入口计数，默认每个客户端 tick 最多 1200 个，超出预算的粒子直接不创建。

### 服务端（单人存档同样生效）

- **掉落物合并**：以玩家为中心扫描同物品、同数据组件的掉落物，减少实体数量和 tick 开销。
- **远处生物 AI 降频**：生物离所有玩家超过阈值时，AI 改为每 N tick 执行一次，默认 48 格、每 3 tick。

所有功能都可以在 `config/optimizecore.json` 中单独开关。修改后重启游戏生效。

## 配置

首次启动会在 `config/optimizecore.json` 生成默认配置。

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `entityCull` | `true` | 客户端实体渲染剔除总开关 |
| `entityCullDistance` | `64.0` | 超过该距离的实体不再参与渲染 |
| `particleCap` | `true` | 客户端粒子上限总开关 |
| `particleBudgetPerTick` | `1200` | 每个客户端 tick 的粒子预算，`<= 0` 不限制 |
| `itemMerge` | `true` | 掉落物合并总开关 |
| `itemMergeIntervalTicks` | `40` | 合并执行间隔，20 tick = 1 秒 |
| `itemMergeRadius` | `8.0` | 以玩家为中心的扫描半径（格） |
| `itemMergeMaxEntities` | `256` | 单玩家单次扫描上限 |
| `aiThrottle` | `true` | 远处生物 AI 降频总开关 |
| `aiThrottleDistance` | `48.0` | 超过该距离才降频（格） |
| `aiThrottleSkipRate` | `3` | 每 N tick 执行一次 AI，`1` 表示关闭降频 |

## 构建

需要 JDK 25 和 Gradle 9.x。

```bash
gradle build
```

产物位于 `build/libs/optimizecore-1.1.0.jar`。

仓库附带 GitHub Actions 工作流，推送到 `main` 或手动触发后会自动构建并上传 jar 产物。

## 安装

1. 安装 Minecraft 26.3 和 NeoForge 26.3.x。
2. 将 `optimizecore-1.1.0.jar` 放入游戏实例的 `mods` 目录。
3. 客户端优化只装客户端即可；服务端优化在联机时需要服务端也安装。

## 代码结构

```text
src/main/
├── java/com/optimizecore/
│   ├── OptimizeCore.java                 模组入口
│   ├── OptimizeConfig.java               JSON 配置
│   ├── client/
│   │   ├── ClientHooks.java              客户端事件
│   │   ├── DistanceLimitedIterable.java  惰性距离剔除
│   │   └── ParticleBudget.java           粒子预算
│   ├── server/
│   │   ├── ServerTicker.java             定时调度
│   │   └── ItemMergeTask.java            掉落物合并
│   └── mixin/
│       ├── LevelRendererEntityCullMixin.java
│       ├── ParticleEngineMixin.java
│       └── MobAiThrottleMixin.java
└── resources/
    ├── META-INF/neoforge.mods.toml
    └── optimizecore.mixins.json
```

## 说明

- 本仓库只包含 NeoForge 版本。
- 两处可能随版本变化的注入使用 `require = 0`，目标方法不存在时会跳过该功能，不会导致游戏崩溃。
- 需要保留远处生物持续工作的机器，建议调大 `aiThrottleDistance` 或关闭 `aiThrottle`。

## 许可

本项目使用 [MIT License](LICENSE)。
