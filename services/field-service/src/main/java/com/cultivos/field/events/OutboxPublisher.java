package com.cultivos.field.events;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.ProducerListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.concurrent.ExecutionException;

/** Sends waiting events in order. An event can arrive twice, so consumers skip an eventId they have seen. */
@Component
class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private static final int BATCH = 100;
    private static final Duration KEEP_SENT = Duration.ofDays(7);

    private final Outbox outbox;
    private final KafkaTemplate<String, String> kafka;

    OutboxPublisher(Outbox outbox, KafkaTemplate<String, String> kafka, MeterRegistry metrics) {
        this.outbox = outbox;
        this.kafka = kafka;
        kafka.setProducerListener(new ProducerListener<>() { }); // The default one logs the content of events
        Gauge.builder("outbox.oldest.unsent", outbox, Outbox::oldestUnsentSeconds)
                .baseUnit("seconds").description("Age of the oldest event not yet sent to Kafka").register(metrics);
    }

    /** Stops at the first failure, so a later event never overtakes an earlier one. */
    @Scheduled(fixedDelayString = "${outbox.send-every:1s}")
    @Transactional
    public void send() throws InterruptedException {
        if (!outbox.lockForSending()) {
            return;
        }
        for (Outbox.Message message : outbox.unsent(BATCH)) {
            try {
                kafka.send(message.topic(), message.messageKey(), message.payload()).get();
            } catch (ExecutionException | KafkaException e) {
                log.warn("Kafka did not accept event {} for {}. It will be sent again: {}",
                        message.id(), message.topic(), e.getMessage());
                return;
            }
            outbox.markSent(message.id());
        }
    }

    @Scheduled(fixedDelayString = "1h")
    public void deleteOld() {
        outbox.deleteSentBefore(KEEP_SENT);
    }
}
