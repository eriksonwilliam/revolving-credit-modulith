package com.eriksonwilliam.revolvingcredit.customer.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class EmailAddressTest {

    @Test
    void normalizaParaMinusculasSemEspacos() {
        assertThat(new EmailAddress("  Ana.Souza@Example.COM ").value()).isEqualTo("ana.souza@example.com");
    }

    @Test
    void enderecosQueDiferemSoNaCaixaSaoIguais() {
        assertThat(new EmailAddress("ANA@EXAMPLE.COM")).isEqualTo(new EmailAddress("ana@example.com"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "a@b.co",
            "nome+tag@sub.dominio.com.br",
            "o'neil@example.org",
            "x_y-z@a-b.io"})
    void aceitaFormatosValidos(String email) {
        assertThat(new EmailAddress(email).value()).isEqualTo(email);
    }

    @Test
    void aceitaParteLocalDe64EEnderecoDe254() {
        var local64 = "a".repeat(64) + "@example.com";
        assertThat(new EmailAddress(local64).value()).isEqualTo(local64);

        var dominio = "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(57) + ".com";
        var total254 = "a".repeat(64) + "@" + dominio;
        assertThat(total254).hasSize(254);
        assertThat(new EmailAddress(total254).value()).isEqualTo(total254);
    }

    @Test
    void rejeitaNulo() {
        assertThatThrownBy(() -> new EmailAddress(null))
                .isInstanceOf(InvalidCustomerDataException.class)
                .extracting("field").isEqualTo("email");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "sem-arroba.com",
            "@example.com",
            "ana@",
            "ana@example",
            "ana@@example.com",
            ".ana@example.com",
            "ana.@example.com",
            "ana..souza@example.com",
            "ana souza@example.com",
            "ana@-example.com",
            "ana@example-.com",
            "\"ana\"@example.com",
            "ana@[127.0.0.1]"})
    void rejeitaFormatosInvalidos(String email) {
        assertThatThrownBy(() -> new EmailAddress(email))
                .isInstanceOf(InvalidCustomerDataException.class)
                .hasMessageContaining("formato inválido");
    }

    @Test
    void rejeitaParteLocalMaiorQue64() {
        assertThatThrownBy(() -> new EmailAddress("a".repeat(65) + "@example.com"))
                .isInstanceOf(InvalidCustomerDataException.class);
    }

    @Test
    void rejeitaEnderecoMaiorQue254() {
        var dominio = "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(58) + ".com";
        assertThatThrownBy(() -> new EmailAddress("a".repeat(64) + "@" + dominio))
                .isInstanceOf(InvalidCustomerDataException.class);
    }

    @Test
    void toStringMascaraOEndereco() {
        var email = new EmailAddress("ana.souza@example.com");
        assertThat(email.masked()).isEqualTo("a***@example.com");
        assertThat(email.toString()).isEqualTo("a***@example.com").doesNotContain("souza");
    }

    @Test
    void mensagemDeErroNaoRepeteOValorRecebido() {
        assertThatThrownBy(() -> new EmailAddress("segredo@@x"))
                .message().doesNotContain("segredo");
    }
}
