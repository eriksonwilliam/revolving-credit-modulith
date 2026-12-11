package com.eriksonwilliam.revolvingcredit;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModule;
import org.springframework.modulith.core.ApplicationModules;

@Tag("modularity")
class ModularityTests {

    private final ApplicationModules modules = ApplicationModules.of(RevolvingCreditApplication.class);

    @Test
    void respeitaLimitesEntreModulos() {
        modules.verify();
    }

    @Test
    void reconheceOsSeteModulosDoDominio() {
        assertThat(modules.stream().map(ApplicationModule::getIdentifier).map(Object::toString))
                .containsExactlyInAnyOrder(
                        "customer", "creditline", "account", "purchase", "billing", "payment", "notification");
    }
}
