package com.eriksonwilliam.revolvingcredit;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/** Exige que todo token aceito tenha um {@code sub} não vazio como identidade do dono. */
final class JwtSubjectValidator implements OAuth2TokenValidator<Jwt> {

    private static final OAuth2Error MISSING_SUBJECT =
            new OAuth2Error("invalid_token", "Token sem subject", null);

    @Override
    public OAuth2TokenValidatorResult validate(Jwt token) {
        var subject = token.getSubject();
        return subject == null || subject.isBlank()
                ? OAuth2TokenValidatorResult.failure(MISSING_SUBJECT)
                : OAuth2TokenValidatorResult.success();
    }
}
