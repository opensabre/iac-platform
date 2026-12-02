# 提示词管理

在「智能体管理 → 提示词管理」维护系统提示词。编码创建后固定，正文最多 8000 字符。编辑、启停和恢复会保留历史。恢复历史时会生成新版本，并保留当前启用状态。写入提交当前版本号，避免旧页面覆盖新内容。

在智能体编辑向导的「行为设定」选择已启用提示词，点击「填入下方正文」。正文可以继续编辑，并随新智能体版本保存。后续对库内提示词的编辑、停用和恢复均不会改变已保存的智能体版本。

发布前执行 IAC 自有 Flyway 迁移 `V1.2.0__ddl_prompt_management.sql`。运行账号继续使用 IAC 库的 DML 权限，迁移使用维护账号。上线需在组织授权中登记以下资源，并为使用者授予所需资源。具体角色映射待审批。

| 资源 | 方法和路径（前缀 `/api/iac/agent-assets/prompts`） |
|---|---|
| `iac:prompt:list` | GET 根路径 |
| `iac:prompt:create` | POST 根路径 |
| `iac:prompt:update` | PUT `/{id}` |
| `iac:prompt:availability` | PUT `/{id}/availability` |
| `iac:prompt:versions` | GET `/{id}/versions` |
| `iac:prompt:restore` | POST `/{id}/versions/{versionNo}/restore` |

管理端从 IQC 产品的授权菜单读取权限。配置以下菜单和按钮，并与 API 资源授予同一组角色：

- 在「智能体管理」下添加「提示词管理」，路径 `/iqc/agent-prompts`，权限 `iac:prompt:list`。
- 在该菜单下添加新建、编辑、启停、查看版本和恢复版本按钮，对应上表的各项权限。
- 建议将查看和版本查询授予现有智能体查看角色，将新建、编辑、启停和恢复授予现有智能体管理角色。管理角色也需要查看权限。
