package com.cultivos.field.events;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** What happens when Kafka refuses an event. EventTest covers the same with a real broker. */
class OutboxPublisherTest {

    private final Outbox outbox = mock(Outbox.class);
    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
    private final OutboxPublisher publisher = new OutboxPublisher(outbox, kafka, new SimpleMeterRegistry());

    private final List<Outbox.Message> waiting = new ArrayList<>();
    private final List<String> accepted = new ArrayList<>();
    private RuntimeException failure;
    private boolean failsLater;

    @BeforeEach
    void setUp() {
        for (String payload : List.of("first", "second", "third")) {
            waiting.add(new Outbox.Message(UUID.randomUUID(), "topic", "key", payload));
        }
        when(outbox.lockForSending()).thenReturn(true);
        when(outbox.unsent(anyInt())).thenAnswer(call -> List.copyOf(waiting));
        doAnswer(call -> waiting.removeIf(message -> message.id().equals(call.getArgument(0))))
                .when(outbox).markSent(any());
        when(kafka.send(anyString(), anyString(), anyString())).thenAnswer(call -> {
            String payload = call.getArgument(2);
            if (failure != null && payload.equals("second")) {
                if (failsLater) {
                    return CompletableFuture.failedFuture(failure);
                }
                throw failure;
            }
            accepted.add(payload);
            return CompletableFuture.completedFuture(null);
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void stopsAtAFailedEventAndContinuesFromItNextTime(boolean later) throws Exception {
        failure = new KafkaException("down");
        failsLater = later;
        publisher.send();
        publisher.send();
        assertThat(accepted).containsExactly("first");
        assertThat(waiting).extracting(Outbox.Message::payload).containsExactly("second", "third");

        failure = null;
        publisher.send();
        assertThat(accepted).containsExactly("first", "second", "third");
        assertThat(waiting).isEmpty();
    }
}
