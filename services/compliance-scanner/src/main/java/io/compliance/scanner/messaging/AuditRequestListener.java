package io.compliance.scanner.messaging;

import com.rabbitmq.client.Channel;
import io.compliance.scanner.config.RabbitConfig;
import io.compliance.scanner.service.AuditScanService;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

@Component
public class AuditRequestListener {

    private static final Logger log = LoggerFactory.getLogger(AuditRequestListener.class);
    private static final int MAX_ATTEMPTS = 3;

    private final AuditScanService auditScanService;
    private final RabbitTemplate rabbitTemplate;

    public AuditRequestListener(AuditScanService auditScanService, RabbitTemplate rabbitTemplate) {
        this.auditScanService = auditScanService;
        this.rabbitTemplate = rabbitTemplate;
    }

    @RabbitListener(queues = RabbitConfig.AUDIT_REQUESTS_QUEUE, containerFactory = "manualAckContainerFactory")
    public void onAuditRequested(
            AuditRequestedEvent event,
            Channel channel,
            @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {

        Exception lastError = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                AuditCompletedEvent completed = auditScanService.executeAudit(event);
                rabbitTemplate.convertAndSend(
                        RabbitConfig.COMPLIANCE_EXCHANGE,
                        RabbitConfig.ROUTING_KEY_COMPLETED,
                        completed
                );
                channel.basicAck(deliveryTag, false);
                log.info("ACKed auditId={} and published AuditCompleted event", event.auditId());
                return;
            } catch (Exception ex) {
                lastError = ex;
                log.warn("Audit processing attempt {}/{} failed for auditId={}: {}",
                        attempt, MAX_ATTEMPTS, event != null ? event.auditId() : "null", ex.getMessage());
                if (attempt < MAX_ATTEMPTS) {
                    try {
                        Thread.sleep(500L * attempt);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }

        log.error("Exhausted {} retries for auditId={} -> NACK(requeue=false) to DLQ ({}). Cause: {}",
                MAX_ATTEMPTS,
                event != null ? event.auditId() : "null",
                RabbitConfig.AUDIT_DLQ,
                lastError != null ? lastError.getMessage() : "unknown");
        channel.basicNack(deliveryTag, false, false);
    }
}
