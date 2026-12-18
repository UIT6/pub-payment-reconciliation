-- Synthetic evening of 12 December 2026: 200 correct bills, then one example of each problem.
-- Amounts are in cent.

CREATE FUNCTION pg_temp.bill(n int, orders bigint, paid bigint, payment_status text,
                             charged bigint, charge_status text) RETURNS uuid
LANGUAGE plpgsql AS $$
DECLARE
    tab uuid := gen_random_uuid();
    payment uuid := gen_random_uuid();
    at timestamptz := timestamptz '2026-12-12 17:00+00' + n * interval '1 minute';
    in_progress boolean := payment_status IN ('preparing', 'pending', 'captured', 'declined');
BEGIN
    INSERT INTO tabs (id, table_id, status, created_at, closed_at)
    VALUES (tab, CASE WHEN in_progress THEN 'demo-' || n ELSE (n % 40 + 1)::text END,
            CASE WHEN in_progress THEN 'settling' ELSE 'settled' END,
            at - interval '1 hour', CASE WHEN in_progress THEN NULL ELSE at END);
    INSERT INTO tab_orders (order_id, tab_id, table_id, amount, placed_at)
    VALUES (gen_random_uuid(), tab, (n % 40 + 1)::text, orders, at - interval '50 minutes');
    IF payment_status IS NOT NULL THEN
        INSERT INTO payments (id, tab_id, idempotency_key, status, amount, created_at, updated_at)
        VALUES (payment, tab, gen_random_uuid(), payment_status, paid, at, at);
    END IF;
    IF charged IS NOT NULL THEN
        INSERT INTO provider_operations (id, kind, amount, status, created_at)
        VALUES (payment, 'charges', charged, charge_status, at);
    END IF;
    RETURN payment;
END $$;

CREATE FUNCTION pg_temp.refund(payment uuid, refunded bigint, refund_status text, sent bigint) RETURNS void
LANGUAGE plpgsql AS $$
DECLARE
    refund uuid := gen_random_uuid();
    at timestamptz := '2026-12-12 21:30+00';
BEGIN
    INSERT INTO refunds (id, payment_id, idempotency_key, amount, reason, status, created_at, updated_at)
    VALUES (refund, payment, gen_random_uuid(), refunded, 'demo', refund_status, at, at);
    IF sent IS NOT NULL THEN
        INSERT INTO provider_operations (id, kind, amount, reference, status, created_at)
        VALUES (refund, 'refunds', sent, payment, 'succeeded', at);
    END IF;
END $$;

DO $$
DECLARE
    total bigint;
BEGIN
    FOR n IN 1..200 LOOP
        total := 600 + (n * 137) % 4000;
        PERFORM pg_temp.bill(n, total, total, 'succeeded', total, 'succeeded');
    END LOOP;

    PERFORM pg_temp.bill(201, 1850, 1850, 'pending',   1850, 'succeeded');  -- CHARGED_NOT_RECORDED
    PERFORM pg_temp.bill(202, 2400, 2400, 'succeeded', NULL, NULL);         -- RECORDED_NOT_CHARGED
    PERFORM pg_temp.bill(203, 1250, 1250, 'succeeded', 1520, 'succeeded');  -- CHARGE_AMOUNT_MISMATCH
    PERFORM pg_temp.bill(204, 3100, 2450, 'succeeded', 2450, 'succeeded');  -- BILL_AMOUNT_MISMATCH
    PERFORM pg_temp.bill(205, 1450, NULL, NULL,        NULL, NULL);         -- SETTLED_WITHOUT_PAYMENT
    PERFORM pg_temp.bill(206,  650,  650, 'pending',   NULL, NULL);         -- PAYMENT_STUCK

    PERFORM pg_temp.refund(pg_temp.bill(207, 2000, 2000, 'succeeded', 2000, 'succeeded'), 600, 'failed', 600);      -- REFUNDED_NOT_RECORDED
    PERFORM pg_temp.refund(pg_temp.bill(208, 2000, 2000, 'succeeded', 2000, 'succeeded'), 600, 'succeeded', NULL);  -- REFUND_RECORDED_NOT_SENT
    PERFORM pg_temp.refund(pg_temp.bill(209, 2000, 2000, 'succeeded', 2000, 'succeeded'), 600, 'succeeded', 60);    -- REFUND_AMOUNT_MISMATCH
    PERFORM pg_temp.refund(pg_temp.bill(210, 1000, 1000, 'succeeded', 1000, 'succeeded'), 1200, 'succeeded', 1200); -- REFUNDS_EXCEED_PAYMENT
    PERFORM pg_temp.refund(pg_temp.bill(211, 2000, 2000, 'succeeded', 2000, 'succeeded'), 600, 'pending', NULL);    -- REFUND_STUCK
END $$;
