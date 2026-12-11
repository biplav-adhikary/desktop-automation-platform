package com.desktopautomation.orchestrator.workflow.model;

/** Safe declarative branching expression for {@link StepType#CONDITION} steps. */
public record ConditionExpression(Object left, String operator, Object right) {}
