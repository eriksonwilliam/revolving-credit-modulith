package com.eriksonwilliam.revolvingcredit.payment.infrastructure;

import com.eriksonwilliam.revolvingcredit.payment.application.RejectedEvent;
import com.eriksonwilliam.revolvingcredit.payment.application.RejectedEventRepository;
import java.sql.Timestamp;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Adapter PostgreSQL da porta {@link RejectedEventRepository}, com SQL parametrizado. */
class JdbcRejectedEventRepository implements RejectedEventRepository {

    private final JdbcClient jdbc;

    JdbcRejectedEventRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void record(RejectedEvent rejected) {
        jdbc.sql("""
                insert into payment_rejected_event (event_type, source_id, reason, rejected_at)
                values (:eventType, :sourceId, :reason, :rejectedAt)
                on conflict (event_type, source_id) do nothing
                """)
                .param("eventType", rejected.eventType())
                .param("sourceId", rejected.sourceId())
                .param("reason", rejected.reason())
                .param("rejectedAt", Timestamp.from(rejected.rejectedAt()))
                .update();
    }
}
