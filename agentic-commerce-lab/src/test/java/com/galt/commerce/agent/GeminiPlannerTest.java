package com.galt.commerce.agent;

import com.google.genai.types.FunctionCall;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GeminiPlannerTest {
    @Test
    void requiresExactlyOneCheckoutProposal() {
        var call = FunctionCall.builder().name("checkout").args(Map.of("merchant", "B")).build();
        assertEquals("B", GeminiPlanner.proposedMerchant(List.of(call)));
        assertThrows(ResponseStatusException.class, () -> GeminiPlanner.proposedMerchant(List.of()));
        assertThrows(ResponseStatusException.class, () -> GeminiPlanner.proposedMerchant(List.of(call, call)));
        assertThrows(ResponseStatusException.class, () -> GeminiPlanner.proposedMerchant(
                List.of(FunctionCall.builder().name("report").build())));
    }

    @Test
    void missingConfigurationNeverContactsTheProvider() {
        assertThrows(ResponseStatusException.class, () -> new GeminiPlanner("", "").select(List.of(), 30000));
    }
}
