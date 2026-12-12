package com.desktopautomation.orchestrator.execution.domain;

import com.desktopautomation.orchestrator.workflow.model.ConditionExpression;
import com.desktopautomation.orchestrator.workflow.model.VerifyAssertion;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Safely resolves declarative {@code {{inputs.*}}} / {@code {{steps.*}}} template bindings and
 * evaluates {@code CONDITION} and {@code VERIFY} expressions without arbitrary script execution.
 */
@Component
public class TemplateResolver {

    private static final Pattern EXACT_PLACEHOLDER =
            Pattern.compile("^\\{\\{\\s*([A-Za-z0-9_.-]+)\\s*}}$");
    private static final Pattern INLINE_PLACEHOLDER =
            Pattern.compile("\\{\\{\\s*([A-Za-z0-9_.-]+)\\s*}}");

    public Map<String, Object> resolveArguments(
            Map<String, Object> templateArgs, Map<String, Object> context) {
        if (templateArgs == null || templateArgs.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> resolved = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : templateArgs.entrySet()) {
            resolved.put(entry.getKey(), resolveValue(entry.getValue(), context));
        }
        return resolved;
    }

    public Object resolveValue(Object value, Map<String, Object> context) {
        if (value == null) {
            return null;
        }
        if (value instanceof String str) {
            Matcher exact = EXACT_PLACEHOLDER.matcher(str);
            if (exact.matches()) {
                return resolvePath(exact.group(1), context);
            }
            return resolveString(str, context);
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> resolved = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                resolved.put(
                        String.valueOf(entry.getKey()), resolveValue(entry.getValue(), context));
            }
            return resolved;
        }
        if (value instanceof List<?> list) {
            List<Object> resolved = new ArrayList<>(list.size());
            for (Object item : list) {
                resolved.add(resolveValue(item, context));
            }
            return resolved;
        }
        return value;
    }

    public String resolveString(String template, Map<String, Object> context) {
        if (template == null) {
            return "";
        }
        Matcher matcher = INLINE_PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            Object val = resolvePath(matcher.group(1), context);
            String replacement = val == null ? "" : String.valueOf(val);
            matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    public Object resolvePath(String rawPath, Map<String, Object> context) {
        if (rawPath == null || rawPath.isBlank() || context == null) {
            return null;
        }
        String path = rawPath.trim();
        Matcher exact = EXACT_PLACEHOLDER.matcher(path);
        if (exact.matches()) {
            path = exact.group(1);
        }

        String[] segments = path.split("\\.");
        Object current = context;
        for (String segment : segments) {
            if (current == null) {
                return null;
            }
            if (current instanceof Map<?, ?> map) {
                if (map.containsKey(segment)) {
                    current = map.get(segment);
                } else if ("size".equals(segment) || "length".equals(segment)) {
                    current = map.size();
                } else {
                    return null;
                }
            } else if (current instanceof List<?> list) {
                if ("size".equals(segment) || "length".equals(segment)) {
                    current = list.size();
                } else {
                    try {
                        int idx = Integer.parseInt(segment);
                        current = idx >= 0 && idx < list.size() ? list.get(idx) : null;
                    } catch (NumberFormatException ex) {
                        return null;
                    }
                }
            } else if (current instanceof String s
                    && ("size".equals(segment) || "length".equals(segment))) {
                current = s.length();
            } else {
                return null;
            }
        }
        return current;
    }

    public boolean evaluateCondition(ConditionExpression expr, Map<String, Object> context) {
        if (expr == null || expr.operator() == null) {
            throw new IllegalArgumentException("Condition expression and operator are required.");
        }
        Object left = resolveValue(expr.left(), context);
        Object right = resolveValue(expr.right(), context);

        return switch (expr.operator()) {
            case "EXISTS" -> left != null;
            case "EQUALS" -> valuesEqual(left, right);
            case "NOT_EQUALS" -> !valuesEqual(left, right);
            case "GT" -> compareNumbers(left, right) > 0;
            case "LT" -> compareNumbers(left, right) < 0;
            case "CONTAINS" -> containsValue(left, right);
            default ->
                    throw new IllegalArgumentException(
                            "Unsupported condition operator: " + expr.operator());
        };
    }

    public boolean evaluateVerify(VerifyAssertion assertion, Map<String, Object> context) {
        if (assertion == null || assertion.operator() == null) {
            throw new IllegalArgumentException("Verify assertion and operator are required.");
        }
        Object actual = resolvePath(assertion.path(), context);
        Object expected = resolveValue(assertion.expected(), context);

        return switch (assertion.operator()) {
            case "EXISTS" -> actual != null;
            case "EQUALS" -> valuesEqual(actual, expected);
            case "NON_EMPTY" -> isNonEmpty(actual);
            default ->
                    throw new IllegalArgumentException(
                            "Unsupported verify operator: " + assertion.operator());
        };
    }

    private static boolean valuesEqual(Object left, Object right) {
        if (left instanceof Number lNum && right instanceof Number rNum) {
            return toBigDecimal(lNum).compareTo(toBigDecimal(rNum)) == 0;
        }
        return Objects.equals(left, right);
    }

    private static int compareNumbers(Object left, Object right) {
        if (left == null || right == null) {
            return -1;
        }
        BigDecimal l = toBigDecimal(left);
        BigDecimal r = toBigDecimal(right);
        return l.compareTo(r);
    }

    private static BigDecimal toBigDecimal(Object val) {
        if (val instanceof BigDecimal bd) {
            return bd;
        }
        if (val instanceof Number n) {
            return new BigDecimal(n.toString());
        }
        return new BigDecimal(String.valueOf(val).trim());
    }

    private static boolean containsValue(Object container, Object needle) {
        if (container == null || needle == null) {
            return false;
        }
        if (container instanceof String str) {
            return str.contains(String.valueOf(needle));
        }
        if (container instanceof Collection<?> col) {
            return col.stream().anyMatch(item -> valuesEqual(item, needle));
        }
        if (container instanceof Map<?, ?> map) {
            return map.containsKey(needle) || map.containsKey(String.valueOf(needle));
        }
        return false;
    }

    private static boolean isNonEmpty(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof String s) {
            return !s.isBlank();
        }
        if (value instanceof Collection<?> col) {
            return !col.isEmpty();
        }
        if (value instanceof Map<?, ?> map) {
            return !map.isEmpty();
        }
        return true;
    }
}
