package io.github.harshjoeyit.core.parse.exception;

public class PdfPasswordException extends RuntimeException {

    private final boolean incorrectPassword;

    public PdfPasswordException(String message, boolean incorrectPassword) {
        super(message);
        this.incorrectPassword = incorrectPassword;
    }

    public PdfPasswordException(String message, boolean incorrectPassword, Throwable cause) {
        super(message, cause);
        this.incorrectPassword = incorrectPassword;
    }

    public boolean isIncorrectPassword() {
        return incorrectPassword;
    }
}
