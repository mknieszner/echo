package pl.feedback;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import tools.jackson.databind.JsonNode;
import java.time.Duration;
import java.net.http.HttpClient;
import java.util.*;

@Component
class Jira {
    private final RestClient client;
    private final String issue;
    private final String downloadPath;

    Jira(Environment env) {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(Duration.ofSeconds(15));
        client = RestClient.builder().baseUrl(env.getRequiredProperty("JIRA_BASE_URL"))
            .requestFactory(factory).defaultHeader("Authorization","Bearer "+env.getRequiredProperty("JIRA_TOKEN")).build();
        issue = env.getRequiredProperty("JIRA_ISSUE");
        downloadPath = env.getProperty("JIRA_DOWNLOAD_PATH","/rest/api/2/attachment/content/{id}");
        if (!downloadPath.startsWith("/") || downloadPath.startsWith("//"))
            throw new IllegalArgumentException("Expected relative attachment path");
    }

    JsonNode fields(String names) {
        var result = client.get().uri("/rest/api/2/issue/{issue}?fields={names}",issue,names)
            .header("Cache-Control","no-cache").retrieve().body(JsonNode.class);
        if (result==null || !result.path("fields").isObject())
            throw new IllegalStateException("Missing Jira fields");
        return result.path("fields");
    }

    void upload(String name, byte[] data) {
        var form = new LinkedMultiValueMap<String,Object>();
        form.add("file",new ByteArrayResource(data) {
            public String getFilename() { return name; }
        });
        var result = client.post().uri("/rest/api/2/issue/{issue}/attachments",issue).header("X-Atlassian-Token","no-check")
            .body(form).retrieve().body(JsonNode.class);
        if (result==null || !name.equals(result.path(0).path("filename").asString("")))
            throw new IllegalStateException("Missing attachment confirmation");
    }

    Map<String,String> list() {
        var files = new TreeMap<String,String>();
        for (var item : fields("attachment").path("attachment")) {
            String name = item.path("filename").asString("");
            String id = item.path("id").asString("");
            if (name.matches("feedback-[0-9a-f-]{36}\\.enc") && id.matches("[0-9]+"))
                files.put(name,id);
        }
        return files;
    }

    byte[] download(String id, String filename) {
        return client.get().uri(downloadPath, Map.of("id",id,"filename",filename)).retrieve().body(byte[].class);
    }
}
