package io.github.opensabre.iac.integration;

import io.github.opensabre.iac.agent.AgentAssetReferenceValidator;
import io.github.opensabre.iac.agent.AgentConfiguration;
import io.github.opensabre.iac.agent.AgentService;
import io.github.opensabre.iac.agent.model.Agent;
import io.github.opensabre.iac.agent.model.AgentVersion;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/** Internal read/resolve contract for consumers; IAC remains the only writer. */
@RestController
@Tag(name = "第三方智能体接入")
@RequestMapping("/internal/iac")
@RequiredArgsConstructor
public class AgentConsumerController {
    private final ConsumerAccess access;
    private final AgentService agents;
    private final AgentAssetReferenceValidator assets;

    @GetMapping("/agents/{id}")
    @Operation(summary = "读取智能体")
    public Agent agent(@PathVariable String id) {
        access.requireConsumer();
        return agents.get(id);
    }

    @GetMapping("/agents/{id}/versions/{versionNo}")
    @Operation(summary = "读取指定智能体版本")
    public AgentVersion version(@PathVariable String id, @PathVariable int versionNo) {
        access.requireConsumer();
        return agents.version(id, versionNo);
    }

    @PostMapping("/assets/validate")
    @Operation(summary = "校验引用资产")
    public boolean validate(@RequestBody AgentConfiguration configuration) {
        access.requireConsumer();
        assets.validate(configuration);
        return true;
    }

    @PostMapping("/assets/snapshot")
    @Operation(summary = "生成资产快照")
    public AgentConfiguration.AssetSnapshots snapshot(@RequestBody AgentConfiguration configuration) {
        access.requireConsumer();
        return assets.snapshot(configuration);
    }
}
