package com.eriksonwilliam.revolvingcredit;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Metadados do contrato OpenAPI servido pelo springdoc. */
@Configuration(proxyBeanMethods = false)
class OpenApiConfiguration {

    @Bean
    OpenAPI revolvingCreditOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Revolving Credit Modulith")
                        .version("0.1.0")
                        .description("API mínima da jornada: cadastro, limite, compra, fatura e pagamento. "
                                + "Autenticação por Bearer JWT; apenas health é público. "
                                + "Publicada só em 127.0.0.1.")
                        .license(new License().name("MIT")))
                .components(new Components().addSecuritySchemes("bearer-jwt", new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList("bearer-jwt"));
    }
}
