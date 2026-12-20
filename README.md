# MekaCrafter 26.3

这是一个面向 Minecraft 26.3 的非官方 NeoForge 移植版。基于用户提供的 MekaCrafter 1.0.0（原版作者 MrPochy 与 Carlosei98，元数据标注 MIT），用 Vineflower 1.12.0 恢复 Java 源码，保留原资源与模组 ID。构建不需要原始 JAR。

## 安装与使用

1. 客户端和服务端都使用 Java 25、Minecraft 26.3、NeoForge 26.3.0.119 和 Mekanism 10.8.0。测试使用同级目录的 Mekanism 本地构建。将 `mekacrafter-26.3-1.0.1.jar` 放入两端的 `mods`，移除旧版。正式服更新前备份世界，先在副本验证。没有提供 1.21.1 世界的直接数据迁移。
2. 合成 QIO 连锁合成机。工作台四角放终极感应供应器，四边中点放超大容量 QIO 驱动器，中心放机器人。也可用 `/give @s mekacrafter:mekacrafter`。
3. 给机器供电。用已设置频率的便携式 QIO 面板右击绑定，再空手右击，搜索物品、选择数量并提交。成品进入同一 QIO 频率。可通过名称、物品 ID 或完整标签搜索。
4. 队列最多保留 24 项，满时清理已结束的任务。先完成或取消任务再换频率。QIO 无空间接收退料时，机器保留材料，每 20 刻重试。拆下机器会携带频率与预留材料，重新放置后会尝试退料。拆机不保留任务队列。

同步配置位于 `config/mekacrafter-synced.toml`。默认能耗 400 FE/t，基础储能 10,000,000 FE，每项任务固定开销 20 刻，每次合成基础耗时 3 刻，另按占用格数向上取整，每三格增加 1 刻。自定义储能按 Mekanism 的整刻缓冲容量计算，至少为四刻用量。

## 配方与兼容性

- 处理有固定输出、能用虚拟合成格验证的普通工作台配方和切石配方。特殊配方、需要其他机器的步骤或依赖自定义组件的原料可能无法规划。库存按物品及其数据组件精确匹配，普通原料不会自动消耗同类的改名、附魔物品。
- SprawlCrafting 是可选模组。其背包和工作台任务与本机的 QIO 队列独立，双方没有共享库存或合并任务。本次联测使用 [SprawlCrafting 2.0.0 的 26.3 NeoForge 发布版](https://modrinth.com/mod/sprawlcrafting/version/QiSkt9jJ)。开发客户端会提示该版本仍使用旧的 logoFile 字段，可继续进入主菜单。
- 规划按维度在后台执行，候选材料在单次规划内缓存。故障时主线程重新估算缺料的目标预算为 5 毫秒，并非整台机器的耗时保证。大规模 QIO、第三方配方和多人并发仍需按实际整合包压测。

## 构建与验证

默认读取 `../Mekanism/build/libs/Mekanism-26.3-10.8.0.homebaked.jar`，也可用 `-PmekanismJar=/absolute/path/to/Mekanism.jar` 指定。正常产物在 `build/libs`，不打包依赖或测试代码。

```sh
./gradlew build
./gradlew -Psmoke runServer
./gradlew -Psmoke -PsprawlJar=/absolute/path/to/sprawlcrafting.jar runServer
./gradlew -PsprawlJar=/absolute/path/to/sprawlcrafting.jar runClient
```

`-Psmoke` 仅用于开发专服测试。它使用 `build/smoke` 中的独立世界，绑定回环地址和随机端口，自动验证配方注册、方块实体存档、菜单与网络快照、能源接口、连锁规划、缺料、切石、QIO 磁盘回滚、机器实际耗电与产出、取消退料和掉落物组件。成功后打印 `MEKACRAFTER_SMOKE_PASS` 并停服。客户端验证范围为加载资源和进入主菜单，未覆盖真实玩家联网点击全流程。
