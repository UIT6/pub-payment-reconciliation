package ie.yuetong.reconciliation;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** @param counts how many findings there are of each type; types with none are left out */
public record ReconciliationReport(
        LocalDate from,
        LocalDate to,
        int paymentsChecked,
        int refundsChecked,
        boolean balanced,
        Map<FindingType, Integer> counts,
        List<Finding> findings) {
}
