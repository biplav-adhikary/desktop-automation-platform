package com.desktopautomation.orchestrator.platform.aot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import org.junit.jupiter.api.Test;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates;

/**
 * Guards GraalVM AOT native-image hint registrations so package refactors cannot silently break
 * string-referenced private JSON envelope classes.
 */
class OrchestratorRuntimeHintsTest {

    @Test
    void allPrivateEnvelopeClassNamesResolveOnClasspath() {
        assertThat(OrchestratorRuntimeHints.PRIVATE_JSON_ENVELOPE_TYPES).isNotEmpty();

        for (String fqcn : OrchestratorRuntimeHints.PRIVATE_JSON_ENVELOPE_TYPES) {
            assertThatCode(() -> Class.forName(fqcn))
                    .as("Registered AOT private JSON envelope '%s' must exist on classpath", fqcn)
                    .doesNotThrowAnyException();
        }
    }

    @Test
    void registerHintsRegistersPrivateEnvelopesAndResources() throws ClassNotFoundException {
        RuntimeHints hints = new RuntimeHints();
        new OrchestratorRuntimeHints().registerHints(hints, getClass().getClassLoader());

        for (String fqcn : OrchestratorRuntimeHints.PRIVATE_JSON_ENVELOPE_TYPES) {
            Class<?> envelopeType = Class.forName(fqcn);
            assertThat(RuntimeHintsPredicates.reflection().onType(envelopeType)).accepts(hints);
        }

        assertThat(RuntimeHintsPredicates.resource().forResource("db/migration/V1__test.sql"))
                .accepts(hints);
        assertThat(RuntimeHintsPredicates.resource().forResource("application.yml")).accepts(hints);
    }
}
