package com.eriksonwilliam.revolvingcredit;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class JwtSubjectValidatorTest {

    private final JwtSubjectValidator validator = new JwtSubjectValidator();

    private static Jwt jwtWithSubject(String subject) {
        var builder = Jwt.withTokenValue("token").header("alg", "RS256").claim("iss", "http://issuer.test");
        if (subject != null) {
            builder.subject(subject);
        }
        return builder.build();
    }

    @Test
    void aceitaSubjectPreenchido() {
        assertThat(validator.validate(jwtWithSubject("dono-1")).hasErrors()).isFalse();
    }

    @Test
    void recusaTokenSemSubject() {
        var result = validator.validate(jwtWithSubject(null));

        assertThat(result.hasErrors()).isTrue();
        assertThat(result.getErrors()).singleElement().satisfies(error -> {
            assertThat(error.getErrorCode()).isEqualTo("invalid_token");
            assertThat(error.getDescription()).isEqualTo("Token sem subject");
        });
    }

    @Test
    void recusaSubjectEmBranco() {
        assertThat(validator.validate(jwtWithSubject("   ")).hasErrors()).isTrue();
    }
}
