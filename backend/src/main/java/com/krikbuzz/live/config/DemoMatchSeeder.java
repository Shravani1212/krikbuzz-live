package com.krikbuzz.live.config;

import com.krikbuzz.live.match.entity.Match;
import com.krikbuzz.live.match.repository.MatchRepository;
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

    private static final Logger log = LoggerFactory.getLogger(DemoMatchSeeder.class);

    private final MatchRepository matchRepository;
    private final AppProperties props;

    public DemoMatchSeeder(MatchRepository matchRepository, AppProperties props) {
        this.matchRepository = matchRepository;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        AppProperties.Simulator.DemoMatch demoCfg = props.simulator().demoMatch();
        String matchId = demoCfg.id();
        if (!matchRepository.existsById(matchId)) {
            Match demo = new Match(
                    matchId,
                    demoCfg.title(),
                    demoCfg.teamA(),
                    demoCfg.teamB(),
                    Math.max(1, props.simulator().oversPerInnings()),
                    "LIVE",
                    1,
                    1,
                    0,
                    Instant.now()
            );
            matchRepository.save(demo);
            log.info("Seeded always-live demo match '{}' ({} overs/innings)", matchId, demo.getOversPerInnings());
        }
    }
}
