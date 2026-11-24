package at.htl.smartseat.simulator;

import java.util.List;

public final class Redactor {
    private final List<String> secrets;

    public Redactor(SecretConfig config) {
        this.secrets = List.copyOf(config.redactionValues());
    }

    public String sanitize(String input) {
        if (input == null) return null;
        String result = input;
        for (String secret : secrets) {
            if (!secret.isEmpty()) result = result.replace(secret, "<redacted>");
        }
        return result;
    }

    public Throwable sanitize(Throwable error) {
        return new RuntimeException(sanitize(error == null ? "unknown failure" : error.getMessage()));
    }
}
