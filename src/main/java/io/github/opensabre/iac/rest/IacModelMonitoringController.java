package io.github.opensabre.iac.rest;

import io.github.opensabre.boot.annotations.ResourcePermission;
import io.github.opensabre.iac.governance.IacException;
import io.github.opensabre.iac.result.llm.SnapshotChatModelRouter;
import io.github.opensabre.iac.monitoring.IacPrometheusMonitoring;
import io.micrometer.core.instrument.MeterRegistry;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Serves instance and cross-instance IAC monitoring under one resource permission. */
@RestController
@RequiredArgsConstructor
public class IacModelMonitoringController {
    private final MeterRegistry meters;
    private final IacPrometheusMonitoring monitoring;

    @GetMapping("/api/iac/agent-assets/models/monitoring")
    @Operation(summary = "查看模型和智能体运行统计")
    @ResourcePermission(code = "iac:model:monitoring", name = "查看模型运行统计", type = "iac", description = "查看模型和智能体调用次数、Token 用量和耗时")
    public Object report(@RequestParam(defaultValue = "instance") String view,
                         @RequestParam(defaultValue = "model") String kind,
                         @RequestParam(defaultValue = "24h") String window,
                         @RequestParam(defaultValue = "business") String source,
                         @RequestParam(defaultValue = "count") String trend,
                         @RequestParam(required = false) String agentId,
                         @RequestParam(required = false) Integer version) {
        return switch (view) {
            case "instance" -> summary();
            case "runtime" -> agentId == null && version == null
                    ? monitoring.report(kind, window, source, trend)
                    : monitoring.report(kind, window, source, trend, agentId, version);
            default -> throw IacException.invalidArgument("无效的运行监控视图");
        };
    }

    List<Attempt> summary() {
        return meters.find(SnapshotChatModelRouter.ATTEMPT_METRIC).timers().stream()
                .map(timer -> {
                    var snapshot = timer.takeSnapshot();
                    return new Attempt(timer.getId().getTag("route"), timer.getId().getTag("outcome"),
                            snapshot.count(), snapshot.mean(TimeUnit.MILLISECONDS));
                })
                .sorted(Comparator.comparing(Attempt::route).reversed().thenComparing(Attempt::outcome))
                .toList();
    }

    public record Attempt(String route, String outcome, long count, double meanMillis) { }
}
