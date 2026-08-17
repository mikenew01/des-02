package br.com.itau.balance.api.exception;

public final class DependencyUnavailableException extends ApiException {
    private final String dependency;

    public DependencyUnavailableException(String dependency, Throwable cause) {
        super(ProblemType.DEPENDENCY_UNAVAILABLE, cause);
        this.dependency = dependency;
    }

    public String dependency() {
        return dependency;
    }
}
