-- The tables this service reads, copied from pub-ordering-support-lab/services/tabs/migrations.

CREATE TABLE tabs (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    table_id text NOT NULL,
    status text NOT NULL DEFAULT 'open',
    created_at timestamptz NOT NULL DEFAULT now(),
    closed_at timestamptz,

    CONSTRAINT tabs_status_valid
        CHECK (status IN ('open', 'settling', 'settled')),

    CONSTRAINT tabs_closed_at_valid
        CHECK (
            (status = 'settled' AND closed_at IS NOT NULL)
            OR
            (status IN ('open', 'settling') AND closed_at IS NULL)
        )
);

CREATE UNIQUE INDEX tabs_one_active_per_table
    ON tabs (table_id)
    WHERE status IN ('open', 'settling');

CREATE TABLE tab_orders (
    order_id uuid PRIMARY KEY,
    tab_id uuid REFERENCES tabs(id),
    table_id text NOT NULL,
    amount bigint NOT NULL DEFAULT 0 CHECK (amount >= 0),
    items jsonb NOT NULL DEFAULT '[]',
    cancelled boolean NOT NULL DEFAULT false,
    reason text,
    placed_at timestamptz,
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX tab_orders_tab_idx ON tab_orders(tab_id);

CREATE TABLE payments (
    id uuid PRIMARY KEY,
    tab_id uuid NOT NULL REFERENCES tabs(id),
    idempotency_key uuid NOT NULL UNIQUE,
    status text NOT NULL CHECK (status IN ('preparing','pending','captured','declined','succeeded','failed')),
    amount bigint NOT NULL DEFAULT 0 CHECK (amount >= 0),
    snapshot jsonb,
    simulate text NOT NULL DEFAULT 'success',
    last_error text,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX payments_active_tab_idx ON payments(tab_id)
    WHERE status IN ('preparing','pending','captured','declined');

CREATE TABLE refunds (
    id uuid PRIMARY KEY,
    payment_id uuid NOT NULL REFERENCES payments(id),
    idempotency_key uuid NOT NULL UNIQUE,
    amount bigint NOT NULL CHECK (amount > 0),
    reason text NOT NULL,
    status text NOT NULL CHECK (status IN ('pending','succeeded','failed')),
    simulate text NOT NULL DEFAULT 'success',
    last_error text,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE provider_operations (
    id uuid PRIMARY KEY,
    kind text NOT NULL,
    amount bigint NOT NULL CHECK (amount >= 0),
    reference uuid,
    status text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
