package io.github.opensabre.iac.rest;

import io.github.opensabre.iac.result.llm.SnapshotChatModelRouter;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class IacModelMonitoringControllerTest {
    @Test
    void reportsOnlyRecordedModelAttemptsWithDurationInMilliseconds() {
        var meters = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        var controller = new IacModelMonitoringController(meters, null);
        assertThat(controller.summary()).isEmpty();

        var primary = meters.timer(SnapshotChatModelRouter.ATTEMPT_METRIC, "route", "primary", "outcome", "error");
        primary.record(Duration.ofMillis(10));
        primary.record(Duration.ofMillis(30));
        meters.timer(SnapshotChatModelRouter.ATTEMPT_METRIC, "route", "fallback", "outcome", "success")
                .record(Duration.ofMillis(50));
        meters.timer("unrelated").record(Duration.ofMillis(100));

        assertThat(controller.summary()).containsExactly(
                new IacModelMonitoringController.Attempt("primary", "error", 2, 20),
                new IacModelMonitoringController.Attempt("fallback", "success", 1, 50));
        assertThat(meters.scrape()).contains(
                "iac_model_attempt_seconds_count{outcome=\"error\",route=\"primary\"} 2",
                "iac_model_attempt_seconds_count{outcome=\"success\",route=\"fallback\"} 1",
                "iac_model_attempt_seconds_sum{outcome=\"error\",route=\"primary\"} 0.04");
    }
}
