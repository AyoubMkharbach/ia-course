package com.iacourse.esgpulse.infrastructure.mcp;

public record ToolResponse<T>(
        String status,
        T data,
        Integer totalCount,
        Integer returnedCount,
        boolean truncated,
        String errorMessage,
        String recoveryHint
) {
    public static <T> ToolResponse<T> ok(T data) {
        return new ToolResponse<>("OK", data, null, null, false, null, null);
    }

    public static <T> ToolResponse<T> paged(T data, int totalCount, int returnedCount, String nextHint) {
        boolean truncated = totalCount > returnedCount;
        return new ToolResponse<>(
                "OK",
                data,
                totalCount,
                returnedCount,
                truncated,
                null,
                truncated ? nextHint : null
        );
    }

    public static <T> ToolResponse<T> pendingApproval(T data, String message) {
        return new ToolResponse<>("PENDING_HUMAN_APPROVAL", data, null, null, false, null, message);
    }

    public static <T> ToolResponse<T> error(String status, String errorMessage, String recoveryHint) {
        return new ToolResponse<>(status, null, null, null, false, errorMessage, recoveryHint);
    }
}
