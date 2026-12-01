# kuaikan 技术事实

> 只记录**可验证的事实**（已实测的版本号、容量目标、域名、端口、部署位置）。设计取舍与不变量见 `docs/design/architecture.md`，术语见 `CONTEXT.md`，不可回退的决策见 `docs/adr/`。

## 定位

以社群为单位组织内容的讨论社区。架构评审已完成，尚未开始编码。

## 容量基线

用于所有技术选型的判据。**万级用户指注册量，不是并发量。**

| 指标 | 目标值 |
|---|---|
| 注册用户 | 10,000 |
| 日活 | 500 ~ 1,000 |
| 峰值并发连接 | ≤ 50 |
| 峰值 QPS（含静态资源，前端走 Nginx） | ≤ 300 |
| 帖子里程碑 | 5 万 |
| 评论里程碑 | 50 万 |
| 单条帖子的点赞上限（设计假设） | 5,000 |
| 点赞/收藏总量里程碑 | 200 万 |
| 站内消息里程碑 | 100 万 |
| 单条读接口 P95 | < 200ms |
| 互动消息端到端延迟 | < 5s |
| 计数允许滞后上限 | 5s |

结论：MySQL 单实例 + 一主一从足够；Redis 单实例足够；RocketMQ 单 Master 足够；Elasticsearch 单节点足够。分库分表、多可用区明确不做。

## 模块结构

```
services/
├── kuaikan-common        零 Spring 依赖：Result / ErrorCode / ErrorHttpStatus / AuthErrorCode /
│                          UserContext / Headers / Services / Topics（网关也能用）
├── kuaikan-common-web    依赖 Spring Web：Jackson Long→String 等 servlet 侧基础设施
│                          （网关**不依赖**它，避免 WebFlux 进程被 servlet 栈污染）
├── gateway + 8 个服务
```

## 进程与存储

1 网关 + 8 服务 = 9 个进程，共用一个 MySQL 实例，各自独立 schema（见 ADR 0006）。

| 进程 | 拥有的 schema / 投影 |
|---|---|
| `gateway` | 无 |
| `user-service` | `user` |
| `community-service` | `community` |
| `content-service` | `content` |
| `interaction-service` | `interaction` |
| `notification-service` | `notification` |
| `search-service` | ES 索引（投影，无写入事实） |
| `rank-service` | Redis ZSet（投影，无写入事实） |
| `ai-service` | `ai`（`kuaikan_ai`） |

各进程的职责与不变量见 `docs/design/architecture.md`。

### 服务边界按聚合归属划，不按产品概念划

一个很容易卡住的地方，写在这里免得每个新人都问一遍：

**「互动」是产品概念，不是服务边界。** 评论看起来和点赞是同一类功能，但它们分属两个服务：

| 产品概念 | 在哪个服务 | 本质 |
|---|---|---|
| 评论 / 回复 | `content-service` | 它**是内容**：正文、两级层级、进 `post.comment_count` |
| 点赞 / 收藏 | `interaction-service` | 它是**关系**：一行「A 赞了 B」，没有正文 |

⚠️ `interaction-service` 这个名字**有误导性**。它不拥有所有互动，只拥有「不含正文的二元关系」。带正文的互动（评论、回复）在 content。

边界是不变量逼出来的：评论若进 interaction，`comment_count` 就无法与评论插入同事务（ADR 0010 要强一致，ADR 0004 已删 Seata），帖子详情页要多两次跨服务同步调用（违反不变量 2），且跨 schema 无法 JOIN（ADR 0006）。而点赞三条都不需要——`like_count` 允许最终一致。

通记规则：**谁拥有这个聚合，谁发这个事实的事件。** 所以事件生产方天然是分散的：

| 事实 | 生产方 | topic |
|---|---|---|
| 有人评论/回复 | content | `kuaikan_comment_created` |
| 有人点赞/收藏 | interaction | `kuaikan_interaction_changed` |
| 有人被封禁 | user | `kuaikan_user_banned` |

## 运行环境

| 项 | 值 |
|---|---|
| 服务器 | `206.237.30.147`，Ubuntu 24.04.1 LTS，x86_64，8 vCPU / 15 GiB / 79 GB |
| 登录 | `root`，密钥 `~/.ssh/pi_cloud`，端口 22 |
| 域名 | `www.katzenyasax.top`（主站），`katzenyasax.top` 301 → www；DNS 均已指向本机 |
| TLS | Let's Encrypt，有效期至 2027-02-06，`certbot.timer` 自动续期，续期后自动 reload nginx |
| 边缘代理 | **宿主机 nginx 1.24**（ADR 0007 显式例外），配置源自 `deploy/nginx/` |
| 公网端口 | 仅 22 / 80 / 443（UFW + 云安全组） |
| 上游 | 网关容器只绑 `127.0.0.1:8080`，nginx `/api/` 反代至此 |
| 静态站点 | 全部由 React 应用渲染：`/` 首页入口、`/register` 注册、`/test` 诊断台。发布只走 `deploy/bin/deploy-web.sh` |
| 前端产物目录 | `/opt/kuaikan/frontend/dist`（唯一目录，含 SPA 全部路由） |
| 部署根目录 | `/opt/kuaikan/{deploy,data,logs,backup}` |
| 部署形态 | **全组件容器化**（9 个 Java 服务 + 全部中间件），nginx 除外 |
| 环境数量 | **1 套**（无本地环境、无预发环境） |
| 镜像构建位置 | 服务器（x86_64）或 CI；**禁止在 arm64 开发机构建后推送** |
| 回滚手段 | 保留上一版镜像 tag |
| 磁盘 | 80 GB，预算占用 ≈ 42 GB |
| 交换分区 | 4.4 GB（`/swap.img` 1.4G + `/swapfile` 3G） |
| 时区 | Asia/Shanghai，NTP 已同步 |

## 本机开发环境（实测）

**本机只做编辑与 git，不承担后端构建。** 后端编译与镜像构建全部在服务器容器内完成。

| 工具 | 状态 | 用途 |
|---|---|---|
| macOS | 27.0，arm64 | — |
| Node | **22.23.4**（`~/.local/node/current`，PATH 优先） | 前端本地开发、HMR、构建 |
| npm | 10.9.9 | 包管理，**不使用 pnpm / yarn** |
| Homebrew | 5.1.11 | |
| Homebrew 的 node | 25.8.0（未删除，`brew link node` 可切回） | 仅作备用 |
| git / ssh / rsync | 有 | 代码同步与运维 |
| **Java** | ❌ 无（仅系统自带 17，非 21） | 不用于本项目 |
| **Maven / Gradle** | ❌ 无 | 编译在服务器容器内 |
| **Docker** | ❌ 无 | 镜像构建在服务器 |

### Node 版本的由来

本机原为 Homebrew 的 Node 25.8.0（奇数版、非 LTS）。因 **Homebrew 5.1.11 不认识 macOS 27.0**，`brew install node@22` 会报 `Error: unknown or unsupported macOS version: :dunno`（依赖已装齐，失败发生在 bottle 选择阶段）。故改用 **nodejs.org 官方 tarball**（SHA256 已校验）安装到 `~/.local/node/node-v22.23.4-darwin-arm64`，由 `~/.zshrc` 中的 PATH 前置生效。

### 前端工具链（S1 实测）

| 包 | 版本 |
|---|---|
| react / react-dom | 19.3.1 |
| vite | **8.3.7** |
| @vitejs/plugin-react | 6.3.0 |
| typescript | **6.0.3** |
| eslint / @eslint/js | 10.14.0 / 10.0.1 |
| typescript-eslint | 8.72.2 |
| eslint-plugin-react-hooks | 7.1.1 |
| @types/node | 26.6.6 |
| react-router | **8.5.1** |
| @tanstack/react-query | 5.107.1 |
| tailwindcss / @tailwindcss/vite | 4.3.5 |
| clsx / tailwind-merge | 2.1.1 / 3.7.0 |
| openapi-typescript | 7.13.0（peer 声明 TS ^5，用 `legacy-peer-deps` 安装，实测兼容 TS 6） |
| tsx | 4.23.15 |
| Node 运行时 | 22.23.4（`~/.local/node/current`） |
| **zustand** | 未安装，P1 有会话 store 时再引入 |

前端产物（S5 后）：`index.js` 389.85 KB（gzip 122.36 KB）、`index.css` 13.23 KB（gzip 3.55 KB）。

`web/.node-version` 固定 22.23.4；`package.json` 的 `engines.node` 为 `>=20.19 <23`。
**开发机上共存 3 个 Node**：`/usr/local/bin/node`(22.22.1)、`/opt/homebrew/bin/node`(25.8.0)、`~/.local/node/current`(22.23.4)。
所有 npm 命令必须显式 `export PATH="$HOME/.local/node/current/bin:$PATH"`，`web/.node-version` 只约束工具不约束执行。

### 前后端两条回路

| | 回路 | 耗时 |
|---|---|---|
| **后端** | 本地编辑 → commit + push → 服务器 `git pull` → `docker compose up -d --build <service>` | 单服务 30~90 秒 |
| **前端** | 本地 `npm run dev`（Vite HMR，`server.proxy` 把 `/api` 指向 `https://www.katzenyasax.top`） | 秒级 |
| 前端发布 | 本地 `npm run build` → 产物同步到服务器 `/opt/kuaikan/frontend/dist` | — |

## 已装软件（服务器实测）

| 组件 | 版本 |
|---|---|
| Docker Engine | 29.9.3 |
| Docker Compose | v5.7.0 |
| buildx | v0.38.1 |
| nginx | 1.24.0（Ubuntu） |
| certbot | 2.9.0 |

## 已运行的中间件（core profile）

| 组件 | 镜像 | 容器状态 | 内存 |
|---|---|---|---|
| MySQL | `mysql:8.4.13` | healthy | 451 MB |
| Redis | `redis:7.4.12-alpine` | healthy | 3 MB |
| Nacos | `nacos/nacos-server:v3.0.3` | healthy | 680 MB |
| RocketMQ NameServer | `apache/rocketmq:5.3.4` | healthy | 226 MB |
| RocketMQ Broker | `apache/rocketmq:5.3.4` | healthy | 730 MB |

合计常驻约 **2.1 GB**，磁盘占用 15 GB / 79 GB（20%）。

关键配置（已实测生效）：

| 项 | 值 |
|---|---|
| MySQL 字符集 / 时区 | `utf8mb4` / `+08:00` |
| MySQL binlog 保留 | 7 天 |
| MySQL buffer pool / 最大连接 | 512 MB / 300 |
| MySQL schema | `kuaikan_user` `kuaikan_community` `kuaikan_content` `kuaikan_interaction` `kuaikan_notification` |
| MySQL 账号 | 每 schema 一个受限账号，**跨库访问实测被拒绝**（ADR 0006 生效） |
| Redis 持久化 / 淘汰策略 | AOF `everysec` + RDB / `noeviction`（禁止淘汰） |
| Redis 认证 | `requirepass`，未认证连接实测被拒 |
| Nacos 模式 | `standalone`，服务端认证关闭（内网） |
| RocketMQ 集群 | `KuaikanCluster` / `broker-a`，单 Master 异步刷盘，brokerIP1 `172.30.10.14` |
| RocketMQ commitlog 单文件 | 128 MB（非默认 1 GB） |
| 网络 | `kuaikan` bridge，`172.30.10.0/24`，中间件 IP 钉死 |
| 端口发布 | **core 全部端口未发布到宿主** |

## 已运行的业务服务（app profile）

| 服务 | 镜像 | 端口（容器内） | 常驻内存 |
|---|---|---|---|
| gateway | `kuaikan/gateway:dev` | 8080（**唯一映射宿主 `127.0.0.1:8080`**） | 376 MB |
| user-service | `kuaikan/user-service:dev` | 8081 | 274 MB |
| community-service | `kuaikan/community-service:dev` | 8082 | 370 MB |
| content-service | `kuaikan/content-service:dev` | 8083 | 295 MB |
| interaction-service | `kuaikan/interaction-service:dev` | 8084 | 307 MB |
| notification-service | `kuaikan/notification-service:dev` | 8085 | 305 MB |
| search-service | `kuaikan/search-service:dev` | 8086 | 314 MB |
| rank-service | `kuaikan/rank-service:dev` | 8087 | 315 MB |

全栈（core 5 + app 8 = 13 个容器）常驻内存约 **5.5 GB**，磁盘 19 GB / 79 GB（25%）。
构建：`docker compose build` 单服务约 30~45 秒（Maven 依赖命中 BuildKit 缓存），8 个服务全量构建 + 启动约 **1 分 50 秒**。

### P0 冒烟链路（第 4 步）

| 链路 | 端点 | 实测结果 |
|---|---|---|
| RocketMQ 发送 | `POST /api/user/ping/mq` | `SEND_OK`，返回 traceId / msgId / queue |
| RocketMQ 消费 | `GET /api/user/ping/mq/{traceId}` | 经 Feign 回查 community-service 内存台账，`received=true` |
| Sentinel 限流 | `GET /api/user/ping/sentinel` | 阈值 QPS=2，超出返回 **HTTP 429 + `{"code":42900,"message":"请求过于频繁"}`** |

| 指标 | 实测值 |
|---|---|
| MQ 首条消息端到端（消费组刚启动，含 rebalance） | 约 8 秒 |
| MQ 稳态端到端 | **372~386 ms** |
| Sentinel 规则 | 代码内 `FlowRuleManager.loadRules`，resource `p0Sentinel`，QPS 2 |
| RocketMQ topic | `kuaikan_p0_smoke`（**下划线，RocketMQ 不允许点号**） |
| 消费台账 | community-service 内存 `ConcurrentHashMap`，上限 1 万条，**重启即清空，不是去重表** |

### Long 序列化（P1.1 落地）

**所有 `Long` 全局序列化为字符串**（`kuaikan-common-web` 的 `JacksonConfig`，AutoConfiguration 注册）。

原因：JS 的 `Number` 只有 53 位精度，雪花 ID 是 19 位。实测 `2120067985624219650`
在 JS 里会变成 `2120067985624219648`——表现为"注册成功但查不到自己的账号"，日志里完全看不出来。

配套要求：**DTO 里的 ID 字段必须加 `@Schema(type = "string")`**，否则 OpenAPI 契约仍写 `int64`，
生成的 TS 类型是 `number`，与实际 JSON 不符。

代价：以后所有 `Long` 字段（包括计数）到前端都是字符串。需要时再单独处理。

### 认证（P1.2）

| 项 | 值 |
|---|---|
| 算法 | RS256，`kid` 用密钥指纹 |
| access | 2 小时，JWT（`typ=access`，含 `sub`/`jti`/`roles`） |
| refresh | 30 天，JWT（`typ=refresh`，含 `jti`/`fid` 家族），**库里只存 jti** |
| 私钥 | `/opt/kuaikan/data/auth-keys/jwt-private.pem`（挂载进容器 `/app/keys`，属主 10001，权限 600） |
| 公钥分发 | `GET /internal/jwks`（仅容器网络，公网 **404**） |
| refresh cookie | `kuaikan_refresh`：HttpOnly + Secure + SameSite=Lax + `Path=/api/user/auth` + 30 天 |
| access 白名单 | Redis `auth:session:{accessJti}` → userId（网关 P1.3 查它） |
| access 反向索引 | Redis **ZSet** `auth:user:{userId}:access`（member=jti，score=过期时间戳；踢下线时批量找） |
| 重放宽限期 | 30 秒（多标签页并发刷新不误判） |

**access 与 refresh 的存储分工**：access 白名单进 Redis（每请求热路径 + 立刻失效），
refresh 家族进 MySQL（可分页、可审计、低频）。这样不存在双写一致性问题。

### 测试账号（⚠️ 上线前必须删除）

**两个账号，分工不同，不要混用。**

| 用途 | 邮箱 | 密码 | 谁在用 |
|---|---|---|---|
| **脚本与自动化测试** | `agent@kuaikan.test` | `AgentFixture-9f3Kx2Qw` | `verify.sh` 的网关注入断言、日常 curl / Playwright 验证 |
| **人工 e2e** | `developer@kuaikan.test` | `katzenyasaxDeveloper` | 只有人手动点页面时用 |

为什么要分开：自动化脚本会反复登录、反复建社群、会话列表里塞满记录、
`last_login_at` 一直在变。**用一个账号兼顾两件事，人再去看"我的登录设备"时就分不清
哪些是自己真在用的设备。** 而且脚本一旦出错，污染的是人正在用的账号。

`verify-p1.sh` / `verify-p2.sh` 另有一套更彻底的做法：每次运行建临时账号
（`e2e+<时间戳>@kuaikan.test`），结束即删，完全不碰上面两个。

#### 两个账号的共同点

| 项 | 值 |
|---|---|
| 登录标识 | 邮箱（本项目**用邮箱登录，没有用户名字段**） |
| 角色 | `USER`（无任何管理权限） |
| 状态 | `NORMAL` |
| 域名 | `@kuaikan.test` 是不存在的域，收不到验证码，也不需要 |

创建方式与正常的偏离：**密码是用 SQL 直接写入的**，`password_hash` 是目标密码的
BCrypt 哈希（cost 10，与 `BCryptPasswordEncoder(10)` 一致，不引入第二套实现）。
`agent` 的哈希前缀是 `$2y$`（来自 `htpasswd -bnBC`），`developer` 的是 `$2a$`——
Spring 的 `BCryptPasswordEncoder` 两者都接受，已实测登录通过。

**改密码时必须顺带做两件事**（P7 的"修改密码"功能要照做）：
吊销该用户全部 refresh token（DB）+ 清空全部 access 白名单键（Redis）。
否则改密码只影响下一次登录，**已登录的设备仍然有效**——用户会以为"改了密码就安全了"。

**上线前动作**：删除这两个账号，或在发布清单里改成"仅在需要时临时创建、用完删除"。

### 网关鉴权（P1.3）

**网关是唯一验签点**，下游服务只从 header 读身份、不解析 JWT。

| 环节 | 实现 |
|---|---|
| 验签 | RS256，公钥按 `kid` 缓存；未知 kid 时刷新 JWKS；拉不到 → 不放行 |
| 公钥来源 | `http://user-service:8081/internal/jwks`（容器网络内直连服务名） |
| 白名单 | **必须用 `@ConfigurationProperties` 绑定**，`@Value` 绑不了 YAML 列表 |
| 作用域校验 | `exp` / `iss=kuaikan` / `typ=access`（防止拿 30 天的 refresh 当 access） |
| 白名单校验 | 响应式 Redis 查 `auth:session:{jti}`，**不做本地缓存** |
| 身份注入 | **先 remove 再 set** `X-User-Id` / `X-User-Roles` |
| 放行分支 | 同样剥离身份头，否则匿名请求带 `X-User-Id` 会被下游当成已登录 |
| 依赖不可用 | **fail-closed 503**（不是 200） |

放行名单（`kuaikan.auth.whitelist` + `public-patterns`）：

```
/api/user/auth/login
/api/user/auth/register
/api/user/auth/register/code
/api/user/auth/refresh
^/api/[^/]+/ping(/.*)?$        ← P0/P0.5 探针端点，P1 的已知债务
```

服务侧：`kuaikan-common-web` 的 `UserContextFilter` 从 header 构造 `UserContext`，
`finally` 里 `clear()`（ThreadLocal 不清理会在并发下把上一个请求的身份带给下一个）。
**只读 header，不验签、不校验签名**——网关是唯一信任源。

探针：`GET /api/community/whoami` 回报服务从 header 读到的身份。
**刻意不在 `/ping/**` 下**——那个前缀是放行的，放行分支会剥离身份头，放在那里永远匿名。
`verify.sh` 的 5b 段用它做断言：无 token → 401；带 token → 返回本人 id。

### 运维端点（P1.4）

只能从服务器上 `docker exec` 调用——网关不路由 `/internal/**`，公网访问会得到 404。

| 端点 | 作用 | 关键点 |
|---|---|---|
| `POST /internal/admin/kick` | 踢下线（不改账号状态，可重新登录） | 删 Redis access 白名单 + 吊销全部 refresh |
| `POST /internal/admin/ban` | 封禁（登录也会被拒） | 先改状态再撤销凭证，反过来的话中间有窗口能重登 |
| `POST /internal/admin/unban` | 解封 | 只改状态，保留 `banned_at`/`banned_reason` 作审计 |

```bash
docker exec kuaikan-user-service-1 \
  curl -s -X POST http://127.0.0.1:8081/internal/admin/ban \
  -H 'Content-Type: application/json' -d '{"userId":"<id>","reason":"..."}'
```

实测：ban 后该用户全部设备立刻 401、refresh 也 401、登录 403/40205，
但游客可读接口（`/ping`、首页）仍 200；kick 只影响目标用户，其他用户不受影响。

**refresh 里账号状态检查必须在"token 是否已吊销"之前**：封禁会吊销全部 refresh 行，
先判吊销就会先命中 REVOKED 返回 401，用户永远看不到"账号已被封禁"。

### 前端会话结束提示

`session.logoutReason` 三态：`manual` / `expired` / `banned`。

- `banned`：无条件设置（封禁是账号级事实，整页刷新后也要提示，否则用户只会反复重试登录）
- `expired`：只在"本来已登录、被动掉线"时设置（首次访问的 401 是正常的"没登录"）
- `manual`：主动登出，不提示

### 网关鉴权过滤器的一个真 bug（P2.3 修复）

`JwtAuthGlobalFilter` 原来把 `chain.filter(...)` 也套在最外层的 `onErrorResume` 里，
于是**任何下游异常**都被记成"鉴权依赖不可用"并替换成自己的 503。

现场是 L4 停掉 community-service 之后，网关日志报：

```
鉴权依赖不可用，拒绝请求 path=/api/community/communities
  err=NotFoundException: Unable to find instance for community-service
```

而 `/communities` 是公开路径、根本不需要鉴权。这条日志让排查方向直接跑偏到
鉴权上，同时下游的真实响应被吞掉。

改法：身份解析拆成 `authenticate()`，返回 `Optional<JWTClaimsSet>`，
`Optional.empty()` 表示"已拒绝并写完响应"；`chain.filter` 移到它的 `flatMap` 里，
下游错误不再进入鉴权那层的 `onErrorResume`。那个 `onErrorResume` 现在只覆盖
**取公钥**和**查 Redis 白名单**——两件真正需要 fail-closed 的事。

复测：无 token 401 / 有 token 200 / 篡改签名 401 / 登出后旧 token 401，
且下游 503 原样透出、误报次数 0。

### 消息跳转（P4.3 补做）

消息行整体可点，跳 `/c/{社群名}/p/{帖子id}?comment={评论id}`；
帖子页读到 `?comment=` 后滚到那条评论，高亮 2 秒淡出，并把参数摘掉。

`t_message` 因此加了三个字段（V2）：`community_name` / `post_id` / `comment_id`。

**为什么在写入时固化**：读一页消息要拼 20 个 URL，现查就是 20 次跨服务调用，
违反不变量 2。而消息本来就是快照。

`community_name` 要经 community-service（帖子路由用名字不用 id）。
**名字创建后不可改（它就是 URL），所以可以永久缓存**，加 1000 条上限防无限增长。
新增内部端点 `GET /internal/communities/{id}`，唯一用途就是让消息能跳转。

`TargetView` 也加了 `postId` / `communityId`——都是表中已有的列，
**不需要额外调用，所以点赞的写路径没有变慢**。
interaction 侧的副本刻意不跟着加：它用不到，反序列化会忽略未知字段。

#### 点开即已读

`POST /messages/{id}/read`，前端在 Link 的 `onClick` 里**不 await** 地发出去。

- **必须带 `user_id` 条件**：id 是雪花值，"猜不到"不是访问控制
- `read_at IS NULL` 让重复点击成为 no-op（返回 0，不是错误）
- 跳转不能等它返回——一个"顺手"的请求不该挡住导航。
  失败了只是红点多停一会儿，下次进抽屉重新拉未读数会纠正

#### 回复类消息要带 `root`，否则停在帖子页

评论区是两级平铺的，回复默认折叠在「展开 N 条回复」里。消息指向一条回复时，
前端在 DOM 里找不到那个节点，只能停在帖子页——这与"跳不到评论"是同一件事。

解法：`CommentCreated` 带 `rootCommentId` → `t_message.root_comment_id`（V3）→
前端 href 变成 `?comment=<id>&root=<rootId>`，跳转逻辑先点开那个 root 再滚。

**不在前端反推 root**：那要先拉全部评论再逐条找，是 O(n) 次请求。

顺带修了一个小问题：原来找不到锚点时参数会一直挂在地址栏，
现在无论成功与否都摘掉——否则刷新或分享链接会带着一个无效锚点。

#### 加字段不会修好已经写好的行

V2 上线后的一段时间里，评论/@ 消息仍然点不动——因为**那些行是旧实例写的**，
新的 `fillNavigation` 只对之后消费的事件生效。我当时的验证用的是自己新发的一条评论，
所以没发现用户的消息是部署前产生的。

这与"改消费逻辑就能修好历史数据"是同一个误解。修法只有一条：**迁移要连数据一起补**。
回填能做得干净，是因为信息可推导：

| 字段 | 回填来源 |
|---|---|
| `post_id` / `community_name` | `target_id` 就是帖子 id → join 帖子与社群 |
| `comment_id`（评论/@） | 消息存了 `source_event_id` → 回到 content 的 `t_outbox` 从载荷里取 `commentId` |
| `comment_id`（赞评论） | `target_id` 就是被赞的评论 |

**这条对以后所有"给消息加快照字段"的改动都成立**：字段加了，
历史行还是 NULL，必须同时写回填，否则新旧数据长得不一样。

#### 两个跳不过去的现实约束

1. **评论是游标分页的**，目标可能在第二页 → 查不到就继续等（最多约 3 秒），
   而不是"加载完立刻找一次"然后放弃
2. **目标若是回复**，它藏在「展开 N 条回复」里 → 退化为停在帖子页，
   **不自动展开**。自动展开别人没要求的回复比不滚过去更打扰

### P9 向量知识库与个人权威档案（已完成）

全阶段（P9.0~P9.4）已落地并通过 [`deploy/bin/verify-p9.sh`](../deploy/bin/verify-p9.sh) 全链路验收（**40 条断言全部通过，0 失败，0 跳过**；方案见 [`docs/design/p9-knowledge-base.md`](./design/p9-knowledge-base.md)，评测脚本 [`deploy/bin/eval-p9-rag.mjs`](../deploy/bin/eval-p9-rag.mjs)）：

| 维度 | 实测落地状态 |
|---|---|
| 契约、Topic 与网关 | 错误码 `36 → 40` 码（新增 `44007~44010`）；RocketMQ 扩至 `9` 个 topic（新增 `kuaikan_note_changed` + `NoteChanged` 事件记录，只传 `noteId` 与 `ownerId`）；网关 `public-patterns` 追加 `GET ^/api/search/posts/[^/]+/related$`；T0（`check-contract` / `check-openapi` / `check-scripts` / `web typecheck + lint + build`）全绿（40 码 / 95 operationId） |
| TEI Embedding 基础设施 | Compose `core` profile 新增 `tei-embedding`（`ghcr.io/huggingface/text-embeddings-inference:cpu-1.8`，`BAAI/bge-small-zh-v1.5` 512 维，固定内网 IP `172.30.10.21`，无宿主机端口，`mem_limit: 1g`，模型缓存 `/opt/kuaikan/data/tei`）；实测常驻内存 **`183.3 MiB / 1 GiB`（17.9%）**，容器内单次 `/v1/embeddings` 请求耗时约 **`70ms`**，全站 17 容器健康 |
| 双向量索引与存量回填 | `search-service` 新增 `EmbeddingClient`（OpenAI 兼容 `/v1/embeddings`）、`MarkdownChunker`（400 字目标 / 480 上限 / 80 重叠 / 前置标题）与物理双索引（`post_chunk_read`/`post_chunk_write`、`note_chunk_read`/`note_chunk_write`）；线上 56 篇有效帖全量回填至 `post_chunk_v20261126150122` 共 **60 个切片**（`12.59s`），P9.1 新增 `PostVectorCreatedConsumer` / `PostVectorDeletedConsumer` 独立消费组实时维护；P9.3 新增 `NoteVectorChangedConsumer` 消费 `kuaikan_note_changed` 维护私密笔记向量切片 |
| 检索评测与阈值校准 | 基于线上 56 篇真实帖子的 20 条跨词自然语言问法评测：**BM25** `Recall@5 = 18/20 (90.0%), MRR@5 = 0.704`（服务端均耗时 `22ms`）；**VECTOR** `Recall@5 = 20/20 (100.0%), MRR@5 = 0.912`（`58ms`）；**HYBRID（RRF k=60）** `Recall@5 = 20/20 (100.0%), MRR@5 = 0.925`（`78ms`）。另外 `search-service` 与 Compose（`rerank` profile）已接入可选 Cross-Encoder 精排管线（`RerankClient`），但在本机无 GPU 的 Haswell CPU 上实测 `bge-reranker-base` INT8 需 `1.27 GiB / 7.7s (MRR 0.900)`、`mmarco-mMiniLMv2` AVX2 INT8 需 `834 MiB / 4.7s (MRR 0.887)`，因此线上默认关闭精排（`RERANK_ENABLED=false`）、仅走纯 RRF 粗排。结合 ES `cosine` 得分抽样（同类强相关帖 `0.79~0.88`，跨类噪声帖 `0.73~0.76`），`kuaikan.search.embedding.related-min-score` 校准为 **`0.78`** |
| P9.1 社区语义与相关帖 | `search_posts` 升级应用层 RRF（`k=60`）混合检索，TEI 不可用时自动降级回 BM25；新增 `GET /api/search/posts/{postId}/related`（游客可读、kNN 向量召回、最多 5 篇、无结果或故障时静默隐藏）；帖子页正文与评论区之间懒加载「相关帖子」组件（`related-posts-D5_bCFxJ.js` 1.55 kB） |
| P9.2 个人 AI 档案 | `ai-service` 新增 `t_ai_profile_entry`（`V3__ai_profile_entry.sql`）、`AiProfileService` / `AiProfileController`（单用户上限 30 条，超限 `44007`，跨用户 `44008`，单条≤200 字）；对话与帮写最高优先级全量注入已启用明文条目；新增 `propose_save_profile` 工具与 `SAVE_PROFILE_ENTRY` 确认卡（未确认零写库，停用即刻不注入）；`/me` 新增「我的 AI 档案」Tab（`profile-panel-BSTlxPx7.js` 5.55 kB） |
| P9.3 私密笔记与我的知识库 | `ai-service` 新增 `t_ai_note` + `t_outbox`（`V4__ai_note_and_outbox.sql`）、Outbox→`kuaikan_note_changed` 事件、`/internal/notes/**` 读侧 MySQL 真值复核与回查接口；`search-service` 新增 `note_chunk_read` 强过滤 `ownerId` 混合检索与 `/internal/search/notes`；`ai-service` 新增 `search_my_knowledge(NOTE\|FAVORITE\|MY_POST)`、三档 `retrievalScope`（`ALL`/`MY_ONLY`/`CURRENT_COMMUNITY`）与引用来源标签；`/me` 新增「我的笔记」Tab（`notes-panel-BQfun8I5.js` 7.33 kB，含 Markdown 预览与硬删除二次确认）及 Copilot「存为笔记」一键保存（`copilot-drawer-BwcQhTEa.js` 24.42 kB） |
| P9.4 全链路验收与线上清理 | `deploy/bin/verify-p9.sh` 在提交 `f5a0f17` 下通过 **40/40**：L0（契约/OpenAPI/脚本/前端构建 `index-B2X5t8jO.js`）、L1（11 条游客/越权/边界断言）、L2（14 条真实发帖切分、跨词 RRF、档案注入与未确认零写库、私密笔记 Outbox→MQ→零越权→停用/删除即刻零召回、`MY_ONLY` 工具隔离）、L3（`web/e2e/p9-kb.mjs` Playwright **11/11**）、L4（停 `tei-embedding` 主站/P6 搜索/`HYBRID` 降级 BM25 正常并恢复健康）；收尾后 `kuaikan_ai` 测试记录为 0、ES `post_read` 与 MySQL 有效帖同为 56、线上首页 HTTP 200 |

### P8 AI 社区助手（已完成）

`deploy/bin/verify-p8.sh` **48 条自动断言通过、0 失败、1 跳过**（L0 契约/静态/网关检查、L1 鉴权与跨用户隔离、L2 容器内 Stub 确定性 + 真实 ES/MySQL/Redis 全链路、L3 Playwright 浏览器 **13/13 通过**、L4 停 `ai-service` 主站首页/读帖/发帖删帖全正常且恢复 healthy；跳过项为「真实 DeepSeek 公网流式冒烟」，因服务器 `/opt/kuaikan/env/kuaikan.env` 尚未配置 `DEEPSEEK_API_KEY`）。前端主包 `index-Dnvy_dEN.js` / `index-CUluepZd.css` 与按需懒加载 AI 分包（`copilot-drawer-4q3iQuO9.js`、`ai-compose-bar-CVoI8Y3-.js`、`api-DFnnp9j2.js`、`ai-spike-panel-U1soZHb6.js`）已发布上线；全站 **16 个容器**（`gateway` + 8 个业务/增值服务 + 6 个基础设施 + `mailhog`）全部 healthy，线上 `kuaikan_ai`（0 行临时会话）与 ES/MySQL（55 条有效帖）零测试残留。

#### 落地事实一览

| 维度 | 实测落地状态 |
|---|---|
| 错误码契约 | 30 → **36 码**（新增 `44001 AI_QUOTA_EXCEEDED` [429]、`44002 AI_STREAM_BUSY` [409]、`44003 AI_UNAVAILABLE` [503]、`44004 AI_CONVERSATION_NOT_FOUND` [404]、`44005 AI_ACTION_EXPIRED` [200]、`44006 AI_ACTION_STATE_INVALID` [409]）；`AiErrorCode` 位于 `kuaikan-common`，`Headers.AI_STUB = "X-AI-Stub"`、`Services.AI = "ai-service"` |
| OpenAPI、网关与 Nginx | 全站 **85 个 operationId**（跨 8 个服务端点，新增 `ai-service` **9 个**公开端点：`aiPing` / `createAiConversation` / `listAiConversations` / `listAiMessages` / `deleteAiConversation` / `getAiQuota` / `streamAiMessage` / `streamAiCompose` / `reportAiActionResult`；另为 `notification-service`、`interaction-service`、`content-service` 追加 3 个 `@Hidden` `/internal/**` 只读端点）；网关新增 `/api/ai/**` 路由（`StripPrefix=2`，不进白名单）并在 `JwtAuthGlobalFilter` 公开与鉴权双分支强剥 `X-AI-Stub`；宿主机 nginx 为 `/api/ai/` 开启 `proxy_buffering off` 与 `proxy_read_timeout 300s` |
| `ai-service` 与存储 | 独立 Servlet 栈（`port 8088`，`SseEmitter` + Java 21 虚拟线程 + `WebClient` SSE 解析，零引入 Spring AI / LangChain4j），默认对接 OpenAI-compatible DeepSeek（`kuaikan.ai.*` 注入），内网测试可经 `X-AI-Stub` 路由至 `StubLlmClient`；`kuaikan_ai` schema 落地 `V1`（`t_ai_conversation` / `t_ai_message`）与 `V2`（`t_ai_action`），30 天定时清理过期会话与动作记录 |
| Agent 循环、隔离与限流 | 支持 13 个工具（7 个只读工具 + 6 个写提议 `propose_*`），最多 5 轮工具调用后强制 `tool_choice=none` 收尾；引用校验只允许工具实际检索过的 `postId`，自动剥离伪造 `[^k]`；所有 `/internal/**` 用户态读接口一律取 `UserContext.userId()`；Redis 实现单用户 50 次/日配额、单流并发锁（`ai:lock:stream:{userId}`）、5M/日全站 token 熔断、单帖摘要按 `postId+commentCount` 共享缓存 24h（命中不扣配额） |
| 确认卡状态机与前端 | 6 类写动作（发帖 / 批量收藏 / 关注作者 / 加入社群 / 改昵称 / 改头像）经 `t_ai_action` 落 `PROPOSED` 并推 SSE `action` 事件，由前端用户二次确认后以本人 JWT 调用既有公开 API 执行，并向 `POST /api/ai/actions/{id}/result` 回传 `EXECUTED` / `FAILED` / `REJECTED` 续写引导（续写不扣配额；`44005`/`44006` 守状态机终态）；全局顶栏入口、`Ctrl/⌘+J` 抽屉（与消息抽屉互斥）、帖子页「AI 总结」、消息抽屉「AI 速览」、发帖/评论「AI 帮写」均已上线且首屏懒加载零 `/api/ai/**` 请求 |

### P7 社群权限与治理（已完成）

`deploy/bin/verify-p7.sh` **158 条断言全绿**（L0 12 / L1 9 / L2 64 / L3 50 / L4 23，0 失败 / 0 跳过 / 0 产品缺陷）。前端产物 `index-J07HVlU6.js` 711.79 KB（gzip 209.43 KB）/ `index-v67Y6yS4.css` 42.05 KB（gzip 8.50 KB）已发布上线；全站 **14 个核心容器**（外加 `mailhog` 共 15 个）全部 healthy，线上首页、MySQL（`t_community_ban=0`）与 ES（55 条 == MySQL `status=1` 55 条）零测试残留。原计划的压测、可观测栈与上线运维整体后置至 `P100`。

#### 落地事实一览

| 维度 | 实测落地状态 |
|---|---|
| 错误码契约 | 26 → **30 码**（新增 `41006 COMMUNITY_BANNED` [403]、`41007 NOT_COMMUNITY_ADMIN` [403]、`41008 CANNOT_BAN_ADMIN` [200]、`41009 TRANSFER_TARGET_INVALID` [200]）；`CommunityErrorCode` 位于 `kuaikan-common`，`community-service` 与 `content-service` 共用 |
| OpenAPI 与白名单 | 全站 **77 个 operationId**（+9 个社群治理端点），精确白名单 **7 条**，公开端点 **21 个**；网关 `public-patterns` 仅追加 2 条只放行 GET 的正则（`/communities/[^/]+/history$` 与 `/communities/[^/]+/admins/history$`），其余 7 个登录/管理端点均受保护 |
| 库表与回填 | `community` `V2__community_admin_governance.sql` 为 `t_community` 追加 `avatar_url`/`announcement`，新建 `t_community_ban`（按 `(community_id, user_id)` 唯一，支持封禁已退群用户防逃避，自然到期失效）与 `t_community_history`（按分类与事件建索引），并一次性回填全部存量 8 个 `status=1` 社群的 `COMMUNITY_CREATED` 首条历史记录 |
| 治理与权限联动 | 单一社群管理员制（复用 `t_community.owner_id`）；`community-service` 落地编辑社群信息（`null` 不改、`""` 清空，头像协议白名单 `http/https`）、管理员直接转让（原管理员降为普通成员并解除 `41005` 限制）、踢出并禁入（1/7/30 天或永久 + 原因 + 幂等解封）、成员与封禁名单游标分页、三分类编年史（跨分类游标返 `40010`）与历代管理员脉络；`/internal/memberships` 向后兼容追加 `admin`/`banned`/`banReason`/`bannedUntil`；`content-service` 通过 `MembershipGuard` 统一拦截被封禁用户发帖/评论（`41006`）并放行社群管理员删除他人帖子（同步清 ES）与评论（保持 tombstone/计数），作者删自己仍免查 `community-service` |
| 前端全链路 | 社群首页（`/c/:name`）展示真实社群头像、当前管理员（批量拉取昵称头像，可跳 `/u/:ownerId`）、社群公告、封禁提示条以及「社群历史 / 管理社群」入口；新增独立单栏路由 `/c/:name/history`（游客可读，历代管理员 + 全部/大事记/治理记录筛选）与 `/c/:name/manage`（信息编辑 / 封禁与成员管理 / 管理员转让）；帖子详情与评论区支持管理员快捷删帖、删评与封禁作者；全站社群卡片/切换器/用户主页同步展示真实社群头像 |

### P6 全文搜索（已完成）

`deploy/bin/verify-p6.sh` **100 条断言全绿**（L0 14 / L1 13 / L2 35 / L3 14 / L4 24，0 产品缺陷）。前端产物 `index-Dwu52Y5r.js` 680.51 KB / `index-*.css` 41.38 KB 已发布上线；全站 **14 个容器**（core 6 + app 8）全部 healthy，线上首页与 ES（19 条 == MySQL `status=1` 19 条）零测试残留。

#### 落地事实一览

| 维度 | 实测落地状态 |
|---|---|
| ES + IK 镜像与容器 | `kuaikan/elasticsearch:8.17.4-ik8.17.4`（`deploy/docker/elasticsearch/Dockerfile` 构建期预装 `analysis-ik 8.17.4`）；归入 `core` profile，固定内网 IP `172.30.10.15`，**无宿主机端口**，`ES_JAVA_OPTS=-Xms512m -Xmx512m`，`mem_limit: 1536m`（原 1024m 闲置即占 98.7%，调至 1536m 后稳态 `1.06GiB / 1.5GiB`），数据目录 `/opt/kuaikan/data/elasticsearch`（属主 `1000:0`） |
| OpenAPI 与白名单 | 全站 **68 个 operationId**（新增 `searchPosts` 与 `deletePost`），精确白名单 **7 条**（含 `GET /api/search/posts`），公开端点 **19 个**；`/internal/search/posts` 仅内网可达，网关 `/api/search/internal/**` 404 拦截 |
| 事件与同步链路 | RocketMQ 新增 3 个 topic（共 8 个）：`kuaikan_post_created` / `kuaikan_post_deleted` / `kuaikan_user_profile_updated`；`content-service` 发帖与作者软删（`DELETE /api/content/posts/{postId}`）同事务写 `t_outbox`；`user-service` 改昵称（仅实际变化时）同事务写 `t_outbox`；`search-service` 三个独立消费组消费（`post_write` 幂等覆盖写 / 404 幂等删 / `_update_by_query?conflicts=proceed` 同步历史帖昵称），社区名走 Caffeine 本地缓存（上限 2000） |
| 索引与零停机重建 | `search-service` 无 datasource，使用 Spring `RestClient` + UTF-8 `byte[]` 直调 ES REST API；索引名 `post_v{yyyyMMddHHmmss}`，读/写别名 `post_read` / `post_write`；`POST /internal/admin/rebuild` 游标拉取 `content-service` 有效帖 + 批量补齐昵称/社群名 + `_bulk` + 原子 `_aliases` 切换（19 条耗时 ~1.1s） |
| 双面检索与前端 | 对外 `GET /api/search/posts`（`title^3 / authorNickname^2 / communityName^2 / body^1`、`\uE000/\uE001` 安全占位符高亮、社群筛选、`relevance`/`latest` + `search_after` 游标、ES 宕机受控 503/50300 且主站发帖/浏览不受影响）；对内 `POST /internal/search/posts`（面向未来 AI 助手，支持 `keyword`/`authorId`/`authorNickname`/`communityId`/`communityName`/时间范围组合过滤 + `includeBody=true` 返回完整正文）；前端新增顶栏搜索框与 `/search` 页（纯 React 节点切片渲染 `<mark>`，严禁 `dangerouslySetInnerHTML`） |

#### P6 实测踩坑与修复

1. **ES `mem_limit: 1024m` 闲置即顶到 98.7%**：512m 堆全量 commit + non-heap/mmap 导致闲置占 1010MiB，调高 `mem_limit` 至 `1536m` 后稳态降至 70.9%。
2. **Spring `RestClient` 发 String 请求体中文变 `?`**：未带 charset 时 `StringHttpMessageConverter` 默认 ISO-8859-1 静默损坏中文且不报错；改为请求体与响应体统一走 UTF-8 `byte[]` 后彻底解决。
3. **ES `_refresh` 不允许带 `{}` 请求体**：空体 POST 才合法，带 `{}` 返回 400。

### P5.5 社交关系与个人中心（已完成）

`deploy/bin/verify-p55.sh` **105 条断言全绿**（L0 11 / L1 12 / L2 39 / L3 30 / L4 13，耗时 5 分 17 秒，退出码 0）。前端产物 `index-DrRWG2rr.js` 663.99 KB / `index-mPq4em6j.css` 35.52 KB 已发布上线；`deploy/bin/ops.sh` 云端运维入口已入库。

#### 落地事实一览

| 维度 | 实测落地状态 |
|---|---|
| 错误码契约 | 21 → **26 码**（新增 `40207` 原密码错误[200]、`40208` 新旧相同[200]、`40209` 用户不存在[404]、`40210` 不能关注自己[200]、`40211` 关注达上限[200]）；`UserErrorCode` 归 `kuaikan-common` |
| OpenAPI 与白名单 | 全站 **66 个 operationId**，18 个公开端点（P5.5 放行 4 条 GET：`/user/users/{id}/{profile,following,followers}`、`/community/users/{id}/communities`）；其余写端点与私有读端点均受保护 |
| 库表与迁移 | `user` `V4` 新建 `t_user_follow`（唯一键 + 双索引，关注/粉丝数走覆盖索引 `COUNT(*)` 不冗余存列）；`notification` `V4` 加 `t_message.idx_follow_cooldown`；`interaction` `V3` 加 `t_interaction.idx_user_kind_created`；`content` 与 `community` **零 DDL**（复用 P2 预留索引） |
| 事件与消费 | RocketMQ 新增 `kuaikan_user_followed`（已登记 `init-topics.sh`）；`user-service` 复用 `t_outbox` 发 `UserFollowed`（载荷自带昵称头像快照）；`notification-service` 独立消费组 `kuaikan-notification-follow-consumer`，MySQL 24h 冷却去重（`kuaikan.notification.follow-cooldown`），抽屉扩为五类 Tab（`FOLLOW` 不折叠，点击跳 `/u/{actorId}`） |
| 读路径与页面 | `/u/:userId` 全量游客可读四 Tab（帖子 / 社群 / 关注 / 粉丝），列表批量查 `useFollowStates` 无 N+1；`/following` 1200px 双栏（「全部关注」走 `POST /content/posts/by-authors` 上限 200，单人走 `GET /content/posts?authorId=`）；帖子详情与评论作者打通跳主页，帖子详情作者行附快捷关注 |
| `/me` 与改密 | `/me` 顶部加「查看我的主页」，页内按 hairline 分 4 区保留全部 P1 `data-testid`；`POST /auth/password` BCrypt 在事务外算、`TransactionTemplate` 内同事务改哈希 + 吊销全端 refresh、提交后清 Redis 全端 access 白名单并清 cookie；「我的收藏」走 `GET /interaction/favorites` + `POST /content/posts/batch`（上限 50，只返 `status=1`），已删帖呈现灰色占位并支持取消收藏 |

#### L2/L3 验收抓到的两个真产品缺陷（均已修复并上线验证）

1. **已删帖无法取消收藏（`DELETE /api/interaction/favorites` → 404 / `42001`）**：
   `InteractionService.remove()` 原先在删行前先 `requireTarget()`，但 `content` 只认 `status=1`，导致 `/me` 已删帖占位上的「取消收藏」成了死胡同。修法：`remove()` 改为先 `deleteByUnique`（删 0 行直接幂等返回，零 Feign），删到 1 行后再查目标——目标已删返回 `null` 跳过减计数事件正常提交，仅在下游不可用时仍抛 `50300` 回滚；`add()` 保持 `requireTarget()` 不变（P3 对不存在帖点赞 `42001` 零影响）。
2. **改密成功后的 `login-notice` 被 `<RequireAuth>` 同帧重定向覆盖**：
   Playwright 实测 history 序列为 `replaceState('/login', {notice})` 紧接着被 `<RequireAuth>` 的 `replaceState('/login?returnTo=%2Fme', null)` 覆写。修法：将 `password_changed` 纳入既有的 `useSession.logoutReason`，在 `LoginForm` 内统一渲染 `data-testid="login-notice"`（并删掉 `login.tsx` 的外层叠层，同时消掉双重 `pt-16` 留白），彻底摆脱路由状态竞态。

### P5.5 验收（已完成）

`verify-p5.sh` **39 条断言全绿**（L1 9 / L2 6 / L3 9 / L5 4 / L4 5 / L6 6）。

顺带给 rank 加了 `POST /internal/admin/rebuild`：调完权重或半衰期后想立刻看到效果，
而不是等 5 分钟；验收也要能"改一个数 → 重建 → 断言排序变了"，
否则每条断言都得等一个重建周期，整套验收变成十几分钟。

#### 三条值得单独说的断言

**① 重建期间 50 次并发读，任何一条都不能缺标题。**

这条直接测版本化要解决的问题——`RENAME` 两个 key 之间会出现"新分数配旧标题"。
断言检查每条的 `title`/`postId` 非空，而不是只看 HTTP 200。

**② ZSet 与 meta 的条数必须一致。** 两个 key 不同步就说明切换逻辑有洞。

**③ 跨排序复用游标必须被拒绝。** 三段游标（时间序）喂给四段的分数序接口，
如果把 id 当分数用，跳出来的是一段"看起来正常实际乱序"的数据。

#### 写这个脚本时踩的四个坑（全是测试自身的问题）

| 现象 | 真因 |
|---|---|
| Redis 直读返回空，但 MySQL 计数确实涨了 | `docker exec sh /tmp/x.sh` 去容器里找文件；宿主机上的脚本要 `sh -s < file` |
| "读到了不完整的条目" | 10 个并发 curl 往同一个管道写，单次输出超过 `PIPE_BUF(4096)` 会交错。改成每请求一个文件 |
| "排序没生效" | `json_field` 里把 `int(k)` 写成 `int(v)`，抛 TypeError 后静默返回空 |
| 单层跑过、全量跑红 | 各层共用夹具，L2 已在同一个帖子上发过评论。L5 改用第二个帖子 |

**四个里没有一个产品 bug。** 这类假红最费时间——它们看起来都像功能坏了。

第二条尤其值得记：手工复现时我把每个响应写到独立文件，所以 0 问题；
差异正好指向原因。**"手工能过、脚本不能过"的第一反应应该是怀疑脚本的取证方式。**

#### 一个观察到的正常现象

测试期间建的临时帖子被清理后，榜上还会短暂留着它（最多 5 分钟），
因为榜单是 5 分钟重建一次的快照。**这是投影滞后的正常表现，不是残留。**

### P5.4 评论热度排序（已完成）

```
GET /api/content/posts/{id}/comments?sort=time|hot&cursor=&limit=
```

热度 = `like_count + reply_count`（与帖子口径同构），并列按创建时间正序。

**默认 `time` 是刻意的**：P3 的验收断言全部依赖时间序，而且"我刚发的评论应该看得见"更符合直觉。热度序是**可选视图，不是替换**。

未知 `sort` 值明确拒绝（40010）而不是静默降级——降级会把前端 bug 藏起来，也会让人以为"热度排序生效了"。

#### `CursorCodec` 加分数序游标

时间序只要 `(created_at, id)` 就能唯一定位；分数序**必须带 score**，
因为分数会并列。载荷因此是四段 `sort:score:millis:id`。

**段数不对时明确拒绝**：三段的游标（时间序）喂给分数序接口，
如果把 id 当分数用，跳出来的是一段"看起来正常实际乱序"的数据——
比报错难查得多。实测跨排序复用游标返回 `40010 游标无效`。

#### 一个必须写清楚的已知性质

**热度序翻页是"尽力而为"的，不像时间序那样稳定。**

排序键 `like_count + reply_count` 是**可变的**——翻页期间某条评论被点赞，
它可能在第二页重复出现或被跳过。时间序没有这个问题（`created_at` 永不改变）。

要彻底解决得在翻页开始时冻结整份分数快照，那需要额外存储，不划算。
前端的表现可接受：翻一次页最多多看/少看一条。

#### 前端

评论区右上角「最新 / 热度」切换，**只有一个评论时不显示**（切了也看不出区别）。
`sort` 进 queryKey，切排序就是换一个 query，游标不会串。

### P5.3 热榜页（已完成）

`/hot` 接真数据，日榜/周榜切换，整行可点跳帖子。

```
 1  煎牛排：我失败了十七次之后总结的四条   厨房实验      热度 25.7
 2  我们把微前端拆掉了，然后呢            前端周刊      热度 11.2
 3  35mm 定焦拍人像，注意这五件事          摄影与器材    热度 9.3
```

#### 页面上写清了三件事

不写清楚就会被当成 bug：

1. **热度公式**：评论×5 + 收藏×4 + 分享×3 + 点赞×2 + 浏览×0.5，取对数后加权
2. **半衰期**：日榜 24 小时 / 周榜 7 天（切换 tab 时跟着变）
3. **每 5 分钟重算一次**

第 3 条最容易被忽略——用户刚点完赞发现热度没动，会以为坏了。

#### 三个 UI 判断

- **前三名只加字重、不加装饰**：热榜是少数几个"排名本身有信息量"的地方，
  但金色徽章那套和整体克制风格冲突
- **社群名为 null 时整行不可点**：社群被删了，链过去只有 404。
  不可点比点了跳到错误页好
- **空榜有专门空态**：解释"要有互动才会产生热度"，
  而不是显示一片空白让人以为加载失败

`staleTime` 设 60 秒：后端 5 分钟重建一次，切 tab 回来不该立刻重查，
但也不该拿着十分钟前的数据不放。

### P5.2 热榜重建（已完成）

rank-service 接 Redis，跑通「拉数据 → 算分 → 版本化原子切换 → 读接口」。

| 件 | 位置 |
|---|---|
| `HeatFormula`（纯函数，不碰 IO） | rank |
| `RankRebuildService`（@Scheduled 5min） | rank |
| `RankQueryService`（读路径零跨服务调用） | rank |
| `GET /api/rank/hot?range=day\|week` | rank（游客可读，已加网关白名单） |
| `RankProperties`（权重/半衰期/窗口/min-score/top-n 全可配） | rank |

**rank 没有 datasource**——它是纯投影，只连 Redis，不拥有任何事实。

#### 版本化切换，不是 RENAME

榜单有两个 key（ZSet 存分数、Hash 存标题）。`RENAME` 两次之间有窗口，
读者会看到"新分数配旧标题"。用版本号时**只有一条 `SET current` 是切换点**：

```
rank:hot:day:v1794987760250         ZSet
rank:hot:day:meta:v1794987760250    Hash
rank:hot:day:current -> 1794987760250
```

新版本 key 带 30 分钟 TTL，被下一版取代后自然过期，不需要显式清理。

#### 读路径零跨服务调用

标题与社群名在**重建时**写进 meta Hash。如果读的时候再批量查 content 拿标题，
就是读路径跨服务同步调用（违反不变量 2），而且一次 50 条。
标题是快照——榜单只活 5 分钟，标题改了下次重建就跟上。

#### 两个实测过的容错

| 场景 | 实测结果 |
|---|---|
| 删光 `rank:hot:*` | 4.5 分钟内自动重建回 18 条（**可全量重建**） |
| content 停机时重建 | 日志 WARN + `current` 未变 + 榜单仍是 18 条（**保留上一版**） |

第二条是硬要求：清空榜单会让用户看到"热榜空了"，而实际上只是下游抖了一下。
**投影坏了要退化，不能连坐。**

#### 又一次是同一个坑，这次一开始就避开了

路径写成 `/hot` 而不是 `/api/rank/hot`——网关 `StripPrefix=2`。
P4.2 在 notification 上为这个踩过两次，这次直接写在类注释里。

### P5.1 候选帖与窗口增量接口（已完成）

| 端点 | 服务 | 说明 |
|---|---|---|
| `GET /internal/rank/candidates?since=&cursor=&limit=` | content | 窗口内**创建或有过互动**的帖子 + 窗口内新增评论数 |
| `POST /internal/counts/since` | interaction | 窗口内新增赞/收藏，按目标分组 |

**分工原则：一个服务只回答自己的事实。** 评论在 content 本地算，
赞/收藏在 interaction 本地算——content 连 interaction 的表都读不到（ADR 0006）。

#### 三个实现选择

**① 候选查询用 UNION 不用 OR。** `WHERE a >= x OR b >= y` 在 MySQL 里通常退化成
全表扫描；拆成两条各走各的索引（`idx_status_created` / `idx_status_last_interaction`）
再 UNION 去重，两个分支都能用上索引。

**② 窗口增量用 `POST` + body 不用 `GET` + query。** 一次上百个 id 塞进
query string 会撞 Tomcat 请求头上限（P3 已经为此把批量上限从 500 砍到 200）。
超过 200 个**直接报错，不静默截断**——截断了调用方会以为算全了，
榜单少算而没人知道。

**③ 按 kind 查两次，不图省一次往返。** 索引 `idx_kind_type_created` 的第一列是
`kind`，去掉它前缀就用不上、会整表扫描。

#### 第一次真实数据跑分（19 篇帖子）

```
 1   26.4   0.8h   6评论 4赞 2收藏  煎牛排：我失败了十七次之后总结的四条
 2   11.5  24.1h   4评论 5赞 2收藏  我们把微前端拆掉了，然后呢
 5    9.0  23.8h   2评论 2赞 2收藏  炒青菜通用公式
18    1.1  71.8h   1评论 2赞 0收藏  一个人的晚饭，怎么不将就
19    0.0 139.6h   0评论 0赞 0收藏  test
```

梯度合理：刚被评论的断层第一，24 小时前的一批聚在 9~11，三天前的降到 2 左右。

由此定下 **`MIN_SCORE`（默认 0.5）**：0.0 分的帖子不该占满 Top 50——
**一个全是 0 分的榜比空榜更糟**。

#### `last_interaction_at` 的一次性回填

它是 P5.0 才加的列，之前 18/19 篇是 NULL，只能退回 `created_at` 做衰减基准，
被过度惩罚（一篇昨天还被评论的帖子会因为创建于 5 天前而排到中下游）。

回填来源：`MAX(评论时间)`（content 本地）与 `MAX(点赞/收藏时间)`（interaction，
用 root 跨库读一次，产品代码里绝不允许）+ `created_at` 兜底。

**这再次印证"加字段不会修好已经写好的行"**（P4.3 踩过同一条）：字段加了、
写入路径有了，历史行仍然是 NULL，必须同时写回填。

### P5.0 热度所需的数据基础（已完成）

| 件 | 位置 |
|---|---|
| `t_post` 加 `view_count` / `share_count` / `last_interaction_at` + 两个候选索引 | content V6 |
| `idx_kind_type_created` | interaction V2 |
| `PostViewCounter`（Redis 缓冲 + 60s 回写） | content |
| `POST /posts/{id}/share` | content（游客可调） |
| `last_interaction_at` 的两个写入者 | 消费互动事件 / 评论写入（同事务） |

#### 浏览量为什么不直接 UPDATE

让 `GET /posts/{id}` 变成写操作会同时踩三件事：

1. GET 语义被破坏——不能缓存、不能重试
2. 热点帖每看一次打一次 MySQL
3. **与缓存根本不兼容**：nginx 的 L0 与 Caffeine 的 L1 命中时请求到不了服务

所以走 Redis 缓冲：`INCR view:post:{id}` + `SADD view:dirty {id}`，每 60 秒
用 `getAndDelete` 取出增量回写。用 SET 记脏 id 而不是 `SCAN`（生产 Redis 上危险）；
用 `getAndDelete` 而不是 `GET` 再 `DEL`（后者会丢并发增量）。

写库失败或 Redis 挂掉丢一批——**这就是"不要求精确"的含义**，也是它敢这么做的原因。

分享反而直接 UPDATE：低频动作，没有浏览那种热点写问题。**不为统一而统一。**

#### 一个静默失败的配置前缀

写成了 `spring.redis`，而 Spring Boot 3 已把它移到 `spring.data.redis`。
**旧前缀不会报错，是被静默忽略的**——客户端回落到 `localhost:6379`，
直到第一次使用才报 `Unable to connect to Redis`。

更麻烦的是：浏览量计数是**显式降级**的（失败只记 WARN），所以页面照常工作、
帖子照常打开，只有 `viewCount` 一直是 0。这类"配置写错但功能看起来正常"
的问题，靠看页面发现不了，只能靠盯着那个数字。

#### `last_interaction_at` 只在更晚时更新

```sql
UPDATE t_post SET last_interaction_at = ?
WHERE id = ? AND (last_interaction_at IS NULL OR last_interaction_at < ?)
```

并发下两个事件可能乱序到达，不加条件会把时间往回拨，让帖子凭空"变旧"。

点赞的是**评论**时，时间要记到它所属的**帖子**上（热度对帖子算）——
多一次 SELECT，可以接受。任何失败只记 WARN：**计数投影已经成功了**，
不能让这一列拖累整条事件重投，否则计数会被重复加上去。

### P4.4 系统消息 + 折叠 + 验收（已完成）

| 件 | 位置 |
|---|---|
| `UserBanned` 事件 | common |
| user-service 接入 outbox | V3 迁移 + `kuaikan.outbox.enabled` |
| `t_message` 的 SYSTEM | `MessageService.onUserBanned` |
| 连赞折叠 | 前端 `foldMessages` |
| `verify-p4.sh` | **43 条断言**，L1~L6 |

#### outbox 抽成公共模块的判断在这里兑现

user-service 是第三个接入方。接入只需要：加依赖 + 建表 + 一行配置，
不需要再复制一遍 relay。这是 P4.0 那次抽取的全部收益。

#### 一个"什么都没发生"的故障

user-service 接入后，封禁接口返回成功、outbox 行正常写入，
**但事件一直躺在 `t_outbox` 里发不出去**——因为 user-service 的启动类没有
`@EnableScheduling`，relay 的 `@Scheduled` 从不执行。而所有日志都正常。

修法不是给它补注解，而是**把 `@EnableScheduling` 放进 `OutboxAutoConfiguration`**——
让接入方不可能再漏掉。`@EnableScheduling` 重复声明是安全的。

**这类故障最难查**：没有任何错误，只有"什么都没发生"。发现它靠的是
直接查 `t_outbox.status=0` 的行数，而不是看日志。

#### 封禁消息读不到，这是刻意的

封禁会同时踢下线并拒绝登录，所以用户在被封期间看不到 SYSTEM 消息。
它实际上是**解封后可读的审计记录**：把封禁原因写成用户可见的记录，
比只留在运维日志里更负责任。

#### 折叠只在展示层

相邻的、同类型 + 同目标的消息合成一条「林间 等 3 人 赞了你的《…》」。
存储不折叠（不变量 9）：每次点赞都是独立的事实。

**只折叠相邻的**——跨页或中间夹了别的消息就不合并。这是一条刻意保守的规则：
为了合并而重排顺序，会让"最新在上"变得不可信。
**只在 LIKE 上折叠**：评论与 @ 每条都带着不同的话，合并了就丢了信息。

#### 两个只在全量跑时才暴露的测试问题

| 问题 | 成因 |
|---|---|
| L4「单条已读后未读归零」单层跑过、全量跑红 | 各层共用同一套夹具（`FIXTURE_READY` 是全局的），L3 结束时留下未读。修法：L4 开头先 `read-all` |
| L6 的 p05/p1 红 | `AsyncRequestNotUsableException`（SSE 客户端断开）被当成未预期异常记 ERROR，打红了 P0 的「无 ERROR」断言 |

第二条是**产品问题不是测试问题**：客户端断连不是错误。它污染日志，
并且会把 P0 那条抓真问题的断言占死。已在 `GlobalExceptionHandler` 里单独忽略。

### P4.3 「评论 / @」的消息（已完成）

| 件 | 位置 |
|---|---|
| `CommentCreated` 补 `actorId` | common（**契约缺口，见下**） |
| `CommentEventConsumerRunner` | 组名 `kuaikan-notification-comment-consumer` |
| `MessageService.onCommentCreated` | 接收人计算 + 合并 + 批量落库 |
| `init-topics.sh` | 加 `kuaikan_comment_created` |

#### 契约缺口：`CommentCreated` 当初漏了 `actorId`

P4.1 定义这个载荷时只写了"谁该收到"，没写"谁干的"。消费者因此既不知道
消息里该显示谁，也没法做自抑制（自己评论自己的帖子不该给自己发消息）。

**这是设计时的遗漏，不是后来追加的功能。** 教训：事件载荷里
"动作发起人"和"动作对象"一样是必需项，少一个就要靠额外查询补。

修完之后有个真实后果：**P4.3 上线前发出的旧事件里没有 `actorId`**，
被 `CONSUME_FROM_FIRST_OFFSET` 重放时 actor 解析成 null，
消息显示成"已注销用户"。这印证了不变量 13 的用意——
破坏性变更本该换新 topic 名并双写过渡，我这次是直接改了同一个 topic。

#### 合并规则：同一接收人只一条，COMMENT 优先

| 接收人 | 类型 |
|---|---|
| 帖子作者 | COMMENT |
| 被回复者 | COMMENT（`putIfAbsent`，不会覆盖帖子作者的 COMMENT） |
| 正文里 @ 到的人 | MENTION（同样 `putIfAbsent`） |

实测："林间在小满的帖子下评论并 @ 小满" → 小满只收到**一条 COMMENT**，
`mention` 计数不变。这条规则让 `uk_user_event` 两列就够用；
若允许一人多条，唯一键就得加 `type`，约束也就弱了。

#### 评论消息指向帖子而不是评论

点进去要落到那条帖子的评论区，而不是某个孤立评论——
按 commentId 跳转需要一个"锚点滚动"能力，P4 不做。

### P4.2 「赞」全链路（已完成）

从 interaction 发事件 → MQ → notification 落库 → SSE → 前端红点，一次打通。

| 件 | 位置 |
|---|---|
| `t_message`（V1） | notification schema |
| `InteractionEventConsumerRunner` | 组名 `kuaikan-notification-interaction-consumer` |
| `SnapshotService` | 拉 actor 昵称头像 + target 标题摘录 |
| 读接口 | `/messages`（游标）/ `/unread`（一条 GROUP BY）/ `/read-all` |
| `/stream` | SSE，**提示通道**不做可靠投递 |
| 前端 | 抽屉接真数据、红点、全部已读、fetch 流客户端 |

#### 今天被同一个东西坑了两次：`StripPrefix=2`

网关给每个服务都配了 `StripPrefix=2`，`/api/<service>` 那一层在网关就被剥掉。

| 场景 | 错的写法 | 后果 |
|---|---|---|
| Feign 客户端路径 | `/api/user/users` | 500 + `NoResourceFoundException` |
| controller 类路径 | `@RequestMapping("/api/notification")` | 所有端点静默 404 |

方向相反，结果是同一个 500。规矩：**服务内看到的路径都是剥完之后的**
（content 的 `/posts`、community 的 `/communities`、notification 的 `/messages`）。

#### `X-Token-Exp`：网关新增的第二个注入头

SSE 连接建立后网关不再验签，连接可以活得比 token 更久，于是会留下
"还连着但已经无主"的连接。让 notification 自己解析 JWT 是更差的选择——
那等于开了第二个验签点（违反 ADR 0003）。所以由网关注入过期时刻，
服务端到点发 `event: expired` 再断流。

#### 三个容易写错的地方

**① 消费组名必须不同。** RocketMQ 里 topic 决定"哪些消息"、group 决定"我是谁"。
同一个 group 订阅同一个 topic 是**集群消费（各拿一半）**，不是广播，**而且不报错**。

**② 快照失败必须分类。** 用户/内容已删 = 不可重试（降级成"已注销用户"）；
连接失败/5xx = 重投。不分类的后果：一个被删用户让事件**永远重投**，堵住消费线程。
（实测踩到了：路径写错时 user-service 一直 500，消费组瞬间堆积上百条重试。）

**③ 推送必须在事务提交之后。** 在事务里推，一旦回滚就是"红点亮了但消息不存在"。
用 `registerSynchronization().afterCommit()`。

#### `CONSUME_FROM_FIRST_OFFSET` 的副作用

新消费组第一次启动会从最早的消息开始读。上线时这是对的（通知服务没跑期间的
互动不该被跳过），但本地会一次性重放全部历史事件——实测回填 128 条。

**点赞 → 取消 → 再点赞会产生两条消息**，这是设计如此（那是两次事实，
折叠是展示层的事，P4.4 做）。测试时反复点击会看到重复条目，不是 bug。

### P4.1 @ 提及（已完成）

评论正文里的 `@昵称` 解析成 userId，并在**已发出的评论**里渲染成蓝色可点链接。

| 件 | 位置 |
|---|---|
| `GET /internal/users/by-nicknames?names=` | user-service（**内部端点**） |
| `MentionResolver` | content（正则抽候选 → 昵称反查 → 逐个校验社群成员） |
| `t_comment.mentions` JSON 列 | content V5 |
| `MentionText` + `/u/:userId` 占位页 | web |

#### 三个关键判断

**① @ 解析全程「尽力而为」**

任何一步失败（user 挂了、community 超时、序列化失败）都只记 WARN 并返回空列表，
**绝不让评论发不出去**。理由同 ADR 0009：评论能不能发出去，比 @ 准不准重要得多。

**② `mentions` 必须落库，不能只进事件**

事件只需要"通知谁"，而**读评论的人需要知道哪几个 @ 是可点的**。不落库就得让每个读者
重新解析，还会因为后来的改名/退社得出不同结论。

存的元素是 `{id, nickname}`——**带昵称快照**。正文里写的就是当时的名字；
对方改名后用当前昵称去匹配会落空，`@旧名` 会退化成死文字。

**③ 事务边界收窄到只剩本地 SQL**

`@` 解析要 1+N 次远程调用。原来它写在 `@Transactional` 里，会让数据库连接横跨
这些调用（每次 500ms 超时），并发一上来就耗光连接池。

改成 `TransactionTemplate` **显式**框住写入段——注意不能把 `@Transactional` 挪到本类的
另一个方法上：**同类自调用不走代理，注解会静默失效**，事务根本没开。

#### 「楼主」标记

评论区与回复里，帖子作者自己的评论会带一个浅灰「楼主」小标。

- 用模块内 context 传递 `postAuthorId`，不逐层传参：`CommentSection` → `TopLevelComment`
  → `ReplyList` → `ReplyItem` 四层，多一个参数会把每层签名挤满
- **浅灰不是蓝色**：蓝色在本项目里只表示"可点"，楼主标不可点
- `useContext` 必须在顶层无条件调用——写在 `&&` 右边会因为短路被跳过，
  渲染次数一变 hooks 顺序就变（`rules-of-hooks` 直接抓到了）

#### 已知限制

- **昵称带空格或标点时无法被 @**。昵称只校验了长度（2~32），没有字符集限制；而解析必须
  先靠正则找出候选边界，正则不可能在不知道完整昵称表的情况下判断"名字在哪结束"。
  `@张 三` 会被截成 `张`，匹配不到人，退化为普通文字。为了极少数带空格的昵称在评论
  写路径上多一次批量查询，不值得。
- **重名取 userId 最小的那个**。昵称没有唯一约束，这条是已定的规则，不是随机行为。
- **Markdown 代码块里的 `@` 也会被识别**。正文是纯文本，不做语法感知，已知取舍。

### P4.0 outbox 抽取（已完成）

P4 要让 content 发 `CommentCreated`，而 content 之前**一行 MQ 生产代码都没有**。
把 interaction 里跑通的 outbox 抽成 `services/kuaikan-common-outbox`，两个服务共用。

**为什么抽而不是复制**：这份代码的正确性全靠细节——`eventId` 必须与业务写入
同事务生成（重投时不变，是幂等的前提）、`payload` 是序列化快照投递时不回查业务表、
1s 轮询、指数退避、20 次放弃、原生 `rocketmq-client` 而非 starter
（starter 把"发消息"变成立即调用，而 outbox 要的是由轮询决定时机）。
复制第二份的那天起两边就会开始不一样。

三个刻意的设计选择：

| 选择 | 理由 |
|---|---|
| `kuaikan.outbox.enabled` **默认 false** | 不开只是不发事件；误开的代价是每秒扫一张不存在的表，日志刷屏还掩盖真错误 |
| namesrv 不在 `OutboxProperties` 里 | 统一取 `kuaikan.mq.namesrv-addr`，放两份就会出现"改了一个不生效"。`relay-interval` 同理，由 `@Scheduled` 直接读 Environment |
| **不在 auto-config 里替使用者做 Mapper 扫描** | `@MapperScan` 一旦出现就会关掉 MyBatis-Plus 的自动扫描（它带 `@ConditionalOnMissingBean(MapperScannerConfigurer.class)`），所以必须由服务自己显式列出两个包。漏了会在启动期报 `NoSuchBeanDefinition`，失败是响亮的；替使用者做反而把这条依赖关系变成隐式的 |

**每个服务在自己的 schema 里建自己的 `t_outbox`**（content 是 V4），
模块只给代码不给迁移脚本——outbox 必须与业务数据同库同事务，共用一张表就回到共享数据库了。

实测：评论一篇帖子 → `content.t_outbox` 出现 `status=0` 的行 → 几秒后 `status=1`；
点赞/取消赞的计数投影仍正常（重构没改行为，表结构、topic、事件载荷一个字没动）。

### 脚本基础设施：`check-scripts.mjs`

`$VAR` 后面紧跟中文时，macOS 的 bash 3.2 会把中文字节吞进变量名
（报 `USER_ID2：(unbound variable)`）。这个坑踩了三次——`verify-p1` 的 `USER_ID2`、
`verify.sh` 的 `expect_id`、`verify-p2` 的 `$a`——所以做成了会红的检查：

```
deploy/bin/check-scripts.mjs   →  verify-p2.sh 的 L1 调用
```

检查三条：`$VAR` 后紧跟非 ASCII 处必须写 `${VAR}`、必须 `set -u`、shebang 统一。

### 验收脚本的两条纪律

**① 破坏性层必须最后跑。** `verify-p2.sh` 的执行顺序是 L1 → L2 → L3 → L5 → L4。
L4 会真的 stop 服务，被 kill 过的服务之后 10 分钟内持续写 ERROR，
而 P0 有一条"近 10 分钟无 ERROR"的断言——先破坏再回归 = 让回归必然失败。

**② L4 停掉的服务必须有兜底重启。** 用 `COMMUNITY_STOPPED` 标记，
在 `trap cleanup EXIT` 里无条件拉起。曾经因为脚本在中途报错退出，
community-service 被留在停止状态——**一个能把环境停掉的验收脚本，比没有验收脚本更糟**。

配套地，`verify.sh` 增加了显式的 `--skip-log-check`（只有 verify-p2 的 L5 用）。
用开关而不是往 `NOISE` 正则里加例外：后者会把真正的回归一起放过。

### 视觉与信息架构（P3 之后的打磨）

打样见 [`design/proto/app.html`](./design/proto/app.html)（自包含，可直接打开）。
实现过程中沉淀了四条规矩。

#### 令牌集中在 `web/src/styles/index.css`

7 档字号 / 4 档圆角 / 3 档阴影 / 3 档动效时长 + 一条缓动。
**字号不许超过 7 档**——想用第 8 种，说明层级设计有问题。

**正文字体是系统无衬线，不是等宽。** 之前 body 用的是
`ui-monospace, …, PingFang SC, monospace`，用它排中文正文是最伤阅读体验的一条。

#### 分区靠 1px hairline + 留白，不靠卡片

产品页面（帖子详情、社群概览、我的、登录、发帖、建社群）全部去掉了 `Card`。
卡片多了立刻显廉价，而 hairline + 留白能同时做到"有分区"和"不抢注意力"。
`/test` 诊断台仍然用卡片——那是仪表盘，不是产品页。

#### 信息的可达性决定它放在哪

| 位置 | 放什么 | 理由 |
|---|---|---|
| 顶栏主导航 | 首页 / 社群 / 关注 / 热榜 / 搜索 | 需要"随时可达"的场景切换 |
| 顶栏右侧 | 消息（带未读数）、头像昵称 | 需要随时看一眼的状态 |
| 点击昵称 | 我的 | **不占顶栏**：顶栏是最贵的位置，我的不是高频入口 |
| 底部 tab（窄屏） | 五个主导航 | 390px 放不下五个横排，而横向滚动条一律不要 |

#### 搜素是全屏层、消息是抽屉

- 搜索是**瞬时任务**，不该丢掉当前上下文 → 全屏覆盖层
- 消息是**读帖子时的旁支** → 右侧抽屉，四分类 tab
- 社群切换是**高频的"找并点"** → 底部弹窗 + 2 列大卡片
  （下拉菜单一行放不下头像/成员数，社群多了要滑很久还容易误触）

#### 正文渲染 Markdown 的安全边界

第一版正文是纯文本 + `whitespace-pre-wrap`，注释里写的理由是
「引入解析器 + 消毒是全新的 XSS 面」。顾虑成立，但结论错了。

用 `react-markdown` + `remark-gfm`，**不启用 `rehype-raw`**：
默认把 HTML 当纯文本，`<script>` / `<img onerror>` 不会变成 DOM 节点。
所以"不做 Markdown"和"引入 XSS 面"之间没有必然联系——**是 `rehype-raw` 引入的，不是 Markdown 引入的**。

真正的风险变成了「后来有人觉得 HTML 支持挺方便，加上 rehype-raw」。
这条禁令写在组件注释里。真需要 HTML 时必须配 `rehype-sanitize` 并重新评估白名单。

#### 示例数据（`deploy/bin/seed-demo.sh`）

冷启动时只有 1 个社群 2 篇帖子，界面看起来"空得没做完"——**没法判断排版密度、
列表节奏、评论区层级是否成立**。所以有一批示例数据：

| 项 | 内容 |
|---|---|
| 账号 | `demo+{linjian,xiaoman,kevin,acha,laobai}@kuaikan.test` / `DemoPassw0rd!` |
| 社群 | 前端周刊 / Rust 中文 / 摄影与器材 / 厨房实验 / TypeScript 中文 |
| 内容 | 16 篇帖子（每篇 2~4 段真实内容）、49 条评论（含楼中楼）、63 次点赞与收藏 |

**必须走真实接口写入，不能直插数据库**：否则计数投影、outbox、事件消费整条链路
都没有被跑过，示例数据的计数会是错的，反而掩盖问题。

**时间戳事后回填**：社群 30~40 天前，帖子按 id 顺序每篇往前推 7 小时（覆盖约 5 天），
评论落在自己帖子之后 35~125 分钟。不回填的话所有内容都是"刚刚"，
列表看起来像刚灌进去的。

**造数据时要遵守真实规则**：第一版有 4 条 `41004`，因为让非成员去评论、去发帖。
规则是对的，改数据不改规则。

`--clean` 一条命令删干净（按社群名 + `demo+%` 邮箱前缀），不影响真实内容。

#### 一处必须靠"同视角截图对比"才能发现的差距

第一版实现上线后，观感与打样**完全是两个物种**。原因是布局外壳，不是字体：

| 项 | 打样 | 第一版实现 |
|---|---|---|
| 容器 | 1200px 居中 | 贴左、无限宽 → 右栏内容被推到很右，两栏之间空一大块 |
| 外壳 | 无边框 | 还留着 `rounded-lg border`（卡片残留） |
| 高度 | `calc(100vh - 顶栏)` | 写死 `7rem` 的估算值 |
| 左栏分组 | 「选择社群」「帖子」两个小标题 | 换 switcher 时丢了 → 只剩"一个下拉框 + 一堆文字" |
| 正文栏宽 | 640px | **552px**（padding 写在了 `max-w` 的盒子里边） |

**教训：视觉验收要拿同视角截图并排看，不能只靠"读代码觉得对"。**
这五处问题 typecheck / lint / build / e2e 全绿——它们只验证行为，不验证长相。

#### 三个只有真跑浏览器才能发现的坑

**① `text-background` 这个类 Tailwind 根本没生成。**
`--text-*` 是字号命名空间，与颜色 `--color-background` 撞了，Tailwind 丢弃了它。
改用 `text-white`。

**② twMerge 把自定义字号当成颜色组，静默删掉 `text-white`。**
`bg-foreground text-white … text-aux` 这串类里，twMerge 不认识 `text-aux`
（我们自定义的档位），把它归到颜色组 → 与 `text-white` 冲突 → 后者胜出
→ 白色文字被删除 → **黑底黑字，而 typecheck / lint / build 全绿**。
修法是在 `shared/lib/cn.ts` 用 `extendTailwindMerge` 注册那 7 个档位。

**③ 底部弹窗在 1280 宽下横跨整屏**，看起来像横幅而不是卡片。限宽 40rem 居中。

#### 没有素材也要有视觉重量

我们没有插画和产品图，所以视觉重量由**排版、留白、以及内容本身**承担。
头像没有图时用柔和渐变 + 首字（而不是灰圆点）——列表里的色块节奏是唯一的"装饰"。

#### P6 视觉翻新：两套语言（营销页 / 产品页）

打样与方案见 [`design/p6-ui-refresh.md`](./design/p6-ui-refresh.md)。落地后有五条事实：

| 项 | 事实 |
|---|---|
| 栏宽 | 产品页一律 `mx-auto w-full max-w-[980px] px-6`，与顶栏内壳**同一份**类；社群双栏也是 980（左栏 272），不再用 1200 |
| inset grouped 需要底色 | `Group` 是白面，所以用它的页面底色必须是 `bg-surface`（#f5f5f7）。白底页面用 Group = 分组看不见，只剩一排内缩 hairline |
| 浅底页要撑满视口 | 带 `bg-surface` 的页容器必须带 `min-h-[calc(100vh-var(--topbar-h))]`，否则内容短时页脚上方会露出一条白 |
| 营销色带 | 浅底 hero（未登录首页）+ 全宽 `bg-ink` 深色带；深色带上的数字**只来自已加载的接口**（现在只有社群数），数据没到就整块不渲染 |
| 渐显 | 统一用 `@utility hero-in` + 内联 `--hero-delay` 错开（80ms 一档），`prefers-reduced-motion` 下置空 |

**列表行的 hairline 挂在 `<li>` 上，不挂在 `<a>` 上。** `last:after:hidden` 判断的是
"同一父元素下的最后一个子元素"——挂在 `<a>` 上时每个 `<a>` 都是 `<li>` 的唯一子元素，
于是**每一行都被当成最后一行**，线全消失。所以 `groupRowClass()` 用在 `<li>` 上，
`<a>`/`<button>` 放在里面当内容（`hover:bg-fill` 由 `<li>` 承担，整行可点区域一致）。

#### S3 沉淀：帖子详情 / 评论 / 我的 / 用户主页 / 登录注册 / 空态

| 项 | 事实 |
|---|---|
| 阅读栏宽 | 帖子详情在社群右栏（980 − 272 = 708），内容列写 `max-w-[680px]` + `md:px-9`，实际正文约 636px（≈32 汉字/行） |
| 作者元信息行 | 从正文**下方**移到标题下方（读完标题就想知道是谁写的），一条 `border-b` 收口；互动条改用 `border-t`，不再出现两条相邻 hairline |
| 我的 | inset grouped 设置页：资料（`<dl>` + `groupRowClass()` 行，`profile` testid 在 `dl` 上）/ 退出登录 / 安全 / 我的收藏 / 登录设备各成一组，`GroupHeader` + `GroupFooter` 给说明文字 |
| 用户主页 | 大头像 80 + `text-title` 昵称 + 计数；四个 Tab 用 `Segmented`，**option 带可选 `testId`**（`user-tab-*` 是 e2e 依赖的，不能丢） |
| 表单 | 登录 / 注册不再用 `Card`：居中 400px 窄栏 + 共享 `Input`（`h-11`）+ `Button size="lg"` 实心胶囊。注册页原来的本地 `inputClass()` 已删除，错误态靠 `aria-invalid` + 校验文案 |
| 评论次动作 | `LikeButton` / `FavoriteButton` 加 `compact`（28px 高、`text-caption`），与「回复 / 删除 / 展开 N 条」的 28px 胶囊对齐；楼中楼引导线用 `border-border`（不是 strong），克制到几乎只是暗示 |
| 空态 | 404 / 错误边界用营销页语言（display 大标题 + 一句说明 + `size="lg"` 胶囊），根错误边界在 `RootLayout` 之外，自己 `min-h-screen` |
| 截图自检的两个坑 | ① `fullPage: true` 会把**关闭态**的底部弹窗一起截进页面底部，也会把运行中的 `hero-in` 定格在中间帧（按钮看起来半透明）——自检时注入 `visibility:hidden` / 动效时长 0；② 社群右栏是独立的 `overflow-y-auto` 容器，`fullPage` 截图里左栏内容会发虚，**这看着像缺陷但实际是截图行为**，要拿视口截图复核 |
| data 观察（2026-11） | demo 账号 `demo+linjian@` 名下累积了 **289 条登录设备记录**（历次 e2e 登录留下的），所以 `/me` 的 fullPage 高度约 2 万像素。这是真实数据，不清理、也不在页面上截断（截断会变成行为变更） |

### P3.2 点赞 + 收藏（已完成）

interaction-service 从零建起数据层，`t_interaction` + `t_outbox`；
content 侧 `t_consume_log` + 消费投影 + 对账。

#### 取消点赞是**物理删**，和加入社群的软删相反

```
加入社群：软删 —— 唯一键要表达"退出过"，member_count 的增减靠状态判断
点赞：  物理删 —— 接口语义是"设为已赞/未赞"，"没有这一行"就是唯一的事实
```

**接口语义是「设为某状态」而不是「翻转」**，这是幂等的根本：

| 操作 | SQL | affectedRows | 是否产生事件 |
|---|---|---|---|
| 首次点赞 | `INSERT IGNORE` | 1 | 发 ADDED |
| 重复点赞 | `INSERT IGNORE` | 0 | **不发** |
| 取消（赞过） | `DELETE` | 1 | 发 REMOVED |
| 取消（没赞过） | `DELETE` | 0 | **不发** |

重复点赞因此**根本不产生第二个事件**，消费侧连去重都不需要。

#### outbox 在事务内写，发 MQ 由轮询负责

```
✅ 同一个本地事务：写 t_interaction + 写 t_outbox
   → 事务提交 = 事件一定被记住
   → OutboxRelay 每秒轮询投递，失败指数退避，重试 20 次后放弃
```

**不做"提交后立即发"**：那要两套代码路径（立即发 + 轮询兜底），而轮询最坏延迟 1 秒，
远小于计数允许的 5 秒滞后。一条路径、可测、进程崩溃也不丢。

重试上限 + 对账兜底才构成完整答案——放弃之后事件就真丢了，只有对账能修。

#### 对账必须由 content 发起、向 interaction 要真值

第一版我写的是"content 直接 `UPDATE ... JOIN t_interaction`"——**做不到**：
ADR 0006 规定一库一账号，content 对 interaction 的库没有任何权限。

改成：

```
content 遍历自己的全部帖子/评论（按 id 游标分页）
  → GET /internal/counts?targets=post:1,comment:2   （interaction 提供真值）
  → 覆盖写 like_count / favorite_count
```

**必须遍历自己全部的目标**，不能只问"有互动的那些"——`GROUP BY` 天然不返回计数为 0 的目标，
而"点赞全取消后计数卡在旧值"恰恰是最常见、也最需要修的情况。

#### 点赞**依赖** content 的目标校验（方案 A）

早期笔记里写过"点赞不依赖 content 的可用性"，**那是错的**。点赞前要问
`/internal/targets`"这个目标存在吗、作者是谁"：不校验就会给不存在的目标写垃圾事实
（对账也无从清理），而事件载荷里的 `targetOwnerId`（P4 的通知需要）只有 content 知道。

代价是 content 挂掉时全站点不了赞。这是有意的取舍——那时站点主要功能本来也不可用了。

L4 因此断言的是**失败必须明确且快速**（`50300`、5 秒内返回），不是 500、不是挂住。

#### topic 必须在服务启动之前就存在

实测：消费者在 topic 存在之前订阅，**之后不会自己拿到路由**。interaction 发出第一条事件时
broker 自动创建了 topic，但先启动的 content 消费者一直没消费，重启后才把积压的消息读走。

第一次上线时这就是"点赞了但计数永远不动"，而且所有接口都返回成功，从外面看不出问题。
所以有了 `deploy/bin/init-topics.sh`（幂等 `updateTopic`），**topic 列表要与 `Topics.java` 同步**。

#### 三层幂等，各有各的位置

| 层 | 位置 | 挡什么 |
|---|---|---|
| 唯一键 + affectedRows | interaction 写事实 | 重复点赞（连事件都不产生） |
| `t_consume_log(event_id, consumer)` | content 消费 | 重复投递（MQ 是 at-least-once，这是必然事件） |
| 对账 | content 定时任务 | 事件被放弃、消费逻辑 bug、手工改库 |

**去重记录与计数更新必须同事务**：先改计数再记日志，中间崩溃重投会 +2。

### P3.1 评论（已完成）

`t_comment`（Flyway V2）+ `ALTER t_post` 补三个计数列、发评论、一级列表、回复列表、
删除自己的评论、前端评论区。

#### 三个"回复"字段连起来是一句话

```
root_comment_id / reply_to_comment_id / reply_to_user_id
→ 属于哪个主楼、回复的是哪条评论、回复给谁
```

**叫 `reply_to_comment_id` 而不是 `parent_id`**：`parent_id` 描述结构（树里的父节点），
而我们的展示是**两级平铺**——C 回复 B，但 UI 上 C 和 B 平级。叫 `parent_id` 会让
人第一反应写递归渲染，而正确做法是按 `root_comment_id` 一次查平。**名字在诱导错误的实现。**

#### `reply_count` 是后代总数，不是直接子节点数

architecture §7 原文写的是"直接子节点数"。但两级平铺下，用户看到的
"展开 N 条回复"里的 N 必须等于展开后出现的条数：

```
A 有直接回复 B、C，B 下面还有 D
直接子节点数 = 2 → 显示"展开 2 条"但展开后有 3 条   ✗
后代总数    = 3 → 显示与内容一致                    ✓
```

由此 `post.comment_count` 也自洽：`Σ(一级评论的 reply_count) + 一级评论数 = comment_count`。

#### tombstone 不是一律软删

| 情况 | 做法 |
|---|---|
| 有回复的评论被删 | 软删（`status=0`、`body=''`），保留行——否则子回复的 `root_comment_id` 变孤儿 |
| 没有回复的评论被删 | **物理删**——留一行"该评论已删除"的空壳没有意义 |

由此守住一条不变量：**`status=0` 的评论一定有回复**。于是列表查询完全不用过滤 `status`，
索引也不必带它。

**连带清理**：删掉最后一条回复时，若主楼是 tombstone 且已无回复，主楼一并物理删除。
不加这一步，不变量会被破坏，列表里会冒出空壳。

#### 权限

| 操作 | 规则 |
|---|---|
| 看评论 | 游客可读 |
| 发评论 / 回复 | **必须是社群成员**（`41004`），复用 P2.3 的 `/internal/memberships` |
| 删除评论 | **只能删自己的**（别人删 → `40300`） |

回复还校验"父评论属于同一个帖子"——否则用 A 帖的评论 id 往 B 帖插回复，
`root_comment_id` 会跨帖，列表查询就串了。

#### 网关配置改了要重建镜像

`application.yml` 是打进镜像的。P3.0 加了评论区的两条放行正则后，**没有重建网关镜像**，
于是 `GET /posts/{id}/comments` 一直 401——而 `check-openapi` 是绿的（它读文件，不读运行态）。

**改动网关配置后必须 `docker compose up -d --build gateway`。** 这类"检查绿、运行红"的
组合最容易误判成业务 bug。

### P3.0 契约闸门（已完成）

P3.0 **只冻结契约，不建表、不写端点**。设计见 [`design/p3-interaction.md`](./design/p3-interaction.md)，
计数一致性的取舍见 [ADR 0010](./adr/0010-count-consistency.md)。

#### 事件契约里两处容易被忽略的细节

**① 载荷里的 id 一律用 `String`。** web 层的 `JacksonConfig` 把 `Long` 序列化成字符串，
但 **MQ 序列化用的是 RocketMQ 自带的 ObjectMapper，不受那个配置影响**。
同一个 `Long` 在两处序列化成不同类型，而消费端反序列化失败是**运行时**才暴露的。
用 `String` 让载荷与序列化配置无关。

**② `targetOwnerId` 现在就要带上。** content 侧的计数用不到它，
但 P4 的"有人赞了你"需要。事件不可变，现在不带以后就只能换 topic。

#### 点赞与收藏共用一个 topic

`kuaikan_interaction_changed`，靠载荷里的 `kind` 与 `change` 区分四种情况。

理由：它们的**消费边界相同**（content 两者都消费，notification 只消费 `LIKE+ADDED`）。
拆成四个 topic 只会让消费方多订阅几份，几乎没有收益。

#### 评论事件 P3 不发

评论数在 content 的本地事务里就算完了，P3 没有任何消费者。
等 P4 真正需要（通知）、P6 需要（索引）时再冻结那个契约——
不为没人消费的东西先写规格。

#### P3 的计数一致性边界

| 计数 | 一致性 | 为什么 |
|---|---|---|
| 评论数 / 回复数 / 成员数 | **强一致** | 事实与计数同库，同一本地事务 |
| 点赞数 / 收藏数 | **最终一致 ≤5s** | 强一致只能靠 interaction 同步调 content，而 content 挂掉时全站点不了赞 |

对账不是独立阶段，它是 P3.2 完成定义的一部分：没有对账，一次丢事件就是永久错误。

### P2.4 读路径与双栏（已完成）

`GET /api/content/posts?communityId=&sort=new&cursor=&limit=`，以及前端的双栏布局。

#### 游标分页的正确性靠什么

```sql
WHERE community_id = ? AND status = 1
  AND (created_at, id) < (?, ?)
ORDER BY created_at DESC, id DESC
LIMIT ?
```

- **行值比较**而不是 `created_at < ? OR (created_at = ? AND id < ?)`：前者能直接走
  `idx_community_created`，后者在优化器眼里是不等值组合，容易退化成额外排序
- **复合键**：单列 `created_at` 在并发发帖撞同一毫秒时会重复或跳过
- **多取一条**（`limit + 1`）判断有没有下一页，省掉一次 count

`verify-p2.sh` 有一条专造这个场景的断言：发 25 帖 → 拉第一页 → **中途再插 3 帖** →
用第一页的游标拉第二页 → 断言与第一页零重复。offset 分页在这里必然重复。

#### 每个列表的游标排序标记必须不同

`community-new`（社群列表）/ `post-new`（帖子列表）/ `mine`（我加入的社群）。

共用标记的话，把一个列表的游标喂给另一个列表会被**静默解析**成错误结果。
分开之后跨列表复用会明确返回 `40010 游标与排序方式不匹配`，有断言守着。

#### `sort` 只实现 `new`，其他值明确拒绝

`sort=hot` 返回 `40010` 而不是静默降级。静默降级会把 bug 藏起来——
P5 上线热度排序时无法证明它真的生效了。

#### 双栏：URL 才是状态

`/c/:name` 是 layout route：`index` → 社群概览（右栏空态），`p/:postId` → 帖子正文。

右栏内容由**路由**决定，不用 `useState`。否则失去分享链接、后退键、刷新保持、
`cmd+click` 开新标签。

- 左栏 320px，右栏自适应；两栏各自滚动，页面本身不滚
- 高度写的是 `calc(100vh - 7rem)`——那是 header + main 内边距的**估算值**，
  改头部高度时要跟着改（算多了多一条细滚动条，算少了列表底部被切掉，两种都能一眼看出来）
- **窄屏（<768px）只显示一栏**，按 index/详情切换显示哪栏。路由不变

#### 社群切换器拆成两个东西

| 需求 | 形态 |
|---|---|
| 我加入的社群（少量、高频切换） | 常驻列表 |
| 全量社群（搜索定位） | 可搜索下拉 |

不用横向滚动条：不可发现、不可扩展、无障碍差。

#### 加载更多必须用 useInfiniteQuery

原来手写"游标数组 + 多次 useQuery"，每页是一个独立 query，`data` 只包含**最后一页**
——于是加载更多把 20 条**替换**成了第 2 页的 5 条。

**这个 bug 是 L3 浏览器验收抓到的**（滚到底后条数从 20 掉到 5），
HTTP 层的分页断言完全看不出来。这是"L3 只测必须用浏览器才能验的东西"的正面例子。

#### L4 收尾要清掉自己的日志噪音

L4 故意停服务，被影响的三个容器必然写 ERROR；而 P0 有一条"近 10 分钟无 ERROR"
的断言，于是**紧接着的下一次验收必然失败**，哪怕只跑 P0.5。

现在 L4 收尾时 `truncate -s 0` 掉它影响到的三个容器的日志。
清掉自己的痕迹是 L4 的责任——否则每一次连跑都会因为上一轮的故意破坏而失败，
那种红最难排查。

### P2.3 发帖（已完成）

`POST /api/content/posts`、`GET /api/content/posts/{id}`、
`GET /internal/memberships`（community）、`GET /api/user/users?ids=`（user）。

#### t_post 里没有的东西比有的更重要

| 没有 | 理由 |
|---|---|
| 作者昵称/头像 | 存快照会让**发帖依赖 user-service 的同步可用性**（ADR 0009） |
| 计数列 | P2 没有写入者；口径（comment_count 含不含 tombstone？）要 P3 才定 |
| slug | 标题会变、会重复、会很长；帖子用 id 做 URL |

也**不做 `view_count`**：最容易被刷的计数，又必须配一套对账，收益远小于维护成本。

#### 发帖是唯一依赖 community-service 的写路径

```
content-service 发帖前 → GET /internal/memberships?communityId=&userId=
```

身份**显式传参**（ADR 0008），超时 500ms，失败一律 `50300`，**不重试**——重试会把
500ms 变成 1.5s，而后端不可用时重试收益为零、代价是多占两倍线程。

内部接口用 `{exists, member, role}` 正常返回表达两种"不满足"，**不用异常跨服务传错误码**。
它回答的是"是什么"，不是"做什么"，所以总是成功返回。

`kill community-service` 的实测结果：发帖 `50300` 且 **1 秒内返回**，同时读帖子详情仍 `200`。
这条对照就是 ADR 0009 边界的证明，已写进 `verify-p2.sh` 的 L4。

#### 批量作者摘要：新开的公网可见面

`GET /api/user/users?ids=1,2,3`，游客可读。三条约束写死在实现里：

1. **只返回 `userId` / `nickname` / `avatarUrl`** —— 不给 email（撞库）、
   不给 status（泄露封禁）、不给时间戳（推断注册/活跃）
2. **单次最多 100 个 id** —— 它长得像"用户目录"，不设上限等于开放拖库
3. **不存在的 id 直接不返回**，调用方降级成"已注销用户"

#### operationId 必须显式命名

community 与 content 都有 `create` / `detail` → 前端 `typed.ts` 交叉合并后**静默指向
其中一个**（两个形状兼容时 TypeScript 照常编译通过）。已全部改成自带领域前缀的名字：
`listCommunities` / `createCommunity` / `getCommunity` / `joinCommunity` /
`leaveCommunity` / `listMyCommunities` / `getMembership` / `createPost` / `getPost` /
`batchUserSummaries`。

**新增端点必须显式写 `@Operation(operationId = ...)`**，不靠方法名兜底。

#### `check-openapi.mjs` 的模板路径问题

它原来拿 spec 的**模板路径**（`/posts/{postId}`）去匹配网关正则，于是
`^/api/content/posts/[0-9]+$` 这种"只认数字 id"的精确规则永远判为不覆盖——
而我们刻意写得最严的恰恰是这种。

改成先把模板参数替换成代表性取值（数字 / 字母 / 连字符）再匹配。
这是启发式：拦的是"忘了加条目 / 方法写错"，不是证明正则等价。

### P2.2 加入社群（已完成）

`POST|DELETE /api/community/communities/{name}/membership`（都幂等）、`GET /mine`。

#### member_count 的三条规矩

1. **唯一写入者是 community-service，与成员行同一本地事务**，不跨服务不发事件。
2. **只用相对更新**：`UPDATE ... SET member_count = member_count + 1`。先读再写在
   并发下会丢更新（两个请求都读到 5、都写 6，实际加进来 2 个人）。
3. **要不要 ±1 由 affectedRows 决定**，不是"成功就加"。

#### 成员变更事务先锁社群行（否则并发死锁）

加入流程是"改成员行 + 改 member_count"两条语句，第一步是 insert 成员行。
若该行已存在，insert 因唯一键失败，**InnoDB 会在失败的索引记录上留下共享锁**；
两个并发事务各持 S 锁、又都想升级成 X 锁 → 死锁。

现场：10 个并发加入报 `DeadlockLoserDataAccessException ... revive`。

解法不是加重试，而是**给所有成员变更事务一个统一的、最先获取的锁点**：
`select ... FOR UPDATE` 锁住社群行。同一社群的加入/退出被串行化，锁顺序固定
就不会成环。加入是低频操作，串行化的代价可以忽略。

#### 加入：insert 优先，撞唯一键就复活

```
insert 成功                      → +1（新成员）
DuplicateKeyException → revive() → +1（原 status=0，复活）
                       revive()=0 →  0（本来就 active）
```

**没用一条 `ON DUPLICATE KEY UPDATE`。** 那条写法要求自己先分配雪花 id，
于是得注入 `IdentifierGenerator`——而它挂在 MyBatis-Plus 的 GlobalConfig 上，
不一定以 bean 暴露；更关键的是**自己生成 id 会绕开 compose 里按服务分配的
`ID_WORKER_ID`**，而 worker-id 冲突要等到写入时才暴露。

让 `BaseMapper.insert` 分配 id，等于沿用了服务级配置。并发仍由唯一键裁判：
两个请求同时加入，一个 insert 成功，另一个撞键后走 revive 返回 0，不重复计数。
`verify-p2.sh` 里有 10 并发加入只 +1 的断言。

#### 退出：只有 affected=1 才 -1

`UPDATE ... SET status=0 WHERE ... AND status=1`，返回 1 才是真的从"在社"变"已退出"。
重复退出返回 0，不扣计数。

#### 所有者不能退出（41005）

退出后会变成"不是成员的所有者"：不能发帖、社群也没人管。转让能力在 P7，
这是 P2 的已知缺口——中间这段时间只能由管理员改库。

#### /mine 放在 /mine 而不是 /communities/mine

社群名就是标识。如果有人把社群叫作 `mine`（或 `new`），
`/communities/mine` 会同时是"我的社群"和"那个社群"，只能靠路由优先级决定谁赢——
那是个没人会记得的陷阱。放在 `/mine` 之后，`/communities/{name}` 的命名空间就是干净的。

排序以**成员行的 joined_at** 为准（不是社群创建时间）："我刚加的"应该排在前面。
游标里存成员行 id，与社群列表的游标含义不同，所以两者的排序标记也不同。

#### 加入状态从 /mine 推导，不在详情里

公开详情没有 `viewer*` 字段（放行 = 匿名，见 P2.1）。所以前端用 `/mine` 判断
"加没加入"。**建社群后必须失效 `/mine` 缓存**——创建者同时也是第一个成员，
漏了会让刚建完的社群页显示"加入社群"（浏览器验收发现的）。

### P2.1 社群（已完成）

#### 社群名就是标识，没有 slug

```
name     = 展示名，用户输入原文（trim 后），创建后不可改
name_key = 规范化唯一键，系统生成：NFKC + trim + toLowerCase + 连续空白转 "-"
URL      = /c/{name_key}
```

用户只填名字和简介，其他什么都不用管。重名返回 `41002`。

**校验顺序是硬要求：先 NFKC 折叠，再校验字符集。** 如果先按 ASCII 校验原始名称，
全角输入（`ＡＢＣ`）会被 `40010` 拒掉，NFKC 就成了死代码。现在 `ＡＢＣ` 能建，
且与 `ABC` 视为同名——`verify-p2.sh` 有断言守着。

**社群名创建后不可改**：名字成了 URL，改名等于让所有旧链接失效。贴吧与 Reddit 同规则。

#### 所有者是社群的属性，管理员是成员的身份

| 概念 | 存在哪 | 数量 |
|---|---|---|
| 所有者 | `t_community.owner_id` | 每个社群恰好一个 |
| 管理员 | `t_community_member.role = 1` | 可多个（P7 才有写入者） |

不用 `role = OWNER`：MySQL 没有"每社群只能有一行 owner"的部分唯一索引，那份唯一性
只能靠应用层保证，而 `owner_id` 是单列，天然唯一。所有者也是成员（建社群时同一事务
插 member 行）。

#### 建社群 = 建社群 + 成为第一个成员

`t_community` 与 `t_community_member` 必须**同一刀引入**：没有成员表就表达不了创建者，
`member_count` 也对不上。三件事在同一个本地事务里。

#### 网关放行规则必须是 (方法, 路径)

这条是 P2.1 踩出来的。原来只按路径匹配，于是 `GET /communities`（公开）把
`POST /communities`（需要登录）也一起放行了——网关走"放行分支"、跳过身份注入，
下游 `requireUserId()` 抛 401。**症状是"带着 token 反而说没登录"**，极易误判成
token 问题。

现在规则格式是 `<METHOD> <路径或正则>`，方法位写 `*` 表示任意方法；格式错误
**在网关启动时抛异常**（一条写错的放行规则意味着某端点悄悄对全网开放，
必须部署时就炸）。`PublicEndpointRules` 负责解析与预编译。

P2.3 的 `/posts`（GET 公开 + POST 需要登录）会再验证一次这套机制。

#### 公开端点上一律匿名

网关的放行分支**永远剥离身份**，所以公开 endpoint 上 `UserContext.userId()` 恒为 null。
原打算在社群详情里带 `viewerJoined` 省一个请求，做不到；与其把网关改成
"公开路径吞掉验签失败"（多一条难测的分支），不如保持一条无例外的规则：
**放行 = 匿名，永远。**"我加没加入"由 P2.2 的 `/mine` 回答。

#### 三次踩到同一个坑：跨服务共用的 Web 设施必须在 common-web

| 设施 | 原本只在 | 后果 |
|---|---|---|
| `MybatisAuditHandler` | user-service | 新服务插入后实体上 `createdAt` 为 null |
| `GlobalExceptionHandler` | user-service | **所有 BizException 漏成 Spring 默认 500 页面**，前端拿不到 code |
| `JacksonConfig` / `OpenApiConfig` | 已在 common-web | — |

后两者现在都在 `kuaikan-common-web`，由 `WebAutoConfiguration` / 独立 AutoConfiguration
以 `@Bean` 注册（它们不在各服务的 `@ComponentScan` 包下，光有注解扫不到）。
**新增服务时先确认这三样是否已生效**，否则会以"静默失效"的方式重犯。

#### Jackson 只把包装类型 Long 转成字符串

新规矩：**`Long`（包装）= 可能是 ID → 字符串；`long`（原始）= 计数/时长 → 数字。**

一开始两者都转，于是 `memberCount`、`expiresIn` 在 JSON 里是 `"1"`，
而 OpenAPI 契约写 `integer` —— 生成的 TS 类型说 number、实际拿到 string，
前端任何算术都会静默出错。

#### 审计时间戳截到毫秒

库里是 `DATETIME(3)`，`LocalDateTime.now()` 带纳秒。不截断的话，
"创建接口返回的 `createdAt`"是 `...646746906`、"详情读回来的"是 `...647`，
同一个字段两种格式。

### P2.0 契约闸门（已完成）

P2 有 11 个端点、2 个新 schema、3 个服务同时改。P2.0 **不写任何业务代码**，
只把"事后改要返工一大片"的四样东西冻结，并让冻结**可执行**。

| 冻结项 | 改错的代价 |
|---|---|
| content 用 `communityId` 还是 `slug` | 决定有没有跨服务读依赖，改要动服务边界 |
| 游标形状 + 排序版本位 | 改要动 SQL、索引、前后端 |
| 错误码编号与 HTTP 映射 | 改要动三方（JSON / Java / 前端表）+ 已有断言 |
| operationId 跨服务命名 | 改会**静默**破坏前端类型 |

#### 错误码 15 → 19

`41001 COMMUNITY_NOT_FOUND`(404) / `41002 COMMUNITY_SLUG_TAKEN`(409) /
`41004 NOT_MEMBER`(200) / `42001 POST_NOT_FOUND`(404)。

**没有"已是成员"这个码**：加入/退出都设计成幂等成功，幂等用
`INSERT … ON DUPLICATE KEY UPDATE` + 判 `affectedRows`（与 P3 消费幂等同一手法）。

⚠️ `ErrorHttpStatus.SPECIAL` 必须用 `Map.ofEntries` 而不是 `Map.of`——
`Map.of` 的参数上限就是 **10 对**，P1 结束时正好 10 个，加两个会直接编译失败，
且报错信息指向不到原因。

#### `@PublicEndpoint` + 全局 `bearerAuth`

`kuaikan-common-web` 里的 `OpenApiConfig` 给所有服务统一声明 `bearerAuth` 作为全局安全要求，
被 `@PublicEndpoint` 标记的端点则显式清空成 `security: []`。

这样"哪些端点对游客开放"从**只在网关 YAML 里的一份手抄清单**，变成
**controller 上声明 + spec 里可见 + 脚本可比对**。没有全局 `bearerAuth` 时
`security: []` 毫无意义，白名单也就失去了可比对的对手。

springdoc 在 `kuaikan-common-web` 里是 `optional` 依赖 + `@ConditionalOnClass`，
不引入 springdoc 的服务（gateway）不会因此启动失败。

#### `check-openapi.mjs` 三条检查

| 检查 | 防的是什么 |
|---|---|
| operationId 跨服务唯一 | `typed.ts` 用交叉类型合并 7 个服务的 `operations`；同名会被合并成 `A & B`，两个形状兼容时 **TypeScript 照常编译通过**，类型却悄悄指到另一个服务 |
| `security: []` 端点 ⊆ 网关白名单 | 漏配白名单 = 游客拿到 401，且要等到浏览器验收才发现 |
| 白名单精确条目必须存在 | 防白名单腐化（端点改名/删除，白名单还留着） |

**上线第一天就抓到两个真实冲突**：`ping` 在 7 个服务里重名、`mqStatus` 在 2 个服务里重名。
已全部改成 `<service>Ping` / `<service>MqStatus` 形式。

三条检查都**验证过能红**（删白名单条目 → 报"公开端点未被覆盖"；加假条目 → 报"白名单已腐化"；制造 opId 冲突 → 报重复）。不能失败的断言不是断言。

通配白名单（`^/api/[^/]+/ping(/.*)?$`）不做存在性校验，但每次运行都**列出来**——
那是 P1 的已知债务，藏起来比列出来更糟。

#### 删除 frontend mock 基座

P1.0 起的 `web/src/shared/api/mock/`（221 行 + `__KUIKAN_API_MOCK__` define + 全局声明）已删除。

mock 的收益是**并行开发**（前端不等后端），而本项目是单人开发、后端只能跑在服务器上，
没有并行可言。成本则是维护第二套实现，P2 要再加 11 个端点。
前端本地开发循环由 `vite.config.ts` 的 proxy 保证（早已配好，直连线上真后端）。

副作用为零：生产构建本来就把 mock 整块摇掉了，删除前后 bundle 哈希相同。

### 个人资料（P1.6）

`PATCH /api/user/auth/me`，body `{nickname?, avatarUrl?}`，部分更新。

| 约定 | 值 |
|---|---|
| 目标用户 | 来自 `UserContext`，**不接受调用方传 userId**（否则能改别人） |
| 头像 | 只接受 `^https?://`，≤255；上传留到 P7 的 MinIO |
| 清空头像 | 传**空字符串**（JSON 的 null 与字段缺失无法区分） |
| 昵称 | 2~32，不允许空 |
| 写库方式 | `UpdateWrapper` 而非 `updateById`（后者忽略 null，清空会变成不改） |

**改昵称不需要重新登录**：token 里只有 `sub`/`jti`/`roles`，没有昵称。
这是"token 不放会变的数据"那个决定的直接收益，`verify-p1.sh` 有断言守着它。

**改昵称在全站立即生效**：帖子与评论**不存作者信息快照**，只存 `author_id`，
昵称头像由前端用批量接口现取（ADR 0009）。所以 P1.6 改完昵称，历史帖子也显示新昵称。

> 这条曾经写成"会冗余存快照"，P2.0 设计时推翻了：快照会让**发帖**依赖
> user-service 的同步可用性。等 P2 之后给用户摘要加缓存时，改昵称必须触发缓存失效。

### P1 验收（已完成）

`deploy/bin/verify-p1.sh`，退出码 0 即通过。**33 条自动断言 + 3 条人工**。

| 层 | 内容 | 条数 |
|---|---|---|
| L1 契约与构建 | 错误码三方一致 / spec 与类型无漂移 / typecheck / build | 4 |
| L2 后端 HTTP | 注册开关、防枚举、cookie 属性、信任边界、typ 校验、网关注入、refresh 轮换与宽限期、资料编辑、登出即时失效 | 19 |
| L3 浏览器 | 守卫、登录、静默续期、不闪登录页、存储无 token、cookie 属性、登出 | 9 |
| L4 破坏性动作 | kick / ban / unban（经 SSH 调 `/internal/admin`） | 6 |
| L5 回归 | `verify.sh`（P0）+ `verify-p05.sh`（P0.5） | 2 |

`--fast` 跳过浏览器层与破坏性动作。

测试夹具：每次运行创建一个 `e2e+p<时间戳>@kuaikan.test` 临时账号
（BCrypt 哈希内嵌，固定测试密码 `E2eFixture-Passw0rd`），`trap EXIT` 时删除
用户、refresh 行与 Redis 键，不留脏数据。

### 已知债务：refresh 行无清理任务

`t_refresh_token` 目前只增不减。P1 开发期间一天的测试就积累了 137 行
（120 已吊销 / 4 已消费 / 13 活跃）。容量基线是 200 万级，短期无碍，
但上线前必须加清理任务：

```sql
DELETE FROM t_refresh_token
WHERE revoked_at IS NOT NULL OR consumed_at IS NOT NULL OR expires_at < NOW();
```

建议挂在 XXL-Job 每日执行（与 P7 的消息归档、已删帖清理同一个任务组）。

### 服务间身份传递（ADR 0008）

**`UserContext` 只在"用户直接请求的服务"里有效。** 服务间调用不传播身份，内部接口用显式参数：

```
content-service → community-service
  GET /internal/memberships?communityId=1&userIds=1,2,3      ← 身份是参数，不是 header
```

理由：ADR 0005 已决定读路径由前端并发聚合，服务间同步调用本来就少；剩下的内部调用是
"业务对业务"，身份作为参数比作为隐式上下文更明确、更好调试，且可检查（内部接口不该出现 `UserContext`）。

我们评估过在应用层加内部签名（HMAC + 时间窗）来兜底"端口泄漏"，**结论是不做**：
能连容器端口的人基本也能读环境变量、直连 MySQL/Redis，绕过成本近乎为零；
而真实风险（意外暴露端口）已由 compose 不声明 ports + 配置层断言 + UFW 盖住。
完整权衡见 ADR 0008。

### 浏览器层验收（P1.2）

```bash
cd web
E2E_EMAIL=... E2E_PASSWORD=... npm run e2e:auth
```

9 条断言：未登录守卫 / 登录成功 / cookie 属性 / 存储无 token / 刷新不掉登录态 /
不闪登录页 / 出现 bootstrap 加载态 / 登出后重定向 / cookie 已清除。

用 **playwright 库形态**（不引 `@playwright/test`），浏览器按 内置 chromium → msedge → chrome 回退。

### 邮件（P1.1）

| 项 | 值 |
|---|---|
| 方案 | **MailHog 假 SMTP**（`devtools` profile），上线前再换真实服务商 |
| 容器 | `mailhog/mailhog:v1.0.1`，`172.30.10.20`，UI 绑 `127.0.0.1:8025`（回环，与网关同类） |
| 退化策略 | 未配置 `MAIL_HOST` 时打 `WARN` 日志输出验证码，保证无 SMTP 也能跑通注册 |
| 访问 | `ssh -L 8025:127.0.0.1:8025 root@206.237.30.147` 后打开 `http://localhost:8025` |

### 注册开关（P1.1）

`kuaikan.auth.register-enabled`，默认 **false**。真值在 Nacos：
dataId `user-service.yaml`，group `DEFAULT_GROUP`。

实测热切换：改配置后 **约 20 秒**生效，无需重启（`@ConfigurationProperties` 经 Spring Cloud 的 rebinder 重绑）。
验收脚本会用它临时打开注册、跑完再关回去。

### 错误码契约（P1.0）

| 项 | 值 |
|---|---|
| 唯一事实来源 | `contract/error-codes.json` |
| 后端镜像 | `services/**/error/*ErrorCode.java`（枚举） |
| 前端镜像 | `web/src/shared/api/error-codes.gen.ts`（生成，禁止手改） |
| 生成 | `npm run gen:contract` |
| 校验 | `node deploy/bin/check-contract.mjs` |

规则：**HTTP 状态码只表达传输层语义**（401/403/429/500），业务结果走 `code`。
唯一必须记住的例外：**登录失败是 200 + 40206，不能是 401**——否则前端 401 拦截器会去 refresh，形成"输错密码 → 跳登录页"的死循环。

### 前端 mock 开关

`VITE_API_MOCK=1 npm run dev` 启用。开关通过 `vite.config.ts` 的 `define` 注入为
**可静态折叠的常量** `__KUIKAN_API_MOCK__`，因此生产构建里整块 mock 会被摇掉
（实测：产物中 `mockRoute` 出现 0 次，且无 mock chunk）。

未注册的路径在 mock 模式下**显式抛错**，不回落真实网络——否则"为什么这个页面数据是真的、那个是假的"无从解释。

### 契约端点（内部）

| 服务 | 容器内地址 | 公网 |
|---|---|---|
| 7 个 servlet 服务 | `http://127.0.0.1:<port>/internal/api-docs` | **404**（网关 `InternalPathBlockFilter` 拦截） |

- springdoc **2.10.0**，只引 `-webmvc-api`（不含 swagger-ui）
- spec 版本 **OpenAPI 3.1.0**
- 采集：`./deploy/bin/openapi-dump.sh` → `web/openapi/<service>.json`（入库）
- 拦截证据：公网请求会触发网关 `WARN 拦截内部路径访问 path=...`，且容器内同路径返回 200

### 网关路由约定

`/api/{service}/**` → `lb://{service}`，`StripPrefix=2`。即前端请求 `/api/user/ping`，user-service 实际收到 `/ping`。

| 对外路径 | 目标服务 |
|---|---|
| `/api/user/**` | user-service |
| `/api/community/**` | community-service |
| `/api/content/**` | content-service |
| `/api/interaction/**` | interaction-service |
| `/api/notification/**` | notification-service |
| `/api/search/**` | search-service |
| `/api/rank/**` | rank-service |

### P0 期间已知的公开面（P1 收口）

以下端点当前**无需认证即可调用**，是 P0 为验收刻意保留的：

| 端点 | 风险 |
|---|---|
| `POST /api/user/ping/mq` | 任何人可写入消息，量大时会吃 broker 磁盘 |
| `GET /api/user/ping/sentinel` | 任何人可触发限流 |
| `GET /test` | 暴露服务名、容器主机名、端口、耗时（不含配置与密钥） |

P1 引入鉴权后，`/ping/**` 与 `/test` 一并纳入保护或在网关下线。

## 全栈性能优化（已上线实测）

在不破坏强一致读写语义（写后立刻可见、幂等与事务外发箱语义保持不变）的前提下，对边缘网关、数据库/索引、8 个后端微服务、AI/检索链路及前端构建产物实施全栈优化。

### 核心优化项

| 层级 | 优化内容 | 关键文件 |
|---|---|---|
| Nginx 边缘 | `upstream kuaikan_gateway`（`keepalive 64`、`keepalive_requests 10000`、`keepalive_timeout 60s`）；`gzip_on`（动态 API `gzip_comp_level 1`）+ `gzip_static on`（静态资源直接零 CPU 下发 build 期 level-9 `.gz`）；`open_file_cache` 仅作用域限定于不可变 `location /assets/`（`open_file_cache_errors off`，避免部署切换期误缓存 `index.html`）；`http2 on`、`tcp_nodelay on`、`ssl_buffer_size 4k`、`access_log buffer=64k flush=5s`；SSE 与 AI 流式路径保持 `proxy_buffering off` | [kuaikan.conf](file:///Users/katzenyasaxkochiya/Desktop/kuaikan/deploy/nginx/kuaikan.conf) |
| MySQL & JVM | MySQL 参数调优（`thread-cache-size=64`、`sort-buffer-size=2M`、`tmp-table-size=64M`、`max-heap-table-size=64M`、`innodb-log-buffer-size=32M`）；Flyway 覆盖/复合索引迁移（`V5` user/notification/ai、`V3` community、`V7` content、`V4` interaction）；全服务 JVM 开启 `-XX:+UseStringDeduplication` | [compose.yml](file:///Users/katzenyasaxkochiya/Desktop/kuaikan/deploy/compose/compose.yml), [Dockerfile.service](file:///Users/katzenyasaxkochiya/Desktop/kuaikan/deploy/docker/Dockerfile.service) |
| 公共底座 & 网关 | `BizException.fillInStackTrace()` 消除无意义栈捕获开销；`OutboxRelay` 批处理 `markSentBatch`、分块清理（`LIMIT 1000`、每小时门控）、空闲自适应退避（最高 3s）+ `wakeUp()`；全部 8 个微服务开启 Java 21 Virtual Threads、Feign Apache HC5 连接池（`max=200/50`）、MySQL JDBC 预处理缓存与批重写、`HikariCP(20/4)`；Gateway 启用 LoadBalancer Caffeine（TTL 15s）、Reactor Netty 连接池、`RSASSAVerifier` 单飞缓存与 O(1) `PublicEndpointRules` | `services/kuaikan-common*`, `services/gateway` |
| 业务服务（P1~P7） | 实体级 Caffeine 缓存配写路径同步失效（user/community/content/interaction/notification）；列表/历史窄字段投影避免 `MEDIUMTEXT body` 无效读取；行值游标；Redis Lua 单 RTT 复合操作；`CountReconciler` 仅回写脏差值；`InteractionService.counts()` 走覆盖索引 `GROUP BY`；`SseService` 共享单心跳定时器；`MentionResolver` 虚拟线程并发解析 | `services/{user,community,content,interaction,notification}-service` |
| 搜索 / 榜 / AI（P8~P9） | `search-service` 固定 ES HTTP/1.1、`embedCache`（10k/30m）、高亮列表跳过回传 `MEDIUMTEXT body`、BM25 与（`embedOne` → kNN）虚拟线程并行 RRF、`relatedCache`（5k/5m）与 `nicknameCache` 写后失效、重建期切换 `refresh_interval`；`rank-service` 版本号校验本地快照 + Top-N 截断后查社群 + Redis `executePipelined` 写入；`ai-service` Reactor Netty 连接池、Redis Lua 锁+配额+预算单 RTT、系统提示词缓存、虚拟线程并行工具调用、消息列表与动作窄查询 | `services/{search,rank,ai}-service` |
| 前端资源与渲染 | 移除阻塞型 Google Fonts 外链；全部 15 处 `framer-motion` 替换为纯 CSS 过渡动画；停用 60fps 全屏极光位移动画；路由级 `React.lazy()` + 按需挂载抽屉/弹窗；构建后执行 `precompress.mjs` 预压缩 65/65 静态产物（`.gz`）；非阻塞 `AuthBootstrap`；`query-client` 4xx 不重试；单用户 `['user-summary', id]` 细粒度缓存；移除 `getBoundingClientRect` 高频重排与冗余批量请求 | `web/` |

### 实测对比（线上 `206.237.30.147`）

| 维度 / 端点 | 优化前基线 | 优化后实测 | 提升倍数 |
|---|---|---|---|
| 首屏 `/` 初始传输（`Accept-Encoding: gzip`） | ~990.2 KB（未压缩，仅主 JS 即 889,152 B） | **156.4 KB gzip（12/12 静态资源全走 gzip）** | **6.18x 缩减** |
| 首屏主入口 JS（`index-*.js` 传输体积） | 889,152 B（未压缩） | **25,464 B gzip**（Markdown 解析库已从 `/` 预加载剔除） | **34.9x 缩减** |
| 相关帖子 `GET /api/search/posts/{id}/related?limit=5` | p50 54.24ms / 96.3 QPS | **p50 5.20ms / 851.2 QPS** | **10.4x 延迟 / 8.8x QPS** |
| 混合检索 `POST /internal/search/posts`（HYBRID） | ~110ms 均值（66~189ms） | **p50 23.87ms（均值 27.10ms）**（热缓存） | **4.6x 提速** |
| 全文检索 `GET /api/search/posts?q=zod&limit=20` | p50 23.42ms / p95 71.82ms / 189.8 QPS | **p50 20.48ms / p95 23.21ms / 189.3 QPS** | **p95 降 3.1x** |
| 社群列表 `GET /api/community/communities?limit=20` | p50 14.32ms / 322.0 QPS / 2280B | **p50 7.31ms / 757.1 QPS / 1230B gzip** | **2.35x QPS** |
| 社群详情 `GET /api/community/communities/{name}` | p50 13.17ms / 305.2 QPS | **p50 8.62ms / 708.4 QPS / 292B gzip** | **2.32x QPS** |
| 帖子列表 `GET /api/content/posts?communityId=...` | p50 8.54ms / 582.3 QPS / 1711B | **p50 6.88ms / 857.5 QPS / 289B gzip** | **1.47x QPS** |
| 帖子详情 `GET /api/content/posts/{id}` | p50 10.44ms / 465.1 QPS / 1233B | **p50 8.03ms / 705.2 QPS / 428B gzip** | **1.52x QPS** |
| 用户资料 `GET /api/user/users/{id}/profile` | p50 8.94ms / 597.5 QPS | **p50 5.97ms / 914.6 QPS / 178B gzip** | **1.53x QPS** |
| 热榜查询 `GET /api/rank/hot?range=day` | p50 8.16ms / 614.1 QPS | **p50 6.23ms / 830.3 QPS / 82B gzip** | **1.35x QPS** |
| 鉴权身份 `GET /api/community/whoami` | p50 9.69ms (p95 61.09ms) / 440.0 QPS | **p50 6.11ms (p95 44.79ms) / 822.6 QPS** | **1.87x QPS** |
| 消息列表 `GET /api/notification/messages?limit=20` | p50 14.53ms (p95 116.41ms) / 295.4 QPS | **p50 11.25ms (p95 58.17ms) / 537.5 QPS** | **1.82x QPS** |
| MySQL 运行时语句摘要 | 存在 `SUM_NO_INDEX_USED` 全表扫描、空转 `UPDATE t_post`/`t_comment` 及 `transaction_read_only` 探测 | **0 运行时全表扫描、0 空转回写、0 read_only 探测** | — |

说明：对于实时动态且经由 Nginx TLS → Gateway JWT/Redis 鉴权 → 后端 MVC 的未边缘缓存接口，受网络回环与跨进程协议栈物理下限约束，单跳端到端延迟稳定在 6~8ms（直连后端服务容器已达 2.3~3.0ms、1750~2040 QPS）；继续做 HTTP 响应缓存虽可进一步压低延迟，但会破坏评论/点赞/封禁/改名等写后即刻一致业务约束，因此保留当前严格实时语义。

## 服务器已生效的基线配置

- `/etc/docker/daemon.json`：日志轮转 `50m × 3`、`live-restore`、地址池 `172.30.0.0/16`
- `/etc/sysctl.d/99-kuaikan.conf`：`vm.max_map_count=262144`（ES 必需）、`swappiness=10`、`file-max=1048576`、`somaxconn=1024`
- `/etc/security/limits.d/99-kuaikan.conf` + systemd `DefaultLimitNOFILE=65535`
- UFW：默认拒绝入站，仅放行 22/80/443
- ⚠️ Docker 发布端口会绕过 UFW，因此"只开 443"靠的是 compose 不映射端口，而非防火墙

## 已锁定的版本

由 `deploy/bin/check.sh` 在服务器上实测得出（P0 第 1 步，2026-11-08）。**不采信任何博客与记忆。**

### 构建与运行时

| 组件 | 实测版本 | 说明 |
|---|---|---|
| JDK（构建） | 21.0.12.1 Temurin | `maven:3.9-eclipse-temurin-21` 内 |
| JDK（运行） | 21.0.13 Temurin | `eclipse-temurin:21-jre` 内 |
| Maven | 3.9.16 | 构建镜像内 |
| 构建镜像 | `maven@sha256:99e61abcff91…` | |
| 运行镜像 | `eclipse-temurin:21-jre@sha256:0b99b3376fbb…` | |

### 框架与中间件客户端

| 组件 | 实测版本 | 来源 |
|---|---|---|
| MySQL Server | **8.4.13** | 镜像 `mysql:8.4.13` |
| Redis Server | **7.4.12** | 镜像 `redis:7.4.12-alpine` |
| Nacos Server | **3.0.3** | 镜像 `nacos/nacos-server:v3.0.3` |
| RocketMQ Server | **5.3.4** | 镜像 `apache/rocketmq:5.3.4` |
| Spring Boot | **3.5.16** | parent pom 显式指定 |
| Spring Cloud | **2025.0.3** | parent pom 显式指定 |
| → spring-cloud-commons / openfeign / loadbalancer | 4.3.3 | BOM 传递 |
| Spring Cloud Alibaba | **2025.0.0.0** | parent pom 显式指定 |
| → nacos-client | **3.0.3** | SCA 传递 → **Nacos Server 必须用 3.0.x** |
| feign-core | 13.6.1 | 传递 |
| spring-webmvc | 6.2.19 | Boot 3.5.16 传递 |
| jackson-databind | 2.21.4 | Boot 3.5.16 传递 |
| Gateway starter | `spring-cloud-starter-gateway-server-webflux` | **新 artifact 名**，旧名 `-starter-gateway` 已废弃 |

### 已实测的依赖版本（`deploy/bin/versions.sh` 输出）

| 组件 | 版本 |
|---|---|
| spring-boot-starter-web | 3.5.16 |
| spring-cloud-commons / openfeign / loadbalancer | 4.3.3 |
| spring-cloud-starter-alibaba-nacos-discovery | 2025.0.0.0 |
| spring-cloud-starter-alibaba-sentinel | 2025.0.0.0 |
| nacos-client | 3.0.3 |
| rocketmq-client | 5.3.1 |
| sentinel-core | 1.8.9 |
| feign-core | 13.6.1 |
| jackson-databind | 2.21.4 |
| spring-webmvc | 6.2.19 |

## P0.5 验收（已完成）

`deploy/bin/verify-p05.sh`，退出码 0 即通过。**11 条自动断言 + 2 条人工**。

| 层 | 断言 | 实测 |
|---|---|---|
| L1 | typecheck 0 error / build 成功 / `__error-demo` 不进产物 | ✓ js 384K |
| L2 | `gen:types` 后 `git diff` 为空（契约漂移探测） | ✓ |
| L3 | Node 直连后端，7 个服务 + 1 个 404 | ✓ 8 项 |
| L4 | 线上是 Vite 产物而非占位页 | ✓ |
| L5 | `/assets/*.js` → 200 且 `application/javascript` | ✓ |
| L6a | `/whatever` → 200 且是 index.html | ✓ |
| L6b | 浏览器确认（人工） | 待确认 |
| L7 | `/api/user/internal/api-docs` → 404 | ✓ |
| L8 | 服务器 `verify.sh` P0 回归 | ✓ 14 通过 |
| L9 | `git status` 为空 | ✓ |

发布链路：`deploy/bin/deploy-web.sh` —— 本地 `typecheck + build` → `COPYFILE_DISABLE=1 tar --no-xattrs` over SSH
→ 解到 `dist.new` 后原子换名 → 立即冒烟（首页非占位 / 有 module script / 资源 200 / `/test/` 仍 200）。
**只动 `frontend/dist`，`test/` 是兄弟目录，物理上不可能被覆盖。**

## P0 验收（已完成）

**判定方式不是文字描述，而是可执行脚本**：`deploy/bin/verify.sh`，退出码 0 即通过。

```bash
./deploy/bin/verify.sh              # 常规验收（含重启自愈）
./deploy/bin/verify.sh --no-restart # 跳过重启
./deploy/bin/verify.sh --cold       # 先 down 再 up all，含冷启动计时
```

16 条断言全部覆盖：边缘存活 / 13 容器健康 / 8 服务注册 / 7 条网关路由 / Feign 服务发现 /
RocketMQ 端到端 / Sentinel 限流 / Actuator readiness / 端口收敛 / 重启自愈 / 日志无异常 / 公网全链路。

### P0 实测指标

| 指标 | 实测值 |
|---|---|
| 验收断言 | **16 通过 / 0 失败** |
| 冷启动（down → up all → 全绿） | **120 秒** |
| 单服务重启自愈 | **16~17 秒** |
| 全量构建 8 个镜像 | 约 16~110 秒（BuildKit 缓存命中时 16 秒） |
| RocketMQ 稳态端到端 | **0~1 秒** |
| RocketMQ 首条消息（消费组刚启动，含 rebalance） | 8~15 秒 |
| Sentinel（QPS=2） | 放行 2 次 / 限流 8 次，429 + `code 42900` |
| 全栈常驻内存（13 容器） | 5.8 GB / 15 GB |
| 磁盘 | 24 GB / 79 GB（31%） |

### 镜像体积

| 镜像 | 体积 | 说明 |
|---|---|---|
| 基础 `eclipse-temurin:21-jre` | 456 MB | 不可压缩部分，已自带 curl |
| content / interaction / notification / search / rank | **558 MB** | 基础 + 51 MB jar |
| gateway | 562 MB | 基础 + 54 MB jar |
| community / user | **688 / 694 MB** | jar 115/118 MB（含 rocketmq-client + sentinel 依赖） |

镜像构建的两条教训（已写入 Dockerfile 注释）：

1. **`COPY` 之后再 `RUN chown` 会触发 copy-up**，把 51 MB 的 jar 复制成第二个层，每个镜像白占约 53 MB。
   必须用 `COPY --chown=app:app`。
2. **`eclipse-temurin:21-jre` 已自带 curl 8.18.0**，运行阶段不需要 `apt-get install curl`；
   那一层既是白做的，又引入了构建期对 apt 源的依赖。

BuildKit 缓存 8.5 GB（其中 Maven 依赖约 1 GB）**属于基础设施，不要 `docker builder prune`**，
否则下次构建要重下约 1 GB 依赖。
