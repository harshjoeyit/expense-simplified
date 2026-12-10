package io.github.harshjoeyit.core.parse.bob.narration;

import io.github.harshjoeyit.core.parse.exception.MalformedNarrationException;
import io.github.harshjoeyit.core.parse.model.NarrationParseResult;
import io.github.harshjoeyit.core.parse.model.NarrationType;
import io.github.harshjoeyit.core.parse.model.TxnMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BobAchNarrationParserTest {

    private BobAchNarrationParser parser;

    @BeforeEach
    void setUp() {
        parser = new BobAchNarrationParser();
    }

    @Test
    void parse_achCrNarration_extractsCounterpartyAndReference() {
        NarrationParseResult result = parser.parse("ACHCR/ACMEINSURANCE/1234567890/999000111222");

        assertThat(result.getNarrationType()).isEqualTo(NarrationType.TP);
        assertThat(result.getTxnMode()).isEqualTo(TxnMode.TP);
        assertThat(result.getCounterparty()).isEqualTo("ACMEINSURANCE");
        assertThat(result.getBankReference()).isEqualTo("999000111222");
        assertThat(result.getCounterpartyId()).isNull();
        assertThat(result.getUserComment()).isNull();
    }

    @Test
    void parse_malformedAchNarration_throwsMalformedNarrationException() {
        assertThatThrownBy(() -> parser.parse("ACHCR/ACMEINSURANCE"))
                .isInstanceOf(MalformedNarrationException.class);
    }
}
