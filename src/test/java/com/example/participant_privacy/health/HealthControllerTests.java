package com.example.participant_privacy.health;

import com.example.participant_privacy.config.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(HealthController.class)
@Import(SecurityConfig.class)
class HealthControllerTests {

    @Autowired
    private MockMvc mvc;

    @Test
    void healthIsPublicAndReturnsStatus() throws Exception {
        mvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.application").value("participant-privacy"));
    }

    @Test
    void otherRoutesRequireAuthentication() throws Exception {
        mvc.perform(get("/api/participants/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void comparisonIsNotPublicOutsideSourceProfile() throws Exception {
        mvc.perform(get("/api/demo/private-mean"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/demo/saved-mean"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/demo/comparison"))
                .andExpect(status().isUnauthorized());
    }
}
