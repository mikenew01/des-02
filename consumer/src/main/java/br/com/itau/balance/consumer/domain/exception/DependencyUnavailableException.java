package br.com.itau.balance.consumer.domain.exception;

public class DependencyUnavailableException extends RuntimeException {
    private final String dependency;

    public DependencyUnavailableException(String dependency, String message, Throwable cause) {
        super("[" + dependency + "] " + message, cause);
        this.dependency = dependency;
    }

    public String dependency() {
        return dependency;
    }
}
