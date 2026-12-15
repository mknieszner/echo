package pl.feedback;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CampaignTest {
    private final JsonMapper json = new JsonMapper();

    @Test void refreshesAllFieldsTogetherWithoutChangingPreviousCampaign() {
        var jira = mock(Jira.class);
        var env = new MockEnvironment()
            .withProperty("feedback.jira.system-name-field","customfield_10")
            .withProperty("feedback.jira.system-message-field","customfield_20")
            .withProperty("feedback.jira.initial-prompt-field","description");
        var source = new CampaignSource(jira,env);
        String ids = "customfield_10,customfield_20,description";
        when(jira.fields(ids)).thenReturn(json.readTree("""
            {"customfield_10":"CRM Demo","customfield_20":"Prompt A","description":"{{systemName}} {{rating}}/5"}
            """)).thenReturn(json.readTree("""
            {"customfield_10":"CRM Demo 2","customfield_20":"Prompt B","description":"Ask"}
            """)).thenReturn(json.readTree("{}"));
        var first = source.load();
        var second = source.load();
        assertEquals("Prompt A",first.systemMessage());
        assertEquals("CRM Demo 1/5",first.opening(1));
        assertEquals("Prompt B",second.systemMessage());
        assertEquals("Ask\n\nOcena pracownika: 5/5.",second.opening(5));
        assertThrows(ResponseStatusException.class,source::load);
        verify(jira,times(3)).fields(ids);
    }

    @Test void supportsRichTextButRejectsBlankContent() {
        var fields = json.readTree("""
            {"description":{"type":"doc","content":[
              {"type":"paragraph","content":[{"type":"text","text":"First"}]},
              {"type":"paragraph","content":[{"type":"text","text":"Second"}]}
            ]},"summary":" "}
            """);
        assertEquals("First\nSecond",Campaign.required(fields,"description"));
        assertThrows(IllegalArgumentException.class,()->Campaign.required(fields,"summary"));
    }
}
