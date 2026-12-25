package com.orithos.modules.ai.report;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.action.NodeAction;
import com.orithos.modules.ai.AssistantResponseLanguage;
import com.orithos.modules.ai.agent.CapabilityDefinition;
import com.orithos.modules.ai.agent.CapabilityRegistry;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Central execution gate for every report path, independent of whether the
 * intent came from a deterministic shortcut or from the Query Agent.
 *
 * <p>The graph invokes this after classification and before slot filling.
 * It enforces that only registered capabilities may execute and that every
 * capability sees its declared required inputs. The agent has an additional,
 * stricter planner-output validator; deterministic planners are trusted to
 * construct their own supported slots, but they now cross the same registry
 * boundary before any report handler runs.</p>
 */
@Component
public class ReportPlanGateNode implements NodeAction {

    private final CapabilityRegistry capabilities;

    public ReportPlanGateNode(CapabilityRegistry capabilities) {
        this.capabilities = capabilities;
    }

    @Override
    public Map<String, Object> apply(OverAllState state) {
        String intent = ReportGraphState.string(state, "intent");
        if ("report_adhoc".equals(intent)) {
            // Ad-hoc is intentionally not a capability. Its graph handler
            // refuses every request with NATIVE_REPORT_UNSUPPORTED.
            return Map.of();
        }
        CapabilityDefinition capability = capabilities.find(intent)
                .filter(CapabilityDefinition::agentExposed)
                .orElse(null);
        if (capability == null) {
            return rejected(state, "CAPABILITY_NOT_REGISTERED");
        }
        Map<String, String> slots = ReportGraphState.slots(state);
        String missing = capability.requiredSlots().stream()
                .filter(slot -> {
                    String value = slots.get(slot);
                    return value == null || value.isBlank();
                })
                .sorted()
                .collect(Collectors.joining(","));
        if (!missing.isEmpty()) {
            return rejected(state, "REQUIRED_SLOT_MISSING:" + missing);
        }
        java.util.Set<String> allowedSlots = capabilities.executionSlots(capability.id());
        String unexpected = slots.keySet().stream()
                .filter(slot -> slot == null || !allowedSlots.contains(slot))
                .map(String::valueOf)
                .sorted()
                .collect(Collectors.joining(","));
        if (!unexpected.isEmpty()) {
            // A model or old shortcut may invent a filter that the selected
            // report cannot apply. Dropping it would answer a different
            // question with the same-looking number, so refuse explicitly.
            return rejected(state, "UNSUPPORTED_SLOT:" + unexpected);
        }
        return Map.of();
    }

    private static Map<String, Object> rejected(OverAllState state, String reason) {
        String question = ReportGraphState.string(state, "question");
        boolean chinese = AssistantResponseLanguage.isChinese(question);
        String message = chinese
                ? "这个分析目前不在受支持的只读报表能力中，或缺少必需的查询信息，我不会改用其他报表来代替。"
                : "That analysis is not in the supported read-only report capabilities, or it is missing required query information. I will not substitute a different report.";
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("intent", "qa");
        out.put("intent_summary", message);
        out.put("slots", Map.of());
        out.put("ui_panel", "");
        out.put("ui_view", "");
        out.put("ui_route", "");
        out.put("ui_action", "");
        out.put("fast_path_id", "report_plan_rejected");
        out.put("route_source", "deterministic");
        out.put("llm_fallback", false);
        out.put("report_plan_error", reason);
        return out;
    }
}
