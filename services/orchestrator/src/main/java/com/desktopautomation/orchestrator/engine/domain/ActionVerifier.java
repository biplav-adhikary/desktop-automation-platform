package com.desktopautomation.orchestrator.engine.domain;

import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityInvokeResponse;
import java.util.Map;
import java.util.function.Predicate;
import org.springframework.stereotype.Service;

/** Evaluates observable post-action evidence rather than assuming command success. */
@Service
public class ActionVerifier {

    public record VerificationResult(boolean verified, String detail) {}

    public VerificationResult verify(
            CapabilityInvokeResponse response, Predicate<Map<String, Object>> evidenceCheck) {
        if (response == null || !response.isSuccess()) {
            String errMsg =
                    response != null && response.error() != null
                            ? response.error().message()
                            : "Capability invocation did not succeed.";
            return new VerificationResult(false, errMsg);
        }

        if (evidenceCheck == null) {
            return new VerificationResult(
                    true, "Capability completed without additional predicate.");
        }

        Map<String, Object> evidence = response.evidence() != null ? response.evidence() : Map.of();
        if (evidenceCheck.test(evidence)) {
            return new VerificationResult(true, "Post-action evidence verified.");
        }
        return new VerificationResult(
                false, "Post-action observation did not satisfy expected verification criteria.");
    }
}
