package com.eriksonwilliam.revolvingcredit;

import io.micrometer.common.KeyValue;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Uma operação de negócio observada num adaptador de entrada: um span e um timer
 * por chamada.
 *
 * <p>Regras de privacidade e cardinalidade, garantidas pela forma da API:
 * <ul>
 *   <li>a métrica só recebe {@code outcome} e {@code reason}, sempre de um
 *       conjunto fechado de valores;</li>
 *   <li>o span recebe também ids, e só ids: {@link #id} aceita apenas {@link UUID};</li>
 *   <li>nenhum valor monetário, texto livre ou mensagem de exceção entra no span.
 *       Uma falha inesperada é registrada como {@link OperationFailure}, sem
 *       mensagem, causa nem pilha.</li>
 * </ul>
 *
 * <p>Recusa esperada (de negócio ou de entrada) não é erro de sistema: vai para
 * o log em INFO, sem pilha, e o span não é marcado como erro. Falha inesperada
 * marca o span como erro; quem a registra no log, em ERROR, é o tratamento
 * global de erros HTTP.
 *
 * <p>Fica no pacote raiz porque é usada pelos adaptadores de vários módulos e não
 * conhece nenhum deles.
 */
public final class BusinessOperation {

    public static final String OUTCOME = "outcome";
    public static final String REASON = "reason";
    public static final String NONE = "none";
    public static final String REFUSED = "refused";
    public static final String INVALID_INPUT = "invalid_input";
    public static final String ERROR = "error";

    private static final Logger LOG = LoggerFactory.getLogger(BusinessOperation.class);

    /** Falha inesperada levada ao span sem nenhum detalhe do erro original. */
    static final class OperationFailure extends RuntimeException {

        OperationFailure(String operation) {
            super("falha inesperada em " + operation, null, false, false);
        }
    }

    /**
     * Resultado de sucesso.
     *
     * @param outcome valor de um conjunto fechado, como {@code authorized} ou {@code applied}
     * @param ids ids gerados pela operação, só para o span
     */
    public record Success(String outcome, Map<String, UUID> ids) {

        public Success {
            Objects.requireNonNull(outcome, "outcome");
            ids = Map.copyOf(ids);
        }

        public static Success of(String outcome) {
            return new Success(outcome, Map.of());
        }

        public Success withId(String key, UUID id) {
            var all = new LinkedHashMap<>(ids);
            all.put(key, Objects.requireNonNull(id, key));
            return new Success(outcome, all);
        }
    }

    private record Refusal(Class<? extends RuntimeException> type, String outcome,
            Function<RuntimeException, String> reason) {
    }

    private final Observation observation;
    private final String operation;
    private final Map<Class<? extends RuntimeException>, Refusal> refusals = new LinkedHashMap<>();

    private BusinessOperation(Observation observation, String operation) {
        this.observation = observation;
        this.operation = operation;
    }

    /**
     * @param name nome da métrica, como {@code credit.purchases}
     * @param contextualName nome do span, como {@code purchase authorize}
     */
    public static BusinessOperation named(ObservationRegistry registry, String name, String contextualName) {
        return new BusinessOperation(Observation.createNotStarted(name, registry).contextualName(contextualName),
                contextualName);
    }

    /** Id conhecido antes da operação; vai só para o span (alta cardinalidade). */
    public BusinessOperation id(String key, UUID id) {
        observation.highCardinalityKeyValue(key, Objects.requireNonNull(id, key).toString());
        return this;
    }

    /** Recusa de negócio com motivo fixo. */
    public BusinessOperation refusal(Class<? extends RuntimeException> type, String reason) {
        refusals.put(type, new Refusal(type, REFUSED, exception -> reason));
        return this;
    }

    /** Recusa de negócio cujo motivo é um enum da própria exceção. */
    public <E extends RuntimeException> BusinessOperation refusal(Class<E> type,
            Function<? super E, ? extends Enum<?>> reason) {
        refusals.put(type, new Refusal(type, REFUSED,
                exception -> reason.apply(type.cast(exception)).name().toLowerCase(Locale.ROOT)));
        return this;
    }

    /** Entrada inválida: recusada antes de qualquer regra de negócio. */
    @SafeVarargs
    public final BusinessOperation invalidInput(Class<? extends RuntimeException>... types) {
        for (var type : types) {
            refusals.put(type, new Refusal(type, INVALID_INPUT, exception -> NONE));
        }
        return this;
    }

    /** Executa a ação dentro da observação e repassa o resultado ou a exceção original. */
    public <T> T observe(Supplier<T> action, Function<? super T, Success> success) {
        observation.start();
        try (var scope = observation.openScope()) {
            var result = action.get();
            var outcome = success.apply(result);
            tag(outcome.outcome(), NONE);
            outcome.ids().forEach((key, id) -> observation.highCardinalityKeyValue(key, id.toString()));
            return result;
        } catch (RuntimeException exception) {
            var refusal = refusals.values().stream()
                    .filter(candidate -> candidate.type().isInstance(exception))
                    .findFirst();
            if (refusal.isPresent()) {
                var reason = refusal.get().reason().apply(exception);
                tag(refusal.get().outcome(), reason);
                LOG.info("Operação '{}' recusada: outcome={}, reason={}", operation, refusal.get().outcome(), reason);
            } else {
                tag(ERROR, NONE);
                observation.error(new OperationFailure(operation));
            }
            throw exception;
        } finally {
            observation.stop();
        }
    }

    private void tag(String outcome, String reason) {
        observation.lowCardinalityKeyValue(KeyValue.of(OUTCOME, outcome));
        observation.lowCardinalityKeyValue(KeyValue.of(REASON, reason));
    }
}
