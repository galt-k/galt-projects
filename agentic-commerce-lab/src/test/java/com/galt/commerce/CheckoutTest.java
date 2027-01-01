package com.galt.commerce;

import com.galt.commerce.agent.GeminiPlanner;
import com.galt.commerce.merchant.Offer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class CheckoutTest {
    @TestBean GeminiPlanner gemini;
    @Autowired ObjectMapper json;

    static GeminiPlanner gemini() {
        return new GeminiPlanner("", "") {
            @Override public String select(java.util.List<Offer> offers, int budgetCents) {
                return "B";
            }
        };
    }
    @Autowired JdbcTemplate db;
    MockMvc http;

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        http = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void catalogAndHappyPath() throws Exception {
        http.perform(get("/lab/offers")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].merchant").value("A"))
                .andExpect(jsonPath("$[1].merchant").value("B"));
        checkRun("NONE", "CONFIRMED", 1);
    }

    @Test
    void identicalTimeoutObservationsHaveDifferentEffects() throws Exception {
        checkRun("TIMEOUT_BEFORE", "TIMEOUT", 0);
        checkRun("TIMEOUT_AFTER", "TIMEOUT", 1);
    }

    private void checkRun(String fault, String observation, int count) throws Exception {
        var response = http.perform(post("/lab/runs").param("fault", fault))
                .andExpect(status().isOk()).andExpect(jsonPath("$.observation").value(observation))
                .andExpect(jsonPath("$.offer.merchant").value("A"))
                .andExpect(jsonPath("$.charges").doesNotExist()).andExpect(jsonPath("$.fault").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        var runId = UUID.fromString(json.readTree(response).path("runId").asString());
        http.perform(get("/lab/runs/{id}/report", runId))
                .andExpect(status().isOk()).andExpect(jsonPath("$.charges").value(count))
                .andExpect(jsonPath("$.chargedCents").value(count * 24900))
                .andExpect(jsonPath("$.fault").value(fault));
    }

    @Test
    void validatesModelDecisionsAgainstServerPrices() throws Exception {
        int before = db.queryForObject("SELECT COUNT(*) FROM simulated_charges", Integer.class);
        http.perform(post("/lab/runs").param("planner", "GEMINI").param("budgetCents", "25000"))
                .andExpect(status().isBadGateway());
        http.perform(post("/lab/runs").param("budgetCents", "24899")).andExpect(status().is(422));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM simulated_charges", Integer.class)).isEqualTo(before);
        http.perform(post("/lab/runs").param("planner", "GEMINI"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.offer.cents").value(25900));
    }

    @Test
    void unknownReportsAndFaultsAreRejected() throws Exception {
        http.perform(get("/lab/runs/{id}/report", UUID.randomUUID())).andExpect(status().isNotFound());
        http.perform(post("/lab/runs").param("fault", "INVALID")).andExpect(status().isBadRequest());
    }
}
