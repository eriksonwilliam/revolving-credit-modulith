package com.eriksonwilliam.revolvingcredit;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import tools.jackson.databind.json.JsonMapper;

class SecurityErrorWriterTest {

    private final JsonMapper json = JsonMapper.builder().build();
    private final SecurityErrorWriter writer = new SecurityErrorWriter(json);

    @Test
    void escreve401FixoComDesafioBearerSemRepetirMotivo() throws Exception {
        var response = new MockHttpServletResponse();

        writer.commence(new MockHttpServletRequest(), response,
                new InsufficientAuthenticationException("motivo-interno-secreto"));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getHeader(HttpHeaders.WWW_AUTHENTICATE)).isEqualTo("Bearer");
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(response.getCharacterEncoding()).isEqualTo("UTF-8");
        var body = json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
        assertThat(body.get("status").asInt()).isEqualTo(401);
        assertThat(body.get("title").asString()).isEqualTo("Não autenticado");
        assertThat(body.get("detail").asString()).isEqualTo("Autenticação necessária ou token inválido");
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).doesNotContain("motivo-interno-secreto");
    }

    @Test
    void escreve403FixoSemDesafioBearerNemRepetirMotivo() throws Exception {
        var response = new MockHttpServletResponse();

        writer.handle(new MockHttpServletRequest(), response,
                new AccessDeniedException("motivo-interno-secreto"));

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getHeader(HttpHeaders.WWW_AUTHENTICATE)).isNull();
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(response.getCharacterEncoding()).isEqualTo("UTF-8");
        var body = json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
        assertThat(body.get("status").asInt()).isEqualTo(403);
        assertThat(body.get("title").asString()).isEqualTo("Acesso negado");
        assertThat(body.get("detail").asString()).isEqualTo("Acesso negado");
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).doesNotContain("motivo-interno-secreto");
    }
}
