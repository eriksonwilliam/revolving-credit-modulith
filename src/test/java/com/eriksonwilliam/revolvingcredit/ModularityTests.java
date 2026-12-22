package com.eriksonwilliam.revolvingcredit;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static java.util.stream.Collectors.toSet;
import static org.assertj.core.api.Assertions.assertThat;

import com.eriksonwilliam.revolvingcredit.account.AccountBilling;
import com.eriksonwilliam.revolvingcredit.account.AccountLimits;
import com.eriksonwilliam.revolvingcredit.account.AccountNotFoundException;
import com.eriksonwilliam.revolvingcredit.account.AccountPayments;
import com.eriksonwilliam.revolvingcredit.account.BalancePayment;
import com.eriksonwilliam.revolvingcredit.account.PaymentExceedsOutstandingBalanceException;
import com.eriksonwilliam.revolvingcredit.account.BilledCycle;
import com.eriksonwilliam.revolvingcredit.account.BilledReservation;
import com.eriksonwilliam.revolvingcredit.account.CycleAlreadyBilledException;
import com.eriksonwilliam.revolvingcredit.account.InsufficientAvailableLimitException;
import com.eriksonwilliam.revolvingcredit.account.LimitReservation;
import com.eriksonwilliam.revolvingcredit.account.application.ApplyPayment;
import com.eriksonwilliam.revolvingcredit.account.application.BillCycle;
import com.eriksonwilliam.revolvingcredit.account.application.ReserveLimit;
import com.eriksonwilliam.revolvingcredit.account.domain.Account;
import com.eriksonwilliam.revolvingcredit.billing.InvoiceClosed;
import com.eriksonwilliam.revolvingcredit.billing.InvoiceClosedV1Payload;
import com.eriksonwilliam.revolvingcredit.billing.application.CloseInvoice;
import com.eriksonwilliam.revolvingcredit.billing.domain.Invoice;
import com.eriksonwilliam.revolvingcredit.notification.application.RecordNotification;
import com.eriksonwilliam.revolvingcredit.notification.domain.Notification;
import com.eriksonwilliam.revolvingcredit.payment.PaymentApplied;
import com.eriksonwilliam.revolvingcredit.payment.application.PayInvoice;
import com.eriksonwilliam.revolvingcredit.payment.application.RegisterPayableInvoice;
import com.eriksonwilliam.revolvingcredit.payment.domain.PayableInvoice;
import com.eriksonwilliam.revolvingcredit.creditline.CreditLimitApproved;
import com.eriksonwilliam.revolvingcredit.creditline.application.ApproveCreditLimit;
import com.eriksonwilliam.revolvingcredit.creditline.domain.CreditLine;
import com.eriksonwilliam.revolvingcredit.customer.CustomerRegistered;
import com.eriksonwilliam.revolvingcredit.customer.application.CreateCustomer;
import com.eriksonwilliam.revolvingcredit.customer.domain.Customer;
import com.eriksonwilliam.revolvingcredit.purchase.application.AuthorizePurchase;
import com.eriksonwilliam.revolvingcredit.purchase.domain.Purchase;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
            "account", Set.of("creditline", "shared"),
            "purchase", Set.of("account", "shared"),
            "billing", Set.of("account", "shared"),
            "payment", Set.of("billing", "account", "shared"),
            "notification", Set.of("creditline", "billing", "payment"),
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
    void accountPublicaSoAsPortasDeReservaEFaturamentoComoApi() {
        var account = modules.getModuleByName("account").orElseThrow();

        assertThat(account.isExposed(AccountLimits.class)).isTrue();
        assertThat(account.isExposed(LimitReservation.class)).isTrue();
        assertThat(account.isExposed(InsufficientAvailableLimitException.class)).isTrue();
        assertThat(account.isExposed(AccountNotFoundException.class)).isTrue();
        assertThat(account.isExposed(Account.class)).isFalse();
        assertThat(account.isExposed(ReserveLimit.class)).isFalse();
        assertThat(account.isExposed(AccountBilling.class)).isTrue();
        assertThat(account.isExposed(BilledCycle.class)).isTrue();
        assertThat(account.isExposed(BilledReservation.class)).isTrue();
        assertThat(account.isExposed(CycleAlreadyBilledException.class)).isTrue();
        assertThat(account.isExposed(BillCycle.class)).isFalse();
        assertThat(account.isExposed(AccountPayments.class)).isTrue();
        assertThat(account.isExposed(BalancePayment.class)).isTrue();
        assertThat(account.isExposed(PaymentExceedsOutstandingBalanceException.class)).isTrue();
        assertThat(account.isExposed(ApplyPayment.class)).isFalse();
    }

    @Test
    void billingPublicaSoOEventoDeFechamento() {
        var billing = modules.getModuleByName("billing").orElseThrow();

        assertThat(billing.isExposed(InvoiceClosed.class)).isTrue();
        assertThat(billing.isExposed(InvoiceClosedV1Payload.class)).isTrue();
        assertThat(billing.isExposed(Invoice.class)).isFalse();
        assertThat(billing.isExposed(CloseInvoice.class)).isFalse();
    }

    @Test
    void paymentPublicaSoOEventoDePagamento() {
        var payment = modules.getModuleByName("payment").orElseThrow();

        assertThat(payment.isExposed(PaymentApplied.class)).isTrue();
        assertThat(payment.isExposed(PayInvoice.class)).isFalse();

        assertThat(payment.isExposed(PayableInvoice.class)).isFalse();
        assertThat(payment.isExposed(RegisterPayableInvoice.class)).isFalse();
    }

    @Test
    void notificationNaoPublicaApi() {
        var notification = modules.getModuleByName("notification").orElseThrow();

        assertThat(notification.isExposed(RecordNotification.class)).isFalse();
        assertThat(notification.isExposed(Notification.class)).isFalse();
    }

    @Test
    void purchaseNaoPublicaApi() {
        var purchase = modules.getModuleByName("purchase").orElseThrow();

        assertThat(purchase.isExposed(Purchase.class)).isFalse();
        assertThat(purchase.isExposed(AuthorizePurchase.class)).isFalse();
    }

    /** O domínio só conhece o JDK, o próprio módulo (inclusive sua API) e os tipos de valor do shared. */
    @ParameterizedTest
    @ValueSource(strings = {"customer", "creditline", "account", "purchase", "billing", "payment", "notification"})
    void dominioNaoDependeDeFrameworkNemDeOutroModulo(String modulo) {
        classes().that().resideInAPackage(BASE + "." + modulo + ".domain..")
                .should().onlyDependOnClassesThat().resideInAnyPackage(
                        "java..", BASE + "." + modulo, BASE + "." + modulo + ".domain..", BASE + ".shared")
                .check(PRODUCAO);
    }

    @ParameterizedTest
    @ValueSource(strings = {"customer", "creditline", "account", "purchase", "billing", "payment", "notification"})
    void aplicacaoNaoConheceAInfraestrutura(String modulo) {
        noClasses().that().resideInAPackage(BASE + "." + modulo + ".application..")
                .should().dependOnClassesThat().resideInAPackage(BASE + "." + modulo + ".infrastructure..")
                .check(PRODUCAO);
    }

    @Test
    void soOAdapterDeEntradaDoAccountConheceOCreditline() {
        noClasses().that().resideInAnyPackage(
                        BASE + ".account", BASE + ".account.domain..", BASE + ".account.application..")
                .should().dependOnClassesThat().resideInAPackage(BASE + ".creditline..")
                .check(PRODUCAO);
    }

    @Test
    void purchaseSoConheceAApiRaizDoAccount() {
        noClasses().that().resideInAPackage(BASE + ".purchase..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        BASE + ".account.domain..", BASE + ".account.application..", BASE + ".account.infrastructure..")
                .check(PRODUCAO);
    }

    @Test
    void billingSoConheceAApiRaizDoAccount() {
        noClasses().that().resideInAPackage(BASE + ".billing..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        BASE + ".account.domain..", BASE + ".account.application..", BASE + ".account.infrastructure..")
                .check(PRODUCAO);
    }

    @Test
    void billingNaoConheceOPurchase() {
        noClasses().that().resideInAPackage(BASE + ".billing..")
                .should().dependOnClassesThat().resideInAPackage(BASE + ".purchase..")
                .check(PRODUCAO);
    }

    @Test
    void soOAdapterDeEntradaDoPaymentConheceOBilling() {
        noClasses().that().resideInAnyPackage(
                        BASE + ".payment", BASE + ".payment.domain..", BASE + ".payment.application..")
                .should().dependOnClassesThat().resideInAPackage(BASE + ".billing..")
                .check(PRODUCAO);
        noClasses().that().resideInAPackage(BASE + ".payment..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        BASE + ".billing.domain..", BASE + ".billing.application..", BASE + ".billing.infrastructure..")
                .check(PRODUCAO);
    }

    @Test
    void paymentSoConheceAApiRaizDoAccount() {
        noClasses().that().resideInAPackage(BASE + ".payment..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        BASE + ".account.domain..", BASE + ".account.application..", BASE + ".account.infrastructure..")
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
    void soOAdapterDeEntradaDoNotificationConheceOutrosModulos() {
        var outrosModulos = new String[] {BASE + ".customer..", BASE + ".creditline..", BASE + ".account..",
            BASE + ".purchase..", BASE + ".billing..", BASE + ".payment.."};
        noClasses().that().resideInAnyPackage(
                        BASE + ".notification", BASE + ".notification.domain..", BASE + ".notification.application..")
                .should().dependOnClassesThat().resideInAnyPackage(outrosModulos)
                .check(PRODUCAO);
        // O adapter só conhece os eventos do pacote raiz: nada de domínio, caso de uso ou infraestrutura alheia.
        noClasses().that().resideInAPackage(BASE + ".notification..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        BASE + ".creditline.*..", BASE + ".billing.*..", BASE + ".payment.*..",
                        BASE + ".customer..", BASE + ".account..", BASE + ".purchase..")
                .check(PRODUCAO);
    }

    /** O pacote raiz guarda só o que é de todos: aplicação, OpenAPI e erros do framework. */
    @Test
    void pacoteRaizNaoConheceNenhumModulo() {
        var modulos = DEPENDENCIAS_ESPERADAS.keySet().stream().map(modulo -> BASE + "." + modulo + "..")
                .toArray(String[]::new);
        noClasses().that().resideInAPackage(BASE)
                .should().dependOnClassesThat().resideInAnyPackage(modulos)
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
