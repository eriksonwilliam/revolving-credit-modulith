package com.eriksonwilliam.revolvingcredit;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class SecurityConfigurationTest {

    @Test
    void exigeCsrfQuandoHaSessao() {
        var request = new MockHttpServletRequest();
        request.getSession(true);

        assertThat(SecurityConfiguration.requiresCsrfProtection(request)).isTrue();
    }

    @Test
    void dispensaCsrfSemSessao() {
        var request = new MockHttpServletRequest();

        assertThat(SecurityConfiguration.requiresCsrfProtection(request)).isFalse();
    }
}
