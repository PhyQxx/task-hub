# 任务舱部署与验收

## 前提

- Java 17、Maven；前端用满足 Vite 8 要求的 Node.js，优先使用 Node.js 22 LTS（22.12+）及 npm。
- MySQL 8 与 Redis；按实际环境配置连接及认证。不要提交运行配置中的真实密码。
- 当前仓库仅见测试用 `backend/src/test/resources/schema-h2.sql`，不是生产 MySQL 初始化脚本。`backend/docker-compose.yml` 和 `backend/Dockerfile` 引用了当前缺失的 `src/main/resources/schema.sql`；先取得适配该版本的 MySQL 建库方案或已有兼容库，不要将测试 SQL 直接用于生产。
- 旧 README 中的局域网原型地址和 `deploy/` 目录不是当前可以验证的部署入口；不要照旧路径直接执行。

## 已有兼容库时，本地运行

1. 检查 `backend/src/main/resources/application.yml`，通过环境变量或外部 Spring 配置传入数据库、Redis、认证相关配置。
2. 在 `backend/` 运行 `mvn spring-boot:run`，默认端口 8096。
3. 在 `frontend/` 执行 `npm ci`、`npm run dev`，默认端口 5173。浏览器打开 `http://localhost:5173/#/gantt`。Vite 默认把 `/api` 和 `/ws` 转发到 8096，可用 `VITE_PROXY_TARGET` 更换。
4. 到本地环境用普通角色和管理员分别验证页面，避免用生产账号做写入测试。

## 构建与发布检查

- 前端 `npm test`、`npm run build`；后端 `mvn test`、`mvn package`。
- 将构建的 `frontend/dist/` 交给静态服务；部署层按域名转发 `/api` 和 `/ws`，后者需要 WebSocket 升级支持。若部署到子路径，验证首屏资源和 Hash 路由。
- 检查登录失效、管理员路由、项目只读、顶部项目与快捷筛选切换、甘特保存后刷新、看板批量操作、泳道同项目跨状态拖动和跨项目阻止、工作日志归属。本文截图不代表真实数据库、WebSocket 和生产部署已验收。


## 前端控件约定

新增或修改表单和工具栏时，优先复用项目现有的 Element Plus 组件（下拉用 `FilterSelect` / `el-select`，文本及日期用 `el-input` / `el-date-picker`，常规操作用 `el-button`）。用现有主题变量保持浅色、深色和窄屏一致。甘特图、任务拖拽卡片、命令面板的键盘交互等有专门用途的控件不强行替换。

<a id="ai-mvp-setup"></a>

## 日志草稿与项目风险：测试环境开关

仅试用日志草稿与规则风险不需要新增表。若启用其他 AI 能力，先按 [AI 功能验收与启用](../.codex/AI-ACCEPTANCE.md) 应用增量迁移。不配置以下变量时，两项入口隐藏，普通功能不受影响。只在独立的测试实例中设置后启动后端，前端刷新即可；首版使用启动配置，没有后台热更新 UI。

| 环境变量 | 默认 | 作用 |
| --- | --- | --- |
| `TASKHUB_AI_WORKLOG_ENABLED` | `false` | 启用日志草稿。项目 owner/member 或系统管理员可用。 |
| `TASKHUB_AI_RISK_ENABLED` | `false` | 启用规则风险清单。项目 viewer 也可查看。 |
| `TASKHUB_AI_WORKLOG_MODEL_ENABLED` | `false` | 可选。显式打开后，满足下列项目配置的草稿才可能向模型发送证据。 |
| `TASKHUB_AI_WORKLOG_MODEL_PROJECTS` | 空 | 允许模型处理的项目 ID，逗号分隔。未列入的项目永远走本地规则。 |
| `TASKHUB_AI_WORKLOG_MODEL_NAME` | 空 | 明确配置账户可用的 DeepSeek 模型名称；缺失时使用规则。 |
| `TASKHUB_AI_WORKLOG_MODEL_KEY` | 空 | 独立的模型密钥，由部署环境的密钥管理注入。不要写进仓库、日志或截图。 |

本地试用只要把前两个变量设为 `true`，保持模型关闭即可。风险基准日期固定按 Asia/Shanghai；日志沿用已有的日志日期和业务数据库本地时间。草稿不处理未关联任务的日志，因为现有数据表不能安全确定它属于哪个项目。风险扫描最多接受 1,000 项任务和 5,000 条项目内依赖，最多返回 100 项风险。

可选模型固定使用 [DeepSeek Chat Completions](https://api-docs.deepseek.com/api/create-chat-completion/) 的 HTTPS 端点，不支持任意 URL、不跟随重定向。模型只接收日期和经项目权限检查后的少量任务变更名称，返回证据排序，正文仍由服务端从这些证据生成；不发送原始日志文本、评论、项目或用户 ID。任务名称本身也可能含敏感信息，接真实项目之前须确认允许对外发送。适配器超时 5 秒，不重试，每个后端进程最多 2 并发、10 次/分钟、100 次/UTC 日；重启会重置这些计数，不能当作集群配额。配置缺失、超时、超预算或格式错误时回退本地规则。

回归使用 JDK 17 + H2 和隔离 Chromium；模型响应为模拟，没有验证真实供应商。需要部署到生产前，单独完成项目数据外发、预算和角色隔离验收。其他能力和上线前检查见 [AI 功能验收与启用](../.codex/AI-ACCEPTANCE.md)。
