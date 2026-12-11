package com.desktopautomation.orchestrator.workflow.model;

/** Built-in declarative execution primitives supported by the workflow runtime. */
public enum StepType {
    TOOL,
    CONDITION,
    APPROVAL,
    VERIFY,
    LLM
}
