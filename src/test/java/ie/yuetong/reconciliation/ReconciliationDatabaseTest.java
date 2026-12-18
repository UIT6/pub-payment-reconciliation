package ie.yuetong.reconciliation;

import static ie.yuetong.reconciliation.FindingType.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Runs the real SQL against a real PostgreSQL. It empties the tables before each test, so
 * TEST_DB_URL must point at the throwaway test database (docker compose run --rm tests).
 */
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = ".+")
class ReconciliationDatabaseTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 12);
    private static final String EVENING = "2026-12-12T20:00:00Z";
    private static final Clock NEXT_MORNING = Clock.fixed(Instant.parse("2026-12-13T09:00:00Z"), ZoneOffset.UTC);

    private final JdbcTemplate admin = connect(System.getenv("TEST_DB_USER"), System.getenv("TEST_DB_PASSWORD"));
    private final JdbcTemplate reader = connect("reconciliation_reader", "reader-local-dev");
    private final ReconciliationService service = new ReconciliationService(
            new LedgerRepository(reader), new Reconciler(Duration.ofMinutes(15)), NEXT_MORNING);

    @BeforeEach
    void emptyTables() {
        admin.execute("TRUNCATE tabs, tab_orders, payments, refunds, provider_operations CASCADE");
    }

    @Test
    void correctBillIsBalancedAndCancelledOrdersAreNotCounted() {
        UUID tab = settledTab(EVENING);
        order(tab, 1200, false);
        order(tab, 650, false);
        order(tab, 1450, true);
        UUID payment = payment(tab, "succeeded", 1850, EVENING);
        operation(payment, "charges", 1850, EVENING);

        ReconciliationReport report = service.reconcile(DAY, DAY);

        assertThat(report.balanced()).isTrue();
        assertThat(report.paymentsChecked()).isEqualTo(1);
    }

    @Test
    void chargeWhoseResponseWasLostIsFound() {
        UUID tab = settledTab(EVENING);
        order(tab, 1200, false);
        UUID payment = payment(tab, "failed", 1200, EVENING);
        operation(payment, "charges", 1200, EVENING);

        assertThat(service.reconcile(DAY, DAY).counts())
                .containsOnlyKeys(CHARGED_NOT_RECORDED, SETTLED_WITHOUT_PAYMENT);
    }

    @Test
    void chargeJustAfterMidnightStillMatchesItsPayment() {
        UUID tab = settledTab("2026-12-13T00:00:02Z");
        order(tab, 1200, false);
        UUID payment = payment(tab, "succeeded", 1200, "2026-12-12T23:59:58Z");
        operation(payment, "charges", 1200, "2026-12-13T00:00:01Z");

        assertThat(service.reconcile(DAY, DAY).balanced()).isTrue();
        assertThat(service.reconcile(DAY.plusDays(1), DAY.plusDays(1)).balanced()).isTrue();
    }

    @Test
    void dayStartsAtMidnightInDublinNotUtc() {
        // 23:30 UTC on 30 June is 00:30 on 1 July in Dublin.
        UUID tab = settledTab("2026-06-30T23:30:00Z");
        order(tab, 900, false);
        payment(tab, "succeeded", 900, "2026-06-30T23:30:00Z");

        LocalDate firstOfJuly = LocalDate.of(2026, 7, 1);
        assertThat(service.reconcile(firstOfJuly, firstOfJuly).paymentsChecked()).isEqualTo(1);
        assertThat(service.reconcile(firstOfJuly.minusDays(1), firstOfJuly.minusDays(1)).paymentsChecked()).isZero();
    }

    @Test
    void refundsFromDifferentDaysAreAddedTogether() {
        UUID tab = settledTab(EVENING);
        order(tab, 1000, false);
        UUID payment = payment(tab, "succeeded", 1000, EVENING);
        operation(payment, "charges", 1000, EVENING);
        refund(payment, 600, EVENING);
        refund(payment, 600, "2026-12-13T08:00:00Z");

        ReconciliationReport nextDay = service.reconcile(DAY.plusDays(1), DAY.plusDays(1));

        assertThat(nextDay.counts()).containsOnlyKeys(REFUNDS_EXCEED_PAYMENT);
        assertThat(nextDay.findings().get(0).ourAmount()).isEqualTo(1200L);
    }

    @Test
    void serviceRoleCannotChangeData() {
        // Spring wraps PostgreSQL's "permission denied" in a BadSqlGrammarException,
        // so the database's own message is on the root cause.
        assertThatThrownBy(() -> reader.update("DELETE FROM payments"))
                .rootCause()
                .hasMessageContaining("permission denied");
    }

    @Test
    void invalidPeriodsAreRejected() {
        assertThatThrownBy(() -> service.reconcile(DAY, DAY.minusDays(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.reconcile(DAY, DAY.plusDays(31)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static JdbcTemplate connect(String user, String password) {
        return new JdbcTemplate(new DriverManagerDataSource(System.getenv("TEST_DB_URL"), user, password));
    }

    private UUID settledTab(String closedAt) {
        UUID id = UUID.randomUUID();
        admin.update("INSERT INTO tabs (id, table_id, status, closed_at) VALUES (?, '7', 'settled', ?::timestamptz)",
                id, closedAt);
        return id;
    }

    private void order(UUID tab, long amount, boolean cancelled) {
        admin.update("INSERT INTO tab_orders (order_id, tab_id, table_id, amount, cancelled) VALUES (?, ?, '7', ?, ?)",
                UUID.randomUUID(), tab, amount, cancelled);
    }

    private UUID payment(UUID tab, String status, long amount, String at) {
        UUID id = UUID.randomUUID();
        admin.update("""
                INSERT INTO payments (id, tab_id, idempotency_key, status, amount, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?::timestamptz, ?::timestamptz)""",
                id, tab, UUID.randomUUID(), status, amount, at, at);
        return id;
    }

    private void refund(UUID payment, long amount, String at) {
        UUID id = UUID.randomUUID();
        admin.update("""
                INSERT INTO refunds (id, payment_id, idempotency_key, amount, reason, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, 'test', 'succeeded', ?::timestamptz, ?::timestamptz)""",
                id, payment, UUID.randomUUID(), amount, at, at);
        operation(id, "refunds", amount, at);
    }

    private void operation(UUID id, String kind, long amount, String at) {
        admin.update("""
                INSERT INTO provider_operations (id, kind, amount, status, created_at)
                VALUES (?, ?, ?, 'succeeded', ?::timestamptz)""", id, kind, amount, at);
    }
}
