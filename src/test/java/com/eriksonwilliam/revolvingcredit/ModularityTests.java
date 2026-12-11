package com.eriksonwilliam.revolvingcredit;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static java.util.stream.Collectors.toSet;
import static org.assertj.core.api.Assertions.assertThat;

import com.eriksonwilliam.revolvingcredit.creditline.CreditLimitApproved;
import com.eriksonwilliam.revolvingcredit.creditline.application.ApproveCreditLimit;
import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLine;
import com.eriksonwilliam.revolvingcredit.customer.CustomerRegistered;
import com.eriksonwilliam.revolvingcredit.customer.application.CreateCustomer;
import com.eriksonwilliam.revolvingcredit.customer.domain.Customer;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.conditions.ArchConditions;
import java.util.Map;
import java.util.Set;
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

    /** Única fonte de verdade das dependências esperadas; uma nova exige mudar este mapa. */
    private static final Map<String, Set<String>> DEPENDENCIAS_ESPERADAS = Map.of(
            "customer", Set.of(),
            "creditline", Set.of("customer", "shared"),
            "account", Set.of(),
            "purchase", Set.of(),
            "billing", Set.of(),
            "payment", Set.of(),
            "notification", Set.of(),
            "shared", Set.of());

    @Test
    void respeitaLimitesEntreModulos() {
        modules.verify();
    }

    @Test
    void reconheceOsSeteModulosDoDominioEOShared() {
        assertThat(modules.stream().map(ApplicationModule::getIdentifier).map(Object::toString))
                .containsExactlyInAnyOrderElementsOf(DEPENDENCIAS_ESPERADAS.keySet());
    }

    @Test
    void dependenciasDiretasSaoSoAsEsperadas() {
        modules.forEach(module -> assertThat(module.getDirectDependencies(modules).uniqueModules()
                        .map(ApplicationModule::getIdentifier)
                        .map(Object::toString)
                        .collect(toSet()))
                .as("dependências diretas de %s", module.getIdentifier())
                .isEqualTo(DEPENDENCIAS_ESPERADAS.get(module.getIdentifier().toString())));
    }

    @Test
    void sharedEhOUnicoModuloAberto() {
        assertThat(modules.stream().filter(ApplicationModule::isOpen).map(ApplicationModule::getIdentifier)
                .map(Object::toString))
                .containsExactly("shared");
    }

    @Test
    void customerPublicaSoOEventoComoApi() {
        var customer = modules.getModuleByName("customer").orElseThrow();

        assertThat(customer.isExposed(CustomerRegistered.class)).isTrue();
        assertThat(customer.isExposed(Customer.class)).isFalse();
        assertThat(customer.isExposed(CreateCustomer.class)).isFalse();
    }

    @Test
    void creditlinePublicaSoOEventoComoApi() {
        var creditline = modules.getModuleByName("creditline").orElseThrow();

        assertThat(creditline.isExposed(CreditLimitApproved.class)).isTrue();
        assertThat(creditline.isExposed(CreditLine.class)).isFalse();
        assertThat(creditline.isExposed(ApproveCreditLimit.class)).isFalse();
    }

    @Test
    void dominioDoCustomerNaoDependeDeFrameworkNemDeInfraestrutura() {
        classes().that().resideInAPackage(BASE + ".customer.domain..")
                .should().onlyDependOnClassesThat().resideInAnyPackage(
                        "java..", BASE + ".customer", BASE + ".customer.domain..")
                .check(PRODUCAO);
    }

    @Test
    void dominioDoCreditlineNaoDependeDeFrameworkNemDeInfraestrutura() {
        classes().that().resideInAPackage(BASE + ".creditline.domain..")
                .should().onlyDependOnClassesThat().resideInAnyPackage(
                        "java..", BASE + ".creditline", BASE + ".creditline.domain..", BASE + ".shared")
                .check(PRODUCAO);
    }

    @Test
    void aplicacaoDoCustomerNaoConheceAInfraestrutura() {
        noClasses().that().resideInAPackage(BASE + ".customer.application..")
                .should().dependOnClassesThat().resideInAPackage(BASE + ".customer.infrastructure..")
                .check(PRODUCAO);
    }

    @Test
    void aplicacaoDoCreditlineNaoConheceAInfraestrutura() {
        noClasses().that().resideInAPackage(BASE + ".creditline.application..")
                .should().dependOnClassesThat().resideInAPackage(BASE + ".creditline.infrastructure..")
                .check(PRODUCAO);
    }

    @Test
    void soOAdapterDeEntradaDoCreditlineConheceOCustomer() {
        noClasses().that().resideInAnyPackage(
                        BASE + ".creditline", BASE + ".creditline.domain..", BASE + ".creditline.application..")
                .should().dependOnClassesThat().resideInAPackage(BASE + ".customer..")
                .check(PRODUCAO);
    }

    @Test
    void sharedNaoTemSubpacotes() {
        classes().that().resideInAPackage(BASE + ".shared..")
                .should().resideInAPackage(BASE + ".shared")
                .check(PRODUCAO);
    }

    @Test
    void sharedSoTemRecordsEExcecoes() {
        classes().that().resideInAPackage(BASE + ".shared").and().doNotHaveSimpleName("package-info")
                .should(ArchConditions.be(DescribedPredicate.describe("record ou exceção",
                        (JavaClass type) -> type.reflect().isRecord()
                                || type.isAssignableTo(RuntimeException.class))))
                .check(PRODUCAO);
    }

    @Test
    void sharedSoDependeDoJdk() {
        classes().that().resideInAPackage(BASE + ".shared").and().doNotHaveSimpleName("package-info")
                .should().onlyDependOnClassesThat().resideInAnyPackage("java..", BASE + ".shared")
                .check(PRODUCAO);
    }
}
