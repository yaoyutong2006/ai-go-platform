# AI 围棋·智弈 接口文档

适用版本：后端 `0.1.0`（Spring Boot 3.4 / Java 17），2026-12-27 按本地实测核对。
[README.md](README.md) 的「API」一节是速览，本文件是完整版：每个接口的请求字段、返回字段、错误码与真实示例。

## 目录

- [0. 通用约定](#0-通用约定)
- [1. 健康检查与认证](#1-健康检查与认证)
- [2. 用户与 AI 引擎](#2-用户与-ai-引擎)
- [3. 对局](#3-对局)
- [4. 数据结构](#4-数据结构)
- [5. 完整调用示例（curl）](#5-完整调用示例curl)

## 0. 通用约定

### 基础地址

| 环境 | Base URL | 说明 |
| --- | --- | --- |
| 本地开发 | `http://localhost:8080/api` | Vite 开发服务器（5173）直连后端 |
| 生产 | `https://你的域名/api`（同域相对路径 `/api`） | Nginx 把 `/api` 反向代理到后端 8080 |

前端在 [frontend/src/api.ts](frontend/src/api.ts) 里统一配置：`import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080/api'`。

### 数据格式

- 请求体与响应体均为 UTF-8 JSON（除 `GET /api/games/{id}/sgf` 返回 SGF 文本外）。
- 字段名统一小驼峰（camelCase）。
- 时间字段是 ISO-8601 本地时间字符串（不带时区），如 `"2026-12-27T18:53:31"`，部分带小数秒如 `"2026-12-27T18:53:31.0890697"`。
- 棋盘坐标有两套：
  - **内部坐标** `x`、`y`：从 0 开始，`x` 自左向右、`y` 自上而下，`(0,0)` 是左上角。请求落子用它。
  - **GTP 坐标** 如 `"D6"`：列字母 A–T（跳过 I）、行号从下往上。展示与棋谱用它。

### 统一返回信封

所有 JSON 接口（SGF 导出除外）都返回同一个结构：

```json
{ "success": true, "message": "ok", "data": { } }
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `success` | boolean | 成功 `true`，失败 `false` |
| `message` | string | 成功时一般为 `"ok"`（个别接口是中文提示，如创建对局为 `"对局已创建"`）；失败时为可直接展示的中文原因 |
| `data` | object / array / null | 业务数据；失败时为 `null` |

失败示例（HTTP 状态码同时体现错误类别）：

```json
{ "success": false, "message": "该位置已有棋子", "data": null }
```

### 认证

- 除公开接口外，所有接口都需要请求头：`Authorization: Bearer <token>`。
- `token` 在注册或登录成功时返回；JWT 格式，HMAC 签名，载荷 `sub` 为用户名，有效期 **24 小时**。
- 公开接口（无需 token）：`GET /api/health`、`POST /api/auth/register`、`POST /api/auth/login`，以及所有 `OPTIONS` 预检请求。
- token 缺失、无效或过期，统一返回 401：

```json
{ "success": false, "message": "未登录或登录已过期，请重新登录", "data": null }
```

- 对局类接口**只能访问自己的对局**；访问别人的对局与不存在的对局一样返回 404（不暴露对局是否存在）。

### 跨域（CORS）

- 默认允许的前端来源（环境变量 `CORS_ALLOWED_ORIGINS` 可覆盖，逗号分隔，含 `*` 的条目按通配模式匹配）：
  `http://localhost:[*]`、`http://127.0.0.1:[*]`、`http://192.168.*.*:[*]`、`http://10.*.*.*:[*]`
  （本机任意端口的 Vite 开发/预览服务器，以及常见局域网网段）
- 允许方法：`GET POST PUT DELETE OPTIONS`；允许任意请求头；允许携带凭证；响应头暴露 `Content-Disposition`（供前端读取 SGF 下载文件名）。
- 来源不在名单内时，预检 `OPTIONS` 会被直接拒绝为 **403**（无响应体），浏览器报 CORS 错误。

### HTTP 状态码约定

| 状态码 | 含义 | 典型 message |
| --- | --- | --- |
| 200 | 成功 | `ok` / `对局已创建` |
| 201 | 注册成功 | `ok` |
| 400 | 参数错误或非法落子 | `该位置已有棋子`、`落子位置超出棋盘范围`、`禁入点：落子后该棋块无气`、`打劫：不能立即提回`、`缺少落子坐标 x、y`、`请求参数格式错误`、`棋盘大小仅支持 9、13 或 19 路`、`无效的执子颜色，可选 black 或 white`、`不支持的难度：xxx（可选：easy、medium、hard）`、`moveNumber 超出范围（0 ~ N）`、字段校验失败（格式 `字段: 原因`，如 `username: 长度需要在3和64之间`） |
| 401 | 未登录 / token 失效 / 账密错误 | `未登录或登录已过期，请重新登录`、`用户名或密码错误` |
| 403 | 跨域来源不允许（预检）；无权限 | （预检无响应体）；`没有权限执行该操作` |
| 404 | 资源不存在（含他人对局） | `对局不存在`、`接口不存在` |
| 405 | 方法不支持 | `不支持的请求方法` |
| 409 | 状态冲突 | `对局已结束`、`当前不是你的回合，请稍候`、`还没有可以悔的棋`、`悔棋后的局面已经结束` |
| 500 | 未预期的服务端异常 | `服务器内部错误，请稍后重试` |
| 503 | AI 引擎不可用 | `AI 引擎暂不可用：<原因>`、`AI 引擎返回了不合法的落子（<原因>），本手棋未保存，请重试` |

### 接口一览

| 方法 | 路径 | 需登录 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/health` | 否 | 服务与 KataGo 状态 |
| POST | `/api/auth/register` | 否 | 注册并返回 token |
| POST | `/api/auth/login` | 否 | 登录并返回 token |
| GET | `/api/user/profile` | 是 | 当前用户资料 |
| GET | `/api/user/stats` | 是 | 战绩统计 |
| GET | `/api/ai/status` | 是 | KataGo 状态、版本、模型与各档预算 |
| POST | `/api/games` | 是 | 创建人机对局 |
| GET | `/api/games` | 是 | 我的对局列表（最近 50 局） |
| GET | `/api/games/{id}` | 是 | 对局完整状态 |
| POST | `/api/games/{id}/moves` | 是 | 人类落子并让 AI 应手 |
| POST | `/api/games/{id}/pass` | 是 | 人类停一手，AI 应手；双方连续停一手自动数子终局 |
| POST | `/api/games/{id}/undo` | 是 | 悔棋（撤销 AI 应手 + 人类上一手） |
| POST | `/api/games/{id}/resign` | 是 | 认输 |
| POST | `/api/games/{id}/analysis` | 是 | 用 KataGo 分析局面（不改棋盘） |
| GET | `/api/games/{id}/sgf` | 是 | 下载 SGF 棋谱 |

---

## 1. 健康检查与认证

### 1.1 GET /api/health（公开）

服务存活与 KataGo 连接状态，便于负载均衡/监控探活。

响应 `data`：

```json
{ "service": "ai-go-platform", "status": "UP", "katago": "RUNNING" }
```

`katago` 可能取值：`RUNNING`（运行中）、`STARTING`（启动中）、`IDLE`（尚未启动）、`DOWN`（异常退出）、`DISABLED`（配置关闭）、`MISCONFIGURED`（可执行文件或模型不存在）。

### 1.2 POST /api/auth/register（公开）

请求体：

| 字段 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| `username` | string | 是 | 3～64 个字符，唯一 |
| `email` | string | 是 | 合法邮箱格式，唯一 |
| `password` | string | 是 | 8～72 个字符（BCrypt 加密存储） |

```json
{ "username": "testuser", "email": "test@example.com", "password": "Test123456" }
```

成功返回 **201**：

```json
{
  "success": true,
  "message": "ok",
  "data": { "token": "eyJhbGciOiJIUzM4NCJ9...", "username": "testuser" }
}
```

错误：400 `用户名已存在` / `邮箱已注册` / 字段校验失败。

### 1.3 POST /api/auth/login（公开）

请求体：`{ "username": "testuser", "password": "Test123456" }`

成功返回 200：

```json
{
  "success": true,
  "message": "ok",
  "data": { "token": "eyJhbGciOiJIUzM4NCJ9...", "username": "testuser" }
}
```

错误：401 `用户名或密码错误`（不区分“用户不存在”和“密码错误”，避免被枚举账号）。

```bash
curl -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"testuser","password":"Test123456"}'
```

---

## 2. 用户与 AI 引擎

### 2.1 GET /api/user/profile（需登录）

```json
{
  "success": true,
  "message": "ok",
  "data": { "id": 1, "username": "yao", "email": "yao@example.com", "role": "USER" }
}
```

### 2.2 GET /api/user/stats（需登录）

战绩统计（以人类玩家视角，终局时自动累计；认输也计入）。

```json
{
  "success": true,
  "message": "ok",
  "data": {
    "totalGames": 2,
    "wins": 0,
    "losses": 2,
    "draws": 0,
    "winRate": 0.0,
    "updatedAt": "2026-12-27T18:11:00"
  }
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `totalGames` | int | 总对局数 |
| `wins` / `losses` / `draws` | int | 胜 / 负 / 和 |
| `winRate` | double | 胜率百分比（0～100，保留 1 位小数），无对局时为 0.0 |
| `updatedAt` | string / null | 最近一次更新战绩的时间，从未下过棋时为 `null` |

### 2.3 GET /api/ai/status（需登录）

KataGo 引擎状态与各档搜索预算。

```json
{
  "success": true,
  "message": "ok",
  "data": {
    "enabled": true,
    "configured": true,
    "state": "RUNNING",
    "available": true,
    "version": "KataGo v1.19.0",
    "model": "kata1-b15c192-s1672170752-d466197061.txt.gz",
    "executable": "D:\\ai-go-platform\\katago\\katago.exe",
    "lastError": null,
    "maxCandidates": 5,
    "limits": {
      "analysis": { "maxVisits": 24, "maxTimeSeconds": 12.0 },
      "scoring": { "maxVisits": 16, "maxTimeSeconds": 10.0 },
      "difficulties": {
        "easy":   { "maxVisits": 8,  "maxTimeSeconds": 5.0 },
        "medium": { "maxVisits": 24, "maxTimeSeconds": 12.0 },
        "hard":   { "maxVisits": 64, "maxTimeSeconds": 40.0 }
      }
    }
  }
}
```

| 字段 | 说明 |
| --- | --- |
| `enabled` / `configured` | 配置是否启用 / 可执行文件与模型是否存在 |
| `state` | 状态：`RUNNING` / `STARTING` / `IDLE` / `DOWN` / `DISABLED` / `MISCONFIGURED` |
| `available` | 进程当前是否存活可用 |
| `version` / `model` / `executable` | 引擎版本、模型文件名、可执行文件路径 |
| `lastError` | 最近一次引擎错误，正常为 `null` |
| `maxCandidates` | 分析返回的候选点上限（默认 5） |
| `limits` | 主动分析、终局数子、各难度的搜索预算：`maxVisits`（访问上限）与 `maxTimeSeconds`（时间上限），先到为准 |

---

## 3. 对局

对局类接口的返回体统一为 `GameStateResponse`（字段说明见 [4.1](#41-gamestateresponse对局完整状态)），它包含棋盘快照 `board`、全部落子 `moves`、终局数子明细 `scoreDetail` 与最近一次评估 `analysis`。

### 3.1 POST /api/games（需登录）——创建人机对局

请求体（可不传或字段可省，见下）：

| 字段 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `boardSize` | int | **是** | — | 棋盘路数，只支持 `9`、`13`、`19` |
| `difficulty` | string | 否 | `medium` | `easy` / `medium` / `hard`（不区分大小写） |
| `color` | string | 否 | `black` | 人类执子：`black` 或 `white`（`b`/`w` 亦可）；AI 执另一方 |

```json
{ "boardSize": 19, "difficulty": "medium", "color": "black" }
```

- 成功返回 200，`message` 为 `"对局已创建"`，`data` 为完整对局状态。
- 人类执白（`color: "white"`）时，AI 执黑先行：创建时立即落第一手，返回的 `moveCount` 为 1，`currentTurn` 为 `WHITE`，并附带该手的 `analysis`。若此时引擎不可用，返回 503 且不会留下半成品对局。
- 固定规则：中国规则（`ruleType: "CHINESE"`），贴目 7.5（`komi: 7.5`）。
- 错误：400 `棋盘大小仅支持 9、13 或 19 路` / `无效的执子颜色，可选 black 或 white` / `不支持的难度：xxx（可选：easy、medium、hard）` / `请求体不能为空`。

### 3.2 GET /api/games（需登录）——我的对局列表

返回最近 50 局（按 id 从新到旧），元素为 `GameSummary`：

```json
{
  "success": true,
  "message": "ok",
  "data": [
    {
      "id": 1,
      "boardSize": 19,
      "difficulty": "medium",
      "status": "FINISHED",
      "blackPlayer": "HUMAN",
      "whitePlayer": "AI",
      "humanColor": "BLACK",
      "result": "W+R",
      "winner": "WHITE",
      "moveCount": 54,
      "createdAt": "2026-12-20T10:21:40",
      "updatedAt": "2026-12-20T10:33:12"
    }
  ]
}
```

字段说明见 [4.6](#46-gamesummary对局摘要)。

### 3.3 GET /api/games/{id}（需登录）——对局完整状态

- 返回 `GameStateResponse`；`analysis` 为该局最近一次保存的评估（可能为 `null`）。
- 错误：404 `对局不存在`（不存在或不属于当前用户）。

### 3.4 POST /api/games/{id}/moves（需登录）——落子

请求体：

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `x` | int | 是 | 0 起始，自左向右 |
| `y` | int | 是 | 0 起始，自上而下 |

```json
{ "x": 2, "y": 2 }
```

处理流程：规则引擎校验（提子、禁入点、打劫）→ 人类落子 → KataGo 按当前难度选点应手 → 附带该步的形势评估（`analysis.source = "AI_MOVE"`）→ 返回最新 `GameStateResponse`（含双方各一手）。

错误：

- 400 `缺少落子坐标 x、y`、`该位置已有棋子`、`落子位置超出棋盘范围`、`禁入点：落子后该棋块无气`、`打劫：不能立即提回`
- 409 `对局已结束`、`当前不是你的回合，请稍候`
- 503 `AI 引擎暂不可用：<原因>`（此时人类这手也不会保存）；`AI 引擎返回了不合法的落子（<原因>），本手棋未保存，请重试`

响应示例（9 路 easy，人类 C7 后 AI 应 D6）：

```json
{
  "success": true,
  "message": "ok",
  "data": {
    "id": 7,
    "boardSize": 9,
    "komi": 7.5,
    "ruleType": "CHINESE",
    "difficulty": "easy",
    "status": "PLAYING",
    "result": null,
    "winner": null,
    "humanColor": "BLACK",
    "blackPlayer": "HUMAN",
    "whitePlayer": "AI",
    "currentTurn": "BLACK",
    "gameOver": false,
    "moveCount": 2,
    "blackCaptures": 0,
    "whiteCaptures": 0,
    "consecutivePasses": 0,
    "board": ["（共 81 项，省略：index=20 为 \"B\"，index=30 为 \"W\"，其余 null）"],
    "moves": [
      { "number": 1, "color": "BLACK", "x": 2, "y": 2, "pass": false, "gtp": "C7", "captured": 0 },
      { "number": 2, "color": "WHITE", "x": 3, "y": 3, "pass": false, "gtp": "D6", "captured": 0 }
    ],
    "scoreDetail": null,
    "analysis": {
      "moveNumber": 2,
      "visits": 8,
      "blackWinrate": 0.0801,
      "blackScoreLead": -2.761,
      "bestMove": "D6",
      "bestX": 3,
      "bestY": 3,
      "pass": false,
      "candidates": [
        { "move": "D6", "x": 3, "y": 3, "pass": false, "visits": 4, "winrate": 0.0801, "scoreLead": -2.761, "prior": 0.4128, "pv": ["D6", "C6", "D4"] },
        { "move": "F4", "x": 5, "y": 5, "pass": false, "visits": 3, "winrate": 0.0702, "scoreLead": -2.789, "prior": 0.3262, "pv": ["F4", "F6", "D4"] }
      ],
      "explanation": "AI（简单）选择 D6。落子后白方领先 2.8 目（黑方胜率 8.0%）。",
      "source": "AI_MOVE"
    },
    "createdAt": "2026-12-27T18:53:31",
    "updatedAt": "2026-12-27T18:53:31.0890697"
  }
}
```

### 3.5 POST /api/games/{id}/pass（需登录）——停一手

无请求体。

- 人类停一手后 AI 应手（AI 也可以停一手）；**双方连续停一手（`consecutivePasses = 2`）即自动终局**，按中国规则「子 + 空」数子（白方加 7.5 目贴目），死子由 KataGo 的 ownership 辅助判定（`|归属| > 0.5` 视为死子；引擎不可用时退化为不死子）。
- 返回 `GameStateResponse`：`moves` 中停一手记录为 `pass: true, x: null, y: null, gtp: "pass"`。
- 错误：409 `对局已结束`、`当前不是你的回合，请稍候`；503 同上。

终局数子明细示例（`scoreDetail`，9 路空盘双方停一手后）：

```json
{
  "blackStones": 0,
  "whiteStones": 8,
  "blackTerritory": 0,
  "whiteTerritory": 73,
  "neutralPoints": 0,
  "komi": 7.5,
  "blackTotal": 0.0,
  "whiteTotal": 88.5,
  "winner": "WHITE",
  "margin": 88.5,
  "deadBlackCount": 1,
  "deadWhiteCount": 0,
  "ownershipUsed": true,
  "deadBlack": ["C7"],
  "deadWhite": []
}
```

### 3.6 POST /api/games/{id}/undo（需登录）——悔棋

无请求体。撤销末尾的 AI 应手与人类自己的上一手（通常一次撤销 2 手；人类执白时开局 AI 的第一手会保留），并删除对应之后的落子与分析记录。

- 成功返回最新 `GameStateResponse`（`moveCount` 减少 2；`analysis` 为剩余局面最近一次评估，可能为 `null`）。
- 错误：409 `还没有可以悔的棋`（没有可撤销的棋）、`悔棋后的局面已经结束`、`对局已结束`；404 `对局不存在`。

### 3.7 POST /api/games/{id}/resign（需登录）——认输

无请求体。人类认输，立即终局：

- `status` → `FINISHED`，`winner` 为对方颜色，`result` 为 `<对方>+R`（人类执黑认输 → `"W+R"`；人类执白认输 → `"B+R"`），`scoreDetail` 为 `null`。
- 战绩自动记为负一局。
- 错误：409 `对局已结束`；404 `对局不存在`。

### 3.8 POST /api/games/{id}/analysis?moveNumber=（需登录）——形势分析

Query 参数：

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| `moveNumber` | 否 | 要分析的局面对应的手数：省略表示当前局面；`0` 表示空盘；范围 `0 ~ moveCount` |

- 调用 KataGo 分析指定局面（不改动棋盘），返回 `GameStateResponse`，其中 `analysis.source = "ANALYSIS"`，`analysis.moveNumber` 为被分析局面的手数。
- 只有分析**当前局面**（`moveNumber` 省略或等于 `moveCount`）时才会把结果保存为该局“最近一次评估”。
- **对局结束后仍可分析**（例如复盘查看推荐点），不受 `对局已结束` 限制。
- 错误：400 `moveNumber 超出范围（0 ~ N）`；503 `AI 引擎暂不可用：<原因>`；404 `对局不存在`。

### 3.9 GET /api/games/{id}/sgf（需登录）——导出 SGF

- 返回 200，**不是 JSON 信封**，而是 SGF 文本：
  - `Content-Type: application/x-go-sgf; charset=UTF-8`
  - `Content-Disposition: attachment; filename="aigo-game-{id}.sgf"`
- 内容为 `FF[4]` 格式，含 `SZ / KM / RU / PB / PW / EV / DT / RE` 与全部落子（停一手记为 `B[]` / `W[]`）。由于需要 `Authorization` 头，前端通过 axios 以 blob 方式下载。
- 错误：404 `对局不存在`。

实测内容示例（9 路认输局）：

```
(;GM[1]FF[4]CA[UTF-8]AP[AI-Go-Platform:0.2]SZ[9]KM[7.5]RU[Chinese]PB[testuser]PW[KataGo]EV[AI easy]DT[2026-12-27]RE[W+R];B[cc];W[ff])
```

---

## 4. 数据结构

### 4.1 GameStateResponse（对局完整状态）

所有对局接口（创建/落子/停一手/悔棋/认输/分析/详情）的 `data`。

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | long | 对局 id |
| `boardSize` | int | 棋盘路数（9/13/19） |
| `komi` | double | 贴目，固定 7.5 |
| `ruleType` | string | 规则，固定 `"CHINESE"` |
| `difficulty` | string | 难度：`easy` / `medium` / `hard` |
| `status` | string | `PLAYING` 进行中 / `FINISHED` 已结束 |
| `result` | string / null | 结果：`B+3.5`、`W+88.5`（数子）、`W+R`（认输）、`0`（和棋）；进行中为 `null` |
| `winner` | string / null | `BLACK` / `WHITE` / `DRAW`；进行中为 `null` |
| `humanColor` | string | 人类执子：`BLACK` / `WHITE` |
| `blackPlayer` / `whitePlayer` | string | 执子方身份：`HUMAN` / `AI` |
| `currentTurn` | string / null | 轮到谁行棋：`BLACK` / `WHITE`；终局后为 `null` |
| `gameOver` | boolean | 是否已终局 |
| `moveCount` | int | 已下总手数（含停一手） |
| `blackCaptures` / `whiteCaptures` | int | 黑方 / 白方提掉的对方棋子数 |
| `consecutivePasses` | int | 当前连续停一手次数（0～2） |
| `board` | array | 行优先一维数组，长度 `boardSize²`，下标 `y * boardSize + x`；元素为 `"B"` / `"W"` / `null` |
| `moves` | array | 全部落子 `MoveDto[]`，按手数升序 |
| `scoreDetail` | object / null | 终局数子明细 `ScoreDetail`；未终局或认输终局时为 `null` |
| `analysis` | object / null | 最近一次 KataGo 评估 `AnalysisDto`；尚无评估时为 `null` |
| `createdAt` / `updatedAt` | string | 创建 / 最后更新时间 |

### 4.2 MoveDto（一步棋）

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `number` | int | 手数，从 1 开始 |
| `color` | string | `BLACK` / `WHITE` |
| `x` / `y` | int / null | 内部坐标；停一手时为 `null` |
| `pass` | boolean | 是否停一手 |
| `gtp` | string | GTP 坐标（如 `"D6"`）；停一手时为 `"pass"` |
| `captured` | int | 本手提掉的对方棋子数 |

### 4.3 AnalysisDto（KataGo 评估）

**`blackWinrate` 与 `blackScoreLead` 以及候选点的 `winrate` / `scoreLead` 一律是黑方视角**（与当前轮到谁无关）。

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `moveNumber` | int | 被评估的局面已下到第几手（0 = 空盘） |
| `visits` | int | 本次搜索的访问次数 |
| `blackWinrate` | double | 黑方胜率，0～1（如 `0.0801` 表示 8.01%） |
| `blackScoreLead` | double | 黑方目差（正数 = 黑方领先，负数 = 白方领先），单位「目」 |
| `bestMove` | string / null | 推荐点 GTP 坐标，停一手为 `"pass"`，无可用推荐时为 `null` |
| `bestX` / `bestY` | int / null | 推荐点的内部坐标（停一手或无推荐时为 `null`） |
| `pass` | boolean | 推荐是否停一手 |
| `candidates` | array | 候选点 `CandidateDto[]`，最多 5 个（`maxCandidates`），按 KataGo 返回顺序 |
| `explanation` | string | 中文解说（胜率、目差领先方、推荐点、难度） |
| `source` | string | `AI_MOVE`：AI 落子时附带的分析；`ANALYSIS`：主动调用分析接口得到 |

### 4.4 CandidateDto（候选点）

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `move` | string | GTP 坐标，停一手为 `"pass"` |
| `x` / `y` | int / null | 内部坐标（停一手为 `null`） |
| `pass` | boolean | 是否停一手 |
| `visits` | int | 该候选的访问次数 |
| `winrate` | double | 黑方胜率（0～1） |
| `scoreLead` | double | 黑方目差（目） |
| `prior` | double | 神经网络先验概率（0～1） |
| `pv` | string[] | 推荐变化图（GTP 坐标序列） |

### 4.5 ScoreDetail（终局数子明细）

仅数子终局（双方连续停一手）时有值；认输终局为 `null`。

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `blackStones` / `whiteStones` | int | 黑 / 白活子数 |
| `blackTerritory` / `whiteTerritory` | int | 黑 / 白空点数 |
| `neutralPoints` | int | 单官/中立点 |
| `komi` | double | 贴目 7.5 |
| `blackTotal` / `whiteTotal` | double | 黑 / 白总分（子 + 空；白方另加贴目） |
| `winner` | string | `BLACK` / `WHITE` / `DRAW` |
| `margin` | double | 分差（胜方领先目数） |
| `deadBlackCount` / `deadWhiteCount` | int | 被判为死子的黑 / 白子数 |
| `ownershipUsed` | boolean | 死子是否用了 KataGo ownership 判定（引擎不可用时为 `false`，不死子） |
| `deadBlack` / `deadWhite` | string[] | 死子坐标（GTP），如 `["C7"]` |

### 4.6 GameSummary（对局摘要）

列表接口 `GET /api/games` 的元素。

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | long | 对局 id |
| `boardSize` / `difficulty` / `status` | — | 同 `GameStateResponse` |
| `blackPlayer` / `whitePlayer` | string | `HUMAN` / `AI` |
| `humanColor` | string | `BLACK` / `WHITE` |
| `result` / `winner` | string / null | 同 `GameStateResponse`（进行中均为 `null`） |
| `moveCount` | int | 手数 |
| `createdAt` / `updatedAt` | string | 创建 / 最后更新时间 |

---

## 5. 完整调用示例（curl）

```bash
BASE=http://localhost:8080/api

# 1) 注册（或登录）拿 token
TOKEN=$(curl -s -X POST $BASE/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"testuser","password":"Test123456"}' | python -c "import sys,json;print(json.load(sys.stdin)['data']['token'])")

# 2) 创建 9 路简单对局（人类执黑）
curl -s -X POST $BASE/games -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"boardSize":9,"difficulty":"easy","color":"black"}'

# 3) 落子 (2,2) 即 C7，AI 随即应手
curl -s -X POST $BASE/games/1/moves -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"x":2,"y":2}'

# 4) 主动分析当前局面
curl -s -X POST "$BASE/games/1/analysis" -H "Authorization: Bearer $TOKEN"

# 5) 悔棋 / 停一手 / 认输
curl -s -X POST $BASE/games/1/undo   -H "Authorization: Bearer $TOKEN"
curl -s -X POST $BASE/games/1/pass   -H "Authorization: Bearer $TOKEN"
curl -s -X POST $BASE/games/1/resign -H "Authorization: Bearer $TOKEN"

# 6) 导出 SGF
curl -s $BASE/games/1/sgf -H "Authorization: Bearer $TOKEN"

# 7) 我的对局列表 / 战绩
curl -s $BASE/games -H "Authorization: Bearer $TOKEN"
curl -s $BASE/user/stats -H "Authorization: Bearer $TOKEN"
```

> 落子、停一手、分析接口的耗时取决于 KataGo（本机轻量模型约 0.2～1 秒/次；切换棋盘路数后的第一手约 6 秒），前端超时请按需放宽（本项目为 240 秒）。
