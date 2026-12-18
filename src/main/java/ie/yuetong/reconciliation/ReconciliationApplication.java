package ie.yuetong.reconciliation;

import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class ReconciliationApplication {

    public static void main(String[] args) {
        SpringApplication.run(ReconciliationApplication.class, args);
    }

    /** Injected rather than calling Instant.now(), so tests can fix the time. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    Reconciler reconciler(@Value("${reconciliation.grace-minutes}") long graceMinutes) {
        return new Reconciler(java.time.Duration.ofMinutes(graceMinutes));
    }
}
