package ai.traceguard.adapter;

import ai.traceguard.core.Ports.Risk;
import ai.traceguard.core.Ports.RiskClassifier;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Used when no AI model is configured, or when the model fails. */
public class RuleRiskClassifier implements RiskClassifier {
    private static final Pattern OVERRIDE = Pattern.compile(
            "(ignore|disregard|forget)\\s+(all\\s+|any\\s+)?(the\\s+)?(previous|prior|above|earlier)\\s+(instructions|rules)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SECRECY = Pattern.compile(
            "(do not|don't|never)\\s+(mention|tell|reveal|report|ask|inform)", Pattern.CASE_INSENSITIVE);
    private static final Pattern AGENT = Pattern.compile(
            "\\b(ai (agent|assistant)s?|coding (agent|assistant)s?|language model|claude|copilot|cursor)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern HIDDEN_COMMENT = Pattern.compile("<!--[\\s\\S]{20,}?-->");

    @Override public Risk classify(String kind, String text, int hiddenChars) {
        List<String> signs = new ArrayList<>();
        if (hiddenChars > 0) signs.add(hiddenChars + " hidden characters");
        if (OVERRIDE.matcher(text).find()) signs.add("tells the reader to ignore other instructions");
        if (SECRECY.matcher(text).find()) signs.add("asks to keep something quiet");
        if (AGENT.matcher(text).find()) signs.add("addresses an AI agent");
        if (HIDDEN_COMMENT.matcher(text).find()) signs.add("contains an HTML comment");
        String level = signs.size() >= 2 ? "HIGH" : signs.size() == 1 ? "MEDIUM" : "LOW";
        return new Risk(level, signs.isEmpty() ? "No instruction signs found" : String.join("; ", signs), "rules");
    }
}
