package io.github.opensabre.iac.monitoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.opensabre.iac.governance.IacException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.LongStream;

/** Queries cross-instance IAC totals and time buckets using server-owned PromQL. */
@Service
public class IacPrometheusMonitoring {
    private static final Map<String, Duration> WINDOWS = Map.of(
            "1h", Duration.ofHours(1), "24h", Duration.ofDays(1), "7d", Duration.ofDays(7));
    private static final Set<String> SOURCES = Set.of("all", "business", "debug", "connection");
    private static final Set<String> TRENDS = Set.of("count", "errors", "tokens", "inputTokens", "outputTokens", "meanMillis", "p95Millis");

    private static final List<String> AGENT_TRENDS =
            List.of("count", "errors", "inputTokens", "outputTokens", "meanMillis", "p95Millis");

    private final ObjectMapper json;
    private final String url;
    private final HttpClient client;

    @Autowired
    public IacPrometheusMonitoring(ObjectMapper json,
            @Value("${iac.monitoring.prometheus-url:${PROMETHEUS_URL:http://localhost:9090}}") String url) {
        this(json, url, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
    }

    IacPrometheusMonitoring(ObjectMapper json, String url, HttpClient client) {
        this.client = client;
        this.json = json;
        this.url = url.replaceAll("/$", "");
    }

    public Report report(String kind, String window, String source, String trend) {
        return report(kind, window, source, trend, null, null);
    }

    public Report report(String kind, String window, String source, String trend, String agentId, Integer version) {
        Duration span = WINDOWS.get(window);
        if (!Set.of("model", "agent").contains(kind) || span == null
                || !SOURCES.contains(source) || !TRENDS.contains(trend)) {
            throw IacException.invalidArgument("无效的运行监控筛选条件");
        }
        if ((agentId != null && (!"agent".equals(kind) || !agentId.matches("[A-Za-z0-9_-]{1,128}")))
                || (version != null && (agentId == null || version < 1))) {
            throw IacException.invalidArgument("无效的智能体或版本");
        }
        String labels = "application=\"iac-platform\",kind=\"" + kind + "\"";
        if (!"all".equals(source)) labels += ",source=\"" + source + "\"";

        if (agentId != null) labels += ",asset=\"" + agentId + "\"";
        if (version != null) labels += ",version=\"" + version + "\"";

        long step = span.toSeconds() / 24;
        long end = Instant.now().getEpochSecond();
        var summary = expressions(kind, labels, span.toSeconds() + "s", true);
        var totals = new LinkedHashMap<String, Double>();
        if ("agent".equals(kind)) {
            expressions(kind, labels, span.toSeconds() + "s", false)
                    .forEach((key, expression) -> summary.put("total_" + key, expression));
            summary.put("total_targets", "count(up{application=\"iac-platform\"})");
            summary.put("total_targetsUp", "sum(up{application=\"iac-platform\"})");
        }
        String combined = labelStats(summary);
        var rows = new LinkedHashMap<List<String>, Map<String, Double>>();
        for (JsonNode item : query("/api/v1/query", combined, "&time=" + end, "vector")) {
            var metric = item.path("metric");
            Double value = number(item.path("value").path(1));
            if (value != null) {
                String stat = metric.path("stat").asText();
                if (stat.startsWith("total_")) {
                    totals.put(stat.substring("total_".length()), value);
                } else {
                    var key = List.of(metric.path("asset").asText(), metric.path("version").asText());
                    rows.computeIfAbsent(key, ignored -> new LinkedHashMap<>()).put(stat, value);
                }
            }
        }

        String bucket = step + "s";
        var trendExpressions = expressions(kind, labels, bucket, false);
        trendExpressions.put("tokens", aggregate("tokens_total", labels, bucket, ""));
        boolean agentReport = "agent".equals(kind);
        var selectedTrends = new LinkedHashMap<String, String>();
        if (agentReport) {
            AGENT_TRENDS.forEach(key -> selectedTrends.put(key, trendExpressions.get(key)));
        }
        selectedTrends.put(trend, trendExpressions.get(trend));
        String trendQuery = agentReport ? labelStats(selectedTrends) : selectedTrends.get(trend);
        String range = "&start=" + (end - span.toSeconds() + step) + "&end=" + end + "&step=" + step;
        var samples = new HashMap<String, Map<Long, Double>>();
        for (JsonNode series : query("/api/v1/query_range", trendQuery, range, "matrix")) {
            String key = agentReport ? series.path("metric").path("stat").asText() : trend;
            var values = samples.computeIfAbsent(key, ignored -> new HashMap<>());
            for (JsonNode pair : series.path("values")) {
                values.put(pair.path(0).asLong(), number(pair.path(1)));
            }
        }
        var trends = new LinkedHashMap<String, List<Point>>();
        for (String key : selectedTrends.keySet()) {
            var values = samples.getOrDefault(key, Map.of());
            trends.put(key, LongStream.rangeClosed(1, 24)
                    .mapToObj(index -> {
                        long timestamp = end - span.toSeconds() + index * step;
                        return new Point(timestamp, values.get(timestamp));
                    }).toList());
        }
        return new Report(rows.entrySet().stream()
                .map(row -> new Row(row.getKey().getFirst(), row.getKey().getLast(), row.getValue())).toList(),
                trends.get(trend), totals, agentReport ? trends : Map.of());
    }

    private static String labelStats(Map<String, String> expressions) {
        return expressions.entrySet().stream()
                .map(entry -> "label_replace((" + entry.getValue() + "),\"stat\",\""
                        + entry.getKey() + "\",\"asset\",\".*\")")
                .reduce((left, right) -> left + " or " + right).orElseThrow();
    }

    private static Map<String, String> expressions(String kind, String labels, String range, boolean byAsset) {
        String group = byAsset ? "asset,version" : "";
        var stats = new LinkedHashMap<String, String>();
        String count = aggregate("duration_seconds_count", labels, range, group);
        stats.put("count", count);
        stats.put("success", aggregate("duration_seconds_count", labels + ",outcome=\"success\"", range, group));
        String errors = aggregate("duration_seconds_count", labels + ",outcome!=\"success\"", range, group);
        stats.put("errors", "(" + errors + " or (" + count + ") * 0)");
        stats.put("inputTokens", aggregate("tokens_total", labels + ",direction=\"input\"", range, group));
        stats.put("outputTokens", aggregate("tokens_total", labels + ",direction=\"output\"", range, group));
        stats.put("completeUsage", aggregate("complete_usage_total", labels, range, group));
        stats.put("meanMillis", aggregate("duration_seconds_sum", labels, range, group) + " / (" + count + " > 0) * 1000");
        String bucketGroup = byAsset ? group + ",le" : "le";
        stats.put("p95Millis", "histogram_quantile(0.95,"
                + aggregate("duration_seconds_bucket", labels, range, bucketGroup) + ") * 1000");
        if ("agent".equals(kind)) {
            stats.put("attempts", aggregate("associated_attempts_total", labels, range, group));
        } else {
            stats.put("fallback", aggregate("duration_seconds_count", labels + ",route=\"fallback\"", range, group));
        }
        return stats;
    }

    private static String aggregate(String metric, String labels, String range, String group) {
        String grouping = group.isEmpty() ? "" : " by (" + group + ")";
        String family = metric.startsWith("duration_seconds_") ? "duration" : metric.replaceFirst("_total$", "");
        String series = "iac_runtime_" + metric + "{" + labels + "}[" + range + "]";
        String created = "iac_runtime_created_timestamp_seconds{" + labels + ",family=\"" + family + "\"}";
        String oldest = "min_over_time(" + series + ")";
        String zero = "0 * " + oldest;
        String join = family.equals("tokens") ? " ignoring(family) " : " ignoring(family,direction,le) ";
        String seconds = range.substring(0, range.length() - 1);
        String newSeries = "(last_over_time(" + created + "[" + range + "]) > time() - " + seconds + ") and (changes("
                + created + "[" + range + "]) == 0)";
        return "sum" + grouping + " ((increase(" + series + ") or (" + zero + "))"
                + " + ((" + oldest + " and" + join + "(" + newSeries + ")) or (" + zero + ")))";
    }

    private JsonNode query(String path, String expression, String options, String type) {
        try {
            String form = "query=" + URLEncoder.encode(expression, StandardCharsets.UTF_8) + options;
            var request = HttpRequest.newBuilder(URI.create(url + path)).timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(form)).build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() == 200) {
                var result = json.readTree(response.body());
                if (result != null && "success".equals(result.path("status").asText())
                        && type.equals(result.path("data").path("resultType").asText())
                        && result.path("data").path("result").isArray()) {
                    return result.path("data").path("result");
                }
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        } catch (IOException | IllegalArgumentException error) {
            // Do not expose infrastructure details through the management API.
        }
        throw IacException.invalidState("运行监控数据暂不可用");
    }

    private static Double number(JsonNode node) {
        double value = node.asDouble(Double.NaN);
        return Double.isFinite(value) ? value : null;
    }

    public record Row(String asset, String version, Map<String, Double> stats) { }
    public record Point(long time, Double value) { }
    public record Report(List<Row> rows, List<Point> points, Map<String, Double> totals,
                         Map<String, List<Point>> trends) {
        public Report(List<Row> rows, List<Point> points) {
            this(rows, points, Map.of(), Map.of());
        }
    }
}
