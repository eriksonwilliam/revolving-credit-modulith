package com.eriksonwilliam.revolvingcredit.purchase;

import static org.awaitility.Awaitility.await;

import com.eriksonwilliam.revolvingcredit.TestJwtSupport;
import com.eriksonwilliam.revolvingcredit.TestcontainersConfiguration;
import com.eriksonwilliam.revolvingcredit.creditline.application.ApproveCreditLimit;
import com.eriksonwilliam.revolvingcredit.creditline.application.ApproveCreditLimitCommand;
import com.eriksonwilliam.revolvingcredit.customer.application.CreateCustomer;
import com.eriksonwilliam.revolvingcredit.customer.application.CreateCustomerCommand;
import com.eriksonwilliam.revolvingcredit.purchase.application.AuthorizePurchase;
import com.eriksonwilliam.revolvingcredit.purchase.application.AuthorizePurchaseCommand;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Base dos testes de integração do purchase: aplicação inteira contra
 * PostgreSQL real. A conta é preparada pela jornada de verdade (cadastro →
 * linha pendente → aprovação → conta aberta por evento), sem inserir dados à mão.
 *
 * <p>Pública porque os testes do {@code billing} partem da mesma jornada.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
public abstract class PurchaseIntegrationTest {

    protected static final Duration ESPERA = Duration.ofSeconds(10);

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        TestJwtSupport.register(registry);
    }

    @Autowired
    protected JdbcClient jdbc;

    @Autowired
    protected AuthorizePurchase authorizePurchase;

    @Autowired
    private CreateCustomer createCustomer;

    @Autowired
    private ApproveCreditLimit approveCreditLimit;

    @BeforeEach
    void isolarDados() {
        await().atMost(ESPERA).until(() -> count(
                "select count(*) from event_publication where completion_date is null and status <> 'FAILED'") == 0);
        jdbc.sql("delete from event_publication").update();
        jdbc.sql("delete from notification").update();
        jdbc.sql("delete from payment_rejected_event").update();
        jdbc.sql("delete from invoice_payment").update();
        jdbc.sql("delete from payable_invoice").update();
        jdbc.sql("delete from invoice_line").update();
        jdbc.sql("delete from invoice").update();
        jdbc.sql("delete from purchase").update();
        jdbc.sql("delete from account_limit_reservation").update();
        jdbc.sql("delete from account_payment").update();
        jdbc.sql("delete from account").update();
        jdbc.sql("delete from credit_line").update();
        jdbc.sql("delete from customer").update();
    }

    /** Cliente cadastrado, com limite aprovado em BRL e conta aberta. */
    protected UUID clienteComLimite(String limite) {
        var sufixo = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        var cliente = createCustomer.execute(new CreateCustomerCommand(
                "Cliente Teste", "c" + sufixo.toLowerCase() + "@example.com", "BR", sufixo, "dono-teste"));
        await().atMost(ESPERA).until(() -> count(
                "select count(*) from credit_line where customer_id = '" + cliente + "'") == 1);
        approveCreditLimit.execute(new ApproveCreditLimitCommand(cliente, new BigDecimal(limite), "BRL"));
        await().atMost(ESPERA).until(() -> count(
                "select count(*) from account where customer_id = '" + cliente + "'") == 1);
        return cliente;
    }

    protected UUID comprar(UUID cliente, String valor) {
        return authorizePurchase.execute(new AuthorizePurchaseCommand(cliente, new BigDecimal(valor), "BRL"));
    }

    protected Map<String, Object> conta(UUID cliente) {
        return jdbc.sql("""
                select total_limit, outstanding_balance, reserved_amount,
                       total_limit - outstanding_balance - reserved_amount as available, updated_at
                from account where customer_id = :cliente
                """)
                .param("cliente", cliente)
                .query().singleRow();
    }

    protected long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }
}
