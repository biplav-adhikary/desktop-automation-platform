package com.desktopautomation.orchestrator.workflow.domain;

import com.desktopautomation.orchestrator.workflow.model.InputFieldDefinition;
import com.desktopautomation.orchestrator.workflow.model.InputFieldType;
import com.desktopautomation.orchestrator.workflow.model.InputPageDefinition;
import com.desktopautomation.orchestrator.workflow.model.StepType;
import com.desktopautomation.orchestrator.workflow.model.WorkflowPackage;
import com.desktopautomation.orchestrator.workflow.model.WorkflowStep;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/** Validates workflow package manifests and user-supplied execution inputs. */
@Service
public class WorkflowValidator {

    private static final Pattern SEMVER_PATTERN =
            Pattern.compile("^(0|[1-9]\\d*)\\.(0|[1-9]\\d*)\\.(0|[1-9]\\d*)(?:-[0-9A-Za-z.-]+)?$");
    private static final Pattern ID_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9-]{1,63}$");
    private static final Set<String> SUPPORTED_CONDITION_OPS =
            Set.of("EQUALS", "NOT_EQUALS", "EXISTS", "GT", "LT", "CONTAINS");
    private static final Set<String> SUPPORTED_VERIFY_OPS = Set.of("EXISTS", "EQUALS", "NON_EMPTY");

    public List<String> validatePackage(WorkflowPackage pkg) {
        List<String> errors = new ArrayList<>();
        if (pkg == null) {
            errors.add("Workflow manifest must not be null.");
            return errors;
        }
        if (!"1.0".equals(pkg.schemaVersion())) {
            errors.add("Unsupported schemaVersion: " + pkg.schemaVersion());
        }
        if (pkg.id() == null || !ID_PATTERN.matcher(pkg.id()).matches()) {
            errors.add("Invalid workflow id: " + pkg.id());
        }
        if (pkg.version() == null || !SEMVER_PATTERN.matcher(pkg.version()).matches()) {
            errors.add("Invalid semantic version: " + pkg.version());
        }
        if (pkg.name() == null || pkg.name().isBlank()) {
            errors.add("Workflow name is required.");
        }
        if (pkg.executionMode() == null) {
            errors.add("executionMode is required.");
        }
        if (pkg.connectivity() == null) {
            errors.add("connectivity is required.");
        }
        if (pkg.reversibility() == null) {
            errors.add("reversibility is required.");
        }
        if (pkg.steps().isEmpty()) {
            errors.add("Workflow must define at least one step.");
            return errors;
        }

        Set<String> stepIds = new HashSet<>();
        for (WorkflowStep step : pkg.steps()) {
            if (step.id() == null || step.id().isBlank()) {
                errors.add("Every step must declare a non-blank id.");
                continue;
            }
            if (!stepIds.add(step.id())) {
                errors.add("Duplicate step id: " + step.id());
            }
            if (step.type() == null) {
                errors.add("Step '" + step.id() + "' is missing type.");
            }
        }

        for (WorkflowStep step : pkg.steps()) {
            validateStep(pkg, step, stepIds, errors);
        }

        if (pkg.inputSchema() != null && !pkg.inputSchema().pages().isEmpty()) {
            Set<String> declaredFields = new HashSet<>();
            for (InputFieldDefinition field : pkg.inputSchema().fields()) {
                if (field.name() != null) {
                    declaredFields.add(field.name());
                }
            }
            for (InputPageDefinition page : pkg.inputSchema().pages()) {
                if (page.id() == null || page.id().isBlank()) {
                    errors.add("Every inputSchema page must declare a non-blank id.");
                }
                for (String fieldName : page.fieldNames()) {
                    if (!declaredFields.contains(fieldName)) {
                        errors.add(
                                "inputSchema page '"
                                        + page.id()
                                        + "' references undeclared field '"
                                        + fieldName
                                        + "'.");
                    }
                }
            }
        }

        return errors;
    }

    /**
     * Validates user inputs against the workflow's {@code inputSchema}, applying defaults for
     * optional fields and returning a normalized immutable map.
     */
    public Map<String, Object> validateAndNormalizeInputs(
            WorkflowPackage pkg, Map<String, Object> rawInputs) {
        Map<String, Object> provided = rawInputs == null ? Map.of() : rawInputs;
        Map<String, Object> normalized = new HashMap<>(provided);

        for (InputFieldDefinition field : pkg.inputSchema().fields()) {
            Object val = normalized.get(field.name());
            if (val == null && field.defaultValue() != null) {
                val = field.defaultValue();
                normalized.put(field.name(), val);
            }

            if (field.required() && isMissingValue(val)) {
                throw new IllegalArgumentException(
                        "Missing required workflow input: '" + field.name() + "'.");
            }
            if (val == null) {
                continue;
            }

            validateFieldType(field, val);
        }

        return Map.copyOf(normalized);
    }

    private void validateStep(
            WorkflowPackage pkg, WorkflowStep step, Set<String> stepIds, List<String> errors) {
        if (step.next() != null && !step.next().isBlank() && !stepIds.contains(step.next())) {
            errors.add(
                    "Step '" + step.id() + "' references unknown next step '" + step.next() + "'.");
        }
        if (step.next() != null && step.next().equals(step.id())) {
            errors.add("Step '" + step.id() + "' cannot loop directly to itself.");
        }

        if (step.type() == StepType.TOOL) {
            if (step.capabilityId() == null || step.capabilityId().isBlank()) {
                errors.add("TOOL step '" + step.id() + "' must declare capabilityId.");
            } else if (!pkg.requiredCapabilities().contains(step.capabilityId())) {
                errors.add(
                        "TOOL step '"
                                + step.id()
                                + "' uses undeclared capability '"
                                + step.capabilityId()
                                + "'.");
            }
        } else if (step.type() == StepType.CONDITION) {
            if (step.expression() == null
                    || step.expression().operator() == null
                    || !SUPPORTED_CONDITION_OPS.contains(step.expression().operator())) {
                errors.add("CONDITION step '" + step.id() + "' has invalid expression operator.");
            }
            if (step.onTrue() != null && !stepIds.contains(step.onTrue())) {
                errors.add(
                        "CONDITION step '"
                                + step.id()
                                + "' references unknown onTrue '"
                                + step.onTrue()
                                + "'.");
            }
            if (step.onFalse() != null && !stepIds.contains(step.onFalse())) {
                errors.add(
                        "CONDITION step '"
                                + step.id()
                                + "' references unknown onFalse '"
                                + step.onFalse()
                                + "'.");
            }
        } else if (step.type() == StepType.APPROVAL) {
            if (step.prompt() == null || step.prompt().isBlank()) {
                errors.add("APPROVAL step '" + step.id() + "' must declare a prompt.");
            }
        } else if (step.type() == StepType.VERIFY) {
            if (step.assertion() == null
                    || step.assertion().path() == null
                    || step.assertion().path().isBlank()
                    || step.assertion().operator() == null
                    || !SUPPORTED_VERIFY_OPS.contains(step.assertion().operator())) {
                errors.add("VERIFY step '" + step.id() + "' has an invalid assertion.");
            }
        } else if (step.type() == StepType.LLM) {
            boolean hasUserPrompt =
                    (step.userPromptTemplate() != null && !step.userPromptTemplate().isBlank())
                            || (step.prompt() != null && !step.prompt().isBlank());
            if (!hasUserPrompt) {
                errors.add(
                        "LLM step '" + step.id() + "' must declare userPromptTemplate or prompt.");
            }
            if (step.temperature() != null
                    && (step.temperature() < 0.0 || step.temperature() > 2.0)) {
                errors.add("LLM step '" + step.id() + "' temperature must be between 0.0 and 2.0.");
            }
        }
    }

    private void validateFieldType(InputFieldDefinition field, Object val) {
        switch (field.type()) {
            case BOOLEAN -> {
                if (!(val instanceof Boolean)) {
                    throw new IllegalArgumentException(
                            "Input '" + field.name() + "' must be a boolean.");
                }
            }
            case TEXT, NATURAL_LANGUAGE, DIRECTORY, FILE -> {
                if (!(val instanceof String s) || (field.required() && s.isBlank())) {
                    throw new IllegalArgumentException(
                            "Input '" + field.name() + "' must be a non-empty string.");
                }
            }
            case SINGLE_SELECT, CARD_SELECT -> {
                if (!(val instanceof String s)
                        || (!field.options().isEmpty() && !field.options().contains(s))) {
                    throw new IllegalArgumentException(
                            "Input '" + field.name() + "' must match one of the allowed options.");
                }
            }
            case MULTI_SELECT, WINDOW_SOURCES -> {
                if (!(val instanceof List<?> list)) {
                    throw new IllegalArgumentException(
                            "Input '" + field.name() + "' must be a list of options.");
                }
                if (field.type() == InputFieldType.MULTI_SELECT && !field.options().isEmpty()) {
                    for (Object item : list) {
                        if (!(item instanceof String s) || !field.options().contains(s)) {
                            throw new IllegalArgumentException(
                                    "Input '" + field.name() + "' contains an unsupported option.");
                        }
                    }
                }
            }
            case FILE_LIST -> {
                if (!(val instanceof List<?> list)) {
                    throw new IllegalArgumentException(
                            "Input '" + field.name() + "' must be a list of file paths.");
                }
                for (Object item : list) {
                    if (!(item instanceof String s) || s.isBlank()) {
                        throw new IllegalArgumentException(
                                "Input '"
                                        + field.name()
                                        + "' must contain non-empty file path strings.");
                    }
                }
            }
            case DATE_RANGE -> {
                if (!(val instanceof Map<?, ?>)) {
                    throw new IllegalArgumentException(
                            "Input '" + field.name() + "' must be an object with start/end dates.");
                }
            }
        }
    }

    private static boolean isMissingValue(Object val) {
        return val == null || (val instanceof String s && s.isBlank());
    }
}
