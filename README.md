# Ping Pong（Minecraft Fabric 1.20.1 乒乓球 Mod）

球拍 + 乒乓球实体 + 蓝色乒乓球台，服务端权威物理，带马格努斯效应（上旋 / 下旋 / 侧旋）。
挥拍**不会**转动玩家视角 —— 只有球拍模型自己在动。

---

## 1. 怎么玩

| 操作 | 效果 |
| --- | --- |
| 手持**乒乓球** + **按住右键** | **蓄力抛球**：按住越久抛得越高（约 2~9 格，有上限），松手才飞出去 |
| 手持**球拍** + **按住左键** | **蓄力击球**：按住越久打得越快、转得越狠；松手挥拍（视角不动，只有球拍在挥） |
| **C** 键 | 切换 **正手 / 反手**（默认正手；在「选项→控制→按键绑定→乒乓球」里可改键） |
| **V** 键 | 切换 **辅助模式**（手持球拍时生效，默认开启辅助识别与上台求解） |
| **R** 键 | 激活 **必杀模式**（蓄力进度条满 100% 后按一次激活，打出超高速暴扣并退出） |
| **Ctrl + ]** | 打开 **乒乓球 Mod 设置菜单**（也可在 Mod Menu 模组列表中点击配置打开，均支持改键） |
| **直接滚轮** | 球拍左右偏斜 → **侧旋球**（飞行侧弯 + 落地侧拐） |
| **Alt + 滚轮向上** | 球拍后仰 → **下旋球**（球发飘、落台往回缩） |
| **Alt + 滚轮向下** | 球拍前倾 → **上旋球**（弧线下扎，速度更快） |
| **潜行 + 滚轮** | 交还给原版，正常切换快捷栏 |
| 手持球拍 + **潜行右键** | 回收场上的乒乓球，重新开球 |

球拍右键**不会**生成球 —— 打法是：先用乒乓球物品把球抛起来，落下时自己调拍形去打，
和现实里打乒乓球一样。

**击球点不跟着视线跑**：它由「球台朝向 + 你站在球台哪一边」决定（正手偏身体外侧、反手偏内侧），
所以两个人站在球台两端时，各自的击球点天然落在自己这一侧 —— 开跟球视角盯球也不会把球打到自己身后。

准星下方 HUD 会显示：手型、拍面俯仰/侧偏百分比、跟球视角开关，以及左键力度 / 右键抛球的蓄力条；
每次滚轮调节还会在 action bar 打出即时数字。

合成：

| 物品 | 配方 |
| --- | --- |
| 乒乓球拍 | `PPP` / ` S ` / ` S `（P=任意木板，S=木棍） |
| 乒乓球 ×2 | 粘液球 + 白色染料（无序） |
| **乒乓球台** | `BBB` / `WWW` / `S S`（B=蓝色羊毛，W=木板，S=木棍） |

球台是**一个方块就是一整张球台**：放下即成型（5 格长 × 3 格宽，台面 0.75 格高、中间带网），
拆掉也一次拆完。长边自动顺着你面朝的方向铺开。

---

## 2. 需求对照

### 一期（初版需求）

| 需求 | 实现位置 |
| --- | --- |
| 1. 球拍物品 + 乒乓球实体 | `item/ModItems.java`、`item/PingPongPaddleItem.java`、`item/PingPongBallItem.java`、`entity/PingPongBallEntity.java` |
| 2. 左键挥拍，视角不动，只有拍模型挥 | `mixin/MinecraftClientMixin.java`（只发包，不取消原版）；`mixin/HeldItemRendererMixin.java`（只改手持物矩阵，不碰摄像机） |
| 3. 滚轮控制拍面朝向 | `mixin/MouseMixin.java` + `client/PingPongClientState.java`；服务端在 `PingPongBallEntity#hitByPaddle` 里把角度换成出球方向与自旋 |
| 4. 马格努斯效应，自旋影响飞行与弹跳 | `physics/PingPongPhysics.java` |
| 5. 服务端权威 + 联机同步 | 物理只在 `tickServer` 跑；`net/ModNetworking.java`（C2S 挥拍 + S2C 运动）；自旋走 TrackedData |

### 二期（用户实测反馈后）

| 用户报的问题 / 要求 | 处理 |
| --- | --- |
| 球拍右键不该把球打出去，球拍只负责击球 | 删掉右键发球，右键留空（潜行右键才回收球） |
| 球要单独上抛、落下来自己调拍形打 | `PingPongBallItem` 改为垂直上抛（`toss()`） |
| 旋转没有任何体现、上下旋速度一样 | 滚轮步长 0.1→0.25（滚 4 格满）、出球速度乘自旋耦合 `×(1+tilt×0.15)` |
| 侧旋在地上不侧拐 | **真数学 bug**：纯竖直侧旋轴 ω×r≡0，改为朝行进方向倾斜 40° |
| 球不会弹跳，只会在平地走 | **真 bug**：原版 `Entity#move` 会清零速度，物理速度改为自持（详见第 4 节） |
| 需要一个专门的乒乓球台，蓝色的，一个方块搞定 | `block/PingPongTableBlock.java` + 生成的蓝色贴图 |
| 球拍要有立体建模、改角度要看得出来 | `models/item/pingpong_paddle.json` 改为真 3D（红/黑胶皮 + 木柄）+ action bar 数字反馈 |

### 三期（第二轮实测反馈后）

| 用户报的问题 / 要求 | 处理 |
| --- | --- |
| 0. 球拍看不出朝向，别的视角也看不出变动 | 拍面角度 + 手型改为**服务端权威广播**（`server/PaddlePoseTracker`、`paddle_pose` 包），`HeldItemRendererMixin` 同时注入 `renderFirstPersonItem` 与第三人称 `renderItem`；模型再加朝向指示片 |
| 1. 球速太快打得太远，要按左键时长改力度 | 基础速度 0.85→0.30、阻力二次项 0.016→0.022；左键按下/松手状态机算蓄力，出球速度与自旋都随力度变化（服务端校验范围） |
| 2. 切物品后俯仰/侧偏慢慢变成 0 | 删掉归零逻辑，改为**按快捷栏槽位保存**拍形（`PingPongClientState.POSES`） |
| 3. 击球要有和现实一样的动作 | `client/PingPongAnimations` 三段式挥拍（后摆/前挥/随挥），正反手轨迹不同，第一人称与第三人称共用公式 |
| 4. 快捷键切正反手、可改键、默认 C、默认正手、击球点分正反手 | Fabric 官方 `KeyBindingHelper` 注册按键（自动出现在原版按键设置）；`util/TableGeometry` 按球台径向 + 手型算击球点 |
| 4.2 切换后拍形要给合适的初始值（常态板面略朝下） | `PlayerHand` 内置准备姿势：正手 tilt −0.25 / side +0.15，反手 tilt −0.35 / side −0.30 |
| 5. 抛球按右键时长决定高度，要有上限 | `PingPongBallItem` 用原版 `getMaxUseTime` + `onStoppedUsing`，初速 0.34~0.74 格/tick 封顶 |
| 6. V 键切换跟球视角，击球点由球台朝向与站位决定，两人不能在同一边 | `mixin/CameraMixin` 注入 `Camera.update` 平滑对准最近的球（不改玩家真实朝向）；击球点用 `TableGeometry.outward()`，站台两端自然各一侧 |

---

## 3. 项目结构

```
pingpong-mod/
├── build.gradle / settings.gradle / gradle.properties
├── gradlew / gradlew.bat               # Gradle 8.7 wrapper
├── tools/gen_textures.js               # 用 Node 生成全部贴图（无需美术资源）
├── tools/physics_sanity_check.js       # 不启动游戏就能验物理的断言脚本
└── src/main/
    ├── java/com/whale/pingpong/
    │   ├── PingPongMod.java             # 主入口：注册物品/方块/实体/网络
    │   ├── physics/
    │   │   └── PingPongPhysics.java     # 纯数学：马格努斯、空气阻力、分表面弹跳
    │   ├── entity/
    │   │   ├── ModEntities.java         # EntityType 注册（每 tick 同步位置）
    │   │   └── PingPongBallEntity.java  # 球实体：服务端物理、自持速度、击球、NBT
    │   ├── block/
    │   │   ├── ModBlocks.java           # 方块注册
    │   │   └── PingPongTableBlock.java  # 球台：模型与碰撞箱跨 3×2 格
    │   ├── item/
    │   │   ├── ModItems.java
    │   │   ├── PingPongPaddleItem.java  # 只击球（+潜行右键回收球、击球点转发 TableGeometry）
    │   │   └── PingPongBallItem.java    # 右键按住蓄力上抛（原版 use 计时）
    │   ├── net/
    │   │   └── ModNetworking.java       # C2S paddle_action（拍形/挥拍/蓄力/跟球）、S2C paddle_pose + ball_motion
    │   ├── server/
    │   │   └── PaddlePoseTracker.java   # 服务端权威：每玩家的手型 + 拍面角度 + 挥拍状态，负责广播
    │   ├── util/
    │   │   ├── PlayerHand.java          # 正手/反手枚举（含各自的「准备姿势」拍形）
    │   │   └── TableGeometry.java       # 找最近球台、算「台心→玩家」径向、击球点与出球方向
    │   ├── client/
    │   │   ├── PingPongClient.java      # 客户端入口：按键绑定（C/V）、蓄力状态机、姿态同步
    │   │   ├── PingPongClientState.java # 拍形/手型/蓄力/跟球（按快捷栏槽位保存拍形）
    │   │   ├── PaddlePoseCache.java     # 其他玩家的姿态缓存（第三人称渲染用）
    │   │   ├── PingPongAnimations.java  # 拍面角度 + 三段式挥拍 → 矩阵变换（两视角共用）
    │   │   ├── PingPongBallRenderer.java# 球的公告板渲染
    │   │   └── PingPongHud.java         # 准星下的拍形/手型/蓄力条/跟球状态
    │   └── mixin/
    │       ├── MinecraftClientMixin.java # 左键按下 → 开始蓄力
    │       ├── MouseMixin.java           # 滚轮 → 调拍面角度 + action bar 反馈
    │       ├── HeldItemRendererMixin.java# 第一人称 + 第三人称球拍姿态/挥拍动画
    │       └── CameraMixin.java          # 跟球视角（Camera.update 后平滑对准最近的球）
    └── resources/
        ├── fabric.mod.json / pingpong.mixins.json
        ├── assets/pingpong/
        │   ├── blockstates/pingpong_table.json
        │   ├── models/block/pingpong_table_{x,z}.json   # 两个轴向的 3×2 球台模型
        │   ├── models/item/{pingpong_paddle,pingpong_ball,pingpong_table}.json
        │   ├── textures/{item,entity,block}/*.png       # 全部由脚本生成
        │   └── lang/{zh_cn,en_us}.json
        └── data/pingpong/{recipes,loot_tables}/...
```

---

## 4. 物理模型

单位：长度 = 格，时间 = tick（1 tick = 1/20 s），自旋 ω = rad/tick。

### 飞行（每服务端 tick）

```
a = (0, -g, 0) + k * (ω × v)          ← 重力 + 马格努斯
v = drag(v + a)                        ← 线性 + 二次空气阻力
v *= (1 - (0.010 + 0.022*|v|))
```

出球速度由**左键蓄力力度**决定（需求 1）：

```
speed = clamp(0.30 + 0.85 * 力度 + 0.25 * 来球速度, 0.12, 1.25)   ← 再乘上旋/下旋耦合
自旋  = 5.5 * (0.35 + 0.65 * 力度) * 拍面方向
```

一期的 `0.85 + 0.30×来球` 是固定值，用户实测「打得太快太远」，所以基础值降到 0.30、阻力加大，
由蓄力决定实际威力；`Jt`/`Mar` 等弹跳公式不变。

- 上旋（ω 与 `up × dir` 同向）：`ω × v` 指向**下**，球下扎 → 弧圈球。
- 下旋：`ω × v` 指向**上**，球发飘 → 削球。
- 侧旋（ω 轴朝行进方向倾斜 40°）：`ω × v` 指向**侧向** → 香蕉球。

### 弹跳（撞到方块时，法线 n）

```
r  = -R * n                            ← 球心指向接触点
u  = v + ω × r                         ← 接触点速度
Jn = -(1 + e) * (v·n) * m              ← 法向冲量
u_t = u 的切向分量
Jt = min(μ|Jn|, |u_t| / (1/m + R²/I))  ← 切向摩擦冲量
v += (Jn*n + Jt) / m
ω += (r × Jt) / I                      ← I = 2/3 m R²（空心球）
```

**e 与 μ 按碰撞面材质给**（`PingPongPhysics.Surface`），这是「球台能弹、草地一般、球网吃球」的开关：

| 表面 | e（恢复系数） | μ（摩擦） |
| --- | --- | --- |
| 球台台面 | **0.90** | 0.60 |
| 球台侧面 | 0.70 | 0.65 |
| 球网 | **0.22** | 0.95 |
| 其他地面 | 0.75 | 0.65 |

### 三个踩过的坑（别改回去）

**① 原版 `Entity#move` 会清零实体速度 → 物理速度必须自己存一份。**
用户报「球不会弹跳，只在平地走」。实测：竖直下落 10 格的球落地后**一次都不弹**。
用 `javap -c` 反查 `net.minecraft.entity.Entity#move` 的字节码，能看到两处 `setVelocity` 调用 ——
它在碰撞时把速度改掉了，于是我读到的是被清零的速度，反弹永远算不出来。
现在 `PingPongBallEntity` 自己维护 `physicsVelocity`，原版速度只用于追踪同步与渲染。

**② 纯竖直的侧旋轴永远不会侧拐。**
水平地面上，纯竖直轴自旋的接触点速度 `ω × r ≡ 0`（数学上恒为零），摩擦力无从产生侧向搓动。
把侧旋轴朝行进方向倾斜 40° 后：飞行横向马格努斯保留 `cos40°`，落地侧向搓动来自 `sin40°`。

**③ 贴地必须快速吃掉自旋。**
不加这一步，球会被自己的自旋在地面反复「搓」着跑（实测侧旋球横移 7 格以上，完全失真）。
`GROUND_SPIN_DECAY = 0.85`（约 15 tick 衰减到 9%）+ `GROUND_ROLL_FRICTION = 0.96`。

另外两条调参结论：
- 马格努斯系数 `k` 与自旋上限 `ωmax` **必须一起调**：`k` 决定「力」，而 `ω·R` 决定接触点滑不滑动。
  第一版 `k=0.014, ωmax=4` 时下旋升力(0.048) > 重力(0.030)，球变滑翔机（实测飞 21 格）。
  现取 `k=0.005, ωmax=5.5`：`ω·R = 0.77` 正好落在球速量级上（真实乒乓球也是如此）。
- 出球必须有最小仰角（`MIN_LAUNCH_ELEVATION_DEGREES = 6°`）：平射球落地时 v_y 太小，
  弹起不足 0.4 格，肉眼就是「贴地滚」。

### 实测数据

tick 级轨迹（服务端日志，`PINGPONG_TRACE=1` 打开）：

| 项 | 数据 |
| --- | --- |
| 落地瞬间 | tick 18 `vy=-0.467` → tick 19 `vy=+0.366`（0.467×0.75 ≈ 0.35 ✓） |
| 第一次弹起 | 顶点 1.84 格（消耗空气阻力后的合理值） |
| 后续弹跳 | -0.295→+0.240、-0.208→+0.176、-0.153→+0.135、-0.076→+0.078 |
| 静止 | tick 87 起稳定在 `y=-59.999`（地面 -60 加 1e-3 防抖偏移） |
| 球台弹跳 | 落差 4.25 格 → 弹起 2.0 格（e=0.90 高于草地） |
| 球网 | 球落在网上停在网顶 `y=0.15`（台面上方），几乎不弹（e=0.22） |

手感调参全在 `PingPongPhysics` 与 `PingPongBallEntity` 顶部常量区。
改完跑 `node tools/physics_sanity_check.js` 先粗筛，再用服务端实测确认。

---

## 5. 编译与运行

要求：**JDK 17**（1.20.1 必须，JDK 21+ 会报错）。

```bat
:: Windows：本机默认 java 是 26，必须显式指定 JDK 17
set JAVA_HOME=C:\Program Files\Java\jdk-17.0.3.1
gradlew.bat build          :: 产物 build/libs/pingpong-1.0.0.jar
gradlew.bat runClient      :: 起一个带 Mod 的客户端
gradlew.bat runServer      :: 起服务端（多人测试）
```

依赖：Fabric Loader ≥ 0.15.11、Fabric API 0.92.2+1.20.1、Minecraft 1.20.1。
版本组合：Loom 固定 `1.6.12` + Gradle 8.7（`1.7-SNAPSHOT` 已要求 Gradle ≥ 8.8）。

> ### ⚠️ 1.9.0 起多一个前置：playerAnimator（玩家侧安装）
>
> 从 v1.9.0 开始，本 Mod 用 **playerAnimator** 提供玩家骨骼动画（顺滑的挥拍动作）。
> 它是**普通依赖，不打进我们的 jar**（用户拍板：「就直接设置到mod需要的依赖里，
> 很多其它mod也都有依赖mod，这很正常」），所以要玩家自己装：
>
> | 装在哪 | 装什么 |
> | --- | --- |
> | 客户端 | `player-animation-lib-fabric-1.0.2-rc1+1.20.jar`（**必须**） |
> | 客户端（可选） | `bendy-lib-fabric-4.0.0.jar`（**想看到手臂/躯干"弯曲"就必须装**，48KB） |
> | 服务端 | **不需要**（两个库的 mixin 全在 `client` 段，纯客户端） |
>
> 下载：<https://modrinth.com/mod/playeranimator/version/1.0.2-rc1+1.20-fabric> 与
> <https://modrinth.com/mod/bendy-lib/version/4.0.0-fabric>
> （playerAnimator 在 1.20.1 这条线上**只有 beta 版**，没有 release —— 不是我们挑的，是官方就这一个。）
>
> **关于 bendy-lib：** playerAnimator 在启动时检测它是否加载，**没装就把弯曲实现换成空实现** ——
> 也就是说少了它，动作照常播放，但大臂/小臂不会在肘部打弯、躯干也不会在腰部过渡
> （这个"静默降级"害我排查了半天：代码明明在调 bend，却一点效果都没有）。
> 现在本 Mod 会主动检测并在日志里提示，不用你猜。详情见 `CHANGELOG.md` 的 1.9.0 条目，
> 逐条开发过程在 `docs/changelog-archive/v1.9.x-details.md`。
>
> 忘了装 playerAnimator 会怎样：Fabric 启动时直接报「缺少依赖 `player-animator`」，游戏进不去。
>
> 开发环境不用手动准备 playerAnimator：`build.gradle` 会在配置阶段下载到 `build/libs-external/`
> （已存在则跳过，离线构建可用）。bendy-lib 开发期没装 —— 所以 `runClient` 里看不到弯曲，属预期。

### 调试开关

```bat
:: 让球每 tick 把位置/速度打进日志，用来核对弹跳轨迹
set PINGPONG_TRACE=1
gradlew.bat runServer
```

外部用 `/data get` 采样**对不齐 tick**（70 条命令会被服务器在一个 tick 内全部处理完），
想看真实轨迹只能用这个开关。

### 已验证

- `build` 编译通过，产出 `build/libs/pingpong-1.2.0.jar`；
- `runServer` 服务端启动无异常（`Done (3.5s)`，无 Mixin 报错、无 Ticking entity 崩溃）；
- `runClient` 客户端启动无异常（四个 Mixin 全部应用：`doAttack` / `onMouseScroll` /
  `renderFirstPersonItem` + `renderItem` / `Camera#update`），资源重载与图集构建无模型/贴图报错；
- 球拍模型 JSON 坐标校验通过（三个 element 全部落在原版 `[-16, 32]` 内，无零尺寸面）；
- 二期已实测的弹跳/侧旋轨迹仍然有效（物理公式只在出球速度与阻力项上调整）。

### 未自动化验证的部分

真人手感（蓄力力度是否够用、正反手击球点是否顺手、跟球视角是否晕、第三人称看到的角度是否正确）
与双端联机同步需要真人操作，代码逻辑与 API 均已核对，但没有自动化测试覆盖；联机仍只做了单端验证。

---

## 6. 联机同步说明

- 物理只在服务端算，客户端**不跑**自己的物理，所以不会出现「两个人看到球在不同位置」。
- 球实体：`trackedUpdateRate(1)`，每 tick 同步位置，高速球也不会瞬移。
- 自旋：三个 `TrackedData<Float>` 自动同步，客户端用于渲染旋转与粒子。
- 速度：击球瞬间广播 `ball_motion` 包（`PlayerLookup.tracking` + 出球者本人）。
- 服务端会校验「手里确实拿着球拍」并限制挥拍频率，客户端无法伪造出球。

---

## 7. 版本与发布

版本号写在 `gradle.properties` 的 `mod_version`，它同时决定：
产物名 `build/libs/pingpong-<version>.jar`、以及 `fabric.mod.json` 里的 `version`。

版本规则 `MAJOR.MINOR.PATCH`：新方块/手感调整 = MINOR，纯修复 = PATCH，存档或协议不兼容 = MAJOR。
每次发版更新 `CHANGELOG.md`。

发版流程：

1. 改 `mod_version` 与 `CHANGELOG.md` → 提交推送；
2. 打标签并推送：`git tag -a v1.1.0 -m "..."` + `git push origin v1.1.0`；
3. `gradlew.bat build`，把 `build/libs/pingpong-<version>.jar` 作为 GitHub Release 附件上传。

已发布版本：

| 版本 | 标签 | 内容 |
| --- | --- | --- |
| 1.0.0 | `v1.0.0` | 一期初版：球拍 + 球实体 + 马格努斯物理 + 服务端权威 |
| 1.1.0 | `v1.1.0` | 二期：修弹跳与侧旋两个真 bug、球拍 3D 模型、蓝色单方块球台 |
| 1.2.0 | `v1.2.0` | 三期：拍形广播+第三人称可见、蓄力击球/抛球、正反手（C）、跟球视角（V） |
| 1.9.16+ | 开发中 | 恢复标准 3×5 球台（5 格长 × 3 格宽）与原常规击球速度；**新增完整国际乒联双打模式**（自由 2v2 与记分牌「单打/双打」4 席位切换、每分自动把球发还下一位发球人、右半区严格就位后再对角发球 + 中线判定、`发→接→发伴→接伴` 严格轮流及抢击违例判分、10 平一球一发与决胜局 5 分换边且接发次序对调；女仆换边外侧走廊绕行不卡桌、**仅在对方实际击球后才上步追击且己方半台接短球不再错跑回对方半区**、**击球后自动退让外侧给队友让位**）；**女仆打球自动切换居家（Home）模式以锚定当前球台：待机回位阶段采用 `>0.707` 格大死区滞回与平缓回位消除乱晃，来球追击阶段保留全速、精细短球追踪（`>0.17` 格即更新）及端线后/台侧边线双通道前冲，兼顾静止稳态与短球/高速球实战强度**，每次击球重置 `lifeTicks` 防止长多拍中途误收回；**彻底修复必杀与上旋轴符号反转导致的「飞天/绕圆弧」问题**；**将原「自动换手/切手」快捷键及所有相关模式界面文案统一更名为「辅助模式」，取消玩家手持女仆乒乓球拍时的移速加成**；**重构屏幕顶部记分牌为赛事播报风紧凑红蓝记分徽章，修复双打完赛切回单打时未清空 2 号槽导致的搜不到女仆问题，并支持赛后直接切换模式/赛制或重绑女仆**；**全面大幅拉大女仆「逆天（Godlike）」与「疯狂/地狱（Lunatic）」差距（`1.60F` 移速、`1.75` 球速倍率、`1.25` 侧旋、最高 `0.94`/`1.85` 格/tick 压制、发球 `35%~70%` 初能 + 对打 1~2 拍极速蓄满必杀）**；**新增 8 项原版进度成就与多色可染色球拍**；**新增「乒乓球馆建造核心」物品及合成配方（底部中心改为 `minecraft:diamond_block`，一键生成 31×37×12 赛事级室内球馆，穹顶玻璃改为白色混凝土并恢复原屋顶照明；新增蓝/青/白/红/绿/橙 6 色深色哑光、自带 15 级照明的多色 PVC 运动地胶方块与 `8混凝土+1萤石粉` 及染料重染配方，用于球馆地面从下方提供光影下充足均匀照明）；基础乒乓球拍合成配方顶排改为 `任意羊毛 + 木板 + 任意羊毛`**；**重构球台模型为顶层蓝面与白线分块齐平互不重叠并加宽白线至 1px（彻底消除远距白线 Z-fighting 消失）**；**重写 `PaddleBakedModel` 为纯原版非退化 32-int `BakedQuad` 并计算精确单位法线，兼容 Sodium（钠）/ Iris，不依赖 Indium 也不会变 2D 平面**；**新增匠魂风格简洁实用型双页教程书《乒乓图鉴》（聚焦基本操作与快捷键、单双打比赛规则、物品功能与最新合成图解、女仆用法与 5 档难度一览，配方为书+乒乓球并放入球馆装备箱）** |
| 1.9.17 | 开发中 | **修复「女仆打近台球总是把球打出台」**：真因不是物理，而是女仆出球求解器在近台区段**无解**后掉进「固定 0.41 格/tick、22° 盲打」兜底——这条轨迹与球位无关，从台内打出必定飞 4.4~7.1 格（台半长 2.5 格）。实扫 480 组：修复前出台率 **43.1%**（逆天难度搓球 100%、攻球 85%），修复后 **0%**。改法：速度倍率补到 0.14×、搜索下限放开到 `0.13` 格/tick、近网（离网 <1.35 格）仰角上限 46°→**72°**、兜底改为 `solveGuaranteedRallyShot()` **保证上台**求解。端线外常规击球 24/30 组**完全不变**，另 6 组是顺带修好的旧出台 bug。诊断脚本 `tools/maid_short_ball_check.js` |
| 1.9.18 | 开发中 | **①困难模式女仆必杀球速降低**：1.52 → **1.30 格/tick（-14.5%）**。真因是必杀求解器里写死的 `max(1.55, maxSpeedCap)` 把女仆传的上限抬回 1.55（所以"改了没反应"），现在上限由调用方指定地板才真正生效；疯狂 1.55 / 逆天 1.85 不变，190/190 组落点仍全部上台。**②手持球拍时禁止破坏方块**（用户原话「不然可能会直接把乒乓球台撸掉」）：只取消 `doAttack` 挡不住挖掘——持续挖掘进度是 `handleBlockBreaking(true)` 每 tick 推的，现在客户端注入该方法直接 cancel（连裂纹都不出现），并注册服务端 `PlayerBlockBreakEvents.BEFORE` 做权威兜底（创造模式也挡），玩家球拍与女仆球拍都算。诊断脚本 `tools/maid_smash_speed_check.js`。**同一版本追加修复**：③必杀球打飞后不判胜负（真因：判分靠「落点附近有球台 + 记分牌在 12 格内」，飞远了就静默丢分；改为击球瞬间把记分牌**记到球上**，并加三级兜底 + `[judge]` 日志 + diag 记分牌段落）；④玩家平滑弯曲动作消失（11/26 把动作交给 playerAnimator 动画层并删掉了每帧直接写模型的代码；现保留新姿态参数、渲染改回自己动手，含 `initBend`+`bend` 关节弯曲） |
| **1.0.0 (MC 1.20.1)** | `v1.0.0-mc1.20.1` | **正式版 1.0.0（Fabric + Forge 双端）**：重构为跨加载器多模块工程，正式新增 Forge 1.20.1 支持与可选联动优雅降级；合并 Sodium/Embeddium 弯曲渲染修复 + 双持握姿态、困难女仆必杀降速至 75%（`0.975`）、第一人称反手击球动作修正、辅助模式正反手自动切换修复 |

> 维护约定：每次修改问题或新增需求后，及时把对应改动说明补充到本 `README.md`。

也可以一条命令发版（自动从 `CHANGELOG.md` 抽该版正文并上传 jar；**幂等**——Release 已存在时改为更新正文并换掉同名附件）：

```bat
powershell -ExecutionPolicy Bypass -File tools/publish_release.ps1 -Tag v1.3.0 -Jar build/libs/pingpong-1.3.0.jar
```

> 本机 PowerShell 执行策略禁止直接运行 `.ps1`，所以必须带 `-ExecutionPolicy Bypass`。
> 脚本从 git 凭据管理器读 token（本机已存），不落盘也不打印。
> 注意本机 GitHub 走 Steam++ 加速：HTTPS 可用、SSH 22 端口不通，所以 origin 用 HTTPS。

### 脚本维护须知（踩过的坑）

本机**只有 PowerShell 5.1**（没有 PS7，`pwsh` 不在 PATH），所以 `tools/*.ps1` 必须满足两条：

1. **文件要带 UTF-8 BOM**：脚本里有中文/emoji，PS 5.1 对无 BOM 的 UTF-8 会按系统 ANSI（GBK）解析，
   直接报 `The string is missing the terminator` 之类的语法错。编辑脚本后若编辑器抹掉 BOM，要补回来：
   `[System.IO.File]::ReadAllText($p) | Set-Content -Encoding UTF8 $p`（PS 5.1 的 `-Encoding UTF8` 即带 BOM）。
2. **读任何 UTF-8 文本文件都要显式指定编码**：`Get-Content -Encoding UTF8 $f`。
   漏掉的话「三」的字节 `E4B889` 会被当成 GBK 的「涓」，于是 Release 正文被双重编码成乱码
   —— v1.2.0 首次发布就这样翻过车（远端字节里出现 `U+6D93` 就是它）。


