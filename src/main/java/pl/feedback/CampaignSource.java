package pl.feedback;

import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
@Profile("collector")
class CampaignSource {
    private final Jira jira;
    private final String name, message, prompt;

    CampaignSource(Jira jira, Environment env) {
        this.jira = jira;
        name = field(env,"system-name");
        message = field(env,"system-message");
        prompt = field(env,"initial-prompt");
        if (name.equals(message) || prompt.equals(message) || prompt.equals(name))
            throw new IllegalArgumentException("Choose three distinct Jira fields");
    }

    private static String field(Environment env, String role) {
        String key = "feedback.jira." + role + "-field";
        String value = env.getRequiredProperty(key).strip();
        if (!value.matches("[a-zA-Z][a-zA-Z0-9_]*"))
            throw new IllegalArgumentException("Invalid Jira field ID for " + key);
        return value;
    }

    Campaign load() {
        try {
            var fields = jira.fields(String.join(",",name,message,prompt));
            return new Campaign(Campaign.required(fields,name),Campaign.required(fields,message),
                Campaign.required(fields,prompt));
        } catch (RuntimeException ex) {
            org.slf4j.LoggerFactory.getLogger(CampaignSource.class)
                .warn("Campaign unavailable ({})",ex.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Campaign unavailable");
        }
    }
}
