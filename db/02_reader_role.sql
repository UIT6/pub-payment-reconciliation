-- The service signs in with a role that can read and nothing else.
CREATE ROLE reconciliation_reader LOGIN PASSWORD 'reader-local-dev';
GRANT USAGE ON SCHEMA public TO reconciliation_reader;
GRANT SELECT ON tabs, tab_orders, payments, refunds, provider_operations TO reconciliation_reader;
