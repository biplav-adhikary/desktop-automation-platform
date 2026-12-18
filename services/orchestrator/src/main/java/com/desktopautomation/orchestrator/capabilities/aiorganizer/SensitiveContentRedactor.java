package com.desktopautomation.orchestrator.capabilities.aiorganizer;

import com.desktopautomation.orchestrator.capabilities.aiorganizer.model.RedactionResult;
import com.desktopautomation.orchestrator.capabilities.organizer.OrganizationPathSafety;
import com.desktopautomation.orchestrator.platform.security.InlineTextScrubber;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Deterministic local Privacy Shield that runs before any file metadata or text excerpt is sent to
 * an LLM provider.
 *
 * <ul>
 *   <li>Detects source code files and sensitive key/credential/ID files — withholding 100% of raw
 *       content and substituting a safe semantic surrogate filename keyed to {@code F1..Fn}.
 *   <li>Scrubs inline keys, tokens, credentials, SSNs, card numbers, emails, and phone numbers
 *       inside ordinary document snippets.
 * </ul>
 */
@Component
public class SensitiveContentRedactor implements InlineTextScrubber {

    private static final Set<String> SECRET_EXTENSIONS =
            Set.of(
                    ".env", ".pem", ".key", ".p12", ".pfx", ".crt", ".cer", ".der", ".jks", ".kdbx",
                    ".ovpn", ".ppk", ".asc", ".gpg");

    private static final Set<String> CODE_EXTENSIONS =
            Set.of(
                    ".java",
                    ".kt",
                    ".kts",
                    ".ts",
                    ".tsx",
                    ".js",
                    ".jsx",
                    ".mjs",
                    ".cjs",
                    ".py",
                    ".rs",
                    ".go",
                    ".c",
                    ".cc",
                    ".cpp",
                    ".h",
                    ".hpp",
                    ".cs",
                    ".rb",
                    ".php",
                    ".swift",
                    ".scala",
                    ".sh",
                    ".bash",
                    ".zsh",
                    ".ps1",
                    ".sql",
                    ".tf",
                    ".hcl",
                    ".yaml",
                    ".yml",
                    ".toml",
                    ".properties",
                    ".ini",
                    ".cfg",
                    ".conf",
                    ".xml",
                    ".gradle",
                    ".dockerfile",
                    ".makefile");

    private static final Pattern SENSITIVE_NAME_PATTERN =
            Pattern.compile(
                    "(^|[^a-z0-9])(secret|secrets|credential|credentials|password|passwords|passwd|"
                            + "apikey|api_key|api-key|access_key|private_key|id_rsa|id_ed25519|"
                            + "token|tokens|passport|ssn|aadhaar|aadhar|pan_card|pancard|"
                            + "driver_license|drivers_license|tax_id|ein|iban|routing_number|"
                            + "recovery_codes|backup_codes|seed_phrase|mnemonic|kubeconfig|"
                            + "keystore|wallet)([^a-z0-9]|$)",
                    Pattern.CASE_INSENSITIVE);

    private static final Pattern PRIVATE_KEY_BLOCK =
            Pattern.compile("-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----");
    private static final Pattern CLOUD_API_KEY =
            Pattern.compile(
                    "\\b(AKIA[0-9A-Z]{16}|ASIA[0-9A-Z]{16}|sk-[A-Za-z0-9_-]{20,}|"
                            + "AIza[0-9A-Za-z_-]{30,}|gh[pousr]_[A-Za-z0-9]{20,}|"
                            + "xox[baprs]-[A-Za-z0-9-]{10,}|glpat-[A-Za-z0-9_-]{20,})\\b");
    private static final Pattern JWT_TOKEN =
            Pattern.compile(
                    "\\beyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\b");
    private static final Pattern SECRET_ASSIGNMENT =
            Pattern.compile(
                    "(?i)\\b(api[_-]?key|secret[_-]?key|client[_-]?secret|access[_-]?token|"
                            + "refresh[_-]?token|auth[_-]?token|private[_-]?key|password|passwd|pwd)"
                            + "\\s*[:=]\\s*['\"]?[^\\s'\",;]{6,}['\"]?");
    private static final Pattern BEARER_HEADER =
            Pattern.compile("(?i)\\bBearer\\s+[A-Za-z0-9._-]{16,}");
    private static final Pattern SSN_PATTERN = Pattern.compile("\\b\\d{3}-\\d{2}-\\d{4}\\b");
    private static final Pattern CARD_PATTERN = Pattern.compile("\\b(?:\\d{4}[- ]?){3}\\d{4}\\b");
    private static final Pattern ID_NUMBER_ASSIGNMENT =
            Pattern.compile(
                    "(?i)\\b(passport|ssn|social\\s+security|aadhaar|pan|account\\s*(?:no|num|number|#)|"
                            + "policy\\s*(?:no|num|number|#)|license\\s*(?:no|num|number|#)|"
                            + "routing\\s*(?:no|num|number|#)|tax\\s*id)"
                            + "\\s*[:=#-]?\\s*[A-Z0-9-]{5,24}\\b");
    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("\\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\\b");
    private static final Pattern PHONE_PATTERN =
            Pattern.compile(
                    "(?:\\+?\\d{1,3}[\\s.-]?)?(?:\\(\\d{3}\\)|\\d{3})[\\s.-]\\d{3}[\\s.-]\\d{4}");

    private static final Pattern CODE_CONTENT_HEURISTIC =
            Pattern.compile(
                    "(?m)^\\s*(package\\s+[a-z0-9_.]+;|import\\s+[A-Za-z0-9_.*{}\\s,'\"/]+;|"
                            + "export\\s+(default\\s+)?(function|class|const|interface|type)\\s+|"
                            + "public\\s+(class|interface|record|enum)\\s+|"
                            + "def\\s+[a-zA-Z_][a-zA-Z0-9_]*\\s*\\(|"
                            + "fn\\s+[a-zA-Z_][a-zA-Z0-9_]*\\s*\\(|"
                            + "#!/bin/(ba|z)?sh|CREATE\\s+TABLE\\s+|SELECT\\s+.+\\s+FROM\\s+)");

    /**
     * Quick pre-extraction check: returns {@code true} if a file should skip local text extraction
     * altogether because its filename/extension identifies it as code or a credential/key file.
     */
    public boolean shouldSkipTextExtraction(String fileName) {
        String lower = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        String ext = OrganizationPathSafety.extractExtension(lower);
        if (SECRET_EXTENSIONS.contains(ext) || CODE_EXTENSIONS.contains(ext)) {
            return true;
        }
        if (lower.equals(".env") || lower.startsWith(".env.") || lower.equals("dockerfile")) {
            return true;
        }
        return SENSITIVE_NAME_PATTERN.matcher(lower).find();
    }

    /**
     * Evaluates a file and produces either a full semantic surrogate (for code or sensitive
     * key/credential/ID files) or a safely inline-scrubbed excerpt (for ordinary documents).
     */
    public RedactionResult redact(
            int fileOrdinal, String fileName, String mimeType, String rawExcerpt) {
        String safeName = fileName == null ? "file_" + fileOrdinal : fileName;
        String lowerName = safeName.toLowerCase(Locale.ROOT);
        String ext = OrganizationPathSafety.extractExtension(lowerName);
        String text = rawExcerpt == null ? "" : rawExcerpt;

        // 1. Sensitive credentials / keys / government IDs (highest confidentiality priority)
        if (SECRET_EXTENSIONS.contains(ext)
                || lowerName.equals(".env")
                || lowerName.startsWith(".env.")
                || containsHighSensitivitySecret(text)) {
            String surrogate =
                    "sensitive_credential_file_" + fileOrdinal + (ext.isEmpty() ? ".txt" : ext);
            return new RedactionResult(
                    true,
                    "SENSITIVE_SECRET",
                    "Detected credentials, API key, or private key — content withheld locally.",
                    surrogate,
                    "[Confidential key/credential file — raw filename and content withheld locally; suggest a Private/Credentials or Security folder]");
        }

        if (SENSITIVE_NAME_PATTERN.matcher(lowerName).find()) {
            boolean isIdentity =
                    lowerName.contains("passport")
                            || lowerName.contains("ssn")
                            || lowerName.contains("aadhaar")
                            || lowerName.contains("aadhar")
                            || lowerName.contains("pan")
                            || lowerName.contains("license")
                            || lowerName.contains("tax_id");
            String prefix = isIdentity ? "confidential_id_document_" : "sensitive_record_";
            String surrogate = prefix + fileOrdinal + ext;
            String hint =
                    isIdentity
                            ? "[Confidential identity/government ID document — raw details withheld locally; suggest a Personal/Identity or Official Docs folder]"
                            : "[Sensitive personal/credential record — raw details withheld locally; suggest a Private folder]";
            return new RedactionResult(
                    true,
                    "SENSITIVE_ID",
                    "Detected sensitive ID or credential filename — anonymized before AI.",
                    surrogate,
                    hint);
        }

        // 2. Source code & configuration files
        if (CODE_EXTENSIONS.contains(ext)
                || lowerName.equals("dockerfile")
                || lowerName.equals("makefile")
                || (!text.isBlank() && CODE_CONTENT_HEURISTIC.matcher(text).find())) {
            String langLabel = ext.isEmpty() ? "script" : ext.substring(1);
            String surrogate = "source_code_" + langLabel + "_" + fileOrdinal + ext;
            return new RedactionResult(
                    true,
                    "SOURCE_CODE",
                    "Detected source code or config file — code content withheld locally.",
                    surrogate,
                    "[Source code ("
                            + langLabel
                            + ") — raw code and filename withheld locally; suggest a Code/Development folder]");
        }

        // 3. Ordinary document: scrub any inline sensitive tokens (keys, IDs, emails, phones)
        String scrubbed = scrubInlineText(text);
        boolean hadInlineRedaction = !scrubbed.equals(text);
        String scrubbedName = scrubInlineTokensInFilename(safeName, fileOrdinal, ext);
        boolean nameChanged = !scrubbedName.equals(safeName);

        return new RedactionResult(
                nameChanged,
                hadInlineRedaction || nameChanged ? "INLINE_SCRUBBED" : "NONE",
                nameChanged
                        ? "Redacted sensitive token embedded in filename before AI."
                        : (hadInlineRedaction
                                ? "Scrubbed inline IDs/emails/tokens from excerpt before AI."
                                : ""),
                scrubbedName,
                scrubbed);
    }

    /** Scrubs inline credentials, keys, IDs, emails, and phone numbers from arbitrary text. */
    public String scrubInlineText(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String out = raw;
        out = PRIVATE_KEY_BLOCK.matcher(out).replaceAll("[PRIVATE_KEY_REDACTED]");
        out = CLOUD_API_KEY.matcher(out).replaceAll("[API_KEY_REDACTED]");
        out = JWT_TOKEN.matcher(out).replaceAll("[TOKEN_REDACTED]");
        out = BEARER_HEADER.matcher(out).replaceAll("Bearer [TOKEN_REDACTED]");
        out = SECRET_ASSIGNMENT.matcher(out).replaceAll("$1=[SECRET_REDACTED]");
        out = SSN_PATTERN.matcher(out).replaceAll("[SSN_REDACTED]");
        out = CARD_PATTERN.matcher(out).replaceAll("[CARD_REDACTED]");
        out = ID_NUMBER_ASSIGNMENT.matcher(out).replaceAll("$1: [ID_REDACTED]");
        out = EMAIL_PATTERN.matcher(out).replaceAll("[EMAIL_REDACTED]");
        out = PHONE_PATTERN.matcher(out).replaceAll("[PHONE_REDACTED]");
        return out;
    }

    private boolean containsHighSensitivitySecret(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        return PRIVATE_KEY_BLOCK.matcher(text).find()
                || CLOUD_API_KEY.matcher(text).find()
                || JWT_TOKEN.matcher(text).find()
                || BEARER_HEADER.matcher(text).find()
                || SECRET_ASSIGNMENT.matcher(text).find();
    }

    private String scrubInlineTokensInFilename(String fileName, int fileOrdinal, String ext) {
        if (CLOUD_API_KEY.matcher(fileName).find()
                || JWT_TOKEN.matcher(fileName).find()
                || SSN_PATTERN.matcher(fileName).find()
                || CARD_PATTERN.matcher(fileName).find()) {
            return "redacted_document_" + fileOrdinal + ext;
        }
        return fileName;
    }
}
