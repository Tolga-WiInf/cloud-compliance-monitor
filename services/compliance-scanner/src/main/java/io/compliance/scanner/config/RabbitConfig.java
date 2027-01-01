package io.compliance.scanner.config;

import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.support.converter.DefaultJackson2JavaTypeMapper;
import org.springframework.amqp.support.converter.Jackson2JavaTypeMapper;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitConfig {

    public static final String COMPLIANCE_EXCHANGE = "compliance.exchange";
    public static final String COMPLIANCE_DLX = "compliance.dlx";
    public static final String AUDIT_REQUESTS_QUEUE = "audit.requests";
    public static final String AUDIT_RESULTS_QUEUE = "audit.results";
    public static final String AUDIT_DLQ = "audit.dlq";
    public static final String ROUTING_KEY_REQUESTED = "audit.requested";
    public static final String ROUTING_KEY_COMPLETED = "audit.completed";
    public static final String ROUTING_KEY_DLQ = "audit.dlq";

    @Bean
    public DirectExchange complianceExchange() {
        return new DirectExchange(COMPLIANCE_EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange complianceDlx() {
        return new DirectExchange(COMPLIANCE_DLX, true, false);
    }

    @Bean
    public Queue auditRequestsQueue() {
        return QueueBuilder.durable(AUDIT_REQUESTS_QUEUE)
                .withArgument("x-dead-letter-exchange", COMPLIANCE_DLX)
                .withArgument("x-dead-letter-routing-key", ROUTING_KEY_DLQ)
                .build();
    }

    @Bean
    public Queue auditResultsQueue() {
        return QueueBuilder.durable(AUDIT_RESULTS_QUEUE).build();
    }

    @Bean
    public Queue auditDlq() {
        return QueueBuilder.durable(AUDIT_DLQ).build();
    }

    @Bean
    public Binding auditRequestsBinding(Queue auditRequestsQueue, DirectExchange complianceExchange) {
        return BindingBuilder.bind(auditRequestsQueue).to(complianceExchange).with(ROUTING_KEY_REQUESTED);
    }

    @Bean
    public Binding auditResultsBinding(Queue auditResultsQueue, DirectExchange complianceExchange) {
        return BindingBuilder.bind(auditResultsQueue).to(complianceExchange).with(ROUTING_KEY_COMPLETED);
    }

    @Bean
    public Binding auditDlqBinding(Queue auditDlq, DirectExchange complianceDlx) {
        return BindingBuilder.bind(auditDlq).to(complianceDlx).with(ROUTING_KEY_DLQ);
    }

    @Bean
    public MessageConverter jsonMessageConverter() {
        Jackson2JsonMessageConverter converter = new Jackson2JsonMessageConverter();
        DefaultJackson2JavaTypeMapper typeMapper = new DefaultJackson2JavaTypeMapper();
        typeMapper.setTypePrecedence(Jackson2JavaTypeMapper.TypePrecedence.INFERRED);
        converter.setJavaTypeMapper(typeMapper);
        return converter;
    }

    @Bean
    public SimpleRabbitListenerContainerFactory manualAckContainerFactory(
            ConnectionFactory connectionFactory,
            MessageConverter jsonMessageConverter) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setMessageConverter(jsonMessageConverter);
        factory.setAcknowledgeMode(AcknowledgeMode.MANUAL);
        factory.setPrefetchCount(1);
        factory.setDefaultRequeueRejected(false);
        return factory;
    }
}
