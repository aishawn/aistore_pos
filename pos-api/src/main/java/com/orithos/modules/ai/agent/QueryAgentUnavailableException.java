package com.orithos.modules.ai.agent;

/**
 * The planner was configured but could not produce a trusted answer.
 * Callers must not silently execute the legacy semantic guess in this case:
 * it may be exactly the wrong-template answer the query agent exists to stop.
 */
public class QueryAgentUnavailableException extends RuntimeException {
    private final String reasonCode;

    public QueryAgentUnavailableException(String reasonCode) {
        super(reasonCode);
        this.reasonCode = reasonCode;
    }

    public String reasonCode() {
        return reasonCode;
    }
}
