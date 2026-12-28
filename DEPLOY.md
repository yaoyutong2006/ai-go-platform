# 部署指南：把 AI 围棋·智弈发布到服务器（电脑端 + 手机端）

部署完成后，电脑和手机浏览器访问同一个地址即可使用（如 `https://your-domain.com` 或 `http://服务器IP`），无需安装客户端。

## 架构

```
 手机浏览器 / 电脑浏览器
          │  HTTP/HTTPS  80/443
          ▼
 ┌───────────────────────── 云服务器（Ubuntu 22.04 / 24.04）─────────────────────────┐
 │  Nginx                                                                           │
 │   ├── /             → /var/www/aigo          前端静态文件（Vue build 产物 dist）   │
 │   └── /api/         → 127.0.0.1:8080        反向代理（超时 300s，适配 AI 思考）      │
 │                                                                                  │
 │  Spring Boot 后端（systemd: aigo-backend）  只监听 127.0.0.1:8080                  │
 │   └── KataGo 子进程（Linux 版）  KATAGO_WORK_DIR=/var/lib/aigo/katago             │
 │                                                                                  │
 │  MySQL 8   只监听 127.0.0.1:3306   库 ai_go_platform                              │
 └──────────────────────────────────────────────────────────────────────────────────┘
```

- 前后端**同域**：前端生产构建（`frontend/.env.production`）把 API 地址设为相对路径 `/api`，由 Nginx 转发到后端，不涉及跨域。
- 安全组 / 防火墙只对外开放 `80`、`443`（和 `22` 给 SSH）；`3306`、`8080` 不对公网开放（后端本身也只绑 `127.0.0.1`）。

## 0. 开工前准备

**服务器**（阿里云 / 腾讯云 / 华为云轻量或 ECS，境外/香港机器无需备案）：

| 项目 | 建议 |
| --- | --- |
| 系统 | Ubuntu 22.04 或 24.04 LTS，x86_64 |
| CPU / 内存 | 2 核 2G 也能跑通，但内存偏紧、需按第 12 节精简调优（适合个人试用体验）；正常起步 2 核 4GB（个人/小范围）；推荐 4 核 8GB 以上（AI 棋力档位越高越吃 CPU） |
| 磁盘 | ≥ 20GB（模型约 282MB，其余很小） |
| 带宽 | 1~3 Mbps 足够（计算都在服务器端，页面本身 gzip 后约 70KB） |
| 安全组 | 放行 TCP 80、443、22 |
| 域名 | 可选。国内服务器用域名对外提供网站需要 ICP 备案；没有域名可直接用 `http://服务器公网IP` 访问（仅 HTTPS 需要域名/证书） |

> 性能提示：本项目使用 KataGo **CPU 版（Eigen）** + b11c768 模型。本机 6 线程实测 easy 档 9 路约 1~3 秒、13 路约 4 秒、19 路开局约 8 秒；2 核 2G 服务器按第 12 节调优后 9 路 easy 约 1~2 秒、13 路约 2.5 秒起、19 路开局约 10 秒，hard 档会顶到时间上限（约 40 秒）；不调优的 2G 机器会因换页慢到十几秒。若面向较多用户或想要秒回，建议换带 NVIDIA GPU 的机型并使用 KataGo CUDA 版（见文末"可选：GPU 加速"）。

**本地**（Windows，本项目目录 `F:\java_program\ai-go-platform-phase1\ai-go-platform`）需要打包/上传以下文件：

| 本地文件 | 上传到服务器 | 说明 |
| --- | --- | --- |
| `backend\target\ai-go-platform-0.1.0.jar` | `/opt/aigo/` | 后端可执行 jar（纯 Java，Windows 打的包 Linux 直接能跑） |
| `frontend\dist\`（整个目录） | `/var/www/aigo/` | 前端静态文件 |
| `database\schema.sql` | `/opt/aigo/schema.sql` | 建表脚本 |
| `deploy\`（整个目录） | `/tmp/aigo-deploy/` | 部署模板（systemd / Nginx / 环境变量） |
| `D:\ai-go-platform\katago\model.bin.gz\model.bin` | `/opt/aigo/katago/model.bin` | 神经网络模型（282MB，Windows/Linux 通用） |

---

## 1. [本地] 打包后端与前端

```powershell
cd F:\java_program\ai-go-platform-phase1\ai-go-platform

# 后端：生成 target\ai-go-platform-0.1.0.jar（可先 mvn test 跑一遍 33 个单元测试）
cd backend
mvn -q -DskipTests package
cd ..

# 前端：按 .env.production 构建（API 走同域 /api），输出 frontend\dist
cd frontend
npm ci
npm run build
cd ..
```

## 2. [服务器] 创建运行用户和目录

SSH 登录服务器后执行：

```bash
# 安装运行依赖
sudo apt update
sudo apt install -y openjdk-17-jre-headless nginx mysql-server unzip curl

# 专用低权限运行用户（不可登录）
sudo useradd --system --no-create-home --home-dir /opt/aigo --shell /usr/sbin/nologin aigo

# 目录
sudo mkdir -p /opt/aigo/katago /var/lib/aigo /var/www/aigo /etc/aigo /var/www/certbot
```

## 3. [服务器] 安装 KataGo（Linux 版）并上传文件

### 3.1 KataGo 引擎（在服务器上直接下载，约 43MB）

```bash
cd /opt/aigo/katago
sudo curl -L -o katago.zip https://github.com/lightvector/KataGo/releases/download/v1.19.0/katago-v1.19.0-eigenavx2-linux-x64.zip
sudo unzip -o katago.zip && sudo rm katago.zip
sudo chmod +x katago
sudo ./katago --appimage-extract      # v1.19.0 的 katago 是 AppImage 自解压包：解出真实二进制到 squashfs-root/（稍后 chown 交给 aigo 用户）
sudo ls -l /opt/aigo/katago/squashfs-root/AppRun /opt/aigo/katago/squashfs-root/usr/bin/katago
```

> `eigenavx2` 需要 CPU 支持 AVX2（近十年的 x86 服务器基本都支持）。若启动报 "Illegal instruction"，换成不带 avx2 的 `katago-v1.19.0-eigen-linux-x64.zip`。如果 GitHub 下载慢，可在本地下载后 `scp` 上传。
>
> 为什么要 `--appimage-extract`：直接运行顶层的 `katago` 时，它会通过 FUSE（squashfuse）挂载自身，而 systemd 服务沙箱（`NoNewPrivileges=true`）不允许该挂载，日志会报 `fusermount3: mount failed: Operation not permitted`。解包后把 `KATAGO_EXECUTABLE` 指向 `squashfs-root/AppRun`，就不再依赖 FUSE。

### 3.2 从本地（Windows PowerShell）上传 jar、前端、模型、部署模板

```powershell
cd F:\java_program\ai-go-platform-phase1\ai-go-platform
scp backend\target\ai-go-platform-0.1.0.jar   root@服务器IP:/opt/aigo/
scp database\schema.sql                       root@服务器IP:/opt/aigo/
scp "D:\ai-go-platform\katago\model.bin.gz\model.bin" root@服务器IP:/opt/aigo/katago/model.bin
scp -r frontend\dist                          root@服务器IP:/tmp/aigo-dist
scp -r deploy                                 root@服务器IP:/tmp/aigo-deploy
```

> Windows 10/11 自带 OpenSSH 的 `scp`；如果登录用的是普通用户而非 root，上传到 `/tmp` 后按下面命令用 `sudo` 移动。路径含空格/中文时记得加引号。

### 3.3 [服务器] 归位并设置权限

```bash
# 前端静态文件
sudo cp -r /tmp/aigo-dist/* /var/www/aigo/ && sudo rm -rf /tmp/aigo-dist
sudo chmod -R a+rX /var/www/aigo

# 后端与部署模板
sudo cp /tmp/aigo-deploy/aigo.env.example /etc/aigo/aigo.env
sudo cp /tmp/aigo-deploy/systemd/aigo-backend.service /etc/systemd/system/
sudo cp /tmp/aigo-deploy/nginx/aigo.conf /etc/nginx/sites-available/aigo.conf
sudo cp /tmp/aigo-deploy/nginx/aigo-https.conf /etc/nginx/sites-available/aigo-https.conf
sudo rm -rf /tmp/aigo-deploy

# 属主：后端、KataGo、模型归运行用户 aigo
sudo chown -R aigo:aigo /opt/aigo /var/lib/aigo
sudo chmod 644 /opt/aigo/katago/model.bin
sudo chmod 600 /etc/aigo/aigo.env          # root 所有，含密码/密钥

# 可选：单独验证 Linux 版 KataGo 能加载模型（首次加载需 5~30 秒，看到 "= KataGo ..." 即成功）
cd /tmp && printf 'name\nquit\n' | /opt/aigo/katago/squashfs-root/AppRun gtp -model /opt/aigo/katago/model.bin -config /opt/aigo/katago/default_gtp.cfg
```

## 4. [服务器] 初始化数据库

```bash
# 建库建表（schema.sql 已含 CREATE DATABASE / USE / 全部表，可重复执行）
sudo mysql < /opt/aigo/schema.sql

# 建专用数据库账号（只授权 ai_go_platform 库；把密码换成强密码）
sudo mysql -e "CREATE USER IF NOT EXISTS 'aigo'@'localhost' IDENTIFIED BY '换成你的数据库强密码'; GRANT ALL PRIVILEGES ON ai_go_platform.* TO 'aigo'@'localhost'; FLUSH PRIVILEGES;"

# 验证
mysql -u aigo -p ai_go_platform -e "SHOW TABLES;"
```

（Ubuntu 的 MySQL 默认只监听 `127.0.0.1`，无需改动。若之前已有旧版表结构，后端启动时 `ddl-auto: update` 会自动补齐新增列。）

## 5. [服务器] 配置环境变量并启动后端（systemd）

```bash
# 生成随机 JWT 密钥，复制输出的那一行
openssl rand -base64 48

sudo nano /etc/aigo/aigo.env
```

`/etc/aigo/aigo.env` 中至少修改这几项（其余保持默认即可）：

```ini
DB_PASSWORD=你的数据库强密码
JWT_SECRET=上一步生成的随机串
CORS_ALLOWED_ORIGINS=https://your-domain.com,http://your-domain.com
KATAGO_THREADS=4                 # ≈ CPU 核数，或留 1~2 核给 MySQL/JVM
SERVER_ADDRESS=127.0.0.1         # 只监听本机，由 Nginx 对外
KATAGO_EXECUTABLE=/opt/aigo/katago/squashfs-root/AppRun   # 解包后的入口（见 3.1），不要填顶层的 katago
KATAGO_MODEL=/opt/aigo/katago/model.bin
KATAGO_WORK_DIR=/var/lib/aigo/katago
JAVA_OPTS=-Xms128m -Xmx512m -XX:+UseG1GC   # 2 核 2G 机器改为 -Xmx384m，并见第 12 节
KATAGO_NN_CACHE_POW2=18                    # 2 核 2G 机器改为 14
```

启动并设为开机自启：

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now aigo-backend
sudo systemctl status aigo-backend --no-pager

# 看日志：正常应依次出现 "Started AiGoPlatformApplication"、"KataGo 引擎已启动：KataGo v1.19.0"、"KataGo 预热完成"
journalctl -u aigo-backend -n 60 --no-pager

# 健康检查：katago 必须为 RUNNING
curl -s http://127.0.0.1:8080/api/health
# {"success":true,"message":"ok","data":{"service":"ai-go-platform","status":"UP","katago":"RUNNING"}}
```

对照 `/etc/nginx/sites-available/aigo.conf` 设置域名（或公网 IP）：

```bash
sudo nano /etc/nginx/sites-available/aigo.conf     # 修改 server_name your-domain.com;
sudo ln -sf /etc/nginx/sites-available/aigo.conf /etc/nginx/sites-enabled/aigo.conf
sudo rm -f /etc/nginx/sites-enabled/default
sudo nginx -t && sudo systemctl reload nginx

# 本机验证 Nginx 链路
curl -I http://127.0.0.1/                 # HTTP/1.1 200 OK（前端 index.html）
curl -s http://127.0.0.1/api/health       # katago: RUNNING（经 /api 反代到后端）
```

确认云服务器**安全组 / 防火墙已放行 80、443**（如启用了 ufw：`sudo ufw allow OpenSSH && sudo ufw allow 'Nginx Full'`）。

此时用电脑或手机浏览器打开 `http://服务器公网IP/`（或你的域名）即可：注册 → 首页显示"服务已连接 · KataGo 已就绪"→ 选择难度/路数/执子 → 开始对弈。

## 6. 启用 HTTPS（有域名后强烈建议）

任选一种方式取得证书：

**方式 A：云厂商免费证书**（阿里云/腾讯云控制台 → SSL 证书 → 申请免费 DV 证书 → 下载 Nginx 版）

```bash
sudo mkdir -p /etc/nginx/ssl
sudo nano /etc/nginx/ssl/aigo.crt     # 粘贴 xxx.pem（fullchain，含中间证书）
sudo nano /etc/nginx/ssl/aigo.key     # 粘贴 xxx.key
sudo chmod 600 /etc/nginx/ssl/aigo.key
```

**方式 B：Let's Encrypt（自动续期）**

```bash
sudo apt install -y certbot
sudo certbot certonly --webroot -w /var/www/certbot -d your-domain.com --deploy-hook "systemctl reload nginx"
```

先编辑 HTTPS 版配置（两处 `server_name`、证书路径），再替换当前站点配置：

```bash
sudo nano /etc/nginx/sites-available/aigo-https.conf
sudo cp /etc/nginx/sites-available/aigo-https.conf /etc/nginx/sites-available/aigo.conf
sudo nginx -t && sudo systemctl reload nginx
```

启用后 `http://` 会 301 跳转到 `https://`；`aigo.env` 里的 `CORS_ALLOWED_ORIGINS` 填上 `https://your-domain.com` 后 `sudo systemctl restart aigo-backend`。

## 7. 手机端与电脑端访问

- 电脑（Chrome / Edge / Safari / Firefox）与手机（iOS Safari、Android Chrome、微信内置浏览器）访问**同一个地址**即可，前端为响应式布局：
  - 宽度 ≤ 980px：对弈页自动变为单列（棋盘在上、对局信息/形势判断在下）；
  - 宽度 ≤ 700px / 600px：首页卡片、难度选项、按钮自动改单列或紧凑排列。
- 手机操作说明：直接点按棋盘交叉点落子；等待 AI 时棋盘上有"AI 思考中"遮罩；可"添加到主屏幕"当 App 一样打开。
- 小屏建议选 9 路或 13 路（棋子更大、落点更准）；19 路在手机竖屏棋子偏小，横屏体验更好。
- 等待 AI 应手（尤其困难档，最长约 40 秒）时保持页面在前台；如果切后台/断网导致请求失败，对局状态保存在服务端，回首页在"最近对局"点开即可恢复。
- 登录状态保存在浏览器本地（localStorage），有效期 24 小时，到期自动跳回登录页。

## 8. 日常运维

**更新代码**

```powershell
# 本地重新打包后上传
mvn -q -DskipTests package                                  # backend 目录
npm run build                                               # frontend 目录
scp backend\target\ai-go-platform-0.1.0.jar root@服务器IP:/opt/aigo/
scp -r frontend\dist\* root@服务器IP:/var/www/aigo/
```

```bash
# 服务器：重启后端即生效；前端因 index.html 不缓存，刷新浏览器即可
sudo chown aigo:aigo /opt/aigo/ai-go-platform-0.1.0.jar
sudo systemctl restart aigo-backend
```

回滚：覆盖前保留上一版，如 `sudo cp /opt/aigo/ai-go-platform-0.1.0.jar /opt/aigo/backup/ai-go-platform-0.1.0.jar.bak-20261227`，回滚时拷回并重启。

**常用命令**

```bash
journalctl -u aigo-backend -f            # 后端 + KataGo 日志（实时）
journalctl -u aigo-backend -n 200        # 最近 200 行
sudo systemctl restart aigo-backend      # 重启后端（会重新加载 KataGo 模型，约 5~30 秒）
sudo tail -f /var/log/nginx/error.log    # Nginx 错误日志
ls /var/lib/aigo/katago/logs/            # KataGo 自身日志
```

**数据库备份**（建议加进 crontab，每天凌晨）：

```bash
sudo mkdir -p /var/backups/aigo
mysqldump -u aigo -p'数据库密码' --single-transaction ai_go_platform | gzip > /var/backups/aigo/ai_go_platform-$(date +\%F).sql.gz
```

## 9. 排错速查

| 现象 | 排查 |
| --- | --- |
| 页面打不开 / 超时 | 安全组是否放行 80/443；`systemctl status nginx`；`curl -I http://127.0.0.1/` |
| 页面能开，但注册/登录/落子报错或 502 | 后端没起来：`systemctl status aigo-backend`、`journalctl -u aigo-backend -n 80` |
| `/api/health` 中 `katago` 为 `MISCONFIGURED` | 路径或权限：`ls -l /opt/aigo/katago/squashfs-root/AppRun /opt/aigo/katago/model.bin`（必须是可执行/可读的普通文件，属主 aigo）；核对 `aigo.env` 里的 `KATAGO_EXECUTABLE`、`KATAGO_MODEL` |
| 日志出现 `fusermount3: mount failed: Operation not permitted` / `open dir error` | `KATAGO_EXECUTABLE` 还指向顶层的 AppImage 自解压包。在服务器执行 `cd /opt/aigo/katago && sudo ./katago --appimage-extract && sudo chown -R aigo:aigo /opt/aigo`，把 `KATAGO_EXECUTABLE` 改为 `/opt/aigo/katago/squashfs-root/AppRun` 后 `sudo systemctl restart aigo-backend` |
| `katago` 为 `DOWN` / 日志有 "启动 KataGo 失败" | `journalctl -u aigo-backend` 看 `KataGo:` 开头的行；CPU 不支持 AVX2 就改用 `eigen-linux-x64` 包；确认 `/var/lib/aigo` 归 aigo 所有且可写 |
| AI 很慢或频繁超时 | 核数不足：调大 `KATAGO_THREADS`（≤ 核数）；调低 `KATAGO_HARD_MAXVISITS`；换 4 核以上或 GPU 机型；多人同时下棋时请求会排队（KataGo 单进程串行） |
| 服务莫名重启/进程消失、日志无报错 | 内存不足被系统 OOM Kill：`dmesg -T \| grep -i oom`；按第 12 节降低 JVM 堆、KataGo 缓存并加 swap |
| 刷新 `/game`、`/difficulty` 显示 404 | Nginx 缺少 `try_files $uri $uri/ /index.html;`（请用本仓库的 `aigo.conf`） |
| 请求返回 504 | Nginx `proxy_read_timeout` 过小（配置中已设 300s；确认没有别的配置文件覆盖） |
| 浏览器 Network 里 POST 请求 403 `Invalid CORS request` | 访问地址不在 `CORS_ALLOWED_ORIGINS` 里，且反代没传 `X-Forwarded-Proto/Host/Port`。请使用本仓库的 `aigo.conf`（已带这些头，后端的 `forward-headers-strategy: framework` 会还原真实访问地址，同域请求不受 CORS 限制），同时把 `aigo.env` 的 `CORS_ALLOWED_ORIGINS` 改为实际访问地址后重启后端 |
| 登录后马上提示"登录已过期" | 后端重启或改了 `JWT_SECRET` 后旧 token 失效，重新登录即可 |
| 保存对局报 SQL 错（Unknown column / Table doesn't exist） | 没执行 `schema.sql` 或数据库账号没权限；`sudo mysql < /opt/aigo/schema.sql` 后重启后端 |
| `npm run build` 后接口仍请求 localhost:8080 | 确认 `frontend/.env.production` 存在（`VITE_API_BASE_URL=/api`），重新 `npm run build` 并重新上传 `dist` |

## 10. 安全清单（上线前逐项确认）

- [x] `JWT_SECRET` 已替换为 `openssl rand -base64 48` 的随机值（默认值只能本地开发用）
- [x] `DB_PASSWORD` 为强密码，数据库账号 `aigo` 只授权 `ai_go_platform` 库；MySQL 只监听 `127.0.0.1`
- [x] 后端 `SERVER_ADDRESS=127.0.0.1`，安全组只开放 80 / 443 / 22
- [x] `/etc/aigo/aigo.env` 权限 600；没有把密码提交到代码仓库
- [x] 有域名后启用 HTTPS（`aigo-https.conf`）
- [x] 已配置数据库定时备份；定期 `apt upgrade` 并重启后端

## 11. 可选：GPU 加速与更高并发

- 若云服务器带 NVIDIA GPU（T4 / L4 / A10 等）：安装显卡驱动 + 对应 CUDA/cuDNN 后，把 KataGo 换成 CUDA 包（例如 `katago-v1.19.0-cuda12.8-cudnn9.8.0-linux-x64.zip`），`aigo.env` 中 `KATAGO_EXECUTABLE` 指向新二进制即可，其余不变；19 路 hard 也可秒级返回。OpenCL 包（`katago-v1.19.0-opencl-linux-x64.zip`）适用于无 CUDA 的 GPU，需安装 OpenCL 运行时。
- 当前 KataGo 为单进程串行（带公平锁）。个人或小范围使用足够；若面向大量并发用户，需要多实例 + 负载均衡或独立 AI 服务（可后续扩展）。
- 前后端均为纯静态 + 无状态 JWT，如有需要可平滑迁移到 Docker / 容器平台。

## 12. 小内存服务器（2 核 2G）调优

2 核 2G 的入门轻量服务器（例如 20M 带宽的海外活动机）可以跑通整套 Nginx + MySQL + JVM + KataGo，但内存余量很小（所用 b11c768 模型在 Eigen 后端下仅网络权重就占数百 MB），**必须做以下精简**，否则会频繁换页甚至被系统 OOM 杀掉。适合个人自用、少量朋友体验，不适合多人同时对弈。以下为实测有效的配置（已在腾讯云 2 核 2G 轻量服务器上验证：9 路 easy 应手约 1.5 秒、形势分析约 3.4 秒；单独跑 KataGo 基准：easy 9 路 1.2 秒、分析 3.3 秒、13 路 2.4 秒、模型加载 3.4 秒）。

**1) swap 与 zram（压缩内存盘）**

Ubuntu 云镜像通常已自带 2G 的 `/swap.img`（`swapon --show` 确认，没有就自行 `fallocate -l 2G /swapfile` 建一个）。再装 zram，把溢出的匿名页压缩后留在内存里，避免磁盘换页卡顿：

```bash
sudo apt install -y zram-tools
sudo tee /etc/default/zramswap >/dev/null <<'EOF'
ALGO=zstd
PERCENT=50
PRIORITY=100
EOF
sudo systemctl restart zramswap
swapon --show        # 应看到 /dev/zram0（优先级 100）和 /swap.img
echo 'vm.swappiness = 10' | sudo tee /etc/sysctl.d/99-aigo-lowmem.conf
sudo sysctl -w vm.swappiness=10      # 优先回收缓存，而不是把 Java/MySQL 换到磁盘
sudo swapoff /swap.img && sudo swapon /swap.img
```

**2) 关掉用不到的服务**（可省约 60~80MB 内存和偶发 CPU 占用）

```bash
for s in fwupd packagekit ModemManager fwupd-refresh.timer; do sudo systemctl disable --now $s; done
```

**3) 压低 MySQL 内存**（MySQL 8 默认配置要占 400MB 以上）

```bash
sudo tee /etc/mysql/mysql.conf.d/zz-aigo-lowmem.cnf >/dev/null <<'EOF'
[mysqld]
innodb_buffer_pool_size = 64M
performance_schema = OFF
max_connections = 50
EOF
sudo systemctl restart mysql
```

**4) 修改 `/etc/aigo/aigo.env` 中这几项**（其余保持默认）

```ini
JAVA_OPTS=-Xms128m -Xmx384m -XX:+UseG1GC
KATAGO_THREADS=2
KATAGO_NN_CACHE_POW2=11
KATAGO_MEDIUM_MAXVISITS=16
KATAGO_HARD_MAXVISITS=32
```

```bash
sudo systemctl restart aigo-backend
```

> `KATAGO_NN_CACHE_POW2` 对内存影响很大（9 路实测）：缓存 14 时 KataGo 预热后约 600MB、搜索后接近 880MB，会把 Java/MySQL 挤到磁盘 swap，应手一度慢到 19 秒；缓存 11 时预热后约 280MB、搜索后约 600MB，配合上面的 zram + `vm.swappiness=10` 即可稳定在 1~2 秒应手。

**5) 预期表现与检查**

- 内存大致占用（实测）：KataGo ≈ 600MB（峰值），JVM ≈ 320MB，MySQL ≈ 130MB（冷页部分在 zram），系统 + Nginx ≈ 250MB；`free -m` 的 available 约 500MB。
- 2 核 CPU 下：9 路 easy 档应手约 1~2 秒、形势分析约 3.4 秒；13 / 19 路会明显变慢（13 路 easy 约 2.5 秒起，19 路开局可能 10 秒上下）；hard 档会顶到时间上限才落子。建议先用 easy / medium，且同一时间只开一局。
- 查看各进程内存：`ps -eo rss,comm --sort=-rss | head -n 8`（RSS 单位 KB）。
- 如果进程仍被 OOM 杀掉（`dmesg -T | grep -i -E 'oom|killed process'`）：把 `JAVA_OPTS` 的 `-Xmx` 降到 `320m`、`KATAGO_NN_CACHE_POW2` 降到 `10`，再重启；仍不够可把 `KATAGO_THREADS` 降到 `1`，或换更小的模型。
- 以后在线升级到 2 核 4G / 4 核 8G：把 `JAVA_OPTS` 改为 `-Xms128m -Xmx768m -XX:+UseG1GC`、`KATAGO_THREADS` 改为 4、`KATAGO_NN_CACHE_POW2` 改回 `16~18`（swap / zram 可保留，无副作用）。
