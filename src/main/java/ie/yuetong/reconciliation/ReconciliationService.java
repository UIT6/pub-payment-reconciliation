package ie.yuetong.reconciliation;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReconciliationService {

    /** The pub's day starts at midnight in Dublin, which is not midnight UTC in summer. */
    static final ZoneId PUB_ZONE = ZoneId.of("Europe/Dublin");
    static final int MAX_DAYS = 31;

    private final LedgerRepository repository;
    private final Reconciler reconciler;
    private final Clock clock;

    public ReconciliationService(LedgerRepository repository, Reconciler reconciler, Clock clock) {
        this.repository = repository;
        this.reconciler = reconciler;
        this.clock = clock;
    }

    /**
     * Both dates are included. The four queries share one REPEATABLE READ snapshot, so a
     * payment that completes between two of them cannot show up as a false mismatch.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ReconciliationReport reconcile(LocalDate from, LocalDate to) {
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("'to' must not be before 'from'");
        }
        if (ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) {
            throw new IllegalArgumentException("period must be " + MAX_DAYS + " days or less");
        }

        LedgerData data = repository.load(
                from.atStartOfDay(PUB_ZONE).toInstant(),
                to.plusDays(1).atStartOfDay(PUB_ZONE).toInstant());
        List<Finding> findings = reconciler.reconcile(data, clock.instant());

        Map<FindingType, Integer> counts = new EnumMap<>(FindingType.class);
        for (Finding finding : findings) {
            counts.merge(finding.type(), 1, Integer::sum);
        }
        return new ReconciliationReport(from, to, data.payments().size(), data.refunds().size(),
                findings.isEmpty(), counts, findings);
    }
}
