package com.galt.commerce.merchant;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** One merchant call. A timeout describes what the buyer saw, not what committed. */
@Service
public class SimulatedCheckout {
    public enum Fault { NONE, TIMEOUT_BEFORE, TIMEOUT_AFTER }
    public enum Observation { CONFIRMED, TIMEOUT }

    private final JdbcTemplate db;

    public SimulatedCheckout(JdbcTemplate db) {
        this.db = db;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Observation submit(UUID runId, Offer offer, Fault fault) {
        if (fault == Fault.TIMEOUT_BEFORE) {
            return Observation.TIMEOUT;
        }
        db.update("INSERT INTO simulated_charges (charge_id, run_id, merchant, amount_cents) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), runId, offer.merchant(), offer.cents());
        return fault == Fault.TIMEOUT_AFTER ? Observation.TIMEOUT : Observation.CONFIRMED;
    }
}
