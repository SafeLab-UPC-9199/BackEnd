package com.test.backend.iam.infrastructure.messaging;

import com.test.backend.shared.domain.model.entities.SharedEventOutbox;
import com.test.backend.shared.infrastructure.messaging.MqTopology;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

@Component
public class SecurityOutboxRabbitBridge {

    private static final Logger logger = LoggerFactory.getLogger(SecurityOutboxRabbitBridge.class);

    private final RabbitTemplate rabbitTemplate;

    public SecurityOutboxRabbitBridge(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    @Bean
    public TopicExchange safelabEventsExchange() {
        return new TopicExchange(MqTopology.EVENTS_EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange safelabDeadLetterExchange() {
        return new DirectExchange(MqTopology.DEAD_LETTER_EXCHANGE, true, false);
    }

    @Bean
    public Queue securityAuditQueue() {
        return QueueBuilder.durable(MqTopology.SECURITY_AUDIT_QUEUE)
                .withArgument(MqTopology.DLX_ARGUMENT, MqTopology.DEAD_LETTER_EXCHANGE)
                .withArgument(MqTopology.DLX_ROUTING_KEY_ARGUMENT, MqTopology.SECURITY_AUDIT_DLQ)
                .build();
    }

    @Bean
    public Binding securityAuditBinding() {
        return BindingBuilder.bind(securityAuditQueue())
                .to(safelabEventsExchange())
                .with(MqTopology.SECURITY_ROUTING_PATTERN);
    }

    @Bean
    public Queue securityAuditDeadLetterQueue() {
        return QueueBuilder.durable(MqTopology.SECURITY_AUDIT_DLQ).build();
    }

    @Bean
    public Binding securityAuditDeadLetterBinding() {
        return BindingBuilder.bind(securityAuditDeadLetterQueue())
                .to(safelabDeadLetterExchange())
                .with(MqTopology.SECURITY_AUDIT_DLQ);
    }

    @EventListener
    public void onOutboxEvent(SharedEventOutbox outbox) {
        if (outbox.getEventType() == null || !outbox.getEventType().startsWith("security.")) {
            return;
        }
        var properties = new MessageProperties();
        properties.setContentType("application/json");
        properties.setMessageId(outbox.getEventId());
        properties.setCorrelationId(outbox.getCorrelationId());
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        String schemaVersion = (outbox.getSchemaVersion() != null && !outbox.getSchemaVersion().isBlank())
                ? outbox.getSchemaVersion() : SharedEventOutbox.DEFAULT_SCHEMA_VERSION;
        properties.setHeader("x-schema-version", schemaVersion);

        var message = new Message(outbox.getPayload().getBytes(StandardCharsets.UTF_8), properties);
        rabbitTemplate.send(MqTopology.EVENTS_EXCHANGE, outbox.getEventType(), message);
        logger.debug("Published security outbox event {} ({})", outbox.getEventId(), outbox.getEventType());
    }
}
