package io.github.opensabre.iac.monitoring;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.opensabre.iac.governance.IacException;
import org.junit.jupiter.api.Test;

import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Flow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class IacPrometheusMonitoringTest {
    private final HttpClient client = mock(HttpClient.class);
    private final IacPrometheusMonitoring monitoring = new IacPrometheusMonitoring(
            new ObjectMapper(), "http://prometheus:9090", client);

    @Test
    @SuppressWarnings("unchecked")
    void groupsFixedQueriesByAssetAndKeepsMissingTrendBuckets() throws Exception {
        when(client.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(invocation -> {
            HttpRequest request = invocation.getArgument(0);
            assertThat(request.method()).isEqualTo("POST");
            String query = URLDecoder.decode(requestBody(request), StandardCharsets.UTF_8);
            var response = (HttpResponse<String>) mock(HttpResponse.class);
            when(response.statusCode()).thenReturn(200);
            assertThat(query).contains("application=\"iac-platform\"", "kind=\"agent\"", "source=\"debug\"");
            if (request.uri().getPath().equals("/api/v1/query")) {
                assertThat(query).contains("by (asset,version)", "histogram_quantile(0.95", "associated_attempts_total",
                        "iac_runtime_created_timestamp_seconds");
                when(response.body()).thenReturn("""
                        {"status":"success","data":{"resultType":"vector","result":[
                          {"metric":{"asset":"a1","version":"2","stat":"count"},"value":[1,"1"]},
                          {"metric":{"asset":"a1","version":"2","stat":"attempts"},"value":[1,"2"]},
                          {"metric":{"asset":"a1","version":"2","stat":"p95Millis"},"value":[1,"NaN"]}
                        ]}}
                        """);
            } else {
                assertThat(query).contains("iac_runtime_tokens_total", "[150s]", "&step=150");
                String end = query.split("&end=")[1].split("&")[0];
                when(response.body()).thenReturn("""
                        {"status":"success","data":{"resultType":"matrix","result":[{"metric":{"stat":"tokens"},"values":[[%s,"13"]]}]}}
                        """.formatted(end));
            }
            return response;
        });
        var report = monitoring.report("agent", "1h", "debug", "tokens");
        assertThat(report.rows()).containsExactly(new IacPrometheusMonitoring.Row("a1", "2",
                Map.of("count", 1.0, "attempts", 2.0)));
        assertThat(report.points()).hasSize(24);
        assertThat(report.points().getFirst().value()).isNull();
        assertThat(report.points().getLast().value()).isEqualTo(13);
    }

    private static String requestBody(HttpRequest request) throws Exception {
        var subscriber = HttpResponse.BodySubscribers.ofString(StandardCharsets.UTF_8);
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<ByteBuffer>() {
            public void onSubscribe(Flow.Subscription subscription) { subscriber.onSubscribe(subscription); }
            public void onNext(ByteBuffer item) { subscriber.onNext(List.of(item)); }
            public void onError(Throwable error) { subscriber.onError(error); }
            public void onComplete() { subscriber.onComplete(); }
        });
        return subscriber.getBody().toCompletableFuture().get();
    }

    @Test
    void rejectsUnrecognizedFiltersWithoutContactingPrometheus() {
        for (String window : List.of("30d", "1h]")) {
            assertThatThrownBy(() -> monitoring.report("agent", window, "all", "count"))
                    .hasMessageContaining("无效");
        }
        verifyNoInteractions(client);
    }

    @Test
    @SuppressWarnings("unchecked")
    void separatesWholeWindowTotalsFromVersionRowsAndPreservesMissingBuckets() throws Exception {
        var client = mock(HttpClient.class);
        HttpResponse<String> summary = mock(HttpResponse.class);
        HttpResponse<String> trend = mock(HttpResponse.class);
        when(summary.statusCode()).thenReturn(200);
        when(trend.statusCode()).thenReturn(200);
        when(summary.body()).thenReturn("""
                {"status":"success","data":{"resultType":"vector","result":[
                  {"metric":{"stat":"count","asset":"agent-1","version":"2"},"value":[1,"8"]},
                  {"metric":{"stat":"total_count"},"value":[1,"8"]},
                  {"metric":{"stat":"total_errors"},"value":[1,"0"]},
                  {"metric":{"stat":"total_p95Millis"},"value":[1,"1200"]},
                  {"metric":{"stat":"total_targets"},"value":[1,"2"]},
                  {"metric":{"stat":"total_targetsUp"},"value":[1,"1"]}
                ]}}
                """);
        when(trend.body()).thenReturn("""
                {"status":"success","data":{"resultType":"matrix","result":[]}}
                """);
        when(client.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(summary, trend);

        var monitoring = new IacPrometheusMonitoring(new ObjectMapper(), "http://localhost:9090", client);
        var report = monitoring.report("agent", "24h", "business", "errors", "agent-1", 2);

        assertThat(report.rows()).singleElement().satisfies(row -> {
            assertThat(row.asset()).isEqualTo("agent-1");
            assertThat(row.version()).isEqualTo("2");
            assertThat(row.stats()).containsEntry("count", 8.0);
        });
        assertThat(report.totals()).containsEntry("errors", 0.0).containsEntry("p95Millis", 1200.0)
                .containsEntry("targets", 2.0).containsEntry("targetsUp", 1.0);
        assertThat(report.trends()).containsKeys("count", "errors", "inputTokens", "outputTokens", "meanMillis", "p95Millis");
        assertThat(report.points()).hasSize(24).allSatisfy(point -> assertThat(point.value()).isNull());
    }

    @Test
    void rejectsUnsupportedFilterCombinationsBeforeQueryingPrometheus() {
        var client = mock(HttpClient.class);
        var monitoring = new IacPrometheusMonitoring(new ObjectMapper(), "http://localhost:9090", client);

        assertThatThrownBy(() -> monitoring.report("agent", "24h", "business", "errors", null, 2))
                .isInstanceOf(IacException.class);
        assertThatThrownBy(() -> monitoring.report("model", "24h", "business", "count", "agent-1", null))
                .isInstanceOf(IacException.class);
        verifyNoInteractions(client);
    }
}
