/Users/zhoutaoo/.rvm/scripts/rvm:20: operation not permitted: ps
package io.github.opensabre.iac.modelprofile;

import io.github.opensabre.iac.monitoring.IacRuntimeMetrics;
import io.github.opensabre.iac.monitoring.IacRuntimeMetrics.Source;
import org.springframework.ai.chat.model.ChatResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.opensabre.iac.governance.IacException;
import io.github.opensabre.iac.modelprofile.dao.IacModelProfileMapper;
import io.github.opensabre.iac.modelprofile.model.IacModelProfile;
import io.github.opensabre.iac.result.llm.SnapshotChatModelRouter;
import io.github.opensabre.iac.result.llm.ModelFailure;
import org.springframework.ai.chat.prompt.Prompt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Tests a persisted model profile without exposing provider credentials or raw failures. */
@Service
public class ModelConnectionTestService {
    private static final Logger log = LoggerFactory.getLogger(ModelConnectionTestService.class);
    private final IacModelProfileMapper mapper;
    private final SnapshotChatModelRouter modelRouter;
    private final ObjectMapper objectMapper;
    private final IacRuntimeMetrics metrics;

    public ModelConnectionTestService(IacModelProfileMapper mapper, SnapshotChatModelRouter modelRouter,
                                      ObjectMapper objectMapper, IacRuntimeMetrics metrics) {
        this.mapper = mapper;
        this.modelRouter = modelRouter;
        this.objectMapper = objectMapper;
        this.metrics = metrics;
    }

    /** Sends a minimal prompt and reports only safe connection diagnostics. */
    public ConnectionTestResult test(String id) {
        IacModelProfile profile = mapper.selectById(id);
        if (profile == null) throw IacException.notFound("模型配置不存在: " + id);
        long started = System.nanoTime();
        ChatResponse response = null;
        String outcome = "error";
        try {
            response = modelRouter.create(objectMapper.valueToTree(profile))
                .call(new Prompt("请只回复 OK"));
            outcome = response == null ? "empty" : "success";
            if (response == null) throw new IllegalStateException("empty response");
            log.info("IAC model connection test succeeded modelId={} provider={} model={} elapsedMs={}",
                profile.getId(), profile.getProvider(), profile.getModelName(), elapsedMillis(started));
            return new ConnectionTestResult(true, "连接成功", elapsedMillis(started), profile.getProvider(), profile.getModelName(), "OK");
        } catch (RuntimeException exception) {
            // Provider exceptions may contain request headers or remote payloads, so never return them to the client.
            ModelFailure diagnostic = ModelFailure.from(exception);
            log.warn("IAC model connection test failed modelId={} provider={} model={} elapsedMs={} failureCode={} errorType={} status={}",
                profile.getId(), profile.getProvider(), profile.getModelName(), elapsedMillis(started), diagnostic.name(),
                exception.getClass().getSimpleName(), httpStatus(exception));
            return new ConnectionTestResult(false, diagnostic.message(), elapsedMillis(started),
                profile.getProvider(), profile.getModelName(), diagnostic.name());
        } finally {
            metrics.modelAttempt(id, Source.CONNECTION, "direct", outcome, started, response, null);
        }
    }

    private static String httpStatus(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof com.openai.errors.OpenAIServiceException response) {
                return Integer.toString(response.statusCode());
            }
        }
        return "none";
    }

    private static long elapsedMillis(long started) {
        return (System.nanoTime() - started) / 1_000_000;
    }

    /** Safe model connection result returned to administrators. */
    public record ConnectionTestResult(boolean success, String message, long latencyMillis,
                                       String provider, String modelName, String code) { }
}
