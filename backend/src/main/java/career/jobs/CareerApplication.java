package career.jobs;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class CareerApplication {
    public static void main(String[] args) { SpringApplication.run(CareerApplication.class, args); }
    @Bean Clock jobClock() { return Clock.system(ZoneId.of("Asia/Shanghai")); }
}
