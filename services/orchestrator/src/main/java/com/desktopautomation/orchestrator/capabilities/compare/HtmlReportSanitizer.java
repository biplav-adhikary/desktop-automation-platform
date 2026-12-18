package com.desktopautomation.orchestrator.capabilities.compare;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Attribute;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.safety.Cleaner;
import org.jsoup.safety.Safelist;
import org.springframework.stereotype.Component;

/**
 * Strict allowlist HTML + CSS sanitizer powered by {@code jsoup}. Guarantees zero JavaScript, zero
 * event handlers, zero external network fetches, zero forms, and zero script-capable SVG/media
 * elements before rendering inside an opaque-origin {@code <iframe sandbox="">}.
 */
@Component
public class HtmlReportSanitizer {

    private static final String[] ALLOWED_TAGS = {
        "main",
        "article",
        "section",
        "header",
        "footer",
        "div",
        "span",
        "h1",
        "h2",
        "h3",
        "h4",
        "h5",
        "h6",
        "p",
        "ul",
        "ol",
        "li",
        "table",
        "thead",
        "tbody",
        "tfoot",
        "tr",
        "th",
        "td",
        "dl",
        "dt",
        "dd",
        "strong",
        "em",
        "b",
        "i",
        "small",
        "code",
        "pre",
        "blockquote",
        "hr",
        "br",
        "details",
        "summary",
        "figure",
        "figcaption",
        "mark"
    };

    private static final Set<String> ALLOWED_TAG_SET = Set.of(ALLOWED_TAGS);

    private static final Set<String> ALLOWED_ATTR_SET =
            Set.of(
                    "class",
                    "id",
                    "style",
                    "colspan",
                    "rowspan",
                    "scope",
                    "open",
                    "aria-label",
                    "role",
                    "title",
                    "data-source-id");

    private static final Pattern CSS_IMPORT_RULE = Pattern.compile("(?is)@import\\b[^;\\n]*;?");
    private static final Pattern CSS_CHARSET_RULE = Pattern.compile("(?is)@charset\\b[^;\\n]*;?");
    private static final Pattern CSS_NAMESPACE_RULE =
            Pattern.compile("(?is)@namespace\\b[^;\\n]*;?");
    private static final Pattern CSS_URL_CALL =
            Pattern.compile("(?is)url\\s*\\((?:[^()\"']|\"[^\"]*\"|'[^']*')*\\)");
    private static final Pattern CSS_EXPRESSION = Pattern.compile("(?is)expression\\s*\\([^)]*\\)");
    private static final Pattern CSS_LEGACY_BINDING =
            Pattern.compile("(?is)(?:-moz-binding|behavior)\\s*:[^;}\"]*;?");
    private static final Pattern CSS_JS_SCHEME =
            Pattern.compile("(?is)(?:javascript|vbscript|data)\\s*:");
    private static final Pattern STYLE_TAG_BREAKOUT =
            Pattern.compile("(?is)<\\s*/?\\s*style[^>]*>");

    private final Safelist safelist;
    private final Cleaner cleaner;

    public HtmlReportSanitizer() {
        Safelist list = new Safelist();
        list.addTags(ALLOWED_TAGS);
        list.addAttributes(
                ":all", "class", "id", "style", "aria-label", "role", "title", "data-source-id");
        list.addAttributes("th", "colspan", "rowspan", "scope");
        list.addAttributes("td", "colspan", "rowspan", "scope");
        list.addAttributes("details", "open");
        this.safelist = list;
        this.cleaner = new Cleaner(list);
    }

    public SanitizedHtmlResult sanitize(String rawHtml) {
        if (rawHtml == null || rawHtml.isBlank()) {
            return new SanitizedHtmlResult("", 0, true);
        }

        Document parsed = Jsoup.parse(rawHtml);
        int strippedCount = countDisallowedBeforeCleaning(parsed);

        List<String> sanitizedCssBlocks = new ArrayList<>();
        for (Element styleEl : parsed.select("style")) {
            CssScrubOutcome scrubbedCss = scrubCss(styleEl.data());
            strippedCount += scrubbedCss.strippedCount();
            if (!scrubbedCss.css().isBlank()) {
                sanitizedCssBlocks.add(scrubbedCss.css());
            }
            styleEl.remove();
        }

        Document bodyOnly = Document.createShell("");
        bodyOnly.body().appendChildren(parsed.body().children());
        Document cleanedDoc = cleaner.clean(bodyOnly);
        cleanedDoc.outputSettings().prettyPrint(false);

        for (Element el : cleanedDoc.body().getAllElements()) {
            if (el == cleanedDoc.body()) {
                continue;
            }
            if (el.hasAttr("style")) {
                CssScrubOutcome inlineCss = scrubCss(el.attr("style"));
                strippedCount += inlineCss.strippedCount();
                if (inlineCss.css().isBlank()) {
                    el.removeAttr("style");
                } else {
                    el.attr("style", inlineCss.css());
                }
            }
        }

        String cleanedBody = cleanedDoc.body().html().trim();
        String plainText = cleanedDoc.body().text().trim();
        boolean emptyOrBroken = cleanedBody.isBlank() || plainText.length() < 12;

        StringBuilder finalHtml = new StringBuilder();
        if (!sanitizedCssBlocks.isEmpty()) {
            finalHtml.append("<style>\n");
            for (String block : sanitizedCssBlocks) {
                finalHtml.append(block).append('\n');
            }
            finalHtml.append("</style>\n");
        }
        finalHtml.append(cleanedBody);

        return new SanitizedHtmlResult(finalHtml.toString().trim(), strippedCount, emptyOrBroken);
    }

    private int countDisallowedBeforeCleaning(Document parsed) {
        int count = 0;
        for (Element el : parsed.getAllElements()) {
            String tag = el.tagName().toLowerCase(Locale.ROOT);
            if ("html".equals(tag)
                    || "head".equals(tag)
                    || "body".equals(tag)
                    || "#root".equals(tag)
                    || "style".equals(tag)) {
                continue;
            }
            if (!ALLOWED_TAG_SET.contains(tag)) {
                count++;
                continue;
            }
            for (Attribute attr : el.attributes()) {
                String key = attr.getKey().toLowerCase(Locale.ROOT);
                if (!isAttributeAllowedForTag(tag, key)) {
                    count++;
                }
            }
        }
        return count;
    }

    private static boolean isAttributeAllowedForTag(String tag, String attrKey) {
        if (ALLOWED_ATTR_SET.contains(attrKey)) {
            if ("colspan".equals(attrKey) || "rowspan".equals(attrKey) || "scope".equals(attrKey)) {
                return "th".equals(tag) || "td".equals(tag);
            }
            if ("open".equals(attrKey)) {
                return "details".equals(tag);
            }
            return true;
        }
        return false;
    }

    private static CssScrubOutcome scrubCss(String rawCss) {
        if (rawCss == null || rawCss.isBlank()) {
            return new CssScrubOutcome("", 0);
        }
        Counter counter = new Counter();
        String out = rawCss;
        out = stripMatches(STYLE_TAG_BREAKOUT, out, "/*blocked*/", counter);
        out = stripMatches(CSS_IMPORT_RULE, out, "/*blocked-import*/", counter);
        out = stripMatches(CSS_CHARSET_RULE, out, "", counter);
        out = stripMatches(CSS_NAMESPACE_RULE, out, "", counter);
        out = stripMatches(CSS_URL_CALL, out, "none", counter);
        out = stripMatches(CSS_EXPRESSION, out, "none", counter);
        out = stripMatches(CSS_LEGACY_BINDING, out, "", counter);
        out = stripMatches(CSS_JS_SCHEME, out, "blocked:", counter);
        return new CssScrubOutcome(out.trim(), counter.count);
    }

    private static String stripMatches(
            Pattern pattern, String input, String replacement, Counter counter) {
        Matcher matcher = pattern.matcher(input);
        StringBuffer sb = new StringBuffer();
        boolean matched = false;
        while (matcher.find()) {
            matched = true;
            counter.count++;
            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        if (!matched) {
            return input;
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private static final class Counter {
        int count = 0;
    }

    private record CssScrubOutcome(String css, int strippedCount) {}

    public record SanitizedHtmlResult(
            String sanitizedHtml, int strippedCount, boolean emptyOrBroken) {}
}
