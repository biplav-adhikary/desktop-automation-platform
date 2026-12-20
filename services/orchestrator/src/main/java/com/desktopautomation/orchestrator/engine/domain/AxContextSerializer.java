package com.desktopautomation.orchestrator.engine.domain;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Serializes a bounded macOS Accessibility element tree into role-tagged structured text so the LLM
 * can distinguish high-signal page headings, tables, and static copy from secondary buttons or menu
 * chrome without inflating token budgets.
 */
@Component
public class AxContextSerializer {

    public static final int DEFAULT_MAX_CHARS = 12_000;
    public static final int SPARSE_TEXT_THRESHOLD_CHARS = 120;

    private static final Set<String> SKIPPED_CHROME_ROLES =
            Set.of("AXMenuBar", "AXMenu", "AXMenuBarItem", "AXScrollBar");

    private static final Set<String> SKIPPED_CHROME_SUBROLES =
            Set.of("AXCloseButton", "AXMinimizeButton", "AXZoomButton", "AXFullScreenButton");

    public SerializedAxContext serialize(Map<String, Object> rootNode, int maxChars) {
        int limit = maxChars <= 0 ? DEFAULT_MAX_CHARS : maxChars;
        if (rootNode == null || rootNode.isEmpty()) {
            return new SerializedAxContext("", 0, 0, true);
        }

        StringBuilder out = new StringBuilder();
        SerializationState state = new SerializationState(limit);
        appendNode(rootNode, 0, out, state);

        String text = out.toString().trim();
        boolean sparse = text.length() < SPARSE_TEXT_THRESHOLD_CHARS;
        return new SerializedAxContext(text, text.length(), state.semanticLines, sparse);
    }

    @SuppressWarnings("unchecked")
    private void appendNode(
            Map<String, Object> node,
            int indentLevel,
            StringBuilder out,
            SerializationState state) {
        if (out.length() >= state.maxChars) {
            return;
        }
        String role = stringVal(node.get("role"));
        String subrole = stringVal(node.get("subrole"));

        if (SKIPPED_CHROME_ROLES.contains(role) || SKIPPED_CHROME_SUBROLES.contains(subrole)) {
            return;
        }

        // Security defense-in-depth: never serialize password-field values even if present.
        if ("AXSecureTextField".equalsIgnoreCase(role)
                || "UIA_PasswordField".equalsIgnoreCase(role)
                || "PasswordField".equalsIgnoreCase(role)) {
            return;
        }

        String title = cleanText(stringVal(node.get("title")));
        String label = cleanText(stringVal(node.get("label")));
        String value = cleanText(stringVal(node.get("value")));

        String line = formatSemanticLine(role, title, label, value);
        int nextIndent = indentLevel;
        if (!line.isEmpty() && !line.equals(state.lastLine)) {
            String indent = "  ".repeat(Math.min(indentLevel, 6));
            String candidate = indent + line + "\n";
            if (out.length() + candidate.length() <= state.maxChars) {
                out.append(candidate);
                state.lastLine = line;
                state.semanticLines += 1;
                if ("AXHeading".equals(role)
                        || "AXTable".equals(role)
                        || "AXRow".equals(role)
                        || "AXWebArea".equals(role)) {
                    nextIndent = Math.min(indentLevel + 1, 6);
                }
            } else {
                int remaining = state.maxChars - out.length();
                if (remaining > 16) {
                    out.append(candidate, 0, Math.min(candidate.length(), remaining - 1))
                            .append('\n');
                }
                return;
            }
        }

        Object rawChildren = node.get("children");
        if (rawChildren instanceof List<?> children) {
            for (Object child : children) {
                if (out.length() >= state.maxChars) {
                    break;
                }
                if (child instanceof Map<?, ?> childMap) {
                    appendNode((Map<String, Object>) childMap, nextIndent, out, state);
                }
            }
        }
    }

    private static String formatSemanticLine(
            String role, String title, String label, String value) {
        String tag = mapRoleTag(role);
        StringBuilder parts = new StringBuilder();
        if (!title.isEmpty()) {
            parts.append(title);
        }
        if (!value.isEmpty() && !value.equals(title)) {
            if (!parts.isEmpty()) parts.append(" | ");
            parts.append(value);
        }
        if (!label.isEmpty() && !label.equals(title) && !label.equals(value)) {
            if (!parts.isEmpty()) parts.append(" — ");
            parts.append(label);
        }
        if (parts.isEmpty()) {
            return "";
        }
        return "[" + tag + "] " + parts;
    }

    private static String mapRoleTag(String role) {
        return switch (role) {
            case "AXWindow" -> "WINDOW";
            case "AXWebArea" -> "PAGE";
            case "AXHeading" -> "HEADING";
            case "AXStaticText" -> "TEXT";
            case "AXTextField", "AXTextArea" -> "FIELD";
            case "AXTable" -> "TABLE";
            case "AXRow" -> "ROW";
            case "AXCell" -> "CELL";
            case "AXColumn" -> "COLUMN";
            case "AXList" -> "LIST";
            case "AXLink" -> "LINK";
            case "AXButton", "AXPopUpButton", "AXRadioButton", "AXCheckBox" -> "BUTTON";
            case "AXImage" -> "IMAGE_ALT";
            case "AXToolbar" -> "TOOLBAR";
            case "AXTabGroup" -> "TABS";
            default -> {
                if (role.startsWith("AX") && role.length() > 2) {
                    yield role.substring(2).toUpperCase(java.util.Locale.ROOT);
                }
                yield role.isEmpty() ? "NODE" : role.toUpperCase(java.util.Locale.ROOT);
            }
        };
    }

    private static String cleanText(String raw) {
        if (raw.isEmpty()) {
            return "";
        }
        return raw.replaceAll("\\s+", " ").trim();
    }

    private static String stringVal(Object raw) {
        return raw instanceof String s ? s : "";
    }

    private static final class SerializationState {
        final int maxChars;
        String lastLine = "";
        int semanticLines = 0;

        SerializationState(int maxChars) {
            this.maxChars = maxChars;
        }
    }

    public record SerializedAxContext(
            String text, int charCount, int semanticLines, boolean sparseTextWarning) {}
}
