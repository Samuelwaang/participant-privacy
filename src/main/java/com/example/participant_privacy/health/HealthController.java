package com.example.participant_privacy.health;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {

    @GetMapping("/api/health")
    public HealthResponse health() {
        return new HealthResponse("UP", "participant-privacy");
    }

    public record HealthResponse(String status, String application) {}
}
