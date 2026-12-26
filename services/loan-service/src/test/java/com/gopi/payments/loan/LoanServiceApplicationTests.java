package com.gopi.payments.loan;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaAdmin;

/** The app starts against real PostgreSQL and Kafka, and Flyway migrates the schema. */
class LoanServiceApplicationTests extends LoanTestSupport {

    @Autowired KafkaAdmin admin;

    @Test
    void contextLoads() {
    }

    @Test
    void topicsHaveThreePartitions() {
        assertThat(admin.describeTopics("payment.events", "payment.events.loan-service.DLT").values())
                .allSatisfy(t -> assertThat(t.partitions()).as(t.name()).hasSize(3));
    }
}
