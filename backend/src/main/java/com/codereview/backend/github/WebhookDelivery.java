package com.codereview.backend.github;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Generated;

/** A received webhook, recorded so that redeliveries are processed only once. */
@Entity
@Table(name = "webhook_deliveries")
public class WebhookDelivery {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "delivery_id", nullable = false, updatable = false)
    private String deliveryId;

    @Column(name = "event_type", nullable = false, updatable = false)
    private String eventType;

    @Column(name = "action", updatable = false)
    private String action;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, updatable = false)
    private WebhookOutcome outcome;

    @Generated
    @Column(name = "received_at", insertable = false, updatable = false)
    private Instant receivedAt;

    protected WebhookDelivery() { // for JPA
    }

    public WebhookDelivery(String deliveryId, String eventType, String action, WebhookOutcome outcome) {
        this.deliveryId = deliveryId;
        this.eventType = eventType;
        this.action = action;
        this.outcome = outcome;
    }

    public UUID getId() {
        return id;
    }

    public String getDeliveryId() {
        return deliveryId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getAction() {
        return action;
    }

    public WebhookOutcome getOutcome() {
        return outcome;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }
}
