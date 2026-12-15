package pl.feedback;

import com.microsoft.copilot.*;
import com.microsoft.copilot.generated.AssistantMessageDeltaEvent;
import com.microsoft.copilot.rpc.*;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.nio.file.*;

@Component
@Profile("collector")
class Interview implements AutoCloseable {
    private final CopilotClient client;
    private final SessionInferenceOptions inference;
    private final String model;

    Interview(Environment env) throws Exception {
        model = env.getRequiredProperty("LLM_MODEL");
        var provider = new NamedProviderConfig().setName("custom").setType("openai")
            .setWireApi(env.getProperty("LLM_WIRE_API","responses"))
            .setBaseUrl(env.getRequiredProperty("LLM_BASE_URL")).setApiKey(env.getRequiredProperty("LLM_API_KEY"));
        inference = new SessionInferenceOptions().setDefaultProvider("custom").setProviders(List.of(provider))
            .setModels(List.of(new ProviderModelConfig().setId(model).setProvider("custom").setWireModel(model)));
        var home = Files.createTempDirectory("feedback-");
        client = new CopilotClient(new CopilotClientOptions().setMode(CopilotClientMode.EMPTY)
            .setRuntime(RuntimeConnection.forSpawnedStdio().setBaseDirectory(home.toString())));
        client.start().get(45, TimeUnit.SECONDS);
    }

    CopilotSession open(String id, String systemMessage) throws Exception {
        return client.createSession(new CreateSessionOptions().setSessionId(id).setModel(model)
            .setInference(inference).setEnableConfigDiscovery(false)
            .setGitHub(new SessionGitHubOptions().setCapi(new CapiSessionOptions().setEnabled(false))
                .setTelemetryEnabled(false).setFetchManagedSettings(false))
            .setState(new SessionStateOptions().setEnableCrossSessionStore(false)
                .setMemory(new MemoryConfiguration().setEnabled(false)))
            .setTools(new SessionToolOptions().setAvailableTools(List.of()))
            .setPermissions(new SessionPermissionOptions().setOnRequest((req,ctx) ->
                CompletableFuture.completedFuture(PermissionRequestResult.reject("No tools"))))
            .setEvents(new SessionEventOptions().setStreaming(true))
            .setSystemMessage(new SystemMessageConfig().setMode(SystemMessageMode.REPLACE).setContent(systemMessage)))
            .get(40,TimeUnit.SECONDS);
    }

    String reply(CopilotSession session, String text, Consumer<String> stream) throws Exception {
        try (var listener = session.on(AssistantMessageDeltaEvent.class, e -> stream.accept(e.getData().deltaContent()))) {
            var answer = session.sendAndWait(new MessageOptions().setPrompt(text), 90000).get(95,TimeUnit.SECONDS);
            return Objects.requireNonNull(answer.getData().content());
        }
    }

    void dispose(String id, CopilotSession session) throws Exception {
        if (session != null) session.close();
        client.deleteSession(id).get(15,TimeUnit.SECONDS);
    }
    public void close() { client.close(); }
}
