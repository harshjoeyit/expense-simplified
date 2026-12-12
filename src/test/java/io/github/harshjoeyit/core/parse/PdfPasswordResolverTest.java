package io.github.harshjoeyit.core.parse;

import io.github.harshjoeyit.core.model.StatementType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PdfPasswordResolverTest {

    private final PdfPasswordResolver resolver = new PdfPasswordResolver();

    @Test
    void resolveCandidates_forHdfcCc_prioritizesUpperFirst4PlusDdmmAndLast4() {
        List<String> candidates = resolver.resolveCandidates(
                StatementType.HDFC_CC, "Harshit Gangwar", "15-08-1995", "XXX1234"
        );

        assertThat(candidates).containsExactly("HARS1508", "HARS1234", "hars1508");
    }

    @Test
    void resolveCandidates_forBobAccAndIciciCc_prioritizesLowerFirst4PlusDdmm() {
        assertThat(resolver.resolveCandidates(StatementType.BOB_ACC, "Harshit Gangwar", "15-08-1995", null))
                .containsExactly("hars1508", "HARS1508");

        assertThat(resolver.resolveCandidates(StatementType.ICICI_CC, "Harshit Gangwar", "15-08-1995", null))
                .containsExactly("hars1508", "HARS1508");
    }

    @Test
    void resolveCandidates_whenDobMissing_stillUsesLast4ForHdfcCc() {
        List<String> candidates = resolver.resolveCandidates(
                StatementType.HDFC_CC, "Harshit Gangwar", null, "****9876"
        );

        assertThat(candidates).containsExactly("HARS9876");
    }

    @Test
    void resolveCandidates_forScapiaCc_returnsEmptyList() {
        List<String> candidates = resolver.resolveCandidates(
                StatementType.SCAPIA_CC, "Harshit Gangwar", "15-08-1995", "1234"
        );

        assertThat(candidates).isEmpty();
    }
}
