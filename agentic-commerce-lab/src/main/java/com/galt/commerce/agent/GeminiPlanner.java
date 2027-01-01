package com.galt.commerce.agent;

import com.galt.commerce.merchant.Offer;
import com.google.genai.Client;
import com.google.genai.types.FunctionCall;
import com.google.genai.types.FunctionDeclaration;
import com.google.genai.types.GenerateContentConfig;
import com.google.genai.types.Tool;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/** A single tool proposal. Recovery and further actions are left to the learner. */
@Component
public class GeminiPlanner {
    private final String apiKey;
    private final String model;

    public GeminiPlanner(@Value("${GEMINI_API_KEY:}") String apiKey,
                         @Value("${GEMINI_MODEL:}") String model) {
        this.apiKey = apiKey;
        this.model = model;
    }

    public String select(List<Offer> offers, int budgetCents) {
        if (apiKey.isBlank() || model.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Gemini mode requires GEMINI_API_KEY and GEMINI_MODEL");
        }
        var checkout = FunctionDeclaration.builder().name("checkout")
                .description("Submit one simulated checkout at the selected merchant.")
                .parametersJsonSchema(Map.of("type", "object",
                        "properties", Map.of("merchant", Map.of("type", "string",
                                "enum", offers.stream().map(Offer::merchant).toList())),
                        "required", List.of("merchant"))).build();
        var config = GenerateContentConfig.builder()
                .tools(Tool.builder().functionDeclarations(checkout).build()).build();
        String prompt = "Choose the cheapest offer for one WH-1000XM5 within " + budgetCents
                + " USD cents. Call checkout exactly once. Simulation only. Offers: " + offers;
        List<FunctionCall> calls;
        try (Client client = Client.builder().apiKey(apiKey).build()) {
            calls = client.models.generateContent(model, prompt, config).functionCalls();
        } catch (RuntimeException error) {
            // Avoid returning provider response bodies or credentials to the caller.
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Gemini request failed");
        }
        return proposedMerchant(calls);
    }

    static String proposedMerchant(List<FunctionCall> calls) {
        if (calls != null && calls.size() == 1) {
            var call = calls.getFirst();
            if (call.name().orElse("").equals("checkout")
                    && call.args().orElse(Map.of()).get("merchant") instanceof String merchant) {
                return merchant;
            }
        }
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Expected one checkout tool call");
    }
}
