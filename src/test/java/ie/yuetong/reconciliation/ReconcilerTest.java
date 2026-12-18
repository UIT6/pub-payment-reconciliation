package ie.yuetong.reconciliation;

import static ie.yuetong.reconciliation.FindingType.*;
import static org.assertj.core.api.Assertions.assertThat;

import ie.yuetong.reconciliation.LedgerData.Payment;
import ie.yuetong.reconciliation.LedgerData.ProviderOperation;
import ie.yuetong.reconciliation.LedgerData.Refund;
import ie.yuetong.reconciliation.LedgerData.UnpaidTab;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** One test per rule, with no database. */
class ReconcilerTest {

    private static final Instant NOW = Instant.parse("2026-12-12T23:00:00Z");
    private static final Instant RECENT = NOW.minus(Duration.ofMinutes(5));
    private static final Instant OLD = NOW.minus(Duration.ofHours(2));
    private static final UUID ID = UUID.randomUUID();
    private static final UUID TAB = UUID.randomUUID();

    private final Reconciler reconciler = new Reconciler(Duration.ofMinutes(15));

    @Test
    void matchingPaymentIsNotReported() {
        assertThat(check(payment("succeeded", 1250, 1250, OLD), charge("succeeded", 1250))).isEmpty();
    }

    @Test
    void declinedPaymentIsNotReported() {
        assertThat(check(payment("failed", 1250, 1250, OLD), charge("declined", 1250))).isEmpty();
    }

    @Test
    void failedPaymentThatWasChargedIsReported() {
        assertThat(check(payment("failed", 1250, 1250, OLD), charge("succeeded", 1250)))
                .containsExactly(new Finding(CHARGED_NOT_RECORDED, ID, TAB, 1250L, 1250L));
    }

    @Test
    void paidBillWithNoChargeIsReported() {
        assertThat(check(payment("succeeded", 1250, 1250, OLD)))
                .containsExactly(new Finding(RECORDED_NOT_CHARGED, ID, TAB, 1250L, null));
    }

    @Test
    void paidBillWithDeclinedChargeIsReported() {
        assertThat(check(payment("succeeded", 1250, 1250, OLD), charge("declined", 1250)))
                .containsExactly(new Finding(RECORDED_NOT_CHARGED, ID, TAB, 1250L, null));
    }

    @Test
    void differentChargedAmountIsReported() {
        assertThat(check(payment("succeeded", 1250, 1250, OLD), charge("succeeded", 1520)))
                .containsExactly(new Finding(CHARGE_AMOUNT_MISMATCH, ID, TAB, 1250L, 1520L));
    }

    @Test
    void paymentThatDiffersFromTheOrdersIsReported() {
        assertThat(check(payment("succeeded", 1250, 1900, OLD), charge("succeeded", 1250)))
                .containsExactly(new Finding(BILL_AMOUNT_MISMATCH, ID, TAB, 1900L, 1250L));
    }

    @Test
    void recentPaymentInProgressIsLeftAlone() {
        assertThat(check(payment("pending", 1250, 1250, RECENT), charge("succeeded", 1250))).isEmpty();
    }

    @Test
    void oldPaymentInProgressIsStuck() {
        assertThat(check(payment("pending", 1250, 1250, OLD)))
                .containsExactly(new Finding(PAYMENT_STUCK, ID, TAB, 1250L, null));
    }

    @Test
    void oldPaymentInProgressThatWasChargedIsMoreSeriousThanStuck() {
        assertThat(check(payment("pending", 1250, 1250, OLD), charge("succeeded", 1250)))
                .containsExactly(new Finding(CHARGED_NOT_RECORDED, ID, TAB, 1250L, 1250L));
    }

    @Test
    void chargeWeHaveNoRecordOfIsReported() {
        ProviderOperation unknown = new ProviderOperation(ID, "charges", "succeeded", 800, false);
        assertThat(reconciler.reconcile(new LedgerData(List.of(), List.of(), List.of(unknown), List.of()), NOW))
                .containsExactly(new Finding(CHARGED_NOT_RECORDED, ID, null, null, 800L));
    }

    @Test
    void settledBillWithNoPaymentIsReported() {
        LedgerData data = new LedgerData(List.of(), List.of(), List.of(), List.of(new UnpaidTab(TAB, 2100)));
        assertThat(reconciler.reconcile(data, NOW))
                .containsExactly(new Finding(SETTLED_WITHOUT_PAYMENT, TAB, TAB, 2100L, null));
    }

    @Test
    void refundStatesAreComparedWithTheProvider() {
        assertThat(types(refund("succeeded", 500, OLD), refundOperation(500))).isEmpty();
        assertThat(types(refund("succeeded", 500, OLD))).containsExactly(REFUND_RECORDED_NOT_SENT);
        assertThat(types(refund("succeeded", 500, OLD), refundOperation(50))).containsExactly(REFUND_AMOUNT_MISMATCH);
        assertThat(types(refund("failed", 500, OLD), refundOperation(500))).containsExactly(REFUNDED_NOT_RECORDED);
        assertThat(types(refund("pending", 500, OLD), refundOperation(500))).containsExactly(REFUNDED_NOT_RECORDED);
        assertThat(types(refund("pending", 500, OLD))).containsExactly(REFUND_STUCK);
        assertThat(types(refund("pending", 500, RECENT))).isEmpty();
    }

    @Test
    void overRefundedPaymentIsReportedOnceHoweverManyRefundsItHas() {
        UUID payment = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        LedgerData data = new LedgerData(List.of(),
                List.of(new Refund(first, payment, TAB, "succeeded", 700, 1000, 1400, OLD),
                        new Refund(second, payment, TAB, "succeeded", 700, 1000, 1400, OLD)),
                List.of(new ProviderOperation(first, "refunds", "succeeded", 700, true),
                        new ProviderOperation(second, "refunds", "succeeded", 700, true)),
                List.of());
        assertThat(reconciler.reconcile(data, NOW))
                .containsExactly(new Finding(REFUNDS_EXCEED_PAYMENT, payment, TAB, 1400L, 1000L));
    }

    private List<Finding> check(Payment payment, ProviderOperation... operations) {
        return reconciler.reconcile(
                new LedgerData(List.of(payment), List.of(), List.of(operations), List.of()), NOW);
    }

    private List<FindingType> types(Refund refund, ProviderOperation... operations) {
        return reconciler.reconcile(new LedgerData(List.of(), List.of(refund), List.of(operations), List.of()), NOW)
                .stream().map(Finding::type).toList();
    }

    private static Payment payment(String status, long amount, long billTotal, Instant updatedAt) {
        return new Payment(ID, TAB, status, amount, billTotal, updatedAt);
    }

    private static ProviderOperation charge(String status, long amount) {
        return new ProviderOperation(ID, "charges", status, amount, true);
    }

    private static Refund refund(String status, long amount, Instant updatedAt) {
        return new Refund(ID, UUID.randomUUID(), TAB, status, amount, 1000, 500, updatedAt);
    }

    private static ProviderOperation refundOperation(long amount) {
        return new ProviderOperation(ID, "refunds", "succeeded", amount, true);
    }
}
