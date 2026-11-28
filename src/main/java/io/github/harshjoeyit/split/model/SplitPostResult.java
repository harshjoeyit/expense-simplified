package io.github.harshjoeyit.split.model;

public record SplitPostResult(Long splitId, TransactionSplit split, Status status) {
    public enum Status {
        SUCCESS,
        ALREADY_POSTED,
        NOT_FOUND
    }
}
