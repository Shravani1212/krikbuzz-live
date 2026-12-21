package com.krikbuzz.live.config;

import com.krikbuzz.live.match.Match;
import com.krikbuzz.live.match.MatchRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
@Order(1)
public class DemoMatchSeeder implements ApplicationRunner {

    public static final String DEMO_MATCH_ID = "demo";
    private static final Logger log = LoggerFactory.getLogger(DemoMatchSeeder.class);

    private final MatchRepository matchRepository;
    private final AppProperties props;

    public DemoMatchSeeder(MatchRepository matchRepository, AppProperties props) {
        this.matchRepository = matchRepository;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!matchRepository.existsById(DEMO_MATCH_ID)) {
            Match demo = new Match(
                    DEMO_MATCH_ID,
                    "India XI vs Australia XI (Live Demo)",
                    "India XI",
                    "Australia XI",
                    Math.max(1, props.oversPerInnings()),
                    "LIVE",
                    1,
                    1,
                    0,
                    Instant.now()
            );
            matchRepository.save(demo);
            log.info("Seeded always-live demo match '{}' ({} overs/innings)", DEMO_MATCH_ID, demo.getOversPerInnings());
        }
    }
}
