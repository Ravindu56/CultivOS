package com.cultivos.field.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * Events saved in the same transaction as the change they describe, so neither can exist without the other.
 * {@link OutboxPublisher} sends them to Kafka afterwards.
 */
@Repository
public class Outbox {

    record Message(UUID id, String topic, String messageKey, String payload) {
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    Outbox(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * Fails when there is no transaction to join. To keep events with the same key in order, lock what the
     * event describes before calling this.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void add(UUID eventId, String topic, String key, Object payload) {
        try {
            jdbc.sql("INSERT INTO registry.outbox (id, topic, message_key, payload) VALUES (?, ?, ?, ?::jsonb)")
                    .params(eventId, topic, key, json.writeValueAsString(payload)).update();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Only one instance of the service may send at a time. The lock ends with the transaction. */
    boolean lockForSending() {
        return jdbc.sql("SELECT pg_try_advisory_xact_lock(hashtext('registry.outbox'))").query(Boolean.class).single();
    }

    List<Message> unsent(int limit) {
        return jdbc.sql("""
                SELECT id, topic, message_key, payload::text AS payload FROM registry.outbox
                WHERE sent_at IS NULL ORDER BY sequence LIMIT ?
                """).param(limit).query(Message.class).list();
    }

    void markSent(UUID id) {
        jdbc.sql("UPDATE registry.outbox SET sent_at = now() WHERE id = ?").param(id).update();
    }

    int deleteSentBefore(Duration age) {
        return jdbc.sql("DELETE FROM registry.outbox WHERE sent_at < now() - make_interval(secs => ?)")
                .param(age.toSeconds()).update();
    }

    /** Zero when nothing is waiting. */
    double oldestUnsentSeconds() {
        return jdbc.sql("""
                SELECT coalesce(extract(epoch FROM now() - min(created_at)), 0)
                FROM registry.outbox WHERE sent_at IS NULL
                """).query(Double.class).single();
    }
}
