package pl.feedback;

import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.web.server.ResponseStatusException;
import java.nio.file.*;
import java.security.*;
import java.util.*;

@RestController
@Profile("reviewer")
class Reviewer {
    private final Jira jira;
    private final PrivateKey key;

    Reviewer(Jira jira, Environment env) throws Exception {
        this.jira = jira;
        var store = KeyStore.getInstance("PKCS12");
        var pass = env.getRequiredProperty("KEYSTORE_PASSWORD").toCharArray();
        try (var in = Files.newInputStream(Path.of(env.getRequiredProperty("KEYSTORE_FILE")))) {
            store.load(in,pass);
            key = (PrivateKey)Objects.requireNonNull(store.getKey("feedback",pass));
        } finally { Arrays.fill(pass,'\0'); }
    }

    @GetMapping("/api/config")
    Map<String,Object> config() {
        return Map.of("review",true,"product","Archiwum opinii");
    }

    @GetMapping("/api/review")
    ResponseEntity<List<String>> review(@RequestHeader("Host") String host,
            @RequestHeader("X-Feedback") String marker) throws Exception {
        if (!host.matches("(localhost|127\\.0\\.0\\.1)(:[0-9]+)?") || !"1".equals(marker))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var result = new ArrayList<String>();
        for (var file : jira.list().entrySet()) {
            try { result.add(new String(Envelope.open(key,jira.download(file.getValue(),file.getKey())),java.nio.charset.StandardCharsets.UTF_8)); }
            catch (Exception ex) { result.add(""); }
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }
}
