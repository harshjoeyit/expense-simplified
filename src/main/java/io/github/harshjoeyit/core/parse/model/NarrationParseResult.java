package io.github.harshjoeyit.core.parse.model;

import io.github.harshjoeyit.core.model.CounterpartyType;
import io.github.harshjoeyit.core.model.TxnMode;
import lombok.*;

import java.time.LocalTime;

@Builder
@Data
public class NarrationParseResult {
    private NarrationType narrationType; // UPI/IMS/TP
    private TxnMode txnMode;
    private String counterparty;
    private String counterpartyId;
    private CounterpartyType counterpartyType;
    private String userComment;
    private String bankReference;
    // Populated only when the bank narration embeds time-of-day (e.g. BoB UPI); null otherwise
    private LocalTime transactionTime;
}
