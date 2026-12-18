package com.desktopautomation.orchestrator.platform.aot;

import com.desktopautomation.orchestrator.capabilities.aiorganizer.model.PlanConversationTurn;
import com.desktopautomation.orchestrator.capabilities.aiorganizer.model.PlanDiffSummary;
import com.desktopautomation.orchestrator.capabilities.aiorganizer.model.PlanRefinementResponse;
import com.desktopautomation.orchestrator.capabilities.aiorganizer.model.RedactionResult;
import com.desktopautomation.orchestrator.capabilities.audit.model.FolderAuditReport;
import com.desktopautomation.orchestrator.capabilities.compare.HtmlReportSanitizer;
import com.desktopautomation.orchestrator.capabilities.compare.model.ComparisonReport;
import com.desktopautomation.orchestrator.capabilities.compare.model.ComparisonSourceMeta;
import com.desktopautomation.orchestrator.capabilities.compare.model.ReportConversationTurn;
import com.desktopautomation.orchestrator.capabilities.compare.model.ReportRevision;
import com.desktopautomation.orchestrator.capabilities.organizer.model.ConfidenceLevel;
import com.desktopautomation.orchestrator.capabilities.organizer.model.FileTag;
import com.desktopautomation.orchestrator.capabilities.organizer.model.OrganizationAction;
import com.desktopautomation.orchestrator.capabilities.organizer.model.OrganizationPlan;
import com.desktopautomation.orchestrator.capabilities.organizer.model.PlannedFileOperation;
import com.desktopautomation.orchestrator.capabilities.organizer.model.ProposedFolderNode;
import com.desktopautomation.orchestrator.diagnostics.LoggingConfigResponse;
import com.desktopautomation.orchestrator.diagnostics.UpdateLoggingConfigRequest;
import com.desktopautomation.orchestrator.engine.api.CaptureWindowSnapshotRequest;
import com.desktopautomation.orchestrator.engine.api.EngineStatusResponse;
import com.desktopautomation.orchestrator.engine.api.ObservableWindowSummary;
import com.desktopautomation.orchestrator.engine.api.WindowSnapshotSummary;
import com.desktopautomation.orchestrator.engine.domain.ActionVerifier;
import com.desktopautomation.orchestrator.engine.domain.ExecutionEvent;
import com.desktopautomation.orchestrator.engine.domain.ExecutionStrategySelector;
import com.desktopautomation.orchestrator.engine.domain.InteractionConstraints;
import com.desktopautomation.orchestrator.execution.api.ApprovalDecisionRequest;
import com.desktopautomation.orchestrator.execution.api.ExecutionResponse;
import com.desktopautomation.orchestrator.execution.api.RefinePlanRequest;
import com.desktopautomation.orchestrator.execution.api.StartExecutionRequest;
import com.desktopautomation.orchestrator.execution.domain.ApprovalDecision;
import com.desktopautomation.orchestrator.execution.domain.ApprovalStatus;
import com.desktopautomation.orchestrator.execution.domain.ExecutionState;
import com.desktopautomation.orchestrator.execution.domain.JournalEntryStatus;
import com.desktopautomation.orchestrator.execution.persistence.ActionJournalRecord;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionApprovalRecord;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionEventRecord;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionRecord;
import com.desktopautomation.orchestrator.health.HealthStatusResponse;
import com.desktopautomation.orchestrator.llm.api.DeleteApiKeyResponse;
import com.desktopautomation.orchestrator.llm.api.ModelConfigResponse;
import com.desktopautomation.orchestrator.llm.api.RegisterApiKeyRequest;
import com.desktopautomation.orchestrator.llm.api.RenameApiKeyRequest;
import com.desktopautomation.orchestrator.llm.api.SaveModelConfigRequest;
import com.desktopautomation.orchestrator.llm.api.TestModelConnectionRequest;
import com.desktopautomation.orchestrator.llm.domain.ModelCapability;
import com.desktopautomation.orchestrator.llm.domain.ModelConnectionTestResult;
import com.desktopautomation.orchestrator.llm.domain.ModelDescriptor;
import com.desktopautomation.orchestrator.llm.domain.ModelErrorCode;
import com.desktopautomation.orchestrator.llm.domain.ModelLocality;
import com.desktopautomation.orchestrator.llm.domain.ModelRequest;
import com.desktopautomation.orchestrator.llm.domain.ModelResponse;
import com.desktopautomation.orchestrator.llm.domain.ModelTier;
import com.desktopautomation.orchestrator.llm.domain.ProviderDescriptor;
import com.desktopautomation.orchestrator.llm.persistence.ModelApiKeyRecord;
import com.desktopautomation.orchestrator.llm.persistence.ModelProviderConfigRecord;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityError;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityErrorCode;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityInvokeRequest;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityInvokeResponse;
import com.desktopautomation.orchestrator.platform.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import com.desktopautomation.orchestrator.platform.nativeclient.InvocationScope;
import com.desktopautomation.orchestrator.platform.nativeclient.ResponseStatus;
import com.desktopautomation.orchestrator.platform.profile.Profile;
import com.desktopautomation.orchestrator.platform.web.ApiErrorResponse;
import com.desktopautomation.orchestrator.workflow.api.WorkflowSummaryResponse;
import com.desktopautomation.orchestrator.workflow.model.ConditionExpression;
import com.desktopautomation.orchestrator.workflow.model.ConnectivityRequirement;
import com.desktopautomation.orchestrator.workflow.model.ExecutionMode;
import com.desktopautomation.orchestrator.workflow.model.InputFieldDefinition;
import com.desktopautomation.orchestrator.workflow.model.InputFieldType;
import com.desktopautomation.orchestrator.workflow.model.InputPageDefinition;
import com.desktopautomation.orchestrator.workflow.model.InputSchema;
import com.desktopautomation.orchestrator.workflow.model.ReversibilityClass;
import com.desktopautomation.orchestrator.workflow.model.StepType;
import com.desktopautomation.orchestrator.workflow.model.VerifyAssertion;
import com.desktopautomation.orchestrator.workflow.model.WorkflowInteractionConstraints;
import com.desktopautomation.orchestrator.workflow.model.WorkflowPackage;
import com.desktopautomation.orchestrator.workflow.model.WorkflowStep;
import java.util.List;
import org.springframework.aot.hint.BindingReflectionHintsRegistrar;
import org.springframework.aot.hint.MemberCategory;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.aot.hint.TypeReference;

/**
 * Registers GraalVM native-image reflection and resource hints for orchestrator DTOs, workflow
 * manifests, private JSON envelopes, Flyway SQL migrations, and SQLite JDBC resources.
 */
public class OrchestratorRuntimeHints implements RuntimeHintsRegistrar {

    private static final BindingReflectionHintsRegistrar BINDING_REGISTRAR =
            new BindingReflectionHintsRegistrar();

    private static final Class<?>[] JSON_BOUND_TYPES = {
        ActionVerifier.VerificationResult.class,
        ApiErrorResponse.class,
        CaptureWindowSnapshotRequest.class,
        EngineStatusResponse.class,
        ObservableWindowSummary.class,
        WindowSnapshotSummary.class,
        ExecutionEvent.class,
        ExecutionStrategySelector.CandidateCapability.class,
        ExecutionStrategySelector.OsPermissionSnapshot.class,
        InteractionConstraints.class,
        HealthStatusResponse.class,
        LoggingConfigResponse.class,
        UpdateLoggingConfigRequest.class,
        DeleteApiKeyResponse.class,
        ModelApiKeyRecord.class,
        ModelCapability.class,
        ModelConfigResponse.class,
        ModelConfigResponse.ApiKeySummary.class,
        ModelConfigResponse.ConfiguredProviderSummary.class,
        ModelConnectionTestResult.class,
        ModelDescriptor.class,
        ModelErrorCode.class,
        ModelLocality.class,
        ModelProviderConfigRecord.class,
        ModelRequest.class,
        ModelResponse.class,
        ModelTier.class,
        ProviderDescriptor.class,
        RegisterApiKeyRequest.class,
        RenameApiKeyRequest.class,
        SaveModelConfigRequest.class,
        TestModelConnectionRequest.class,
        CapabilityDescriptor.class,
        CapabilityError.class,
        CapabilityErrorCode.class,
        CapabilityInvokeRequest.class,
        CapabilityInvokeResponse.class,
        EffectClass.class,
        ExecutionStrategy.class,
        InvocationScope.class,
        ResponseStatus.class,
        ConfidenceLevel.class,
        PlanConversationTurn.class,
        PlanDiffSummary.class,
        PlanRefinementResponse.class,
        RedactionResult.class,
        FolderAuditReport.class,
        FolderAuditReport.AuditHealth.class,
        FolderAuditReport.HealthDeduction.class,
        FolderAuditReport.AuditSummary.class,
        FolderAuditReport.CategoryBreakdownItem.class,
        FolderAuditReport.LargestFileItem.class,
        FolderAuditReport.SubfolderRollupItem.class,
        FolderAuditReport.AgeBucketItem.class,
        FolderAuditReport.DuplicateClusterItem.class,
        FolderAuditReport.AuditFinding.class,
        FolderAuditReport.VersionSprawlGroup.class,
        FolderAuditReport.VersionSprawlFile.class,
        FolderAuditReport.AuditRecommendation.class,
        FolderAuditReport.AuditedFileItem.class,
        FolderAuditReport.AiAuditBrief.class,
        FolderAuditReport.VersionSprawlAdvice.class,
        ComparisonSourceMeta.class,
        ComparisonReport.class,
        ReportConversationTurn.class,
        ReportRevision.class,
        HtmlReportSanitizer.SanitizedHtmlResult.class,
        FileTag.class,
        OrganizationAction.class,
        OrganizationPlan.class,
        PlannedFileOperation.class,
        ProposedFolderNode.class,
        Profile.class,
        ActionJournalRecord.class,
        ApprovalDecision.class,
        ApprovalDecisionRequest.class,
        ApprovalStatus.class,
        ExecutionApprovalRecord.class,
        ExecutionEventRecord.class,
        ExecutionRecord.class,
        ExecutionResponse.class,
        ExecutionState.class,
        JournalEntryStatus.class,
        RefinePlanRequest.class,
        StartExecutionRequest.class,
        WorkflowSummaryResponse.class,
        ConditionExpression.class,
        ConnectivityRequirement.class,
        ExecutionMode.class,
        InputFieldDefinition.class,
        InputFieldType.class,
        InputPageDefinition.class,
        InputSchema.class,
        ReversibilityClass.class,
        StepType.class,
        VerifyAssertion.class,
        WorkflowInteractionConstraints.class,
        WorkflowPackage.class,
        WorkflowStep.class
    };

    static final List<String> PRIVATE_JSON_ENVELOPE_TYPES =
            List.of(
                    "com.desktopautomation.orchestrator.llm.adapter.NativeSecretResolver$SecretResolveEnvelope",
                    "com.desktopautomation.orchestrator.platform.nativeclient.NativeCapabilityClient$CapabilityCatalogEnvelope");

    @Override
    public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
        // Spring's BindingReflectionHintsRegistrar handles Java records, record components,
        // canonical constructors, getters, fields, and referenced nested/generic types for Jackson.
        BINDING_REGISTRAR.registerReflectionHints(hints.reflection(), JSON_BOUND_TYPES);

        // Jackson 3 and List/Set type resolution instantiate array types (T[]) reflectively.
        for (Class<?> type : JSON_BOUND_TYPES) {
            hints.reflection().registerType(type.arrayType());
        }

        for (String privateType : PRIVATE_JSON_ENVELOPE_TYPES) {
            hints.reflection()
                    .registerType(
                            TypeReference.of(privateType),
                            MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                            MemberCategory.INVOKE_DECLARED_METHODS,
                            MemberCategory.ACCESS_DECLARED_FIELDS);
        }

        // Flyway SQL migrations and application configuration resources.
        hints.resources().registerPattern("db/migration/*.sql");
        hints.resources().registerPattern("application*.yml");

        // SQLite JDBC driver reflection (supplements sqlite-jdbc's built-in META-INF/native-image).
        hints.reflection()
                .registerType(
                        TypeReference.of("org.sqlite.JDBC"),
                        MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                        MemberCategory.INVOKE_PUBLIC_METHODS);
        hints.reflection()
                .registerType(
                        TypeReference.of("org.sqlite.SQLiteDataSource"),
                        MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                        MemberCategory.INVOKE_PUBLIC_METHODS);
    }
}
