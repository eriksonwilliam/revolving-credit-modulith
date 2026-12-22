package com.eriksonwilliam.revolvingcredit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class DatabaseBootstrapIT {

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        TestJwtSupport.register(registry);
    }

    @Autowired
    private JdbcClient jdbc;

    @Value("${local.server.port}")
    private int port;

    @Test
    void flywayAplicaTodasAsMigrationsSemFalhas() {
        var migrations = jdbc.sql("select version, success from flyway_schema_history where version is not null order by installed_rank")
                .query((rs, row) -> rs.getString("version") + ":" + rs.getBoolean("success"))
                .list();

        assertThat(migrations).containsExactly("1:true", "2:true", "3:true", "4:true", "5:true", "6:true", "7:true", "8:true", "9:true", "10:true", "11:true", "12:true", "13:true", "14:true");
    }

    /** Dono de cada tabela; uma tabela nova sem dono declarado aqui faz o teste falhar. */
    private static final Map<String, String> DONO_DA_TABELA = Map.ofEntries(
            Map.entry("flyway_schema_history", "flyway"),
            Map.entry("event_publication", "modulith"),
            Map.entry("customer", "customer"),
            Map.entry("credit_line", "creditline"),
            Map.entry("account", "account"),
            Map.entry("account_limit_reservation", "account"),
            Map.entry("account_payment", "account"),
            Map.entry("purchase", "purchase"),
            Map.entry("purchase_idempotency", "purchase"),
            Map.entry("invoice", "billing"),
            Map.entry("invoice_line", "billing"),
            Map.entry("payable_invoice", "payment"),
            Map.entry("invoice_payment", "payment"),
            Map.entry("payment_rejected_event", "payment"),
            Map.entry("notification", "notification"));

    @Test
    void todaTabelaTemUmDonoConhecido() {
        var tabelas = jdbc.sql("select table_name from information_schema.tables where table_schema = 'public'")
                .query(String.class)
                .list();

        assertThat(tabelas).containsExactlyInAnyOrderElementsOf(DONO_DA_TABELA.keySet());
    }

    @Test
    void nenhumaChaveEstrangeiraCruzaModulos() {
        var chaves = jdbc.sql("""
                select origem.relname as tabela, destino.relname as referenciada
                from pg_constraint fk
                join pg_class origem on origem.oid = fk.conrelid
                join pg_class destino on destino.oid = fk.confrelid
                join pg_namespace esquema on esquema.oid = origem.relnamespace
                where fk.contype = 'f' and esquema.nspname = 'public'
                """)
                .query((rs, row) -> Map.entry(rs.getString("tabela"), rs.getString("referenciada")))
                .list();

        assertThat(chaves)
                .as("chaves estrangeiras entre tabelas de módulos diferentes")
                .allSatisfy(fk -> assertThat(DONO_DA_TABELA.get(fk.getKey()))
                        .isEqualTo(DONO_DA_TABELA.get(fk.getValue())));
        // FK dentro de um módulo é permitida; a consulta acima de fato as enxerga.
        assertThat(chaves).containsExactlyInAnyOrder(
                Map.entry("account_limit_reservation", "account"), Map.entry("account_payment", "account"),
                Map.entry("invoice_line", "invoice"), Map.entry("invoice_payment", "payable_invoice"),
                Map.entry("purchase_idempotency", "purchase"));
    }

    @Test
    void creditLineNaoReferenciaCustomerPorChaveEstrangeira() {
        var restricoes = jdbc.sql("""
                select constraint_type from information_schema.table_constraints
                where table_schema = 'public' and table_name = 'credit_line'
                """)
                .query(String.class)
                .list();

        assertThat(restricoes).doesNotContain("FOREIGN KEY").contains("PRIMARY KEY", "UNIQUE");
    }

    @Test
    void sessaoDoBancoOperaEmUtc() {
        var timezone = jdbc.sql("select current_setting('TimeZone')").query(String.class).single();

        assertThat(timezone).isEqualTo("UTC");
    }

    @Test
    void prontidaoReportaUpComBancoConectado() {
        var resposta = RestClient.create("http://localhost:" + port)
                .get()
                .uri("/actuator/health/readiness")
                .retrieve()
                .body(String.class);

        assertThat(resposta).contains("\"status\":\"UP\"");
    }
}
