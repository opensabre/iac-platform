# 第三方智能体接入

OAuth 应用使用公开调用 API。凭据申请、版本授权、调用示例和错误码见 [智能体对外调用与会话查询](agent-invocation-api.md)。下文列出内部服务消费接口及模型监控。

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
