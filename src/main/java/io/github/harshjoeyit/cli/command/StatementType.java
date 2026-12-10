package io.github.harshjoeyit.cli.command;

import lombok.Getter;

@Getter
public enum StatementType {
    HDFC_ACC("HDFC Bank Account"),
    HDFC_CC("HDFC Credit Card"),
    SCAPIA_CC("Scapia Credit Card"),
    ICICI_CC("ICICI Credit Card"),
    BOB_ACC("Bank of Baroda Account");

    private final String description;

    StatementType(String description) {
        this.description = description;
    }

    public String getDisplayLabel() {
        return description + " (" + name() + ")";
    }
}
