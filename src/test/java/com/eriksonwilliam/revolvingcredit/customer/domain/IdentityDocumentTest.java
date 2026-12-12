package com.eriksonwilliam.revolvingcredit.customer.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class IdentityDocumentTest {

    @Test
    void normalizaPaisENumero() {
        var documento = new IdentityDocument(" br ", "123.456.789-0a");
        assertThat(documento.country()).isEqualTo("BR");
        assertThat(documento.number()).isEqualTo("1234567890A");
    }

    @Test
    void removeEspacosBarrasEHifens() {
        assertThat(new IdentityDocument("PT", "12 34/56-78").number()).isEqualTo("12345678");
    }

    @Test
    void mesmoDocumentoEmFormatosDiferentesEhIgual() {
        assertThat(new IdentityDocument("br", "123.456.78"))
                .isEqualTo(new IdentityDocument("BR", "12345678"));
    }

    @Test
    void mesmoNumeroEmPaisesDiferentesEhOutroDocumento() {
        assertThat(new IdentityDocument("BR", "12345678"))
                .isNotEqualTo(new IdentityDocument("PT", "12345678"));
    }

    @Test
    void aceitaLimitesDeTamanho() {
        assertThat(new IdentityDocument("US", "12345").number()).hasSize(5);
        assertThat(new IdentityDocument("US", "A".repeat(20)).number()).hasSize(20);
    }

    @Test
    void rejeitaPaisNulo() {
        assertThatThrownBy(() -> new IdentityDocument(null, "12345678"))
                .isInstanceOf(InvalidCustomerDataException.class)
                .extracting("field").isEqualTo("document.country");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "XX", "BRA", "B", "1A"})
    void rejeitaPaisForaDaIso3166(String pais) {
        assertThatThrownBy(() -> new IdentityDocument(pais, "12345678"))
                .isInstanceOf(InvalidCustomerDataException.class)
                .hasMessageContaining("ISO 3166-1");
    }

    @Test
    void rejeitaNumeroNulo() {
        assertThatThrownBy(() -> new IdentityDocument("BR", null))
                .isInstanceOf(InvalidCustomerDataException.class)
                .extracting("field").isEqualTo("document.number");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "1234", "1.2.3-4", "123456789012345678901", "1234#5678", "ÁBCDE"})
    void rejeitaNumeroForaDoFormato(String numero) {
        assertThatThrownBy(() -> new IdentityDocument("BR", numero))
                .isInstanceOf(InvalidCustomerDataException.class)
                .hasMessageContaining("5 a 20");
    }

    @Test
    void toStringMostraSoOsDoisUltimosCaracteres() {
        var documento = new IdentityDocument("BR", "12345678");
        assertThat(documento.masked()).isEqualTo("BR:******78");
        assertThat(documento.toString()).isEqualTo("BR:******78").doesNotContain("123456");
    }

    @Test
    void mensagemDeErroNaoRepeteOValorRecebido() {
        assertThatThrownBy(() -> new IdentityDocument("BR", "987654#"))
                .message().doesNotContain("987654");
    }
}
