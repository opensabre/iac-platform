package io.github.opensabre.iac.rest;

import io.github.opensabre.boot.annotations.ResourcePermission;
import io.github.opensabre.iac.result.llm.SnapshotChatModelRouter;
import io.micrometer.core.instrument.MeterRegistry;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Reads model attempt timers already recorded by the local IAC instance. */
@RestController
@RequiredArgsConstructor
public class IacModelMonitoringController {
    private final MeterRegistry meters;

    @GetMapping("/api/iac/agent-assets/models/monitoring")
    @Operation(summary = "查看本实例的主备模型调用统计")
    @ResourcePermission(code = "iac:model:monitoring", name = "查看模型运行统计", type = "iac", description = "查看本实例模型调用次数和耗时")
    public List<Attempt> summary() {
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
