package pl.feedback;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.EnableScheduling;
import java.util.*;

@SpringBootApplication
@EnableScheduling
public class Application {
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }


    Application(Environment env) {
        var profiles = List.of(env.getActiveProfiles());
        boolean review = profiles.contains("reviewer");
        if (profiles.size() != 1 || !(review || profiles.contains("collector")))
            throw new IllegalStateException("Select collector or reviewer");
        if (review && !"127.0.0.1".equals(env.getProperty("server.address")))
            throw new IllegalStateException("Reviewer requires loopback");
    }


}
