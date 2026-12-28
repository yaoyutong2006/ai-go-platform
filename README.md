# AI 围棋·智弈

Spring Boot 3.4 / Java 17 后端 + Vue 3 + TypeScript + Vite 前端 + MySQL 8，已接入本地 **KataGo（v1.19.0）** 引擎，可在浏览器里完成整局人机对弈：创建对局、落子与 AI 应手、提子/禁入点/打劫判定、悔棋、停一手、认输、连续两次停一手后自动数子终局、KataGo 形势分析与推荐点、SGF 棋谱导出、对局存档与战绩统计。

> DeepSeek 自然语言讲解为后续阶段，且不会绕过规则引擎生成落子。

## 功能概览

**后端**
- 账号：注册、BCrypt 密码哈希、JWT 登录（无状态，24 小时有效），除 `/api/health`、`/api/auth/**` 外全部需要登录。
- 规则引擎（纯 Java，服务端判罚）：中国规则、贴目 7.5 目；提子、禁入点（自杀）、简易劫（禁止全局同形再现）、停一手；支持 9 / 13 / 19 路。
- 对局：元数据存 `go_game`，每一手存 `go_move`，局面由落子记录重放得到；每次 AI 应手后的形势评估存 `ai_analysis`。
- KataGo 接入：单例常驻 GTP 子进程（`kata-*` 分析命令），启动后台预热；落子合法性永远由规则引擎判定，KataGo 只负责「选点」与「形势评估」。
- 三档难度（搜索预算可配，见下文配置表）：`easy` / `medium` / `hard`。
- 终局数子：双方连续停一手后自动终局，按中国规则「子 + 空」数子（白方加 7.5 目贴目）；死子由 KataGo 的 ownership 输出辅助判定（`|归属值| > 0.5` 视为死子），引擎不可用时退化为不死子；明细保存在 `score_detail`。
- SGF：`FF[4]` 格式导出，含 `SZ / KM / RU / PB / PW / EV / DT / RE` 与全部落子（停一手为 `B[]` / `W[]`）。
- 战绩统计：`user_statistics` 在终局时自动累计总局数、胜、负、和与胜率；对局列表返回最近 50 局。

**前端**
- 登录 / 注册页、首页（服务与 KataGo 连接状态、个人战绩、最近对局卡片，点击可续弈进行中的对局）、难度选择页（难度 / 棋盘路数 / 执黑或执白）。
- 对弈页 `GameView.vue`（已由本地双人演示改为完整对接后端）：
  - 棋盘：路数标注（A–T 跳过 I、行号从下往上）、星位、最后一手红点标记、可落点悬停预览棋子，等待 AI 时棋盘遮罩提示。
  - 操作：悔棋（撤销 AI 应手 + 自己上一手）、停一手、认输（二次确认）、教练分析（主动请求 KataGo 分析当前局面并标出推荐点）、导出 SGF、重新开始。
  - 对局信息：难度、执子、手数、双方提子数、当前轮次；终局结果卡片（胜负、原因、双方子/空/贴目明细与死子说明）。
  - 形势判断：黑方胜率条、目差领先方、中文解说、KataGo 候选点表（胜率 / 目差 / 参考图），非当前手数的历史分析会提示已过期。
  - 棋谱记录：逐手列表（手数、坐标、执子方、提子数），自动滚动到最新一手。
  - 刷新或从首页点「最近对局」进入时通过 `?gameId=` 恢复对局。

## 产品规则
- 中国围棋规则，贴目 7.5 目。
- 19 路为主，兼容 9 路、13 路。
- Windows 本地开发，之后部署 Linux。

## 环境
JDK 17、Maven 3.9+、Node.js 20.19+ 或 22.x、MySQL 8.0、KataGo（本机已安装）。

## 1. 数据库
MySQL 中创建库 `ai_go_platform`。新环境可执行 `database/schema.sql`；**已有第一阶段旧库无需手工改表**——后端启动时 `spring.jpa.hibernate.ddl-auto=update` 会自动补齐 `go_game.difficulty`、`go_game.score_detail` 等新增列。

默认连接 `localhost:3306/ai_go_platform`，用户 `root`，默认密码按本机环境写在 `backend/src/main/resources/application.yml`，可用环境变量覆盖（PowerShell）：
```powershell
$env:DB_URL="jdbc:mysql://localhost:3306/ai_go_platform?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai"
$env:DB_USERNAME="root"
$env:DB_PASSWORD="你的MySQL密码"
```

## 2. 配置 KataGo
`application.yml` 的 `app.katago` 默认指向本机已跑通的路径：

| 配置项 | 环境变量 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `enabled` | `KATAGO_ENABLED` | `true` | 是否启用引擎；关闭后 AI 应手/分析不可用，对局相关接口会返回错误提示 |
| `executable` | `KATAGO_EXECUTABLE` | `D:/ai-go-platform/katago/katago.exe` | KataGo 可执行文件 |
| `model` | `KATAGO_MODEL` | `D:/ai-go-platform/katago/nets/kata1-b15c192-s1672170752-d466197061.txt.gz` | 神经网络模型文件。默认是轻量模型 b15c192（conv 网络，快）；本机另有大模型 `D:/ai-go-platform/katago/model.bin.gz/model.bin`（b11c768），更强但 CPU 上 19 路每手要 5~13 秒，如要用它设 `KATAGO_MODEL` 即可生效 |
| `work-dir` | `KATAGO_WORK_DIR` | 空 → `%TEMP%/aigo-katago` | 自动生成 `gtp.cfg` 的目录（无需手工配置 GTP 命令） |
| `num-search-threads` | `KATAGO_THREADS` | `6` | 搜索线程数 |
| `nn-cache-size-power-of-two` | `KATAGO_NN_CACHE_POW2` | `18` | 神经网络缓存（2 的幂，10~26）；内存紧张时调小（2 核 2G 服务器用 `11` + zram，实测见 DEPLOY.md 第 12 节） |
| `difficulties.easy.max-visits` | `KATAGO_EASY_MAXVISITS` | `8` | 简单档每次搜索的访问上限 |
| `difficulties.medium.max-visits` | `KATAGO_MEDIUM_MAXVISITS` | `24` | 中等档 |
| `difficulties.hard.max-visits` | `KATAGO_HARD_MAXVISITS` | `64` | 困难档 |

说明：
- 后端启动时会在临时目录生成 `gtp.cfg`（`rules = chinese`、`reportAnalysisWinratesAs = SIDETOMOVE`、`allowResignation = false` 等），以 `katago gtp -model <model> -config <gtp.cfg>` 拉起常驻子进程，并在后台线程预热（加载模型）。
- 时间预算（`max-time-seconds`）：easy 5s、medium 12s、hard 40s、主动形势分析 12s、终局数子 10s；另将 `maxVisits` 作为访问上限，两者先到为准。CPU 版（Eigen，6 线程）实测：默认轻量模型 b15c192 下 9 路 easy 约 0.2 秒；19 路 easy（8 visits）约 0.35 秒、medium（24）约 0.6 秒、hard（64）约 1 秒。若换成 b11c768 大模型（transformer 架构，计算量随棋盘面积平方增长），19 路每手约 5~13 秒、9 路约 1 秒。
- 重启后端前请先正常停止上一个后端进程（Windows 下 jar 被占用会导致重新打包失败；若被强制结束，`katago.exe` 子进程可能残留，手动结束即可）。
- 可以用 `GET /api/health`（无需登录）查看 `katago` 状态，登录后 `GET /api/ai/status` 可看到版本号（如 `KataGo v1.19.0`）、模型名与各档预算。

## 3. 启动后端
```powershell
cd backend
mvn spring-boot:run
```
或打包后运行：
```powershell
mvn -q -DskipTests package
java -Dfile.encoding=UTF-8 -jar target/ai-go-platform-0.1.0.jar
```
访问 `http://localhost:8080/api/health` 检查（`katago` 为 `RUNNING` 即引擎就绪）。部署环境务必设置 `JWT_SECRET` 为至少 32 字节的随机密钥；本地默认密钥只供开发使用：
```powershell
$env:JWT_SECRET="请替换为足够长的随机密钥"
$env:CORS_ALLOWED_ORIGINS="http://localhost:5173,http://127.0.0.1:5173"
```

## 4. 启动前端
另开终端：
```powershell
cd frontend
npm install
npm run dev
```
打开 `http://localhost:5173`，注册并登录后进入首页。默认前端 API 地址为 `http://localhost:8080/api`；如需更改，在 `frontend` 创建 `.env.local`，写入 `VITE_API_BASE_URL=http://你的后端地址:8080/api`，然后重启 Vite。生产构建：`npm run build`（输出到 `frontend/dist`）。

> 等待 AI 深思（尤其 19 路困难档）时前端请求超时设为 240 秒，不要用默认 15 秒超时直接调接口。

## 5. 部署到服务器（电脑端 + 手机端）
生产环境由 Nginx 统一对外提供 80/443：静态前端（`frontend/dist`）+ `/api/` 反向代理到只监听 `127.0.0.1:8080` 的 Spring Boot，后端再拉起 Linux 版 KataGo，MySQL 仅本机访问。手机和电脑浏览器访问同一个地址即可（前端为响应式布局）。完整步骤、systemd / Nginx / 环境变量模板与排错见 **[DEPLOY.md](DEPLOY.md)**：

- `frontend/.env.production`：`npm run build` 时把 API 地址设为同域 `/api`；
- `deploy/systemd/aigo-backend.service`：后端 systemd 单元（专用 `aigo` 用户、只读沙箱、`StateDirectory=aigo`）；
- `deploy/nginx/aigo.conf`（HTTP 起步）与 `deploy/nginx/aigo-https.conf`（HTTPS 正式）：SPA 回退、静态缓存、`/api` 反向代理 300 秒超时；
- `deploy/aigo.env.example`：数据库、JWT 密钥、CORS、KataGo 路径与线程数等环境变量模板。

要点：上线前必须替换 `JWT_SECRET` 与数据库密码；安全组只开放 80/443；`KATAGO_EXECUTABLE` / `KATAGO_MODEL` 指向服务器上的 Linux 版 KataGo（`katago-v1.19.0-eigenavx2-linux-x64.zip` 或 GPU 版）与同一个 `model.bin`。

## 使用流程
1. 注册 / 登录 → 首页查看服务状态与战绩。
2. 点击「开始对弈」→ 选择难度（简单 / 中等 / 困难）、棋盘（9 / 13 / 19 路）、执子（执黑先行或执白后行，执白时 AI 立即落下第一手）。
3. 对弈页落子后 AI 自动应手，并附带该步的中文解说（目差领先方 + 黑方胜率 + 候选点）。
4. 随时可点「教练分析」获取当前局面的 KataGo 推荐点与候选点；「悔棋」撤销双方各一手；「停一手」后若 AI 也停一手则自动数子终局；「认输」立即判负；「导出 SGF」下载棋谱；「重新开始」以相同设置开新局。
5. 回到首页可在「最近对局」中查看历史棋局或继续未完成的对局。

## API
完整接口文档（每个接口的请求/响应字段、真实示例、错误码与 curl 调用样例）见 **[API.md](API.md)**；下面是速览。
所有接口返回统一信封：成功 `{"success":true,"message":"...","data":...}`；失败返回对应 HTTP 状态码与 `{"success":false,"message":"错误原因","data":null}`。除特别说明外均需请求头 `Authorization: Bearer <token>`。

**认证与用户**
- `GET /api/health`（公开）→ `{service, status, katago}`，`katago` 为 `RUNNING / STARTING / DISABLED / ...`
- `POST /api/auth/register` `{"username":"testuser","email":"test@example.com","password":"Test123456"}` → `{token, ...}`
- `POST /api/auth/login` `{"username":"testuser","password":"Test123456"}` → `{token, ...}`
- `GET /api/user/profile` → `{id, username, email, role}`
- `GET /api/user/stats` → `{totalGames, wins, losses, draws, winRate, updatedAt}`
- `GET /api/ai/status` → KataGo 状态、版本、模型、各难度预算

**对局**（只能访问自己的对局；他人对局返回 404）
- `POST /api/games` `{"boardSize":9|13|19, "difficulty":"easy|medium|hard", "color":"black|white"}`（`boardSize` 必填；`difficulty` 默认 `medium`；`color` 为人类执子，默认 `black`）→ 返回完整对局状态；执白时 AI 先行
- `GET /api/games` → 最近 50 局摘要 `[{id, boardSize, difficulty, status, blackPlayer, whitePlayer, humanColor, result, winner, moveCount, createdAt, updatedAt}]`
- `GET /api/games/{id}` → 完整状态 `GameStateResponse`
- `POST /api/games/{id}/moves` `{"x":2,"y":2}`（0 起始，x 自左向右、y 自上而下）→ 落子并让 AI 应手，返回最新状态。非法落子（越界 / 已有棋子 / 禁入点 / 打劫）返回 400
- `POST /api/games/{id}/pass` → 停一手，AI 应手；连续两次停一手后自动数子终局
- `POST /api/games/{id}/undo` → 撤销 AI 上一手应手与人类上一手（至少需要人类下过一手）
- `POST /api/games/{id}/resign` → 认输，对局结束（如执黑认输则结果 `W+R`）
- `POST /api/games/{id}/analysis?moveNumber=` → 用 KataGo 分析（不改动棋盘）；`moveNumber` 省略表示当前局面，`0` 表示空盘
- `GET /api/games/{id}/sgf` → 下载 SGF（`Content-Type: application/x-go-sgf; charset=UTF-8`，`Content-Disposition: attachment; filename="aigo-game-{id}.sgf"`）

对局已结束时落子 / 停一手 / 悔棋 / 认输返回 409；分析接口不受此限（终局后仍可复盘分析）。

`GameStateResponse` 主要字段：`id, boardSize, komi, ruleType, difficulty, status(PLAYING/FINISHED), result, winner(BLACK/WHITE/DRAW), humanColor, blackPlayer/whitePlayer(HUMAN/AI), currentTurn, gameOver, moveCount, blackCaptures/whiteCaptures（各方提子数）, consecutivePasses, board[]（行优先 `y*size+x`，元素为 "B" / "W" / null）, moves[]（number, color, x, y, pass, gtp, captured）, scoreDetail, analysis, createdAt, updatedAt`。

- `analysis`：`moveNumber, visits, blackWinrate, blackScoreLead, bestMove, bestX, bestY, pass, candidates[]{move, x, y, pass, visits, winrate, scoreLead, prior, pv}, explanation, source`，**胜率与目差均为黑方视角**；`source` 为 `AI_MOVE`（AI 应手后附带）或 `ANALYSIS`（主动分析）。
- `scoreDetail`（仅终局）：`blackStones, whiteStones, blackTerritory, whiteTerritory, neutralPoints, komi, blackTotal, whiteTotal, winner, margin, deadBlackCount, deadWhiteCount, ownershipUsed, deadBlack[], deadWhite[]`。
- `result` 形如 `B+3.5`、`W+88.5`、`W+R`（认输）、`0`（和棋）。

## 测试
```powershell
cd backend
mvn test
```
共 33 个单元测试：规则引擎（提子、禁入点、打劫、数子）、GTP 坐标、KataGo 分析输出解析、KataGo 服务、SGF 生成。

## 目录
- `backend/`：Spring Boot 后端
  - `ai/`：KataGo 属性配置、常驻进程管理（`KataGoEngine`）、GTP 分析输出解析与分析服务（`KataGoService`）、`/api/ai/status`
  - `game/`：对局服务与接口、`rules/GoBoard`（规则引擎）、`SgfService`、`dto/`
  - `security/`、`config/`：JWT 与 Spring Security 配置
  - `user/`：用户资料、战绩统计、健康检查
- `frontend/`：Vue 3 前端（`src/views/Home.vue`、`DifficultyView.vue`、`GameView.vue`、`Auth.vue`，`src/api.ts` 为 axios 封装，`.env.production` 指定生产 API 为同域 `/api`）
- `database/schema.sql`：数据库表结构
- `API.md`：完整接口文档（字段说明、示例、错误码、curl 调用样例）
- `deploy/`：服务器部署模板（`systemd/aigo-backend.service`、`nginx/aigo.conf`、`nginx/aigo-https.conf`、`aigo.env.example`）；部署步骤见 `DEPLOY.md`

## 已知限制与后续计划
- **9 路贴 7.5 目时**，本机小模型对执黑一方的胜率评估极低（空盘约 2%，与目差 -1.1 目一致，属模型真实输出），因此界面解说以「目差领先方」为主、黑方胜率仅供参考。
- 简单档仅 8 visits，选点较粗、目差波动大，适合入门；想要更强棋力请选中等或困难（CPU 版耗时更长）。
- 终局死子依赖 KataGo ownership 判断，若残局形状复杂可能误判个别死子；引擎不可用时不做死子判定。
- 生产部署（HTTPS、强 JWT 密钥、CORS、数据库备份与日志监控）请按 [DEPLOY.md](DEPLOY.md) 的安全清单执行；KataGo 为单进程串行，多人同时对弈会排队，面向大量用户需 GPU 版与多实例扩展。
- 下一阶段：接入 DeepSeek 提供自然语言棋评与教练问答（对话记录表 `ai_chat_message` 已预留），讲解内容基于 KataGo 评估结果生成，不直接绕过规则引擎。
