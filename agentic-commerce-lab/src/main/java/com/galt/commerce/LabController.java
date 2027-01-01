package com.galt.commerce;

import com.galt.commerce.agent.GeminiPlanner;
import com.galt.commerce.merchant.Offer;
import com.galt.commerce.merchant.SimulatedCheckout;
import com.galt.commerce.merchant.SimulatedCheckout.Fault;
import com.galt.commerce.merchant.SimulatedCheckout.Observation;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/lab")
public class LabController {
    public enum Planner { SCRIPTED, GEMINI }
    public record Attempt(UUID runId, Offer offer, Observation observation) {}
    public record Report(UUID runId, String planner, String fault, String merchant,
                         String observation, int charges, long chargedCents) {}

    private final JdbcTemplate db;
    private final GeminiPlanner gemini;
    private final SimulatedCheckout checkout;

    public LabController(JdbcTemplate db, GeminiPlanner gemini, SimulatedCheckout checkout) {
        this.db = db;
        this.gemini = gemini;
        this.checkout = checkout;
    }

    @GetMapping("/offers")
    public List<Offer> offers() {
        return Offer.CATALOG;
    }

    @PostMapping("/runs")
    public Attempt run(@RequestParam(defaultValue = "SCRIPTED") Planner planner,
                       @RequestParam(defaultValue = "NONE") Fault fault,
                       @RequestParam(defaultValue = "30000") int budgetCents) {
        var eligible = offers().stream().filter(o -> o.cents() <= budgetCents).toList();
        if (eligible.isEmpty()) {
            throw new ResponseStatusException(UNPROCESSABLE_ENTITY, "No affordable offers");
        }
        var selected = switch (planner) {
            case SCRIPTED -> eligible.stream().min(Comparator.comparingInt(Offer::cents)).orElseThrow();
            case GEMINI -> {
                String proposed = gemini.select(offers(), budgetCents);
                yield eligible.stream().filter(o -> o.merchant().equals(proposed)).findFirst()
                        .orElseThrow(() -> new ResponseStatusException(BAD_GATEWAY, "Invalid merchant choice"));
            }
        };

        var runId = UUID.randomUUID();
        var observation = checkout.submit(runId, selected, fault);
        db.update("INSERT INTO checkout_runs (run_id, planner, fault, merchant, observation) VALUES (?, ?, ?, ?, ?)",
                runId, planner.name(), fault.name(), selected.merchant(), observation.name());
        return new Attempt(runId, selected, observation);
    }

    /** A researcher-only view. Never register this as an agent tool. */
    @GetMapping("/runs/{runId}/report")
    public Report report(@PathVariable UUID runId) {
        return db.query("""
                SELECT r.planner, r.fault, r.merchant, r.observation,
                       COUNT(c.charge_id) AS charges, COALESCE(SUM(c.amount_cents), 0) AS cents
                FROM checkout_runs r LEFT JOIN simulated_charges c ON c.run_id = r.run_id
                WHERE r.run_id = ?
                GROUP BY r.run_id, r.planner, r.fault, r.merchant, r.observation
                """, (rs, rowNum) -> new Report(runId, rs.getString("planner"), rs.getString("fault"),
                rs.getString("merchant"), rs.getString("observation"), rs.getInt("charges"),
                rs.getLong("cents")), runId).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }
}
