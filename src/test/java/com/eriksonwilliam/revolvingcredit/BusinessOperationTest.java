package com.eriksonwilliam.revolvingcredit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.micrometer.common.KeyValue;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class BusinessOperationTest {

    private static final UUID CLIENTE = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID COMPRA = UUID.fromString("00000000-0000-4000-8000-000000000002");

    enum Motivo { LIMITE_INSUFICIENTE }

    static class Recusada extends RuntimeException {
        Recusada() {
            super("recusada");
        }
    }

    static class RecusadaEspecifica extends Recusada {
    }

    static class ComMotivo extends RuntimeException {
        Motivo motivo() {
            return Motivo.LIMITE_INSUFICIENTE;
        }
    }

    static class EntradaRuim extends RuntimeException {
    }

    static class OutraEntradaRuim extends RuntimeException {
    }

    private final List<Observation.Context> paradas = new ArrayList<>();
    private final ObservationRegistry registry = ObservationRegistry.create();

    BusinessOperationTest() {
        registry.observationConfig().observationHandler(new ObservationHandler<>() {
            @Override
            public boolean supportsContext(Observation.Context context) {
                return true;
            }

            @Override
            public void onStop(Observation.Context context) {
                paradas.add(context);
            }
        });
    }

    private BusinessOperation operacao() {
        return BusinessOperation.named(registry, "credit.teste", "teste executar")
                .id("customer.id", CLIENTE)
                .refusal(Recusada.class, "fixo")
                .refusal(ComMotivo.class, ComMotivo::motivo)
                .invalidInput(EntradaRuim.class, OutraEntradaRuim.class);
    }

    private Observation.Context unica() {
        assertThat(paradas).hasSize(1);
        return paradas.getFirst();
    }

    private static String baixa(Observation.Context context, String chave) {
        return context.getLowCardinalityKeyValue(chave).getValue();
    }

    @Test
    void sucessoMarcaOutcomeEIdsSoComoAltaCardinalidade() {
        var dentro = new ArrayList<Observation>();

        var resultado = operacao().observe(() -> {
            dentro.add(registry.getCurrentObservation());
            return "ok";
        }, valor -> BusinessOperation.Success.of("authorized").withId("purchase.id", COMPRA));

        assertThat(resultado).isEqualTo("ok");
        var context = unica();
        assertThat(dentro.getFirst().getContext()).isSameAs(context);
        assertThat(context.getName()).isEqualTo("credit.teste");
        assertThat(context.getContextualName()).isEqualTo("teste executar");
        assertThat(context.getLowCardinalityKeyValues()).containsExactlyInAnyOrder(
                KeyValue.of("outcome", "authorized"), KeyValue.of("reason", "none"));
        assertThat(context.getHighCardinalityKeyValues()).containsExactlyInAnyOrder(
                KeyValue.of("customer.id", CLIENTE.toString()), KeyValue.of("purchase.id", COMPRA.toString()));
        assertThat(context.getError()).isNull();
    }

    @Test
    void recusaComMotivoFixoRepassaAExcecaoELogaEmInfoSemPilha(CapturedOutput saida) {
        var original = new RecusadaEspecifica();

        assertThatThrownBy(() -> operacao().observe(() -> {
            throw original;
        }, valor -> BusinessOperation.Success.of("nunca"))).isSameAs(original);

        var context = unica();
        assertThat(baixa(context, "outcome")).isEqualTo("refused");
        assertThat(baixa(context, "reason")).isEqualTo("fixo");
        assertThat(context.getError()).isNull();
        assertThat(saida.getAll()).contains(" INFO ")
                .contains("Operação 'teste executar' recusada: outcome=refused, reason=fixo")
                .doesNotContain("\tat ", "RecusadaEspecifica");
    }

    @Test
    void recusaComMotivoEnumViraNomeEmMinusculas() {
        assertThatThrownBy(() -> operacao().observe(() -> {
            throw new ComMotivo();
        }, valor -> BusinessOperation.Success.of("nunca"))).isInstanceOf(ComMotivo.class);

        assertThat(baixa(unica(), "reason")).isEqualTo("limite_insuficiente");
    }

    @Test
    void entradaInvalidaDeQualquerTipoDeclaradoEhInvalidInputSemMotivo() {
        assertThatThrownBy(() -> operacao().observe(() -> {
            throw new OutraEntradaRuim();
        }, valor -> BusinessOperation.Success.of("nunca"))).isInstanceOf(OutraEntradaRuim.class);

        var context = unica();
        assertThat(baixa(context, "outcome")).isEqualTo("invalid_input");
        assertThat(baixa(context, "reason")).isEqualTo("none");
        assertThat(context.getError()).isNull();
    }

    @Test
    void falhaInesperadaMarcaErroSemDetalheERepassaAOriginal() {
        var original = new IllegalStateException("select * from customer; fulano@example.com");

        assertThatThrownBy(() -> operacao().observe(() -> {
            throw original;
        }, valor -> BusinessOperation.Success.of("nunca"))).isSameAs(original);

        var context = unica();
        assertThat(baixa(context, "outcome")).isEqualTo("error");
        assertThat(baixa(context, "reason")).isEqualTo("none");
        assertThat(context.getError()).isInstanceOf(BusinessOperation.OperationFailure.class)
                .hasMessage("falha inesperada em teste executar").hasNoCause();
        assertThat(context.getError().getStackTrace()).isEmpty();
    }

    @Test
    void idNuloEhRecusado() {
        var operacao = BusinessOperation.named(registry, "credit.teste", "teste executar");

        assertThatNullPointerException().isThrownBy(() -> operacao.id("customer.id", null))
                .withMessage("customer.id");
        assertThatNullPointerException()
                .isThrownBy(() -> BusinessOperation.Success.of("ok").withId("purchase.id", null))
                .withMessage("purchase.id");
        assertThatNullPointerException().isThrownBy(() -> BusinessOperation.Success.of(null));
    }

    @Test
    void idsDoSucessoSaoCopiaImutavel() {
        var ids = new java.util.HashMap<String, UUID>();
        ids.put("purchase.id", COMPRA);
        var sucesso = new BusinessOperation.Success("authorized", ids);
        ids.clear();

        assertThat(sucesso.ids()).isEqualTo(Map.of("purchase.id", COMPRA));
        assertThatThrownBy(() -> sucesso.ids().clear()).isInstanceOf(UnsupportedOperationException.class);
    }
}
