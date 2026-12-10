package io.github.harshjoeyit.core.parse.bob.narration;

import io.github.harshjoeyit.core.parse.NarrationTooling;
import io.github.harshjoeyit.core.parse.exception.MalformedNarrationException;
import io.github.harshjoeyit.core.parse.model.NarrationParseResult;
import io.github.harshjoeyit.core.parse.model.NarrationType;
import io.github.harshjoeyit.core.parse.model.TxnMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BobUpiNarrationParserTest {

    private BobUpiNarrationParser parser;

    @BeforeEach
    void setUp() {
        parser = new BobUpiNarrationParser(new NarrationTooling());
    }

    @Test
    void canParse_checksUpiSlashPrefix() {
        assertThat(parser.canParse("UPI/100000000001/22:08:10/UPI/amazon@rapl/Sample note")).isTrue();
        assertThat(parser.canParse("ACHCR/ACMEINSURANCE/1234567890/999000111222")).isFalse();
        assertThat(parser.canParse(null)).isFalse();
    }

    @Test
    void parse_validNarrationWithTruncatedComment_extractsUpiIdAndRemainingComment() {
        String narration = "UPI/100000000002/18:24:49/UPI/9000000001-2@axl/mi";

        NarrationParseResult result = parser.parse(narration);

        assertThat(result.getNarrationType()).isEqualTo(NarrationType.UPI);
        assertThat(result.getTxnMode()).isEqualTo(TxnMode.UPI);
        assertThat(result.getCounterparty()).isEqualTo("9000000001-2@axl");
        assertThat(result.getCounterpartyId()).isEqualTo("9000000001-2@axl");
        assertThat(result.getCounterpartyType()).isNull();
        assertThat(result.getBankReference()).isEqualTo("100000000002");
        assertThat(result.getUserComment()).isEqualTo("mi");
        assertThat(result.getTransactionTime()).isEqualTo(LocalTime.of(18, 24, 49));
    }

    @Test
    void parse_commentContainingSlash_preservesFullRemainingComment() {
        String narration = "UPI/100000000002/18:24:49/UPI/9000000001-2@axl/lunch/tea";

        NarrationParseResult result = parser.parse(narration);

        assertThat(result.getUserComment()).isEqualTo("lunch/tea");
    }

    @Test
    void parse_validNarrationWithTrailingSlashAndEmptyComment_leavesUserCommentNull() {
        String narration = "UPI/100000000003/09:58:21/UPI/9000000002@yescred/";

        NarrationParseResult result = parser.parse(narration);

        assertThat(result.getCounterparty()).isEqualTo("9000000002@yescred");
        assertThat(result.getCounterpartyId()).isEqualTo("9000000002@yescred");
        assertThat(result.getUserComment()).isNull();
    }

    @Test
    void parse_truncatedUpiIdWithTwoLetterHandle_matchesSameHdfcRegex() {
        String narration = "UPI/100000000004/18:59:56/UPI/sample.user-1@ok";

        NarrationParseResult result = parser.parse(narration);

        assertThat(result.getCounterparty()).isEqualTo("sample.user-1@ok");
        assertThat(result.getCounterpartyId()).isEqualTo("sample.user-1@ok");
        assertThat(result.getUserComment()).isNull();
        assertThat(result.getBankReference()).isEqualTo("100000000004");
        assertThat(result.getTransactionTime()).isEqualTo(LocalTime.of(18, 59, 56));
    }

    @Test
    void parse_severelyTruncatedUpiId_throwsMalformedNarrationException() {
        assertThatThrownBy(() -> parser.parse("UPI/100000000004/18:59:56/UPI/sample.user-1@o"))
                .isInstanceOf(MalformedNarrationException.class)
                .hasMessageContaining("UPI ID");

        assertThatThrownBy(() -> parser.parse("UPI/100000000004/18:59:56/UPI/sample.user-1@"))
                .isInstanceOf(MalformedNarrationException.class);

        assertThatThrownBy(() -> parser.parse("UPI/100000000004/18:59:56/UPI/sample.user-1"))
                .isInstanceOf(MalformedNarrationException.class);
    }

    @Test
    void parse_truncatedBeforeUpiId_throwsMalformedNarrationException() {
        assertThatThrownBy(() -> parser.parse("UPI/100000000004/18:59:56/UPI"))
                .isInstanceOf(MalformedNarrationException.class);
    }
}
