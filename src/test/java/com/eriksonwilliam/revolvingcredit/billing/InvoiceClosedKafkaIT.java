package com.eriksonwilliam.revolvingcredit.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.eriksonwilliam.revolvingcredit.billing.application.CloseInvoice;
import com.eriksonwilliam.revolvingcredit.billing.InvoiceClosedV1Payload;
import com.eriksonwilliam.revolvingcredit.payment.PaymentApplied;
import com.eriksonwilliam.revolvingcredit.shared.Money;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Integração real entre o registro transacional, Kafka e os dois grupos consumidores. */
class InvoiceClosedKafkaIT extends BillingIntegrationTest {

    private static final String TOPIC = "invoice-closed.v1";
    private static final String PAYMENT_DLT = TOPIC + ".payment.DLT";
    private static final String NOTIFICATION_DLT = TOPIC + ".notification.DLT";
    private static final Duration BROKER_WAIT = Duration.ofSeconds(12);

    @Autowired
    private ProducerFactory<Object, Object> producerFactory;

    @Autowired
    private JsonMapper json;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private CloseInvoice closeInvoice;

    @Autowired
    private ApplicationEventPublisher events;

    private Map<String, Object> kafkaProperties() {
        return producerFactory.getConfigurationProperties();
    }

    private String publish(String key, String payload) throws Exception {
        try (var producer = producerFactory.createProducer()) {
            var record = new ProducerRecord<Object, Object>(TOPIC, key, bytes(payload));
            return producer.send(record).get(10, TimeUnit.SECONDS).topic();
        }
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private KafkaConsumer<byte[], byte[]> consumer(String topic) {
        var properties = new Properties();
        properties.putAll(kafkaProperties());
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, "test-reader-" + UUID.randomUUID());
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class);
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class);
        var consumer = new KafkaConsumer<byte[], byte[]>(properties);
        consumer.subscribe(List.of(topic));
        return consumer;
    }

    private ConsumerRecord<byte[], byte[]> recordForKey(String topic, String key, Duration timeout) {
        try (var consumer = consumer(topic)) {
            var deadline = System.nanoTime() + timeout.toNanos();
            while (System.nanoTime() < deadline) {
                for (var record : consumer.poll(Duration.ofMillis(200))) {
                    if (key.equals(new String(record.key(), StandardCharsets.UTF_8))) {
                        return record;
                    }
                }
            }
            return null;
        }
    }

    private JsonNode json(ConsumerRecord<byte[], byte[]> record) throws Exception {
        return json.readTree(record.value());
    }

    private void awaitGroupOffset(String group, long offset) {
        await().atMost(BROKER_WAIT).untilAsserted(() -> {
            try (var admin = AdminClient.create(kafkaProperties())) {
                var committed = admin.listConsumerGroupOffsets(group).partitionsToOffsetAndMetadata()
                        .get(5, TimeUnit.SECONDS);
                assertThat(committed.get(new TopicPartition(TOPIC, 0))).isNotNull();
                assertThat(committed.get(new TopicPartition(TOPIC, 0)).offset()).isGreaterThanOrEqualTo(offset);
            }
        });
    }

    private long countForInvoice(String table, UUID invoiceId) {
        return count("select count(*) from " + table + " where "
                + (table.equals("payable_invoice") ? "invoice_id" : "source_id") + " = '" + invoiceId + "'");
    }

    @Test
    void fechamentoPublicaContratoV1ComChaveEstavelEEntregaAosDoisGrupos() throws Exception {
        var customer = clienteComLimite("1000");
        comprar(customer, "123.45");
        var cycleEnd = corteAgora();

        var invoice = closeInvoice.execute(customer, cycleEnd);
        var record = recordForKey(TOPIC, invoice.id().value().toString(), BROKER_WAIT);

        assertThat(record).isNotNull();
        assertThat(new String(record.key(), StandardCharsets.UTF_8)).isEqualTo(invoice.id().value().toString());
        var payload = json(record);
        assertThat(payload.propertyNames()).containsExactlyInAnyOrder("invoiceId", "customerId", "cycleEnd", "total",
                "purchaseCount", "occurredAt", "version");
        assertThat(payload.get("invoiceId").asText()).isEqualTo(invoice.id().value().toString());
        assertThat(payload.get("customerId").asText()).isEqualTo(customer.toString());
        assertThat(payload.get("cycleEnd").asText()).isEqualTo(invoice.cycleEnd().toString());
        assertThat(payload.get("total").get("amount").decimalValue()).isEqualByComparingTo("123.45");
        assertThat(payload.get("total").get("currency").asText()).isEqualTo("BRL");
        assertThat(payload.get("purchaseCount").intValue()).isEqualTo(1);
        assertThat(payload.get("occurredAt").asText()).isEqualTo(invoice.closedAt().toString());
        assertThat(payload.get("version").intValue()).isEqualTo(1);

        await().atMost(BROKER_WAIT).untilAsserted(() -> {
            assertThat(countForInvoice("payable_invoice", invoice.id().value())).isEqualTo(1);
            assertThat(countForInvoice("notification", invoice.id().value())).isEqualTo(1);
        });
    }

    @Test
    void reenviarAMesmaMensagemNaoDuplicaFaturaNemNotificacao() throws Exception {
        var customer = clienteComLimite("1000");
        var invoice = closeInvoice.execute(customer, corteAgora());
        var original = recordForKey(TOPIC, invoice.id().value().toString(), BROKER_WAIT);
        assertThat(original).isNotNull();
        var duplicate = publish(invoice.id().value().toString(),
                new String(original.value(), StandardCharsets.UTF_8));

        try (var admin = AdminClient.create(kafkaProperties())) {
            var endOffset = admin.listOffsets(Map.of(new TopicPartition(TOPIC, 0),
                    org.apache.kafka.clients.admin.OffsetSpec.latest()))
                    .all().get(5, TimeUnit.SECONDS).get(new TopicPartition(TOPIC, 0)).offset();
            awaitGroupOffset("payment", endOffset);
            awaitGroupOffset("notification", endOffset);
        }

        assertThat(duplicate).isEqualTo(TOPIC);
        assertThat(countForInvoice("payable_invoice", invoice.id().value())).isEqualTo(1);
        assertThat(countForInvoice("notification", invoice.id().value())).isEqualTo(1);
    }

    @Test
    void versaoDesconhecidaEhAuditadaSemRetryOuDlt() throws Exception {
        var invoiceId = UUID.randomUUID();
        var customer = UUID.randomUUID();
        var occurredAt = Instant.now();
        var payload = new InvoiceClosedV1Payload(invoiceId, customer, occurredAt,
                new InvoiceClosedV1Payload.Total(java.math.BigDecimal.ZERO, "BRL"), 0,
                occurredAt.plusSeconds(1), 2);
        publish(invoiceId.toString(), json.writeValueAsString(payload));

        await().atMost(BROKER_WAIT).untilAsserted(() -> {
            assertThat(count("select count(*) from payment_rejected_event where event_type = 'InvoiceClosed' "
                    + "and source_id = '" + invoiceId + "'")).isEqualTo(1);
            assertThat(countForInvoice("notification", invoiceId)).isEqualTo(1);
        });
        assertThat(countForInvoice("payable_invoice", invoiceId)).isZero();
        assertThat(recordForKey(PAYMENT_DLT, invoiceId.toString(), Duration.ofSeconds(1))).isNull();
    }

    @Test
    void mensagemPermanentementeInvalidaVaiParaDltEConsumoProssegue() throws Exception {
        var failedInvoice = UUID.randomUUID();
        publish(failedInvoice.toString(), "{\"invoiceId\":");

        var nextCustomer = clienteComLimite("1000");
        var nextInvoice = closeInvoice.execute(nextCustomer, corteAgora());
        await().atMost(BROKER_WAIT).until(() -> countForInvoice("payable_invoice", nextInvoice.id().value()) == 1);

        var paymentDead = recordForKey(PAYMENT_DLT, failedInvoice.toString(), BROKER_WAIT);
        var notificationDead = recordForKey(NOTIFICATION_DLT, failedInvoice.toString(), BROKER_WAIT);
        assertThat(paymentDead).isNotNull();
        assertThat(notificationDead).isNotNull();
        assertThat(new String(paymentDead.key(), StandardCharsets.UTF_8)).isEqualTo(failedInvoice.toString());
        assertThat(new String(notificationDead.key(), StandardCharsets.UTF_8)).isEqualTo(failedInvoice.toString());
        assertThat(countForInvoice("payable_invoice", failedInvoice)).isZero();
        assertThat(countForInvoice("payable_invoice", nextInvoice.id().value())).isEqualTo(1);
    }

    @Test
    void rollbackDoFechamentoNaoPublicaNoKafka() {
        var customer = clienteComLimite("1000");
        comprar(customer, "100");
        var invoiceId = new UUID[1];

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            var invoice = closeInvoice.execute(customer, corteAgora());
            invoiceId[0] = invoice.id().value();
            throw new IllegalStateException("rollback test");
        })).hasMessage("rollback test");

        assertThat(invoiceId[0]).isNotNull();
        assertThat(recordForKey(TOPIC, invoiceId[0].toString(), Duration.ofSeconds(2))).isNull();
        assertThat(countForInvoice("payable_invoice", invoiceId[0])).isZero();
        assertThat(countForInvoice("notification", invoiceId[0])).isZero();
    }

    @Test
    void outrosEventosContinuamInternos() throws Exception {
        var customer = clienteComLimite("1000");
        var payment = UUID.randomUUID();
        var invoice = UUID.randomUUID();
        var now = Instant.now();

        transaction.executeWithoutResult(status -> events.publishEvent(new PaymentApplied(payment, invoice, customer,
                Money.of(new java.math.BigDecimal("10"), "BRL"), Money.of(new java.math.BigDecimal("90"), "BRL"),
                false, now)));

        await().atMost(BROKER_WAIT).untilAsserted(() -> {
            assertThat(count("select count(*) from notification where kind = 'CREDIT_LIMIT_APPROVED' "
                    + "and customer_id = '" + customer + "'")).isEqualTo(1);
            assertThat(count("select count(*) from notification where kind = 'PAYMENT_APPLIED' "
                    + "and source_id = '" + payment + "'")).isEqualTo(1);
        });

        try (var admin = AdminClient.create(kafkaProperties())) {
            var topics = admin.listTopics().names().get(5, TimeUnit.SECONDS);
            assertThat(topics).doesNotContain("customer-registered.v1", "credit-limit-approved.v1",
                    "payment-applied.v1");
        }
    }
}
