package io.github.opensabre.iac.monitoring;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.Timer;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.metadata.EmptyUsage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** Records bounded, content-free IAC execution metrics. */
@Component
public class IacRuntimeMetrics {
    public enum Source {
        BUSINESS("business"), DEBUG("debug"), CONNECTION("connection");
        private final String tag;
        Source(String tag) { this.tag = tag; }
    }

    private static final String PREFIX = "iac.runtime.";
    private static final int MAX_ASSETS = 100;
    private static final Duration[] LATENCY_BUCKETS = {
            Duration.ofMillis(100), Duration.ofMillis(500), Duration.ofSeconds(1),
            Duration.ofSeconds(2), Duration.ofSeconds(5), Duration.ofSeconds(10),
            Duration.ofSeconds(30), Duration.ofSeconds(60), Duration.ofMinutes(2),
            Duration.ofMinutes(5), Duration.ofMinutes(10)
    };

    private final MeterRegistry meters;
    private final Set<Tags> initializedSeries = ConcurrentHashMap.newKeySet();
    private final Set<String> modelAssets = new HashSet<>();
    private final Set<String> agentVersions = new HashSet<>();

    public IacRuntimeMetrics(MeterRegistry meters) {
        this.meters = meters;
    }

    public void modelAttempt(String modelId, Source source, String route, String outcome,
                             long started, ChatResponse response, AgentRun run) {
        try {
            var usage = response == null || response.getMetadata() == null ? null : response.getMetadata().getUsage();
            Integer input = usage == null || usage instanceof EmptyUsage ? null : usage.getPromptTokens();
            Integer output = usage == null || usage instanceof EmptyUsage ? null : usage.getCompletionTokens();
            if (run != null) run.add(input, output);
            String asset = bounded(modelAssets, modelId, null) ? modelId : "unattributed";
            var tags = tags("model", asset, "none", source, route, outcome);
            duration(tags, started);
            usage(tags, input == null ? null : input.longValue(), output == null ? null : output.longValue());
            if (input != null && input >= 0 && output != null && output >= 0) increment("complete.usage", tags, 1);
        } catch (RuntimeException failure) {
            logFailure(failure);
        }
    }

    public AgentRun startAgentRun(String agentId, Integer version, Source source) {
        return new AgentRun(agentId, version, source);
    }

    private synchronized boolean bounded(Set<String> values, String id, Integer version) {
        if (id == null || !id.matches("[A-Za-z0-9_-]{1,64}")) return false;
        String key = version == null ? id : id + ":" + version;
        return values.contains(key) || (values.size() < MAX_ASSETS && values.add(key));
    }

    private Tags tags(String kind, String asset, String version, Source source, String route, String outcome) {
        return Tags.of("kind", kind, "asset", asset, "version", version, "source", source.tag,
                "route", route, "outcome", outcome);
    }

    private void duration(Tags tags, long started) {
        markCreated("duration", tags, "none");
        Timer.builder(PREFIX + "duration").tags(tags).serviceLevelObjectives(LATENCY_BUCKETS)
                .register(meters).record(System.nanoTime() - started, TimeUnit.NANOSECONDS);
    }

    private void usage(Tags tags, Long input, Long output) {
        if (input != null && input >= 0) recordTokens(tags, "input", input);
        if (output != null && output >= 0) recordTokens(tags, "output", output);
    }

    private void increment(String name, Tags tags, double amount) {
        markCreated(name.replace('.', '_'), tags, "none");
        meters.counter(PREFIX + name, tags).increment(amount);
    }

    private void recordTokens(Tags tags, String direction, long amount) {
        markCreated("tokens", tags, direction);
        meters.counter(PREFIX + "tokens", tags.and("direction", direction)).increment(amount);
    }

    /** Tracks newly appearing series so a window can include observations made before their first scrape. */
    private void markCreated(String family, Tags tags, String direction) {
        var series = tags.and("family", family, "direction", direction);
        if (initializedSeries.add(series)) {
            Gauge.builder(PREFIX + "created.timestamp.seconds", Instant.now(), Instant::getEpochSecond)
                    .tags(series).strongReference(true).register(meters);
        }
    }

    private static void logFailure(RuntimeException failure) {
        LoggerFactory.getLogger(IacRuntimeMetrics.class).debug("IAC runtime metric recording failed ({})",
                failure.getClass().getSimpleName());
    }

    /** Accumulates all model attempts for one synchronous execution. */
    public final class AgentRun {
        private final String agentId;
        private final Integer version;
        private final Source source;
        private final long started = System.nanoTime();
        private Long input;
        private Long output;
        private int attempts;
        private int complete;

        private AgentRun(String agentId, Integer version, Source source) {
            this.agentId = agentId;
            this.version = version;
            this.source = source;
        }

        private void add(Integer inputTokens, Integer outputTokens) {
            attempts++;
            if (inputTokens != null && inputTokens >= 0) input = (input == null ? 0 : input) + inputTokens;
            if (outputTokens != null && outputTokens >= 0) output = (output == null ? 0 : output) + outputTokens;
            if (inputTokens != null && inputTokens >= 0 && outputTokens != null && outputTokens >= 0) complete++;
        }

        /** Records the outcome after tools and model execution have finished. */
        public void finish(boolean success) {
            try {
                boolean identified = version != null && bounded(agentVersions, agentId, version);
                var tags = tags("agent", identified ? agentId : "unattributed",
                        identified ? version.toString() : "none", source, "none", success ? "success" : "error");
                duration(tags, started);
                usage(tags, input, output);
                if (attempts > 0) increment("associated.attempts", tags, attempts);
                if (complete > 0) increment("complete.usage", tags, complete);
            } catch (RuntimeException failure) {
                logFailure(failure);
            }
        }
    }
}
