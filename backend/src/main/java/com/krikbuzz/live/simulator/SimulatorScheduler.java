package com.krikbuzz.live.simulator;

import com.krikbuzz.live.config.AppProperties;
import com.krikbuzz.live.config.DemoMatchSeeder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Order(2)
public class SimulatorScheduler implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SimulatorScheduler.class);

    private final BallSimulator ballSimulator;
    private final AppProperties props;
    private volatile boolean initialized = false;

    public SimulatorScheduler(BallSimulator ballSimulator, AppProperties props) {
        this.ballSimulator = ballSimulator;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        ballSimulator.initCounterFromDb(DemoMatchSeeder.DEMO_MATCH_ID);
        initialized = true;
    }

    @Scheduled(fixedDelayString = "${app.ball-interval-ms:2000}", initialDelay = 1500)
    public void tickDemoMatch() {
        if (!initialized || !props.simulatorEnabled()) {
            return;
        }
        try {
            ballSimulator.step(DemoMatchSeeder.DEMO_MATCH_ID);
        } catch (Exception ex) {
            log.error("Demo simulator tick failed", ex);
        }
    }
}
