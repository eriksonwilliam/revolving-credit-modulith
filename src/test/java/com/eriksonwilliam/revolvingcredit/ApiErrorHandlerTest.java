package com.eriksonwilliam.revolvingcredit;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ApiErrorHandlerTest {

    @Test
    void copiaParaOLogTemTipoEPilhaDeCadaCausaESemMensagem() {
        var causa = new IllegalArgumentException("Key (email)=(fulano@example.com) already exists");
        var original = new IllegalStateException("select * from customer where document = 'DOC123'", causa);

        var copia = ApiErrorHandler.withoutMessages(original);

        assertThat(copia).isInstanceOf(ApiErrorHandler.RedactedException.class)
                .hasMessage(IllegalStateException.class.getName());
        assertThat(copia.getStackTrace()).isEqualTo(original.getStackTrace());
        assertThat(copia.getCause()).isInstanceOf(ApiErrorHandler.RedactedException.class)
                .hasMessage(IllegalArgumentException.class.getName()).hasNoCause();
        assertThat(copia.getCause().getStackTrace()).isEqualTo(causa.getStackTrace());
    }

    @Test
    void cicloEntreCausasEncerraACadeia() {
        var primeira = new IllegalStateException("a");
        var segunda = new IllegalArgumentException("b", primeira);
        primeira.initCause(segunda);

        var copia = ApiErrorHandler.withoutMessages(primeira);

        assertThat(copia.getCause()).hasMessage(IllegalArgumentException.class.getName()).hasNoCause();
    }
}
