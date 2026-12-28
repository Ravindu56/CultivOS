package com.cultivos.cultivation.config;

import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ProducerListener;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.util.backoff.FixedBackOff;

/** After five failed attempts an event goes to {@code <topic>.dlt}, so it does not block the others. */
@Configuration
class KafkaConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConfig.class);
    private static final int NO_FIXED_PARTITION = -1;

    @Bean
    DefaultErrorHandler errorHandler(KafkaTemplate<String, String> kafka) {
        kafka.setProducerListener(new ProducerListener<>() { }); // The default one logs the content of events
        var toDeadLetters = new DeadLetterPublishingRecoverer(kafka, (event, e) -> {
            log.error("Event {} at {}-{}@{} failed five times and goes to {}.dlt",
                    event.key(), event.topic(), event.partition(), event.offset(), event.topic(), e);
            return new TopicPartition(event.topic() + ".dlt", NO_FIXED_PARTITION);
        });
        var handler = new DefaultErrorHandler(toDeadLetters, new FixedBackOff(1_000, 4));
        // The event is fine when the database is down, so wait for as long as it takes.
        handler.setBackOffFunction((event, e) ->
                isDatabaseDown(e) ? new FixedBackOff(5_000, FixedBackOff.UNLIMITED_ATTEMPTS) : null);
        return handler;
    }

    static boolean isDatabaseDown(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof CannotCreateTransactionException || cause instanceof TransientDataAccessException
                    || cause instanceof DataAccessResourceFailureException) {
                return true;
            }
        }
        return false;
    }
}
