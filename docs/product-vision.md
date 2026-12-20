# Product Vision and Requirements
**Version:** 1.0  
**Status:** Initial Product Definition  
**Product:** Deskflow — Open-Source, Local-First Desktop Automation Platform

---

# 1. Product Vision

## 1.1 Vision Statement

Build an open-source, local-first desktop automation platform that enables users to accomplish everyday computer tasks through intelligent, autonomous workflows.

Users should be able to describe the outcome they want rather than manually perform the individual steps. The platform should understand the task, determine the appropriate approach, interact with applications and system resources, execute the necessary operations, and verify the result.

The platform should work across different desktop applications without requiring a dedicated integration for every application.

It should combine deterministic automation, AI-powered reasoning, and native computer interaction into one extensible system.

**Core philosophy:**

> Users choose the outcome they want. The agent figures out how to accomplish it using the computer's available capabilities, while respecting the user's boundaries.

## 1.2 Product Definition

An extensible desktop automation platform consisting of:

- A desktop application through which users discover, configure, execute, and review workflows.
- A universal desktop interaction engine capable of inspecting and operating supported applications.
- An agent orchestration layer responsible for planning, reasoning, tool selection, and execution.
- A reusable workflow system supporting deterministic, AI-powered, and hybrid automation.
- An extensible capability system that allows new operations, application integrations, and platform adapters to be introduced independently.
- A model-independent LLM integration layer supporting multiple providers and models.

The platform should be useful without requiring users to understand AI agents, tool calling, workflow definitions, or automation internals.

---

# 2. Problem Statement

People spend a significant amount of time performing repetitive or tedious operations across desktop applications.

Examples include:

- Organising downloads, documents, and screenshots.
- Finding information buried across folders and applications.
- Moving information between applications.
- Comparing documents and extracting relevant information.
- Preparing reports from information scattered across multiple sources.
- Performing repetitive administrative tasks.
- Coordinating work between browsers, document editors, spreadsheets, and other applications.

Existing automation solutions often require users to:

- Learn application-specific automation tools.
- Configure complex macros or scripts.
- Work with rigid predefined sequences.
- Integrate individual applications separately.
- Manually handle exceptions and unexpected situations.

Traditional automation is generally predictable but lacks flexibility. AI assistants can understand natural language and reason about tasks, but their ability to execute reliable, repeatable desktop workflows remains constrained by application access, permissions, execution reliability, and verification.

The product aims to bridge this gap.

---

# 3. Product Principles

## 3.1 Outcome-Oriented

Users describe what they want accomplished, not the individual actions required.

## 3.2 Workflow-First Experience

Users discover useful workflows through a curated catalogue rather than starting with an empty chatbot.

## 3.3 Universal Application Interaction

The platform should interact with supported applications through common desktop interaction mechanisms rather than requiring a custom integration for every application.

## 3.4 Appropriate Use of AI

AI should be used where interpretation, reasoning, classification, or adaptability adds value. Predictable operations should remain deterministic.

## 3.5 Autonomous Within Boundaries

The agent should execute routine operations independently within explicitly granted permissions. User approval should be required for sensitive or potentially destructive actions.

## 3.6 Local-First

Task orchestration, execution state, workflow definitions, and sensitive information should remain local wherever practical.

Cloud AI services may be used when configured, with clear disclosure of information sent externally.

## 3.7 Model Independence

Users should be able to configure and change supported LLM providers and models without changing individual workflows.

## 3.8 Extensibility

New workflows, capabilities, integrations, and operating-system adapters should be addable without redesigning the entire platform.

## 3.9 Transparency and Verifiability

Users should be able to understand what the agent is doing, what it has changed, and whether the intended outcome was achieved.

---

# 4. Target Users

The initial target audience includes:

- Professionals who perform repetitive computer-based tasks.
- Individuals who manage large collections of personal documents and files.
- Developers and technically curious users interested in desktop automation.
- People who want AI assistance without being locked into a single AI provider.
- Open-source enthusiasts interested in extending automation capabilities.

The initial product should prioritise practical everyday use cases over specialised enterprise or industry-specific automation.

---

# 5. Core Product Experience

The primary user journey follows three stages.

## 5.1 Discover and Configure

Users browse a catalogue of available workflows.

Example workflow categories:

- File and document management.
- Information discovery.
- Browser and research automation.
- Productivity and administrative tasks.
- Cross-application workflows.

After selecting a workflow, users provide the necessary context and requirements.

Configuration should be flexible. Depending on the workflow, it may involve:

- Structured forms.
- Natural-language instructions.
- File or directory selection.
- Date ranges and other parameters.
- A combination of structured inputs and conversational instructions.

The workflow definition should determine the required inputs and how they are presented. The interface should not be hardcoded for individual workflows.

## 5.2 Execute

Once configured, the agent executes the workflow.

Users should see a meaningful execution timeline showing:

- Current activity.
- Completed operations.
- Progress where measurable.
- Errors and recovery attempts.
- Operations requiring user attention.
- Pause, resume, and cancellation controls.

The interface should communicate meaningful actions rather than exposing raw model reasoning or technical tool calls.

Example:

1. Scanning the Downloads folder.
2. Identifying file types.
3. Detecting duplicate files.
4. Classifying documents.
5. Organising files into folders.
6. Verifying the resulting structure.

The execution engine should continue running independently of the React window. Closing or hiding the interface should not unintentionally terminate an active task.

## 5.3 Review Results

After execution, users should receive a meaningful summary.

Depending on the workflow, this may include:

- Completed operations.
- Files created, moved, renamed, or modified.
- Information discovered or extracted.
- Generated documents and reports.
- Skipped items and exceptions.
- Failed operations.
- Verification results.
- Options to open relevant files or locations.
- Undo capabilities where technically possible.

The platform should maintain an execution journal for operations that can be reversed.

---

# 6. Workflow System

Workflows are the primary user-facing unit of functionality.

A workflow is a reusable definition of a task that specifies:

- Its objective.
- Required inputs.
- Required capabilities.
- Execution logic and instructions.
- Constraints and decision rules.
- Permission requirements.
- Expected outcomes.
- Completion and verification criteria.

A workflow should describe what needs to be accomplished, not tightly couple itself to the underlying operating-system implementation.

## 6.1 Workflow Execution Categories

The platform must support three execution categories.

### A. Deterministic Workflows

Workflows that rely on predictable, predefined logic without requiring LLM reasoning.

Examples:

- Rename files according to a naming convention.
- Identify exact duplicate files using file hashes.
- Move files based on extension or modification date.
- Convert or compress files.
- Create predefined folder structures.

Characteristics:

- No mandatory LLM dependency.
- Predictable execution.
- Lower execution cost.
- Easier verification.
- Potentially fully offline.

### B. AI-Powered Workflows

Workflows that rely on AI for semantic understanding, interpretation, classification, or decision-making.

Examples:

- Search for a document using a natural-language description.
- Understand and classify documents.
- Extract information from unstructured content.
- Identify relevant information from a collection of files.
- Interpret user instructions and determine appropriate actions.

Characteristics:

- Requires an AI model.
- Supports flexible and less structured inputs.
- May require vision, structured output, or tool calling.
- Can use either cloud-hosted or locally hosted models.

### C. Hybrid Workflows

Workflows that combine deterministic operations with AI-powered reasoning.

Examples:

- Classify documents using AI and organise them using deterministic file operations.
- Research information using a browser, interpret and compare findings using AI, then generate a report using document-processing libraries.
- Extract information from invoices, classify expenses, and update a spreadsheet.

Characteristics:

- Uses deterministic operations wherever appropriate.
- Uses AI for interpretation and decisions.
- Combines the flexibility of AI with the reliability of conventional software.

The platform must not force every workflow to use an LLM or an autonomous planning loop.

## 6.2 Connectivity Requirements

Execution category and internet connectivity must be independent properties.

Every workflow should declare one of the following connectivity requirements:

- **Offline-capable:** Can operate without internet connectivity, potentially using local models or deterministic operations.
- **Online-required:** Depends on external services, websites, or cloud-hosted models.
- **Either:** Supports both execution environments, depending on available capabilities and configuration.

This distinction should be reflected in workflow discovery and configuration.

## 6.3 Dynamic Workflow Configuration

Workflow definitions should declare their input requirements independently of the user interface.

The application should dynamically render the appropriate controls.

Potential input types include:

- Text.
- Natural-language instructions.
- File picker.
- Directory picker.
- Date range.
- Boolean options.
- Single selection.
- Multiple selection.
- Approval and confirmation.

Workflows may combine these inputs.

## 6.4 Workflow Extensibility

Workflows should be independently defined, versioned, and packaged.

A workflow package should conceptually contain:

- Unique workflow identifier.
- Name and description.
- Version.
- Execution category.
- Connectivity requirements.
- Input schema.
- Required capabilities.
- Execution instructions and logic.
- Permission declarations.
- Verification criteria.
- Optional supporting resources.

The runtime should be able to discover, validate, load, and execute compatible workflow packages.

Initial releases will use first-party workflows. Third-party and community-created workflows can be introduced in a later phase.

The platform should not require a code change in the core application every time a new workflow is introduced.

---

# 7. Universal Desktop Interaction Engine

One of the foundational capabilities of the platform is the ability to inspect and interact with desktop applications through a common interface.

The goal is to provide a Playwright-like interaction model for desktop environments.

Rather than implementing a dedicated integration for every application, the platform should use general-purpose operating-system interaction mechanisms.

## 7.1 Interaction Mechanisms

The engine should support three complementary approaches.

### A. Accessibility-Based Interaction

Use operating-system accessibility frameworks to inspect application windows and their user-interface elements.

Potential capabilities:

- Discover open applications and windows.
- Inspect accessibility trees.
- Identify controls by role, label, name, and attributes.
- Read available element state and values.
- Click buttons and interact with controls.
- Enter text and select options.
- Navigate menus and application interfaces.

### B. Visual Interaction

Use screenshots and computer vision to interact with applications when accessibility information is insufficient.

Potential capabilities:

- Capture the active window or screen.
- Interpret visual application state.
- Identify relevant interface elements.
- Perform mouse and keyboard operations.
- Scroll, drag, and interact with visual controls.
- Verify outcomes through subsequent screenshots.

Visual interaction should be a fallback when more reliable mechanisms are unavailable.

### C. Application-Specific Integrations

Where appropriate, use application APIs, command-line interfaces, scripting interfaces, or specialised libraries.

Examples:

- Browser automation.
- Spreadsheet-processing libraries.
- Document-processing libraries.
- Application-specific APIs.

These integrations should complement the universal interaction engine rather than replace it.

## 7.2 Unified Interaction Interface

The agent should interact with applications through a consistent abstraction.

Conceptual operations include:

- Discover applications and windows.
- Inspect a window.
- Find an element.
- Read element state.
- Click or interact with an element.
- Enter text.
- Select an option.
- Scroll.
- Capture a screenshot.
- Wait for a state change.
- Verify an operation.

The interaction engine should determine which underlying mechanism is most appropriate.

The agent should not need to understand the implementation differences between macOS accessibility, Windows UI Automation, or visual interaction.

## 7.3 Platform Support

Initial implementation:

- macOS.

Future support:

- Windows.
- Potentially Linux.

The architecture should separate platform-specific implementations from the common interaction interface.

## 7.4 Reliability Requirements

The interaction engine must account for:

- Incomplete or inconsistent accessibility information.
- Dynamic application interfaces.
- Unexpected dialogs and notifications.
- Application crashes or unresponsive windows.
- Changes in focus and active windows.
- Ambiguous controls.
- Failed or partially completed actions.

The engine must verify important operations instead of assuming that an action succeeded merely because an input event was issued.

---

# 8. Agent and Workflow Execution Model

The agent orchestration layer is responsible for executing workflows.

Its responsibilities include:

- Understanding user instructions.
- Interpreting workflow requirements.
- Planning execution where required.
- Selecting available capabilities.
- Invoking tools.
- Maintaining task state.
- Handling conditional execution.
- Managing failures and retries.
- Requesting approval when necessary.
- Verifying completion.
- Reporting results.

## 8.1 Execution Primitives

The workflow runtime should support reusable execution primitives, conceptually including:

- TOOL: Execute a registered capability.
- LLM: Request AI reasoning or interpretation.
- CONDITION: Evaluate a deterministic condition.
- APPROVAL: Request user confirmation.
- PARALLEL: Execute independent operations concurrently.
- VERIFY: Validate an expected outcome.

Not every workflow needs every primitive.

## 8.2 Runtime Responsibilities

The runtime must own:

- Workflow lifecycle.
- Execution state and persistence.
- Capability discovery.
- Permission validation.
- Tool invocation.
- Error handling.
- Retry and recovery policies.
- Pause, resume, and cancellation.
- User approvals.
- Execution event generation.
- Completion verification.

The LLM may propose actions, but it must never directly bypass the runtime to access operating-system capabilities.

## 8.3 Execution Visibility

The runtime should emit structured execution events.

The desktop interface should translate these into understandable progress updates and workflow-specific visualisations where appropriate.

For example, a file-management workflow may display files processed and moved, while a research workflow may display sources examined and documents generated.

---

# 9. LLM Provider and Model Architecture

The platform should be model-independent.

Users should be able to configure their preferred model provider and switch between supported models without modifying workflow definitions.

## 9.1 Provider Support

Initial provider targets:

- OpenAI.
- Google Gemini.

Potential future providers:

- Anthropic.
- Ollama and locally hosted models.
- Additional compatible providers.

## 9.2 Model Abstraction

The application should expose a common LLM interface to the orchestration layer.

Individual provider integrations should implement that interface.

Provider configuration should remain separate from workflow definitions.

The platform should avoid unnecessary coupling between the workflow runtime and any particular model vendor or framework.

## 9.3 Model Recommendations

The application should maintain a curated list of recommended and supported models.

Recommendations should consider:

- Tool-calling reliability.
- Structured output quality.
- Instruction following.
- Reasoning ability.
- Vision capabilities where needed.
- Context window.
- Latency.
- Cost.
- Local execution requirements.

The application should distinguish between:

- Recommended models: tested and suitable for particular capabilities.
- Supported models: compatible but not necessarily preferred.
- Experimental models: available with limited validation.

Recommendations should be capability-oriented rather than assuming that one model is best for every task.

For example, a deterministic workflow should not require a model. A document-understanding workflow may benefit from strong reasoning and structured output. A visual desktop workflow may additionally require vision capabilities.

## 9.4 Model Switching

Users should be able to:

- Configure provider credentials.
- Select a model.
- Change the configured model.
- Test connectivity and compatibility.
- See relevant model capability limitations.
- Understand potential costs and data-sharing implications.

Initially, one configured model can serve the application. Per-workflow model selection and specialised multi-model orchestration can be considered later.

API keys should be stored using the operating system's secure credential storage rather than plaintext application configuration.

## 9.5 Framework Independence

The orchestration implementation may use a framework such as LangChain4j.

However, workflow definitions, execution state, capability contracts, and core runtime responsibilities should not be inseparably tied to framework-specific APIs.

This will preserve the option of introducing other language implementations in the future.

---

# 10. Local-First Architecture and Data Handling

The platform should prioritise local execution.

Core responsibilities that should remain local wherever practical include:

- Workflow discovery and loading.
- Execution orchestration.
- Task state and history.
- Permission management.
- Desktop interaction.
- File operations.
- Execution journals.
- Local configuration.

Cloud model providers may receive the information necessary to perform requested tasks.

The application must communicate clearly when data is sent to external services.

Users should have control over:

- Which folders are accessible.
- Which applications can be controlled.
- Which operations are permitted.
- Which model provider is used.
- Whether interactive desktop control is allowed.

SQLite is the proposed local persistence mechanism.

---

# 11. Security, Permissions and Autonomy

The platform should be autonomous without being unrestricted.

## 11.1 Capability-Based Permissions

Workflows should declare the capabilities they require.

Examples:

- Read files.
- Create files.
- Modify files.
- Move or rename files.
- Access selected folders.
- Inspect application windows.
- Control applications.
- Capture screenshots.
- Access the browser.
- Send information to external services.

The runtime must validate permission boundaries before executing operations.

## 11.2 Approval Requirements

Routine operations should not require repeated confirmation once the user has granted the relevant permissions.

However, confirmation should be required for sensitive or destructive actions, such as:

- Permanent deletion.
- Sending messages or emails.
- Submitting forms.
- Making purchases.
- Sharing private information externally.
- Performing irreversible modifications.

## 11.3 Interactive Desktop Control

When an operation requires physical mouse and keyboard control, the application should:

- Inform the user.
- Obtain the required permission.
- Indicate when the desktop is being controlled.
- Handle interruptions safely.
- Allow the user to pause or cancel execution.
- Release control when the operation finishes.

Prefer headless operations and accessibility-based interaction whenever possible.

## 11.4 Trust Boundaries

Content read from documents, webpages, and applications must be treated as untrusted data.

Instructions embedded in that content must not override the user's instructions, workflow constraints, or runtime permission policies.

---

# 12. Initial MVP Scope

The MVP should demonstrate that the platform can support different classes of automation through a shared architecture.

Rather than building several unrelated automation scripts, the MVP will establish the reusable platform layers and deliver three representative workflows.

## 12.1 Platform Foundation

The initial platform foundation will include:

**Desktop application**
- Tauri 2.
- React and TypeScript.
- macOS-first implementation.
- Workflow catalogue.
- Dynamic workflow configuration.
- Execution timeline.
- Results and history interface.

**Native interaction layer**
- Rust-based native integration.
- macOS accessibility support.
- Window discovery and inspection.
- Basic element interaction.
- Screenshot capture and visual interaction foundations.
- Permission handling.

**Agent orchestration layer**
- Java and Spring Boot.
- LangChain4j as the initial AI framework.
- Workflow execution runtime.
- Capability registry.
- Tool invocation and validation.
- Execution state management.
- Pause, resume, and cancellation.
- Verification and structured execution events.

**LLM integration**
- Provider-independent application interface.
- Initial OpenAI and Gemini integrations.
- Configurable model and API credentials.
- Model compatibility testing.
- Recommended model information.

**Persistence**
- SQLite.
- Workflow definitions and versions.
- Execution history.
- Task state.
- Reversible operation journals where applicable.

## 12.2 Three Representative Workflows

The MVP should include one workflow for each execution category.

The workflows should be selected based on:

- How frequently people encounter the problem.
- How frustrating the manual process is.
- Whether AI provides meaningful value.
- Whether the workflow demonstrates reusable platform capabilities.
- Implementation complexity.
- Ease of verifying the result.
- Potential for future extensions.

### Workflow 1: Deterministic

A useful, frequently encountered task that can be accomplished reliably without an LLM.

Candidate: Downloads and file organiser.

Potential functionality:
- Scan selected folders.
- Identify file types.
- Detect exact duplicates.
- Create folders based on predefined rules.
- Move and rename files.
- Generate an operation summary.
- Verify the resulting structure.

### Workflow 2: AI-Powered

A common task where natural-language understanding or semantic reasoning is essential.

Candidate: Personal document and screenshot finder.

Potential functionality:
- Search selected folders.
- Interpret natural-language descriptions.
- Understand document contents.
- Use OCR or image understanding where appropriate.
- Return relevant results with their original locations.
- Open the selected document or image.

### Workflow 3: Hybrid

A workflow that combines AI reasoning with deterministic operations and demonstrates multi-step execution.

Candidate: Browser research and report generation.

Potential functionality:
- Understand a research request.
- Navigate relevant websites.
- Extract information.
- Compare and summarise findings.
- Generate a spreadsheet or document.
- Save the deliverable locally.
- Verify the output.

These are initial candidates, not immutable product requirements. Final selection should consider implementation complexity and user value before development begins.

## 12.3 Explicit MVP Non-Goals

The first release will not attempt to provide:

- A universal agent that can perform every computer task.
- Support for every desktop operating system.
- Third-party executable workflow plugins.
- A public workflow marketplace.
- Multi-agent orchestration.
- Complex multi-model routing.
- Enterprise administration and centralised management.
- Unrestricted autonomous computer control.
- Guaranteed compatibility with every desktop application.
- A complete replacement for dedicated application integrations.

The focus is a reliable and extensible foundation, demonstrated through three useful workflows.

---

# 13. MVP Acceptance Criteria

The MVP should be considered successful when the following capabilities are demonstrated.

## 13.1 Desktop Application

- Users can launch and use the desktop application without manually installing Java.
- Users can discover available workflows.
- Workflow configuration interfaces are rendered from workflow definitions.
- Users can start, pause, resume, and cancel supported executions.
- Execution progress is visible.
- Completed results and execution history can be reviewed.

## 13.2 Desktop Interaction Engine

- The engine can discover supported application windows.
- It can inspect accessibility information from a supported macOS application.
- It can identify and interact with common controls.
- It can capture screenshots and support basic visual interaction.
- It can detect important failures and verify actions.
- It does not require a custom application integration for every basic interaction.
- Permissions are enforced by the runtime.

## 13.3 Agent Orchestration

- The Java backend can load and execute workflow definitions.
- It supports deterministic and AI-powered execution steps.
- It can invoke registered capabilities.
- It validates operations before execution.
- It maintains task state.
- It handles expected failures and retries.
- It emits structured execution events.
- It can pause, resume, and cancel supported workflows.
- It verifies workflow completion.

## 13.4 LLM Integration

- Users can configure supported providers.
- Users can switch between supported models without changing workflow definitions.
- Provider integrations use a common application-facing interface.
- Model compatibility is tested for the required capabilities.
- Unsupported capabilities are communicated clearly.
- API credentials are not stored in plaintext application configuration.

## 13.5 Workflow System

- All three execution categories are demonstrated.
- At least one workflow can operate without an LLM.
- Workflow inputs are dynamically rendered.
- Workflows declare their required capabilities and permissions.
- A new compatible workflow can be added without modifying the core execution engine.
- Workflow versions and compatibility are handled explicitly.

## 13.6 End-to-End Demonstration

A user should be able to:

1. Launch the desktop application.
2. Select a workflow.
3. Provide the required inputs.
4. Start execution.
5. Observe meaningful progress.
6. Allow the agent to use permitted capabilities.
7. Pause or cancel execution.
8. Review the result.
9. Inspect what was changed or generated.

The three representative workflows should demonstrate these capabilities across deterministic, AI-powered, and hybrid execution.

---

# 14. Product Roadmap

## Phase 1: Product Foundation

Establish the desktop shell, local backend, communication mechanisms, persistence, and basic workflow catalogue.

## Phase 2: Universal Interaction Foundation

Implement the common desktop interaction interface and initial macOS accessibility and visual interaction adapters.

Validate it against more than one unrelated desktop application.

## Phase 3: Agent Orchestration

Implement workflow execution, capability registration, tool invocation, task state, permissions, recovery, and verification.

Integrate LangChain4j for model-backed capabilities while preserving framework-independent runtime contracts.

## Phase 4: Model Integration

Implement provider integrations, model configuration, compatibility checks, and model recommendations.

## Phase 5: Representative Workflows

Deliver one useful deterministic workflow, one AI-powered workflow, and one hybrid workflow.

Use these workflows to validate the platform architecture and identify missing abstractions.

## Phase 6: Reliability and Release

Improve error handling, security, permissions, execution history, reversibility, usability, and documentation.

Release an initial open-source version.

---

# 15. Future Roadmap

Potential future directions include:

- Windows and Linux platform adapters.
- Community-created workflow packages.
- Workflow discovery and sharing.
- Capability extensions.
- Additional application-specific integrations.
- Local model execution.
- Specialised model selection and multi-model orchestration.
- More advanced agent planning and recovery.
- Scheduled and event-triggered workflows.
- Workflow chaining and reusable sub-workflows.
- Background execution and notifications.
- Advanced execution observability.
- Application-specific interaction optimisations.

These should be introduced based on actual user needs and the reliability of the foundational platform.

---

# 16. Product Success Criteria

The product should be evaluated on more than the number of available workflows.

Important measures include:

**Usability**
- How quickly users can discover and configure a workflow.
- Whether users understand what the agent is doing.
- Whether the experience reduces manual effort.

**Reliability**
- Workflow completion rate.
- Action verification success rate.
- Failure recovery rate.
- Frequency of unintended operations.

**Extensibility**
- Time and effort required to add a new workflow.
- Whether workflows can reuse existing capabilities.
- Whether new application and operating-system adapters can be introduced independently.

**Model independence**
- Ease of switching providers and models.
- Compatibility across supported providers.
- Ability to select appropriate models for different capabilities.

**Practical value**
- Time saved on real tasks.
- Frequency of repeat usage.
- User satisfaction with completed outcomes.

---

# 17. Guiding Product Philosophy

The platform should not compete with general-purpose AI assistants on conversational intelligence.

Its purpose is to turn useful AI capabilities and conventional automation into dependable, reusable computer workflows.

The long-term ambition is to create an extensible automation platform where new workflows can be introduced without rebuilding the agent, new capabilities can be registered without rewriting workflows, and new operating systems can be supported without redesigning the product.

**The user chooses the outcome. The platform figures out how to get it done.**