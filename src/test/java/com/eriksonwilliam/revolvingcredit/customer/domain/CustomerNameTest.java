package com.eriksonwilliam.revolvingcredit.customer.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CustomerNameTest {

    @Test
    void normalizaEspacosNasPontasEInternos() {
        assertThat(new CustomerName("  Ana \t  Maria\n Souza ").value()).isEqualTo("Ana Maria Souza");
    }

    @Test
    void normalizacaoEhIdempotente() {
        var uma = new CustomerName("  Ana   Souza ");
        assertThat(new CustomerName(uma.value())).isEqualTo(uma);
    }

    @Test
    void aceitaLimitesDeTamanhoContandoCodePoints() {
        assertThat(new CustomerName("Jo").value()).hasSize(2);
        assertThat(new CustomerName("a".repeat(150)).value()).hasSize(150);
        // 150 letras fora do BMP ocupam 300 chars em UTF-16, mas são 150 caracteres.
        var foraDoBmp = "\uD835\uDC00".repeat(150);
        assertThat(new CustomerName(foraDoBmp).value()).isEqualTo(foraDoBmp);
    }

    @Test
    void rejeitaNulo() {
        assertThatThrownBy(() -> new CustomerName(null))
                .isInstanceOf(InvalidCustomerDataException.class)
                .extracting("field").isEqualTo("name");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "A", " B "})
    void rejeitaCurtoDemais(String nome) {
        assertThatThrownBy(() -> new CustomerName(nome)).isInstanceOf(InvalidCustomerDataException.class);
    }

    @Test
    void rejeitaLongoDemais() {
        assertThatThrownBy(() -> new CustomerName("a".repeat(151)))
                .isInstanceOf(InvalidCustomerDataException.class)
                .hasMessageContaining("entre 2 e 150");
    }

    @ParameterizedTest
    @ValueSource(strings = {"12345", "--", "@@ !!"})
    void rejeitaSemNenhumaLetra(String nome) {
        assertThatThrownBy(() -> new CustomerName(nome))
                .isInstanceOf(InvalidCustomerDataException.class)
                .hasMessageContaining("ao menos uma letra");
    }

    @Test
    void rejeitaCaracterDeControle() {
        assertThatThrownBy(() -> new CustomerName("Ana\u0000Souza"))
                .isInstanceOf(InvalidCustomerDataException.class)
                .hasMessageContaining("controle");
    }

    @Test
    void mensagemDeErroNaoRepeteOValorRecebido() {
        assertThatThrownBy(() -> new CustomerName("9".repeat(151)))
                .message().doesNotContain("999");
    }
}
