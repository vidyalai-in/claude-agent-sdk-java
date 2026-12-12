package in.vidyalai.claude.sdk.types.control.request;

import in.vidyalai.claude.sdk.types.permission.PermissionUpdate;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

/**
 * Request for tool permission callback.
 *
 * <p>
 * Part of the SDK Control Protocol for bidirectional communication
 * between the SDK and CLI. This request is sent when the CLI needs to
 * check if a tool can be used.
 *
 * <p>
 * {@code permissionSuggestions} is read leniently: a suggestion this SDK
 * cannot represent (an unknown {@code type}, {@code destination},
 * {@code behavior} or {@code mode}) is left out, and the others are kept, so
 * one unfamiliar suggestion never fails the request or keeps the
 * {@code canUseTool} callback from running.
 *
 * <p>
 * {@code autoModeUnchecked} is {@code true} only for a JSON {@code true}; any
 * other value (a string {@code "true"} included) reads as {@code null}, so the
 * callback's {@link in.vidyalai.claude.sdk.types.permission.ToolPermissionContext#autoModeUnchecked()}
 * is set only when the CLI really said so.
 */
@JsonTypeName("can_use_tool")
public record SDKControlPermissionRequest(
        @JsonProperty("tool_name") String toolName,
        Map<String, Object> input,
        @JsonProperty("permission_suggestions") @JsonDeserialize(using = LenientPermissionUpdateListDeserializer.class)
        @Nullable List<PermissionUpdate> permissionSuggestions,
        @JsonProperty("blocked_path") @Nullable String blockedPath,
        @JsonProperty("tool_use_id") @Nullable String toolUseId,
        @JsonProperty("agent_id") @Nullable String agentId,
        @JsonProperty("decision_reason") @Nullable String decisionReason,
        @JsonProperty("title") @Nullable String title,
        @JsonProperty("display_name") @Nullable String displayName,
        @JsonProperty("description") @Nullable String description,
        @JsonProperty("auto_mode_unchecked") @JsonDeserialize(using = StrictBooleanDeserializer.class)
        @Nullable Boolean autoModeUnchecked) implements SDKControlRequestData {

    /**
     * Backwards-compatible constructor without the enrichment fields.
     */
    public SDKControlPermissionRequest(
            String toolName,
            Map<String, Object> input,
            @Nullable List<PermissionUpdate> permissionSuggestions,
            @Nullable String blockedPath,
            @Nullable String toolUseId,
            @Nullable String agentId) {
        this(toolName, input, permissionSuggestions, blockedPath, toolUseId, agentId,
                null, null, null, null, null);
    }

    /**
     * Backwards-compatible constructor without {@code autoModeUnchecked}.
     */
    public SDKControlPermissionRequest(
            String toolName,
            Map<String, Object> input,
            @Nullable List<PermissionUpdate> permissionSuggestions,
            @Nullable String blockedPath,
            @Nullable String toolUseId,
            @Nullable String agentId,
            @Nullable String decisionReason,
            @Nullable String title,
            @Nullable String displayName,
            @Nullable String description) {
        this(toolName, input, permissionSuggestions, blockedPath, toolUseId, agentId,
                decisionReason, title, displayName, description, null);
    }

    @Override
    public String subtype() {
        return "can_use_tool";
    }

}
