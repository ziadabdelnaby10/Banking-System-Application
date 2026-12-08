package org.bank.notification.service;

import org.bank.common.exception.BusinessRuleException;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Substitutes {@code {{name}}} placeholders. Deliberately not a template engine: values are inserted verbatim in a
 * single pass (a value that itself contains {@code {{x}}} is not expanded again), so callers cannot inject template
 * logic (OWASP A05). Messages are plain text, so no HTML escaping is applied.
 */
@Component
public class TemplateRenderer {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_.-]{1,60})\\s*}}");

    public String render(String template, Map<String, String> params) {
        if (template == null) {
            return null;
        }
        Map<String, String> values = params == null ? Map.of() : params;
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String value = values.get(matcher.group(1));
            if (value == null) {
                throw new BusinessRuleException("Missing template parameter: " + matcher.group(1));
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /** Renders a header-like text (a subject): line breaks are collapsed so a value cannot add mail headers. */
    public String renderSingleLine(String template, Map<String, String> params) {
        String rendered = render(template, params);
        return rendered == null ? null : rendered.replaceAll("\\s+", " ").trim();
    }
}
