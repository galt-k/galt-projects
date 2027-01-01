-- The runner records a single attempt. Later recovery experiments may create
-- multiple effects per run, so there is no uniqueness constraint on run_id here.
CREATE TABLE simulated_charges (
    charge_id UUID PRIMARY KEY,
    run_id UUID NOT NULL,
    merchant VARCHAR(16) NOT NULL,
    amount_cents INTEGER NOT NULL CHECK (amount_cents > 0),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX charges_by_run ON simulated_charges(run_id);

CREATE TABLE checkout_runs (
    run_id UUID PRIMARY KEY,
    planner VARCHAR(24) NOT NULL,
    fault VARCHAR(24) NOT NULL,
    merchant VARCHAR(16) NOT NULL,
    observation VARCHAR(24) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
