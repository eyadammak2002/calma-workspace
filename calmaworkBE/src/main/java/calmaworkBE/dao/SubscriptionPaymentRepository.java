package calmaworkBE.dao;

import calmaworkBE.entities.SubscriptionPayment;
import calmaworkBE.entities.enums.StatutPaiementAbonnement;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface SubscriptionPaymentRepository extends JpaRepository<SubscriptionPayment, Long> {
    List<SubscriptionPayment> findByUserIdOrderByCreatedAtDesc(Long userId);
    List<SubscriptionPayment> findByStatusOrderByCreatedAtAsc(StatutPaiementAbonnement status);
    boolean existsBySubscriptionIdAndStatus(Long subscriptionId, StatutPaiementAbonnement status);
    long countByStatus(StatutPaiementAbonnement status);
    List<SubscriptionPayment> findBySubscriptionIdAndStatus(Long subscriptionId, StatutPaiementAbonnement status);

    @Query("select p from SubscriptionPayment p join fetch p.subscription s join fetch p.user "
            + "where p.id = :id")
    Optional<SubscriptionPayment> findByIdWithDetails(@Param("id") Long id);

    @Query("select p from SubscriptionPayment p join fetch p.subscription s join fetch s.plan "
            + "join fetch p.user left join fetch p.agent "
            + "where p.id = :id")
    Optional<SubscriptionPayment> findByIdWithReceiptDetails(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from SubscriptionPayment p join fetch p.subscription s join fetch p.user where p.id = :id")
    Optional<SubscriptionPayment> findByIdForUpdate(@Param("id") Long id);

    @Query("select p from SubscriptionPayment p join fetch p.subscription s join fetch p.user "
            + "left join fetch p.agent where p.status = :status order by p.createdAt asc")
    List<SubscriptionPayment> findByStatusWithDetails(@Param("status") StatutPaiementAbonnement status);

    @Query("select p from SubscriptionPayment p join fetch p.subscription s join fetch p.user "
            + "left join fetch p.agent where p.status in :statuses order by p.createdAt desc")
    List<SubscriptionPayment> findByStatusInWithDetails(
            @Param("statuses") java.util.Collection<StatutPaiementAbonnement> statuses);

    @Query("select count(p) from SubscriptionPayment p "
            + "where p.status = calmaworkBE.entities.enums.StatutPaiementAbonnement.PAYE "
            + "and p.paymentDate >= :start and p.paymentDate < :end")
    long countPaidBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Query("select coalesce(sum(p.amount), 0) from SubscriptionPayment p "
            + "where p.status = calmaworkBE.entities.enums.StatutPaiementAbonnement.PAYE "
            + "and p.paymentDate >= :start and p.paymentDate < :end "
            + "and (:planId is null or p.subscription.plan.id = :planId)")
    java.math.BigDecimal revenueBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end,
                                        @Param("planId") Long planId);

    @Query("select count(p) from SubscriptionPayment p "
            + "where p.status = calmaworkBE.entities.enums.StatutPaiementAbonnement.ECHEC "
            + "and p.createdAt >= :start and p.createdAt < :end "
            + "and (:planId is null or p.subscription.plan.id = :planId)")
    long countFailuresBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end,
                              @Param("planId") Long planId);
    List<SubscriptionPayment> findByStatusAndCreatedAtBefore(StatutPaiementAbonnement status, LocalDateTime createdBefore);
}
