# kuaikan 技术事实

> 项目唯一技术事实文档（对应代码与线上部署现状）。版本矩阵以 `services/pom.xml`、`web/package.json`、`deploy/compose/compose.yml` 为准；错误码以 `contract/error-codes.json` 为准。

## 1. 项目概览与领域约定

以**社群**为单位组织内容的讨论社区。当前全部阶段开发已完成，采用单机全容器化单套环境部署（无本地后端环境、无预发环境）。

- **核心术语与产品边界**：
  - 统一使用「社群 / 帖子 / 评论 / 点赞 / 收藏 / 消息 / 关注 / 热榜 / 封禁（平台级）/ 禁言（社群级）」。
  - **社群全程公开**：全部公开内容对游客可见，加入社群无需审批；被封禁用户降级为游客，仅禁止登录与发言。
  - **收藏是私密行为**：仅帖子可被收藏，不产生消息，也不开放按他人查收藏。
  - **消息类型固定五类**：`LIKE` / `COMMENT` / `MENTION` / `FOLLOW` / `SYSTEM`；存储不折叠，仅展示层对相邻同类型 `LIKE` 消息合并。

## 2. 服务与模块架构

### 公共模块（`services/`）

| 模块 | 职责与约束 |
|---|---|
| `kuaikan-common` | 零 Spring 依赖，提供 `Result` / `PageResult` / `Paging` / `CursorCodec` / `*ErrorCode` / `ErrorHttpStatus` / `BizException` / `UserContext` / `Headers` / `Services` / `Topics` 及 MQ 事件 DTO |
| `kuaikan-common-web` | Servlet 侧基础设施：`JacksonConfig`、`TaskSchedulingConfig`、`GlobalExceptionHandler`、`UserContextFilter`、`MybatisAuditConfig`、`OpenApiConfig`、`@PublicEndpoint`。**`gateway` 严禁依赖**（避免 WebFlux 栈被 Servlet 污染） |
| `kuaikan-common-outbox` | 发送方在本库建 `t_outbox`，显式扫描业务 Mapper 和 `OutboxMapper`，开启 `kuaikan.outbox.enabled`（默认关闭）。纯消费方只使用 `RocketSubscription`，无需建外发箱表 |

### 进程与存储清单

1 网关 + 8 服务 = 9 个 Java 进程，共用单台 MySQL 实例但各自独立 schema 与受限账号，严禁跨库访问或 JOIN。

| 进程 | 容器端口 | `ID_WORKER_ID` | 存储 / Schema | 职责 |
|---|---|---|---|---|
| `gateway` | 8080（唯一映射 `127.0.0.1:8080`） | — | 无（查 Redis 白名单） | 统一路由 `/api/{svc}/**`（`StripPrefix=2`）、RS256 验签与身份头注入 |
| `user-service` | 8081 | 1 | `kuaikan_user` (`u_user`) + Redis | 邮箱登录注册、RS256 JWT/JWKS、资料、关注、踢下线/封禁 |
| `community-service` | 8082 | 2 | `kuaikan_community` (`u_community`) | 社群（`name_key` 即 URL 标识，创建后不可改）、成员、封禁治理与编年史 |
| `content-service` | 8083 | 3 | `kuaikan_content` (`u_content`) + Redis | 帖子、两级评论与 `@` 提及、计数投影与对账、浏览缓冲 |
| `interaction-service` | 8084 | 4 | `kuaikan_interaction` (`u_interaction`) | 点赞与收藏二元关系 |
| `notification-service` | 8085 | 5 | `kuaikan_notification` (`u_notification`) | 消息快照、MySQL 派生未读数、SSE 实时推送 |
| `search-service` | 8086 | — | ES + TEI（无 datasource） | 全文/向量混合检索（RRF）、相关帖、私密笔记向量检索 |
| `rank-service` | 8087 | — | Redis ZSet（无 datasource） | 每 5 分钟拉取重算日榜/周榜，版本号原子切换 |
| `ai-service` | 8088 | 6 | `kuaikan_ai` (`u_ai`) + Redis | AI 助手流式对话/帮写、确认卡动作状态机、个人 AI 档案、私密笔记 |

> **关键服务边界**：
> - **评论/回复归 `content-service`，`interaction-service` 只拥有点赞与收藏二元关系**（不含带正文的互动）。
> - **`search-service` 与 `rank-service` 是纯读侧投影**，不拥有写入事实；ES 或 TEI 故障时仅自身检索降级（如 RRF 降级纯 BM25），严禁阻断主站读写与健康状态。

## 3. 架构不变量与隐性约束

### 网关、认证与服务间调用

- **端口收敛**：除 `gateway`（`127.0.0.1:8080`）及开发态 `mailhog`（`127.0.0.1:8025/1025`）外，其余容器严禁配置 `ports:`（Docker 发布端口会绕过 UFW）。
- **唯一验签点**：`gateway` 是唯一 JWT 验签点（access 2h / refresh 30d 轮换，私钥 `/opt/kuaikan/data/auth-keys/jwt-private.pem`），通过 `http://user-service:8081/internal/jwks` 拉取公钥，并查 Redis `auth:session:{jti}` 校验白名单（依赖不可用 fail-closed 返回 503）。
- **身份头注入与强剥**：鉴权分支先移除再注入 `X-User-Id`、`X-User-Roles`、`X-Token-Exp`；放行分支同样强剥上述头及 `X-AI-Stub`，因此**公开端点恒匿名**（`UserContext.userId()` 为 `null`）。
- **路由与放行纪律**：网关路由使用 `StripPrefix=2`，下游 Controller 看到的路径不含 `/api/{svc}`；放行规则格式为 `<METHOD> <路径或正则>`（必须带方法）；网关拦截 `/internal/**`（公网 404）；修改网关 `application.yml` 后必须重建 `gateway` 镜像。
- **跨服务调用**：读路径禁止跨服务同步调用（由前端并发聚合）；写路径允许有限次同步调用，须设短超时与明确降级。内部接口统一走 `/internal/**` 并显式传参，不透传 `UserContext`。

### 契约、错误码与序列化

- **雪花 ID 与序列化**：全站主键为雪花 ID；`JacksonConfig` 仅将包装类 `Long` 序列化为字符串（基本类型 `long` 保持数字），DTO 的 ID 字段须标 `@Schema(type = "string")`，MQ 事件载荷中的 ID 一律用 `String`。
- **错误码**：唯一事实源为 `contract/error-codes.json`（当前 40 码），经 `npm run gen:contract` 生成前端镜像、`node deploy/bin/check-contract.mjs` 校验。HTTP 状态码仅表达传输层语义，业务拒绝走 HTTP 200 + `code`；**登录失败固定返回 HTTP 200 + `40206`**（不可返回 401，否则触发前端自动 refresh 死循环）。
- **OpenAPI 与白名单一致性**：新增端点必须显式指定全站唯一的 `@Operation(operationId = ...)`（当前 8 个服务端点共 95 个）；游客可读端点须标 `@PublicEndpoint` 并同步网关白名单，由 `node deploy/bin/check-openapi.mjs` 校验。

### 数据、事件与一致性

- **游标分页**：所有列表分页一律使用游标，禁止 `offset` 深分页；各列表须区分排序/列表类型标识，跨列表或跨排序复用游标返回 `40010`。
- **计数单主写入**：
  - `post.comment_count`、`comment.reply_count`（后代总数）、`community.member_count` 由所属服务本地事务强一致维护。
  - `post.like_count`、`post.favorite_count`、`comment.like_count` 经 Outbox → RocketMQ 最终一致投影（`t_consume_log` 与计数更新同事务去重）+ `CountReconciler` 定时对账。
  - `notification` 五类未读数直接从 MySQL `COUNT(*) WHERE read_at IS NULL GROUP BY type` 派生，不使用 Redis 计数器。
- **删除语义**：
  - 评论删除遵循「`status=0` 的 tombstone 一定有回复」：无回复物理删，有回复软删（`status=0, body=''`），删最后一条回复时连带物理清理 tombstone 主楼。
  - 取消点赞与取消收藏为物理删；加入/退出社群为软删状态位切换（并在成员变更事务先 `FOR UPDATE` 锁社群行防并发死锁）。
- **RocketMQ 约束**：topic 命名只允许下划线（禁止点号），新 topic 必须在消费者启动前经 `deploy/bin/init-topics.sh` 预建；事件只允许追加可选字段，破坏性变更须换新 topic。

### 前端安全

- 正文 Markdown 渲染（`react-markdown` + `remark-gfm`）**严禁启用 `rehype-raw`**。
- 搜索结果高亮使用纯 React 节点切片渲染 `<mark>`，**严禁 `dangerouslySetInnerHTML`**。

## 4. 中间件与事件拓扑

### 核心中间件（`deploy/compose/compose.yml`）

全部运行在 `kuaikan` bridge 网络（`172.30.10.0/24`），默认不向宿主机暴露端口：

| Profile | 服务 | 镜像 / 版本 | 内网 IP | 关键配置与约束 |
|---|---|---|---|---|
| `core` | `mysql` | `mysql:8.4.13` | `172.30.10.10` | `utf8mb4` / `+08:00`、binlog 保留 7 天、每服务独立受限账号 |
| `core` | `redis` | `redis:7.4.12-alpine` | `172.30.10.11` | `requirepass`、AOF `everysec` + RDB、`noeviction` |
| `core` | `nacos` | `nacos/nacos-server:v3.0.3` | `172.30.10.12` | `standalone`（须与 `nacos-client 3.0.3` 同代，服务端认证关闭） |
| `core` | `rmq-namesrv` | `apache/rocketmq:5.3.4` | `172.30.10.13` | Remoting 协议，uid `3000:3000` |
| `core` | `rmq-broker` | `apache/rocketmq:5.3.4` | `172.30.10.14` | 单 Master 异步刷盘，uid `3000:3000`，commitlog 单文件 128 MB |
| `core` | `elasticsearch` | `kuaikan/elasticsearch:8.17.4-ik8.17.4` | `172.30.10.15` | ES 与 IK 小版本必须成对；数据目录属主 `1000:0`；`mem_limit: 1536m` |
| `core` | `tei-embedding` | `text-embeddings-inference:cpu-1.8` | `172.30.10.21` | 模型 `BAAI/bge-small-zh-v1.5`（512 维）；不可用时检索降级纯 BM25 |
| `rerank` | `tei-reranker` | `text-embeddings-inference:cpu-1.8` | `172.30.10.22` | 可选精排，CPU 延迟高，线上默认 `RERANK_ENABLED=false` |
| `devtools` | `mailhog` | `mailhog/mailhog:v1.0.1` | `172.30.10.20` | 仅绑回环 `127.0.0.1:8025` / `1025` |

### RocketMQ Topics（9 个）

生产者在业务事务中调用 `OutboxMapper.enqueue` 保存事件快照。`OutboxRelay` 收到 RocketMQ 的 `SEND_OK` 后批量标记已发送。此状态只表示 Broker 已确认，消费端仍需处理重复投递。

订阅入口在 `ContentSubscriptions`、`NotificationSubscriptions` 和 `SearchSubscriptions`。每个订阅保留独立消费组。处理方法返回 `false` 或抛异常时，`RocketSubscription` 请求 MQ 重投。主题清单与 `Topics.java` 及 `deploy/bin/init-topics.sh` 保持同步。

- `kuaikan_interaction_changed`：`interaction-service` → `content-service`（计数）/ `notification-service`（仅 `LIKE + ADDED`）
- `kuaikan_comment_created`：`content-service` → `notification-service`
- `kuaikan_user_banned`：`user-service` → `notification-service`
- `kuaikan_user_followed`：`user-service` → `notification-service`
- `kuaikan_post_created` / `kuaikan_post_deleted`：`content-service` → `search-service`（全文与向量索引）
- `kuaikan_user_profile_updated`：`user-service` → `search-service`（同步历史帖作者昵称）
- `kuaikan_note_changed`：`ai-service` → `search-service`（载荷仅传 `noteId` 与 `ownerId`，严禁正文）
- `kuaikan_p0_smoke`：P0 冒烟保留

## 5. 运行环境、技术栈与开发运维命令

### 线上与本机环境

- **线上服务器**：`206.237.30.147`（Ubuntu 24.04 x86_64，8 vCPU / 15 GiB / 79 GB），`root` + `~/.ssh/pi_cloud`；公网仅放行 22 / 80 / 443。
- **域名与边缘代理**：宿主机 nginx 1.24（唯一非容器组件，配置 `deploy/nginx/kuaikan.conf`）。主站 `www.katzenyasax.top`（`katzenyasax.top` 301 → www，Let's Encrypt 自动续期；配置内含可一键移除的临时纯 IP 应急块 `BEGIN TEMP-IP-ACCESS`）。`/api/notification/stream` 与 `/api/ai/` 关闭 `proxy_buffering`；`/assets/` 长缓存 + `gzip_static on`，`index.html` `no-cache`。
- **线上关键路径**：仓库 `/opt/kuaikan/repo`、环境变量 `/opt/kuaikan/env/kuaikan.env`、数据 `/opt/kuaikan/data/{mysql,redis,nacos,rocketmq,elasticsearch,tei,auth-keys}`、前端产物 `/opt/kuaikan/frontend/dist`。
- **本机开发环境（macOS arm64）**：**无 JDK 21 / Maven / Docker**，仅负责代码编辑、git 与前端开发。后端编译与镜像构建全部在云端 x86_64 执行（禁止 arm64 构建推送；**切勿执行 `docker builder prune`** 以免清除 BuildKit Maven 缓存）。
- **前端本机工具约束**：包管理仅用 `npm`（不用 pnpm / yarn）；因本机共存多版本 Node，执行 npm 命令前须显式锁定路径：`export PATH="$HOME/.local/node/current/bin:$PATH"`（Node `22.23.4`）。

### 顶层技术栈

- **后端**：Java 21（开启虚拟线程）/ Spring Boot `3.5.16` / Spring Cloud `2025.0.3` / Spring Cloud Alibaba `2025.0.0.0` / `spring-cloud-starter-gateway-server-webflux` / MyBatis-Plus `3.5.14` / `springdoc-openapi-starter-webmvc-api` `2.10.0`（勿升 3.x）/ Flyway。
- **前端**：React 19 / TypeScript 6 / Vite 8 / React Router 8 / TanStack Query 5 / Zustand 5 / Tailwind CSS 4。

### 常用开发与运维命令

| 场景 | 命令 |
|---|---|
| 后端编译检查 | `./deploy/bin/ops.sh check [module]` |
| 后端拉取构建部署 | `./deploy/bin/ops.sh up <all\|core\|app\|service>` |
| 前端本地开发 / 发布 | `cd web && npm run dev`（代理至线上 API）；`./deploy/bin/deploy-web.sh` |
| T0 静态与契约校验 | `node deploy/bin/check-contract.mjs`、`node deploy/bin/check-openapi.mjs`、`node deploy/bin/check-scripts.mjs`、`cd web && npm run typecheck && npm run lint && npm run build` |
| 契约与类型重新生成 | `cd web && npm run gen:contract`；`./deploy/bin/openapi-dump.sh && cd web && npm run gen:types` |
| 云端巡检与数据查看 | `./deploy/bin/ops.sh <status\|ps\|top\|disk\|logs\|restart\|mysql\|redis\|nginx\|nacos\|rmq\|exec>` |
| 内部运维接口（`ops.sh exec` 内调） | `user-service:8081`：`POST /internal/admin/{kick,ban,unban}`；`search-service:8086`：`POST /internal/admin/rebuild`；`rank-service:8087`：`POST /internal/admin/rebuild` |

## 6. 测试账号、开关与已知运维项

- **线上测试账号（上线前清理）**：`agent@kuaikan.test` / `AgentFixture-9f3Kx2Qw`（脚本自动化）、`developer@kuaikan.test` / `katzenyasaxDeveloper`（人工验证）；示例数据脚本 `deploy/bin/seed-demo.sh`（支持 `--clean`）。
- **运行时开关与配置**：
  - 注册开关：`kuaikan.auth.register-enabled` 默认 `false`，真值在 Nacos `user-service.yaml`（热生效约 20s）。
  - 邮件：当前连接 `devtools` profile 的 MailHog（未配置 `MAIL_HOST` 时降级打日志输出验证码）。
  - AI 密钥：`DEEPSEEK_API_KEY` 配置于 `/opt/kuaikan/env/kuaikan.env`（容器内测试支持 `X-AI-Stub` 请求头走本地 stub）。
- **已知运维事项**：
  - `t_refresh_token` 暂无定时清理过期/已吊销行任务。
  - Nacos `3.0.3` 优雅停机时 `NotifyCenter` 打印的 `InterruptedException` 属无害噪音。
  - `gateway` 的 `public-patterns` 中 `* ^/api/[^/]+/ping(/.*)?$` 与前端 `/test` 探针仍保留用于冒烟检查。
