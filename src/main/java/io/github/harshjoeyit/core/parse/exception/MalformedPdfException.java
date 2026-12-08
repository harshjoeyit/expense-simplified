package io.github.harshjoeyit.core.parse.exception;

public class MalformedPdfException extends RuntimeException {
    public MalformedPdfException(String message) {
        super(message);
    }

    public MalformedPdfException(String message, Throwable cause) {
        super(message, cause);
    }
}
