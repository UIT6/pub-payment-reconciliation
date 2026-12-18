package ie.yuetong.reconciliation;

import static ie.yuetong.reconciliation.FindingType.*;

import ie.yuetong.reconciliation.LedgerData.Payment;
import ie.yuetong.reconciliation.LedgerData.ProviderOperation;
import ie.yuetong.reconciliation.LedgerData.Refund;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The matching rules. No Spring and no SQL, so each rule can be tested on its own.
 *
 * <p>Our payment ID is also the provider's operation ID, so the two sides are matched
 * by ID and never by amount or time.
 */
public class Reconciler {

    private final Duration grace;

    /** @param grace how long a payment may stay in progress before it counts as stuck */
    public Reconciler(Duration grace) {
        this.grace = grace;
    }

    public List<Finding> reconcile(LedgerData data, Instant now) {
        Map<UUID, ProviderOperation> operations = new HashMap<>();
        for (ProviderOperation operation : data.operations()) {
            operations.put(operation.id(), operation);
        }

        List<Finding> findings = new ArrayList<>();
        for (Payment payment : data.payments()) {
            checkPayment(payment, operations.get(payment.id()), now, findings);
        }
        Set<UUID> overRefunded = new HashSet<>();
        for (Refund refund : data.refunds()) {
            checkRefund(refund, operations.get(refund.id()), now, findings);
            // Several refunds can share one payment: report that payment once.
            if (refund.totalRefunded() > refund.paymentAmount() && overRefunded.add(refund.paymentId())) {
                findings.add(new Finding(REFUNDS_EXCEED_PAYMENT, refund.paymentId(), refund.tabId(),
                        refund.totalRefunded(), refund.paymentAmount()));
            }
        }
        for (ProviderOperation operation : data.operations()) {
            if (operation.succeeded() && !operation.known()) {
                FindingType type = operation.kind().equals("charges") ? CHARGED_NOT_RECORDED : REFUNDED_NOT_RECORDED;
                findings.add(new Finding(type, operation.id(), null, null, operation.amount()));
            }
        }
        for (LedgerData.UnpaidTab tab : data.settledTabsWithoutPayment()) {
            findings.add(new Finding(SETTLED_WITHOUT_PAYMENT, tab.tabId(), tab.tabId(), tab.billTotal(), null));
        }
        return findings;
    }

    private void checkPayment(Payment payment, ProviderOperation charge, Instant now, List<Finding> findings) {
        boolean charged = charge != null && charge.succeeded();
        Long chargedAmount = charged ? charge.amount() : null;

        switch (payment.status()) {
            case "succeeded" -> {
                if (!charged) {
                    add(findings, RECORDED_NOT_CHARGED, payment, null);
                } else if (charge.amount() != payment.amount()) {
                    add(findings, CHARGE_AMOUNT_MISMATCH, payment, chargedAmount);
                }
                if (payment.billTotal() != payment.amount()) {
                    findings.add(new Finding(BILL_AMOUNT_MISMATCH, payment.id(), payment.tabId(),
                            payment.billTotal(), chargedAmount));
                }
            }
            case "failed" -> {
                if (charged) {
                    add(findings, CHARGED_NOT_RECORDED, payment, chargedAmount);
                }
            }
            default -> {
                // Still moving. Recent ones are normal: the recovery worker may finish them.
                if (isOld(payment.updatedAt(), now)) {
                    add(findings, charged ? CHARGED_NOT_RECORDED : PAYMENT_STUCK, payment, chargedAmount);
                }
            }
        }
    }

    private void checkRefund(Refund refund, ProviderOperation operation, Instant now, List<Finding> findings) {
        boolean sent = operation != null && operation.succeeded();
        Long sentAmount = sent ? operation.amount() : null;
        FindingType type = null;

        switch (refund.status()) {
            case "succeeded" -> {
                if (!sent) {
                    type = REFUND_RECORDED_NOT_SENT;
                } else if (operation.amount() != refund.amount()) {
                    type = REFUND_AMOUNT_MISMATCH;
                }
            }
            case "failed" -> {
                if (sent) {
                    type = REFUNDED_NOT_RECORDED;
                }
            }
            default -> {
                if (isOld(refund.updatedAt(), now)) {
                    type = sent ? REFUNDED_NOT_RECORDED : REFUND_STUCK;
                }
            }
        }
        if (type != null) {
            findings.add(new Finding(type, refund.id(), refund.tabId(), refund.amount(), sentAmount));
        }
    }

    private static void add(List<Finding> findings, FindingType type, Payment payment, Long providerAmount) {
        findings.add(new Finding(type, payment.id(), payment.tabId(), payment.amount(), providerAmount));
    }

    private boolean isOld(Instant updatedAt, Instant now) {
        return updatedAt.plus(grace).isBefore(now);
    }
}
