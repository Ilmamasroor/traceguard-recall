package ai.traceguard;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class TraceGuardApplication {
    public static void main(String[] args) {
        if ("live".equals(System.getenv("RUN_MODE"))) {
            LiveDemo.start();
        } else {
            SpringApplication.run(TraceGuardApplication.class, args);
        }
    }
}
