package ie.yuetong.reconciliation;

import java.util.UUID;

/**
 * One mismatch. Amounts are in cent, and null when that side has no record.
 *
 * @param recordId the payment, refund or provider operation to look up first
 * @param tabId    the bill, or null when the provider record matches nothing of ours
 */
public record Finding(FindingType type, UUID recordId, UUID tabId, Long ourAmount, Long providerAmount) {
}
