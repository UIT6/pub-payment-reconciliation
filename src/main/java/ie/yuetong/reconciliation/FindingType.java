package ie.yuetong.reconciliation;

/** Every kind of mismatch the service can report. */
public enum FindingType {
    /** The provider took the money, but our records do not say the bill is paid. */
    CHARGED_NOT_RECORDED,
    /** We say the bill is paid, but the provider has no successful charge. */
    RECORDED_NOT_CHARGED,
    /** Both sides have the charge, for different amounts. */
    CHARGE_AMOUNT_MISMATCH,
    /** The amount paid is not the sum of the orders on the bill. */
    BILL_AMOUNT_MISMATCH,
    /** A bill is marked settled with no successful payment behind it. */
    SETTLED_WITHOUT_PAYMENT,
    /** A payment has been in progress for longer than the grace period. */
    PAYMENT_STUCK,
    /** The provider refunded the customer, but our records do not say so. */
    REFUNDED_NOT_RECORDED,
    /** We say the customer was refunded, but the provider has no refund. */
    REFUND_RECORDED_NOT_SENT,
    /** Both sides have the refund, for different amounts. */
    REFUND_AMOUNT_MISMATCH,
    /** Successful refunds add up to more than the original payment. */
    REFUNDS_EXCEED_PAYMENT,
    /** A refund has been in progress for longer than the grace period. */
    REFUND_STUCK
}
