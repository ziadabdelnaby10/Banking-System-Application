package org.bank.notification.service;

import org.bank.common.exception.BusinessRuleException;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TemplateRendererTest {

    private final TemplateRenderer renderer = new TemplateRenderer();

    @Test
    void replacesPlaceholdersWithTheirValues() {
        assertThat(renderer.render("Hi {{name}}, code {{ code }}", Map.of("name", "Ann", "code", "42")))
                .isEqualTo("Hi Ann, code 42");
    }

    @Test
    void valuesAreInsertedVerbatimAndNeverExpandedAgain() {
        String out = renderer.render("A {{x}} B", Map.of("x", "{{y}} $1 \\"));
        assertThat(out).isEqualTo("A {{y}} $1 \\ B");
    }

    @Test
    void aMissingParameterIsABusinessRuleViolation() {
        assertThatThrownBy(() -> renderer.render("Hello {{name}}", Map.of()))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("name");
    }

    @Test
    void singleLineRenderingRemovesLineBreaksSoHeadersCannotBeInjected() {
        assertThat(renderer.renderSingleLine("Re: {{s}}", Map.of("s", "a\r\nBcc: evil@x.com")))
                .isEqualTo("Re: a Bcc: evil@x.com");
    }

    @Test
    void nullTemplateStaysNull() {
        assertThat(renderer.render(null, Map.of())).isNull();
        assertThat(renderer.renderSingleLine(null, null)).isNull();
    }
}
