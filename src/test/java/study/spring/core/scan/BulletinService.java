package study.spring.core.scan;

import java.time.Clock;
import java.time.LocalDate;
import org.springframework.stereotype.Service;

@Service
public class BulletinService {
    private final Clock clock;

    public BulletinService(Clock clock) {
        this.clock = clock;
    }

    public LocalDate issueDate() {
        return LocalDate.now(clock);
    }
}
