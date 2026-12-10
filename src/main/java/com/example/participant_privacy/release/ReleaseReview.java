package com.example.participant_privacy.release;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.*;

/** Durable review token: retries attach to the same generated releases. No raw scores are stored. */
@Entity @Table(name="release_review")
public class ReleaseReview {
    @Id @Column(length=36) String id;
    @Column(nullable=false,length=120) String actor;
    @Column(nullable=false) Instant expiresAt;
    @Column(nullable=false) boolean generated;
    @Column(nullable=false) boolean published;
    @Version long version;
    @ElementCollection(fetch=FetchType.EAGER)
    @CollectionTable(name="release_review_item",joinColumns=@JoinColumn(name="review_id"))
    @OrderColumn(name="item_order")
    List<Item> items=new ArrayList<>();
    protected ReleaseReview() {}
    ReleaseReview(String actor) { id=UUID.randomUUID().toString();this.actor=actor;expiresAt=Instant.now().plusSeconds(1800); }
    @Embeddable
    public static class Item {
        @Column(nullable=false,length=64) String measurement;
        @Column(nullable=false,length=255) String datasetVersion;
        @Column(nullable=false,length=4000) String definition;
        @Column(nullable=false,length=64) String fingerprint;
        Long releaseId;
        protected Item() {}
        Item(String measurement,String datasetVersion,String definition,String fingerprint) {
            this.measurement=measurement;this.datasetVersion=datasetVersion;this.definition=definition;this.fingerprint=fingerprint;
        }
    }
}
