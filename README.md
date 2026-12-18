# Pub Payment Reconciliation

A small Java and Spring Boot service that answers one question at the end of the day:
**does the money the payment provider took match what our own records say?**

It reads the database of my
[Tabs and Payments service](https://github.com/UIT6/pub-ordering-support-lab), compares each bill, payment
and refund with the provider's record, and reports every mismatch. All data here is synthetic.

## Run it

Needs Docker. The first build downloads the Java dependencies, so it takes a few minutes.

```bash
docker compose up -d --build
curl "http://localhost:8110/reconciliation?from=2026-12-12&to=2026-12-12"
```

The demo data is one evening with 200 correct bills and one example of each of the 11 problems below.
The report should list exactly those 11 and none of the correct bills:

```json
{
  "from": "2026-12-12",
  "to": "2026-12-12",
  "paymentsChecked": 210,
  "refundsChecked": 5,
  "balanced": false,
  "counts": { "CHARGED_NOT_RECORDED": 1, "RECORDED_NOT_CHARGED": 1, "...": 1 },
  "findings": [
    { "type": "CHARGE_AMOUNT_MISMATCH", "recordId": "...", "tabId": "...", "ourAmount": 1250, "providerAmount": 1520 }
  ]
}
```

Amounts are in cent. Run the tests with `docker compose run --rm tests`.
To reload the demo data, run `docker compose down -v` first.

## What it finds

| Finding | Meaning |
|---|---|
| `CHARGED_NOT_RECORDED` | The provider took the money, but we do not show the bill as paid |
| `RECORDED_NOT_CHARGED` | We show the bill as paid, but the provider has no successful charge |
| `CHARGE_AMOUNT_MISMATCH` | Both sides have the charge, for different amounts |
| `BILL_AMOUNT_MISMATCH` | The payment is not the sum of the orders on the bill |
| `SETTLED_WITHOUT_PAYMENT` | The bill is closed with no successful payment |
| `PAYMENT_STUCK` | A payment has been in progress for over 15 minutes |
| `REFUNDED_NOT_RECORDED` | The provider refunded the customer, but we do not show it |
| `REFUND_RECORDED_NOT_SENT` | We show a refund the provider does not have |
| `REFUND_AMOUNT_MISMATCH` | Both sides have the refund, for different amounts |
| `REFUNDS_EXCEED_PAYMENT` | The refunds add up to more than the payment |
| `REFUND_STUCK` | A refund has been in progress for over 15 minutes |

## How it is put together

```mermaid
flowchart LR
  C[GET /reconciliation] --> S[ReconciliationService<br/>dates, transaction]
  S --> R[LedgerRepository<br/>4 SELECT queries]
  R --> P[(PostgreSQL<br/>read-only role)]
  S --> M[Reconciler<br/>matching rules, plain Java]
```

## Design decisions

- **Match by ID, not by amount.** Our payment ID is also the provider's operation ID. Two customers can pay
  the same amount in the same minute, so amount and time would give false matches.
- **One snapshot for all four queries.** They run in a `REPEATABLE READ` transaction. Otherwise a payment that
  completes between two queries would look like a mismatch.
- **Payments around midnight.** A payment at 23:59:58 can be charged at 00:00:01. The query follows the payment
  to its charge even when the charge falls on the next day.
- **The day starts at midnight in Dublin.** In summer that is 23:00 UTC the evening before.
- **It reports and never repairs.** The database role can only run `SELECT`. Fixing a payment means moving
  money, so a person decides.

## Limits

- The provider is the simulated one from the Tabs project, and its records are in the same database. A real
  provider would supply a settlement file or an API, so `LedgerRepository` would need a second source.
- Everything in the period is loaded into memory. That is fine for one pub and up to 31 days, but not for a chain.
- The endpoint has no login, so it is only published on localhost.

Built with AI assistance (Claude).
