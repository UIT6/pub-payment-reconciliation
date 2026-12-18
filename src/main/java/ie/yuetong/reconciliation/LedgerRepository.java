package ie.yuetong.reconciliation;

import ie.yuetong.reconciliation.LedgerData.Payment;
import ie.yuetong.reconciliation.LedgerData.ProviderOperation;
import ie.yuetong.reconciliation.LedgerData.Refund;
import ie.yuetong.reconciliation.LedgerData.UnpaidTab;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Reads the Tabs and Payments database. It only ever runs SELECT. */
@Repository
public class LedgerRepository {

    private static final String PAYMENTS = """
            SELECT p.id, p.tab_id, p.status, p.amount, p.updated_at,
                   COALESCE(bill.total, 0) AS bill_total
            FROM payments p
            LEFT JOIN (
                SELECT tab_id, SUM(amount) AS total
                FROM tab_orders
                WHERE NOT cancelled
                GROUP BY tab_id
            ) bill ON bill.tab_id = p.tab_id
            WHERE p.created_at >= ? AND p.created_at < ?
            ORDER BY p.created_at, p.id
            """;

    private static final String REFUNDS = """
            SELECT r.id, r.payment_id, p.tab_id, r.status, r.amount, r.updated_at,
                   p.amount AS payment_amount,
                   COALESCE((SELECT SUM(done.amount) FROM refunds done
                             WHERE done.payment_id = r.payment_id
                               AND done.status = 'succeeded'), 0) AS total_refunded
            FROM refunds r
            JOIN payments p ON p.id = r.payment_id
            WHERE r.created_at >= ? AND r.created_at < ?
            ORDER BY r.created_at, r.id
            """;

    /*
     * A payment made just before midnight can be charged just after it. So this takes
     * operations from the period, plus any that belong to a payment or refund from the
     * period, and "known" looks at all our records rather than only this period's.
     */
    private static final String OPERATIONS = """
            SELECT o.id, o.kind, o.status, o.amount,
                   (p.id IS NOT NULL OR r.id IS NOT NULL) AS known
            FROM provider_operations o
            LEFT JOIN payments p ON o.kind = 'charges' AND p.id = o.id
            LEFT JOIN refunds  r ON o.kind = 'refunds' AND r.id = o.id
            WHERE (o.created_at >= ? AND o.created_at < ?)
               OR (p.created_at >= ? AND p.created_at < ?)
               OR (r.created_at >= ? AND r.created_at < ?)
            ORDER BY o.created_at, o.id
            """;

    private static final String SETTLED_WITHOUT_PAYMENT = """
            SELECT t.id, COALESCE(SUM(o.amount) FILTER (WHERE NOT o.cancelled), 0) AS bill_total
            FROM tabs t
            LEFT JOIN tab_orders o ON o.tab_id = t.id
            WHERE t.status = 'settled'
              AND t.closed_at >= ? AND t.closed_at < ?
              AND NOT EXISTS (SELECT 1 FROM payments p
                              WHERE p.tab_id = t.id AND p.status = 'succeeded')
            GROUP BY t.id
            ORDER BY t.id
            """;

    private final JdbcTemplate jdbc;

    public LedgerRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Loads records created from {@code from} (included) to {@code to} (not included). */
    public LedgerData load(Instant from, Instant to) {
        Timestamp start = Timestamp.from(from);
        Timestamp end = Timestamp.from(to);

        List<Payment> payments = jdbc.query(PAYMENTS, (row, n) -> new Payment(
                row.getObject("id", UUID.class),
                row.getObject("tab_id", UUID.class),
                row.getString("status"),
                row.getLong("amount"),
                row.getLong("bill_total"),
                row.getTimestamp("updated_at").toInstant()), start, end);

        List<Refund> refunds = jdbc.query(REFUNDS, (row, n) -> new Refund(
                row.getObject("id", UUID.class),
                row.getObject("payment_id", UUID.class),
                row.getObject("tab_id", UUID.class),
                row.getString("status"),
                row.getLong("amount"),
                row.getLong("payment_amount"),
                row.getLong("total_refunded"),
                row.getTimestamp("updated_at").toInstant()), start, end);

        List<ProviderOperation> operations = jdbc.query(OPERATIONS, (row, n) -> new ProviderOperation(
                row.getObject("id", UUID.class),
                row.getString("kind"),
                row.getString("status"),
                row.getLong("amount"),
                row.getBoolean("known")), start, end, start, end, start, end);

        List<UnpaidTab> unpaid = jdbc.query(SETTLED_WITHOUT_PAYMENT, (row, n) -> new UnpaidTab(
                row.getObject("id", UUID.class),
                row.getLong("bill_total")), start, end);

        return new LedgerData(payments, refunds, operations, unpaid);
    }
}
