package com.orithos.modules.ai.chat;

/** Aggregate row for compound-assistant delivery metrics (no user content or identifiers). */
public class AiCompoundMetricsRow {
    private long assistantTurns;
    private long compoundTurns;
    private long decomposedParts;
    private long answeredParts;
    private long renderedParts;

    public long getAssistantTurns() { return assistantTurns; }
    public void setAssistantTurns(long assistantTurns) { this.assistantTurns = assistantTurns; }
    public long getCompoundTurns() { return compoundTurns; }
    public void setCompoundTurns(long compoundTurns) { this.compoundTurns = compoundTurns; }
    public long getDecomposedParts() { return decomposedParts; }
    public void setDecomposedParts(long decomposedParts) { this.decomposedParts = decomposedParts; }
    public long getAnsweredParts() { return answeredParts; }
    public void setAnsweredParts(long answeredParts) { this.answeredParts = answeredParts; }
    public long getRenderedParts() { return renderedParts; }
    public void setRenderedParts(long renderedParts) { this.renderedParts = renderedParts; }
}
