# 休闲小游戏合集 · v3.2

一个用**纯 Java / Swing** 编写的离线小游戏合集，包含 **19 款**不同玩法的经典 / 原创小游戏。无第三方依赖、无需联网，界面、图标、粒子与音效全部由代码实时绘制或合成。

## 19 款游戏

菜单按 **街机 / 益智 / 棋类 / 记忆** 四个分类展示；`← →` 切换分类，分类内数字键 `1-8` 选择游戏。

### 街机（7 款）

| 游戏 | 玩法 |
|------|------|
| 贪吃蛇 | 金果奖励、连击倍率、穿墙模式 |
| 弹球 | 打砖块、激光炮、连击、道具倒计时 |
| 俄罗斯方块 | 7-bag、幽灵块、暂存、连击、完美消除 |
| 太空射击 | 自动开火、敌机弹幕、护盾/散弹/射速强化 |
| 像素小鸟 | 单击拍翼、管道、速度递增、奖牌 |
| 乒乓对决 | 对战 AI 或本地双人，先得 7 分 |
| 打地鼠 | 60 秒连击、金鼠加时、炸弹 |

### 益智（6 款）

| 游戏 | 玩法 |
|------|------|
| 2048 | 滑动合并、撤销、得分浮动 |
| 扫雷 | 三难度、插旗模式、最佳用时 |
| 推箱子 | 8 个手工关卡、撤销、三星评价 |
| 点灯游戏 | 3 种尺寸、撤销、自动求解提示 |
| 数字华容道 | 3 种尺寸、保证可解、计时计步 |
| 迷宫探险 | 随机完美迷宫、金币、BFS 提示 |

### 棋类（4 款）

| 游戏 | 玩法 |
|------|------|
| 五子棋 | 15×15、棋型/双威胁/两步前瞻 AI、三档难度、提示 |
| 中国象棋 | 完整走子/将军规则、红方先行、内置 Alpha-Beta AI |
| 国际象棋 | 王车易位、吃过路兵、升变、将军/将死、Alpha-Beta AI |
| 围棋 | 9×9、提子/自杀/打劫、停一手、贴目 6.5、内置 AI |

### 记忆（2 款）

| 游戏 | 玩法 |
|------|------|
| 记忆翻牌 | 3 种尺寸、连击、12 种图案 |
| 西蒙记忆 | 四色序列、逐渐加速 |

> 棋类四款游戏均支持 **内置简易 AI**，也可以在 `A` 设置中接入 **DeepSeek API**，选择模型（V3 / R1）和思考强度（快速 / 均衡 / 深度）。

## 快速开始

### 直接运行 jar

```bash
java -jar dist/CasualGames.jar
```

Windows 也可以双击：

- `dist/run.bat`
- 或项目根目录的 `run.bat`

> 需要 **Java 17 或更高版本**。若双击无反应，请在命令行运行上面的命令查看错误。

### Windows 独立 EXE（自带运行时，无需安装 Java）

`dist/windows/` 下提供两种形式：

- **安装包**：`dist/windows/CasualGames-3.2.0.exe`
  - 内置精简 Java 运行时，安装后无需单独安装 Java
  - 默认按当前用户安装，可选安装目录，创建开始菜单和桌面快捷方式
  - 未进行代码签名，首次运行可能出现 Windows SmartScreen 提示，选择“仍要运行”即可
- **便携版**：`dist/windows/CasualGames/CasualGames.exe`
  - 整个 `CasualGames` 文件夹一起复制即可运行
  - 对应的压缩包为 `dist/windows/CasualGames-portable.zip`

需要重新生成 EXE 时：

```bat
package-exe.bat
```

或使用 PowerShell：

```powershell
powershell -ExecutionPolicy Bypass -File package-exe.ps1
```

构建需要 JDK 17+；安装包还需要 WiX 3（`candle.exe` / `light.exe`）。如果没有 WiX，可先运行：

```powershell
powershell -ExecutionPolicy Bypass -File package-exe.ps1 -DownloadWix
```

脚本会先构建 jar，再用 `jlink` 生成精简运行时，最后用 `jpackage` 生成便携版和安装包。构建过程可完全离线，WiX 仅首次下载时需要网络。

### 从源码构建

需要 JDK 17+，项目不使用 Maven / Gradle / 任何第三方库。

```bash
# Windows
build.bat

# Git Bash / macOS / Linux
./build.sh
```

输出：

- `dist/CasualGames.jar`
- `dist/run.bat`
- `dist/说明.txt`

## 操作说明

通用：`Esc` 返回菜单；窗口可缩放，画面等比留边；最高分自动保存。

| 游戏 | 操作 |
|------|------|
| 贪吃蛇 | 方向键 / WASD 移动；空格 开始/暂停；`M` 穿墙模式；`R` 重开 |
| 弹球 | 鼠标或 ←→ / AD 控制挡板；空格 / 左键 发射；`P` 暂停；`R` 重开 |
| 俄罗斯方块 | ←→ 移动；↑/X 顺时针；Z 逆时针；↓ 软降；空格 硬降；C 暂存；P 暂停 |
| 2048 | 方向键 / WASD 或**鼠标滑动**；`U` 撤销；`R` 重开 |
| 扫雷 | 左键翻开，右键插旗；`F` 插旗模式（左键插旗 / 右键翻格）；数字上再左键快速展开；`1/2/3` 难度 |
| 五子棋 | 左键落子；点击顶部或按 `1/2/3` 选择 AI 难度；`A` AI 设置；`T` 思考窗；`H` 提示；`U` 撤销；`R` 重开 |
| 中国象棋 | 点击选子/落子；`U` 撤销；`R` 重开；`A` AI 设置；`T` 思考窗 |
| 国际象棋 | 点击选子/落子；升变自动选择皇后；`U` 撤销；`R` 重开；`A` AI 设置；`T` 思考窗 |
| 围棋 | 点击交叉点落子；`P` 停一手；`U` 撤销；`R` 重开；`A` AI 设置；`T` 思考窗 |
| 记忆翻牌 | 左键翻牌；`1/2/3` 尺寸；`R` 重开 |
| 推箱子 | 方向键 / WASD 移动；`U` 撤销；`R` 重来本关；`N` 新游戏 |
| 太空射击 | 鼠标 / 方向键移动；自动开火；空格 开始/暂停；`P` 暂停；`R` 重开 |
| 像素小鸟 | 点击 / 空格 / ↑ 拍翅膀；`P` 暂停；`R` 重开 |
| 乒乓对决 | 单人：鼠标 / W S / ↑↓ 控制；双人：W S 对 ↑↓；空格 开始/暂停；`M` 切换模式 |
| 打地鼠 | 鼠标点击地鼠；空格 开始/暂停；`P` 暂停；`R` 重开 |
| 点灯游戏 | 点击灯格翻转十字；`U` 撤销；`H` 求解提示；`1/2/3` 尺寸；`R` 新谜题 |
| 数字华容道 | 点击空格相邻方块或方向键滑动；`1/2/3` 尺寸；`R` 新局 |
| 迷宫探险 | 方向键 / WASD 移动；`H` 路径提示（每局 3 次）；`1/2/3` 难度；`R` 新迷宫 |
| 西蒙记忆 | 观察顺序后点击 / `1-4` 复现；空格 开始/重开 |

菜单：`← →` 切换街机/益智/棋类/记忆分类，分类内 `1-8` 快速进入；卡片左下角显示当前分类下的按键编号。

## v3.2 更新

- **新增棋类分类**：五子棋、中国象棋、国际象棋、围棋统一归类，菜单按街机/益智/棋类/记忆分页。
- **新增中国象棋、国际象棋、围棋**：完整基础规则、悔棋、将军提示、AI 对手。
- **DeepSeek API**：可在 `A` 设置中填写 API Key，选择 `deepseek-chat` / `deepseek-reasoner` 与快速/均衡/深度思考强度；未配置或请求失败自动回退内置 AI。
- **思考过程窗口**：DeepSeek 请求时自动打开，可通过 `T` 再次查看；展示 `reasoning_content`、最终回复、请求棋盘和 **prompt / completion / total token**，窗口累计显示会话 Token。
- **Token 计量**：优先读取 API 返回的 `usage` 字段，缺失时按文本长度估算。

## v3.1 更新

- **五子棋 AI 全面升级**：加入连续/断点棋型评分、活四/冲四/双威胁判断、对手最佳回应评估和两步前瞻搜索。
- AI 默认难度调整为「挑战」，可通过顶部难度标签或 `1/2/3` 在休闲 / 普通 / 挑战间切换。
- 提示（`H`）同样使用新的棋型评估，推荐的落点更合理。

## v3.0 更新

- **新增 8 款游戏**：太空射击、像素小鸟、乒乓对决、打地鼠、点灯游戏、数字华容道、迷宫探险、西蒙记忆。
- **菜单升级为 4×4 卡片网格**，16 款游戏一屏直达。
- **原有 8 款游戏全部增强**：金果/穿墙、激光炮、消除连击、滑动操作、插旗模式、AI 难度与提示、翻牌难度、8 关推箱子与三星评价。
- 新增最高分 / 最佳用时持久化、更多粒子与音效、统一高 DPI 等比缩放。

## 特性

- **完全离线**：游戏和内置 AI 不需要联网；只有主动使用 DeepSeek 时才请求 api.deepseek.com。
- **本地 JSON 配置**：API Key 粘贴后保存到 `~/.casual-games/ai.json`，不会写入项目或日志。API Key 通常只在创建时显示一次，请在设置中粘贴后立即保存。
- **纯代码绘制**：19 个游戏和菜单图标全部由 `Graphics2D` 绘制。
- **最高分持久化**：保存在用户目录 `~/.casual-games/scores.properties`，包含各难度 / 尺寸的独立记录与扫雷最佳用时。
- **高 DPI 适配**：按 960×800 设计坐标绘制并等比缩放，高分屏下依然清晰。
- **轻量**：jar 约 360 KB，无任何第三方依赖。

## 项目结构

```text
game/
├── src/main/java/com/game/
│   ├── Main.java / AppFrame.java / Screen.java / ScaledScreen.java
│   ├── ai/         AiSettings, DeepSeekClient, AiThoughtWindow
│   ├── common/     HighScores.java, SoundFx.java
│   ├── ui/         Theme.java, MenuPanel.java
│   ├── snake/      pinball/     tetris/    merge2048/
│   ├── mines/      gomoku/      memory/    sokoban/
│   ├── space/      flappy/      pong/      whack/
│   ├── lights/     slide/       maze/      simon/
│   └── xiangqi/    chess/       go/
├── dist/           CasualGames.jar, run.bat, 说明.txt, windows/
├── assets/         app.ico, app.png
├── package-exe.ps1 / package-exe.bat
├── build.sh / build.bat
├── run.sh / run.bat
└── README.md
```

## 说明

- 目标字节码版本为 Java 17，使用 JDK 21 构建也可运行在 Java 17+。
- 中文界面优先使用 Microsoft YaHei / PingFang SC / Noto Sans CJK，缺失时回退系统无衬线字体。
- 清空最高分：删除 `~/.casual-games/scores.properties`。
- 清空 AI 配置 / API Key：删除 `~/.casual-games/ai.json`。
