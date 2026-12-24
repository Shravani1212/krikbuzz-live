package com.krikbuzz.live.simulator.controller;

import com.krikbuzz.live.simulator.service.BallSimulator;

import com.krikbuzz.live.match.dto.BallDto;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/matches")
public class SimulatorController {

    private final BallSimulator ballSimulator;

    public SimulatorController(BallSimulator ballSimulator) {
        this.ballSimulator = ballSimulator;
    }

    @PostMapping("/{id}/simulate")
    @PreAuthorize("hasRole('ADMIN')")
    public BallDto simulateBall(@PathVariable String id) {
        return ballSimulator.step(id);
    }
}
