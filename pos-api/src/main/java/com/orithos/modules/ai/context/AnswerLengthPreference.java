package com.orithos.modules.ai.context;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Applies the request's explicit response-length preference to deterministic
 * answers, which are rendered from templates rather than by the model.
 *
 * <p>{@code standard} (or no preference) leaves the existing template text
 * untouched. {@code concise} removes pure provenance/basis notes and caps long
 * ranking lists to their top three entries. {@code detailed} appends the
 * recorded period, scope, source, cutoff and status so the answer can be
 * audited; evidence that is already absent is never invented.</p>
 */
public final class AnswerLengthPreference {

    private static final int CONCISE_RANKING_LIMIT = 3;
    private static final Pattern NUMBERED_LINE = Pattern.compile("^\\s*\\d+[.、)]\\s*");
    private static final Pattern RANKING_HEADING = Pattern.compile("(排名|排行|\\bTop\\s*\\d+\\b|\\btop\\s*\\d+\\b)");
    private static final Pattern ZH_SOURCE_SENTENCE = Pattern.compile(
            "(?:^|(?<=[。！？]))\\s*(?:数据来源|来源|口径)[：:][^。！？\\n]*[。！？]?");
    private static final Pattern EN_SOURCE_SENTENCE = Pattern.compile(
            "(?:^|(?<=[.!?]))\\s*(?:Source|Data source|Basis):[^.\\n]*\\.?");
    private static final Pattern SOURCE_LINE = Pattern.compile(
            "^\\s*(?:数据来源|来源|口径)[：:]|^\\s*(?:Source|Data source|Basis):");

    private static final List<String> CAVEAT_CUES = List.of(
            "无法", "不能", "未提供", "建议", "核实", "不完整", "不可用", "无权限", "权限", "异常",
            "不代表", "不表示", "仅供参考", "不是利润", "缺失", "需确认", "请确认", "尚未",
            "cannot", "can't", "unavailable", "incomplete", "permission", "verify", "anomal",
            "does not", "doesn't", "not profit", "not confirm", "not establish", "for reference",
            "not attribution", "may be");

    private AnswerLengthPreference() {}

    public static String apply(String answer, String preference, boolean chinese, Map<String, Object> evidence) {
        if (answer == null || answer.isBlank()) return answer;
        String pref = preference == null ? "standard" : preference.trim().toLowerCase(Locale.ROOT);
        return switch (pref) {
            case "concise" -> concise(answer, chinese);
            case "detailed" -> detailed(answer, chinese, evidence);
            default -> answer;
        };
    }

    static String concise(String answer, boolean chinese) {
        List<String> lines = new ArrayList<>(List.of(answer.split("\n", -1)));
        lines.removeIf(line -> SOURCE_LINE.matcher(line).find() && !hasCaveat(line));
        String prose = stripSourceSentences(String.join("\n", lines));
        String capped = capRankingList(prose, chinese);
        String result = capped.trim();
        return result.isBlank() ? answer : result;
    }

    static String detailed(String answer, boolean chinese, Map<String, Object> evidence) {
        String footer = detailFooter(chinese, evidence);
        return footer.isBlank() ? answer : answer + footer;
    }

    private static String stripSourceSentences(String text) {
        return replaceSourceSentences(replaceSourceSentences(text, ZH_SOURCE_SENTENCE), EN_SOURCE_SENTENCE);
    }

    private static String replaceSourceSentences(String text, Pattern pattern) {
        Matcher matcher = pattern.matcher(text);
        StringBuffer out = new StringBuffer();
        boolean changed = false;
        while (matcher.find()) {
            String match = matcher.group();
            if (hasCaveat(match)) {
                matcher.appendReplacement(out, Matcher.quoteReplacement(match));
            } else {
                matcher.appendReplacement(out, "");
                changed = true;
            }
        }
        if (!changed) return text;
        matcher.appendTail(out);
        return out.toString();
    }

    private static String capRankingList(String text, boolean chinese) {
        String[] lines = text.split("\n", -1);
        if (lines.length < 2) return text;
        int headingIndex = -1;
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].isBlank()) {
                headingIndex = i;
                break;
            }
        }
        if (headingIndex < 0 || !RANKING_HEADING.matcher(lines[headingIndex]).find()) return text;
        int numbered = 0;
        int dropped = 0;
        List<String> kept = new ArrayList<>();
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (i == headingIndex) {
                kept.add(line);
            } else if (NUMBERED_LINE.matcher(line).find()) {
                numbered++;
                if (numbered <= CONCISE_RANKING_LIMIT) {
                    kept.add(line);
                } else {
                    dropped++;
                }
            } else if (!line.isBlank()) {
                kept.add(line);
            }
        }
        if (dropped == 0) return text;
        kept.add(chinese
                ? "…（仅显示前 " + CONCISE_RANKING_LIMIT + " 项，共 " + numbered + " 项，完整列表见报表）"
                : "… (showing the top " + CONCISE_RANKING_LIMIT + " of " + numbered
                        + "; see the report for the full list)");
        return String.join("\n", kept);
    }

    private static String detailFooter(boolean chinese, Map<String, Object> evidence) {
        if (evidence == null || evidence.isEmpty()) return "";
        String from = text(evidence.get("report_period_from"));
        String to = text(evidence.get("report_period_to"));
        String timeZone = text(evidence.get("report_time_zone"));
        String scope = text(evidence.get("report_store_scope"));
        String source = text(evidence.get("report_data_source"));
        String dataAsOf = text(evidence.get("report_data_as_of"));
        String status = text(evidence.get("report_data_status"));
        List<String> parts = new ArrayList<>();
        if (!from.isBlank() || !to.isBlank()) {
            String period = !from.isBlank() && !to.isBlank() && !from.equals(to)
                    ? from + (chinese ? " 至 " : " to ") + to
                    : !from.isBlank() ? from : to;
            if (!timeZone.isBlank()) {
                period += chinese ? "（时区 " + timeZone + "）" : " (" + timeZone + ")";
            }
            parts.add(chinese ? "统计区间：" + period : "Period: " + period);
        }
        if (!scope.isBlank()) {
            parts.add(chinese ? "门店范围：" + scopeLabel(scope, true) : "Scope: " + scopeLabel(scope, false));
        }
        if (!source.isBlank()) {
            parts.add(chinese ? "数据来源：" + sourceLabel(source, true) : "Source: " + sourceLabel(source, false));
        }
        if (!dataAsOf.isBlank()) {
            parts.add(chinese ? "数据截至：" + dataAsOf : "Data as of: " + dataAsOf);
        }
        if (!status.isBlank()) {
            parts.add(chinese ? "数据状态：" + statusLabel(status, true) : "Data status: " + statusLabel(status, false));
        }
        if (parts.size() < 2) return "";
        String joined = String.join(chinese ? "；" : "; ", parts);
        return chinese ? "\n\n明细口径：" + joined + "。" : "\n\nDetails: " + joined + ".";
    }

    private static String scopeLabel(String scope, boolean chinese) {
        if ("current_authenticated_store".equalsIgnoreCase(scope)) {
            return chinese ? "当前登录门店" : "current signed-in store";
        }
        return scope;
    }

    private static String sourceLabel(String source, boolean chinese) {
        if ("orithos_ledger".equalsIgnoreCase(source)) {
            return chinese ? "Orithos POS 账本" : "Orithos POS ledger";
        }
        return source;
    }

    private static String statusLabel(String status, boolean chinese) {
        return switch (status.toLowerCase(Locale.ROOT)) {
            case "available" -> chinese ? "可用" : "available";
            case "incomplete" -> chinese ? "不完整" : "incomplete";
            case "no_data" -> chinese ? "无数据" : "no data";
            case "unavailable" -> chinese ? "暂不可用" : "unavailable";
            default -> status;
        };
    }

    private static boolean hasCaveat(String text) {
        if (text == null || text.isBlank()) return false;
        String lower = text.toLowerCase(Locale.ROOT);
        for (String cue : CAVEAT_CUES) {
            if (lower.contains(cue)) return true;
        }
        return false;
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString().trim();
    }
}
