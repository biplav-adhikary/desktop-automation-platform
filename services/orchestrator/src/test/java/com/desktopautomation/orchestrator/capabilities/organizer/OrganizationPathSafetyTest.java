package com.desktopautomation.orchestrator.capabilities.organizer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.desktopautomation.orchestrator.engine.domain.CapabilityPolicyValidator;
import org.junit.jupiter.api.Test;

class OrganizationPathSafetyTest {

    @Test
    void rejectsWindowsReservedFolderNamesAndStripsTrailingDots() {
        assertThat(OrganizationPathSafety.isWindowsReservedName("CON")).isTrue();
        assertThat(OrganizationPathSafety.isWindowsReservedName("nul.txt")).isTrue();
        assertThat(OrganizationPathSafety.isWindowsReservedName("com1")).isTrue();
        assertThat(OrganizationPathSafety.isWindowsReservedName("lpt9.pdf")).isTrue();
        assertThat(OrganizationPathSafety.isWindowsReservedName("Contracts")).isFalse();

        assertThatThrownBy(
                        () -> OrganizationPathSafety.sanitizeRelativeFolderPath("Finance/CON", 3))
                .isInstanceOf(CapabilityPolicyValidator.PolicyViolationException.class);
        assertThatThrownBy(() -> OrganizationPathSafety.sanitizeRelativeFolderPath("NUL.tmp", 3))
                .isInstanceOf(CapabilityPolicyValidator.PolicyViolationException.class);

        assertThat(OrganizationPathSafety.sanitizeRelativeFolderPath("Reports./Q4 ", 3))
                .isEqualTo("Reports/Q4");
    }

    @Test
    void sanitizesReservedAndTrailingDotFilenamesWhilePreservingExtension() {
        assertThat(OrganizationPathSafety.sanitizeTargetFileName("CON.pdf", "doc.pdf"))
                .isEqualTo("CON_file.pdf");
        assertThat(OrganizationPathSafety.sanitizeTargetFileName("NUL", "notes.txt"))
                .isEqualTo("NUL_file.txt");
        assertThat(OrganizationPathSafety.sanitizeTargetFileName("Budget.. ", "old.xlsx"))
                .isEqualTo("Budget.xlsx");
    }
}
