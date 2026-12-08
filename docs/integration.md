# 第三方智能体接入

OAuth 应用使用公开调用 API。凭据申请、版本授权、调用示例和错误码见 [智能体对外调用与会话查询](agent-invocation-api.md)。下文列出内部服务消费接口及模型监控。

## 模型配置删除

管理端模型配置通过 `DELETE /api/iac/agent-assets/models/{id}` 删除，要求 `iac:model:delete` 权限；权限映射复用原 IQC `iqc:model:manage` 角色。仅未被任一 Agent 版本引用的模型可以删除，服务端会同时检查当前配置、历史版本和冻结模型快照。存在引用或版本配置无法解析时拒绝删除；可在管理端“关联智能体”查看引用。

管理端通过 `DELETE /api/iac/config/agents/{id}` 删除草稿或已停用的智能体，要求 `iac:agent:delete` 权限。删除后从管理列表移除，历史版本、原编码、会话和调用记录仍保留。已发布的智能体须先停用。


IQC 管理端的「智能体管理 → 第三方智能体接入」提供接口清单和调用示例。第三方服务从受信网络访问 IAC 应用端口（默认 8050），使用 OpenSabre 签发的内部令牌。通过 `x-client-token` 请求头传递令牌。令牌受众应为 `iac-platform`。签发方须通过 OpenSabre 内部令牌验证，来源服务还须在 `iac.consumer.allowed-services` 中登记，默认仅有 `iqc-platform`。部署时可通过 `IAC_CONSUMER_ALLOWED_SERVICES` 指定逗号分隔的调用方服务。此接口面向受信服务，模型调用会执行调用方提交的快照。

| 方法 | 路径 | 请求与响应 |
| --- | --- | --- |
| GET | `/internal/iac/agents/{id}` | 按 ID 返回智能体配置和版本信息 |
| GET | `/internal/iac/agents/{id}/versions/{versionNo}` | 返回指定版本，包含 `configJson` |
| POST | `/internal/iac/assets/validate` | 请求为智能体配置对象，验证通过返回 `true` |
| POST | `/internal/iac/assets/snapshot` | 请求为智能体配置对象，返回模型、MCP 和 Skill 资产快照 |
| POST | `/internal/iac/model/invoke` | 请求为冻结快照和消息，返回模型回复和已上报用量 |

接口业务结果位于响应的 `data`。调用方也应检查 OpenSabre 响应中的 `code`。业务校验或调用方白名单拒绝可通过 HTTP 200 返回，`IAC-1003` 表示参数不合法，`IAC-1005` 表示无权访问。调用方应选择已发布的版本，将原始 `configJson` 放入 `snapshot`。配置须为 3.0 且包含冻结主模型。调用方负责组装消息和管理对话。消息角色支持 `system`、`user`、`assistant`，最多 40 条，累计内容最多 100 万字符。

```json
{
  "snapshot": { "configJson": "<版本接口返回的原始 configJson>" },
  "messages": [{ "role": "user", "content": "请概括这段文本。" }],
  "toolsEnabled": false
}
```

可将请求示例保存为 `invoke.json` 并替换占位符，然后从调用方环境执行以下请求。变量由调用方注入。

```sh
curl -fsS -H "x-client-token: ${IAC_CLIENT_TOKEN}" \
  "${IAC_BASE_URL}/internal/iac/agents/${AGENT_ID}/versions/${VERSION_NO}"
curl -fsS -H "x-client-token: ${IAC_CLIENT_TOKEN}" \
  -H 'Content-Type: application/json' --data-binary @invoke.json \
  "${IAC_BASE_URL}/internal/iac/model/invoke"
```

回复字段为 `content`、`model`、`inputTokens`、`outputTokens`。模型未上报用量时相应字段可能为空。启用 `toolsEnabled` 后会加载快照中的工具。

## 模型运行监控

IAC 复用现有 Actuator 和 Prometheus。管理端口默认 18090。每次路由到主模型或备用模型的尝试计入 `iac_model_attempt_seconds_count`，总耗时计入 `iac_model_attempt_seconds_sum`。按 `route`（primary、fallback）和 `outcome`（success、error、empty）分组。备用模型调用和失败的主模型分别计数。耗时包含模型初始化及调用期间的重试。指标不含消息或资产名称。

```promql
sum by (route, outcome) (rate(iac_model_attempt_seconds_count[5m]))
sum by (route) (rate(iac_model_attempt_seconds_sum[5m]))
  / sum by (route) (rate(iac_model_attempt_seconds_count[5m]))
```

管理端「模型管理 → 模型运行统计」通过 `GET /api/iac/agent-assets/models/monitoring` 读取当前响应实例自启动以来的次数与平均耗时，需授权 `iac:model:monitoring`。空结果表示该实例尚未记录调用。跨实例与历史趋势通过 Prometheus 查询。

### 跨实例运行监控

管理端「模型管理 → 运行监控」复用 `iac:model:monitoring`。在原统计地址增加 `view=runtime` 查询参数即可返回历史报告，省略参数仍返回当前实例的主备汇总。历史报告支持最近 1 小时、24 小时和 7 天，以及业务调用、智能体调试、连接测试与全部来源。

- 模型按资产 ID 统计主备尝试。同一智能体运行可能关联多次模型尝试。供应商 SDK 在单个路由内的重试计入该尝试耗时。
- 已发布智能体的公开执行接口自动按授权的智能体版本归属。
- `POST /internal/iac/model/invoke` 可同时传入 `agentId` 和 `versionNo`。IAC 核对该已发布版本与请求中的 `configJson` 一致后，记录一次业务智能体运行。原请求体仍可用于直接模型调用。
- Token 来自供应商响应，缺失字段显示为未知。用量完整率以输入和输出都已上报的模型尝试为分子；已上报总 Token 汇总实际取得的字段。仅在 IAC 内执行的请求纳入统计。
- Prometheus 范围统计基于抓取样本，数据最早在首次抓取后可见；窗口边界的次数与用量为估算。每实例分别跟踪最多 100 个模型 ID 和 100 个智能体版本组合，超出的资产合并到「未归属」。

部署 IAC 时将 `PROMETHEUS_URL` 指向已有的内网查询地址，并确认采集目标标签 `application=iac-platform`。验证 Prometheus Targets 为 UP，生成有用量和主备切换的样本，再核对管理页。浏览器只通过 IAC 查询。

### 智能体监控面板

从「智能体管理 → 智能体监控」查看调用次数、异常数、Token 用量、平均和 P95 响应时间。趋势图、汇总和排行使用同一组时间范围、来源、智能体及版本筛选。调用按最终执行结果统计，单次执行内的模型重试和主备尝试独立计数。采集目标缺失或离线时，面板会提示数据可能不完整。

历史监控接口使用 `view=runtime&kind=agent`，支持可选的 `agentId` 和 `version`，指定版本时必须提供智能体 ID。响应的 `totals` 是跨实例、跨资产的整窗汇总，`trends` 是各指标的时间分桶。P95 由合并直方图计算。

有执行明细权限的用户可通过异常数查看失败记录。列表复用 `GET /api/iac/config/agent-sessions/executions`，使用 `failureWindow` 及可选的来源、智能体和版本筛选，仍按调用归属和组织范围授权。记录按开始时间和保留期过滤，统计则按完成时采集，两者在窗口边界可能不同。

### Skill 包文件预览

`GET /api/iac/agent-assets/skills/{id}/versions/{versionNo}` 返回指定历史版本的文件目录。
`POST /api/iac/agent-assets/skills?preview=true` 返回待导入包的同一预览结构。
`skillMarkdown` 提供根目录 `SKILL.md` 正文。其他文件在 `files[].text` 中返回原始 UTF-8 文本，
单文件限 128 KiB，整包额外文本限 512 KiB。无法提供正文时，`files[].previewStatus` 为
`BINARY`（二进制或非 UTF-8）、`TOO_LARGE`（单文件超限）或 `PACKAGE_LIMIT`（整包预览额度不足）。
