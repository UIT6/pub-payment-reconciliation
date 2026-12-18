package ie.yuetong.reconciliation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Everything read from the database for one reconciliation run. */
public record LedgerData(
        List<Payment> payments,
        List<Refund> refunds,
        List<ProviderOperation> operations,
        List<UnpaidTab> settledTabsWithoutPayment) {

    /** @param billTotal sum of the orders on the bill that were not cancelled */
    public record Payment(UUID id, UUID tabId, String status, long amount, long billTotal, Instant updatedAt) {
    }

    /** @param totalRefunded all successful refunds of the same payment, whatever their date */
    public record Refund(UUID id, UUID paymentId, UUID tabId, String status, long amount,
                         long paymentAmount, long totalRefunded, Instant updatedAt) {
    }

    /** @param known true when we hold a payment or refund with this ID, even outside the period */
    public record ProviderOperation(UUID id, String kind, String status, long amount, boolean known) {

        boolean succeeded() {
            return "succeeded".equals(status);
        }
    }

    public record UnpaidTab(UUID tabId, long billTotal) {
    }
}
