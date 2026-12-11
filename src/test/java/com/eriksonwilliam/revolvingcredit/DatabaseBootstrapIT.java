package com.eriksonwilliam.revolvingcredit;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class DatabaseBootstrapIT {

    @Autowired
    private JdbcClient jdbc;

    @Value("${local.server.port}")
    private int port;

    @Test
    void flywayAplicaALinhaDeBaseSemFalhas() {
        var migrations = jdbc.sql("select version, success from flyway_schema_history where version is not null order by installed_rank")
                .query((rs, row) -> rs.getString("version") + ":" + rs.getBoolean("success"))
                .list();

        assertThat(migrations).containsExactly("1:true");
    }

    @Test
    void naoCriaTabelasDeNegocioNaFaseZero() {
        var tabelas = jdbc.sql("select table_name from information_schema.tables where table_schema = 'public'")
                .query(String.class)
                .list();

        assertThat(tabelas).containsExactly("flyway_schema_history");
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
