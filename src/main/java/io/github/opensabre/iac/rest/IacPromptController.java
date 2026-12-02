package io.github.opensabre.iac.rest;

import io.github.opensabre.boot.annotations.ResourcePermission;
import io.github.opensabre.governance.audit.annotations.Audit;
import io.github.opensabre.governance.audit.annotations.OperationType;
import io.github.opensabre.iac.governance.IacException;
import io.github.opensabre.iac.prompt.IacPromptService;
import io.github.opensabre.iac.prompt.model.IacPrompt;
import io.github.opensabre.iac.prompt.model.IacPromptVersion;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Management API for the IAC system prompt library. */
@RestController
@RequestMapping("/api/iac/agent-assets/prompts")
@RequiredArgsConstructor
@Tag(name = "提示词管理")
public class IacPromptController {
    private final IacPromptService service;

    @GetMapping
    @Operation(summary = "查询提示词")
    @ResourcePermission(code = "iac:prompt:list", name = "查看提示词", type = "iac", description = "查询提示词库")
    public List<IacPrompt> list() {
        return service.list();
    }

    @PostMapping
    @Operation(summary = "创建提示词")
    @ResourcePermission(code = "iac:prompt:create", name = "创建提示词", type = "iac", description = "创建可复用提示词")
    @Audit(operationType = OperationType.CREATE, description = "创建提示词", module = "IAC_PROMPT", request = false)
    public IacPrompt create(@RequestBody CreateRequest request) {
        return service.create(request.code(), request.name(), request.description(), request.content());
    }

    @PutMapping("/{id}")
    @Operation(summary = "保存提示词新版本")
    @ResourcePermission(code = "iac:prompt:update", name = "编辑提示词", type = "iac", description = "保存提示词新版本")
    @Audit(operationType = OperationType.UPDATE, description = "编辑提示词", module = "IAC_PROMPT", request = false, key = "#id")
    public IacPrompt update(@PathVariable String id, @RequestBody EditRequest request) {
        return service.update(id, request.expectedVersion(), request.name(), request.description(), request.content());
    }

    @PutMapping("/{id}/availability")
    @Operation(summary = "启用或停用提示词")
    @ResourcePermission(code = "iac:prompt:availability", name = "启停提示词", type = "iac", description = "调整提示词可用状态")
    @Audit(operationType = OperationType.UPDATE, description = "调整提示词状态", module = "IAC_PROMPT")
    public IacPrompt availability(@PathVariable String id, @RequestBody AvailabilityRequest request) {
        if (request.enabled() == null) {
            throw IacException.invalidArgument("必须指定启用状态");
        }
        return service.setEnabled(id, request.expectedVersion(), request.enabled());
    }

    @GetMapping("/{id}/versions")
    @Operation(summary = "查询提示词版本")
    @ResourcePermission(code = "iac:prompt:versions", name = "查看提示词版本", type = "iac", description = "查询提示词历史")
    public List<IacPromptVersion> versions(@PathVariable String id) {
        return service.versions(id);
    }

    @PostMapping("/{id}/versions/{versionNo}/restore")
    @Operation(summary = "将历史内容恢复为新版本")
    @ResourcePermission(code = "iac:prompt:restore", name = "恢复提示词版本", type = "iac", description = "恢复提示词历史内容")
    @Audit(operationType = OperationType.UPDATE, description = "恢复提示词版本", module = "IAC_PROMPT")
    public IacPrompt restore(@PathVariable String id, @PathVariable int versionNo, @RequestBody VersionRequest request) {
        return service.restore(id, request.expectedVersion(), versionNo);
    }

    public record CreateRequest(String code, String name, String description, String content) { }
    public record EditRequest(Integer expectedVersion, String name, String description, String content) { }
    public record AvailabilityRequest(Integer expectedVersion, Boolean enabled) { }
    public record VersionRequest(Integer expectedVersion) { }
}
