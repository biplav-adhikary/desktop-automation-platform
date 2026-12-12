package com.desktopautomation.orchestrator.aot;

import com.desktopautomation.orchestrator.api.ApiErrorResponse;
import com.desktopautomation.orchestrator.engine.ActionVerifier;
import com.desktopautomation.orchestrator.engine.EngineStatusResponse;
import com.desktopautomation.orchestrator.engine.ExecutionEvent;
import com.desktopautomation.orchestrator.engine.ExecutionStrategySelector;
import com.desktopautomation.orchestrator.engine.InteractionConstraints;
import com.desktopautomation.orchestrator.health.HealthStatusResponse;
import com.desktopautomation.orchestrator.llm.ModelCapability;
import com.desktopautomation.orchestrator.llm.ModelConfigResponse;
import com.desktopautomation.orchestrator.llm.ModelConnectionTestResult;
import com.desktopautomation.orchestrator.llm.ModelDescriptor;
import com.desktopautomation.orchestrator.llm.ModelErrorCode;
import com.desktopautomation.orchestrator.llm.ModelLocality;
import com.desktopautomation.orchestrator.llm.ModelProviderConfigRecord;
import com.desktopautomation.orchestrator.llm.ModelRequest;
import com.desktopautomation.orchestrator.llm.ModelResponse;
import com.desktopautomation.orchestrator.llm.ModelTier;
import com.desktopautomation.orchestrator.llm.ProviderDescriptor;
import com.desktopautomation.orchestrator.llm.SaveModelConfigRequest;
import com.desktopautomation.orchestrator.llm.TestModelConnectionRequest;
import com.desktopautomation.orchestrator.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.nativeclient.CapabilityError;
import com.desktopautomation.orchestrator.nativeclient.CapabilityErrorCode;
import com.desktopautomation.orchestrator.nativeclient.CapabilityInvokeRequest;
import com.desktopautomation.orchestrator.nativeclient.CapabilityInvokeResponse;
import com.desktopautomation.orchestrator.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.nativeclient.ExecutionStrategy;
import com.desktopautomation.orchestrator.nativeclient.InvocationScope;
import com.desktopautomation.orchestrator.nativeclient.ResponseStatus;
import com.desktopautomation.orchestrator.organizer.model.ConfidenceLevel;
import com.desktopautomation.orchestrator.organizer.model.FileTag;
import com.desktopautomation.orchestrator.organizer.model.OrganizationAction;
import com.desktopautomation.orchestrator.organizer.model.OrganizationPlan;
import com.desktopautomation.orchestrator.organizer.model.PlannedFileOperation;
import com.desktopautomation.orchestrator.organizer.model.ProposedFolderNode;
import com.desktopautomation.orchestrator.profile.Profile;
import com.desktopautomation.orchestrator.runtime.ActionJournalRecord;
import com.desktopautomation.orchestrator.runtime.ApprovalDecision;
import com.desktopautomation.orchestrator.runtime.ApprovalDecisionRequest;
import com.desktopautomation.orchestrator.runtime.ApprovalStatus;
import com.desktopautomation.orchestrator.runtime.ExecutionApprovalRecord;
import com.desktopautomation.orchestrator.runtime.ExecutionEventRecord;
import com.desktopautomation.orchestrator.runtime.ExecutionRecord;
import com.desktopautomation.orchestrator.runtime.ExecutionResponse;
import com.desktopautomation.orchestrator.runtime.ExecutionState;
import com.desktopautomation.orchestrator.runtime.JournalEntryStatus;
import com.desktopautomation.orchestrator.runtime.StartExecutionRequest;
import com.desktopautomation.orchestrator.workflow.WorkflowSummaryResponse;
import com.desktopautomation.orchestrator.workflow.model.ConditionExpression;
import com.desktopautomation.orchestrator.workflow.model.ConnectivityRequirement;
import com.desktopautomation.orchestrator.workflow.model.ExecutionMode;
import com.desktopautomation.orchestrator.workflow.model.InputFieldDefinition;
import com.desktopautomation.orchestrator.workflow.model.InputFieldType;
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
        EngineStatusResponse.class,
        ExecutionEvent.class,
        ExecutionStrategySelector.CandidateCapability.class,
        ExecutionStrategySelector.OsPermissionSnapshot.class,
        InteractionConstraints.class,
        HealthStatusResponse.class,
        ModelCapability.class,
        ModelConfigResponse.class,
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
        StartExecutionRequest.class,
        WorkflowSummaryResponse.class,
        ConditionExpression.class,
        ConnectivityRequirement.class,
        ExecutionMode.class,
        InputFieldDefinition.class,
        InputFieldType.class,
        InputSchema.class,
        ReversibilityClass.class,
        StepType.class,
        VerifyAssertion.class,
        WorkflowInteractionConstraints.class,
        WorkflowPackage.class,
        WorkflowStep.class
    };

    private static final List<String> PRIVATE_JSON_ENVELOPE_TYPES =
            List.of(
                    "com.desktopautomation.orchestrator.llm.NativeSecretResolver$SecretResolveEnvelope",
                    "com.desktopautomation.orchestrator.nativeclient.NativeCapabilityClient$CapabilityCatalogEnvelope");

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
