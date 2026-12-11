package com.eriksonwilliam.revolvingcredit;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import com.eriksonwilliam.revolvingcredit.customer.CustomerRegistered;
import com.eriksonwilliam.revolvingcredit.customer.application.CreateCustomer;
import com.eriksonwilliam.revolvingcredit.customer.domain.Customer;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModule;
import org.springframework.modulith.core.ApplicationModules;

@Tag("modularity")
class ModularityTests {

    private static final String BASE = "com.eriksonwilliam.revolvingcredit";

    private final ApplicationModules modules = ApplicationModules.of(RevolvingCreditApplication.class);

    private static final JavaClasses PRODUCAO = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(BASE);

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

    @Test
    void nenhumModuloDependeDeOutro() {
        modules.forEach(module -> assertThat(module.getDirectDependencies(modules).isEmpty())
                .as("dependências diretas de %s", module.getIdentifier())
                .isTrue());
    }

    @Test
    void customerPublicaSoOEventoComoApi() {
        var customer = modules.getModuleByName("customer").orElseThrow();

        assertThat(customer.isExposed(CustomerRegistered.class)).isTrue();
        assertThat(customer.isExposed(Customer.class)).isFalse();
        assertThat(customer.isExposed(CreateCustomer.class)).isFalse();
    }

    @Test
    void dominioDoCustomerNaoDependeDeFrameworkNemDeInfraestrutura() {
        classes().that().resideInAPackage(BASE + ".customer.domain..")
                .should().onlyDependOnClassesThat().resideInAnyPackage(
                        "java..", BASE + ".customer", BASE + ".customer.domain..")
                .check(PRODUCAO);
    }

    @Test
    void aplicacaoDoCustomerNaoConheceAInfraestrutura() {
        noClasses().that().resideInAPackage(BASE + ".customer.application..")
                .should().dependOnClassesThat().resideInAPackage(BASE + ".customer.infrastructure..")
                .check(PRODUCAO);
    }
}
