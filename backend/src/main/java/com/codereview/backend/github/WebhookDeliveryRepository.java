package com.codereview.backend.github;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface WebhookDeliveryRepository extends JpaRepository<WebhookDelivery, UUID> {

    boolean existsByDeliveryId(String deliveryId);

    /** Returns 0 if this delivery was already recorded. */
    @Modifying
    @Query(nativeQuery = true, value = """
        INSERT INTO webhook_deliveries (delivery_id, event_type, action, outcome)
        VALUES (:deliveryId, :eventType, :action, 'IGNORED')
        ON CONFLICT (delivery_id) DO NOTHING""")
    int insertIfAbsent(String deliveryId, String eventType, String action);

    @Modifying
    @Query("UPDATE WebhookDelivery d SET d.outcome = 'ACCEPTED' WHERE d.deliveryId = :deliveryId")
    void markAccepted(String deliveryId);
}
