package at.htl.smartseat.simulator;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Owns credential values and deliberately never renders them. */
public final class SecretConfig implements AutoCloseable {
    private final char[] username;
    private final char[] password;

    public SecretConfig(String username, String password) {
        this.username = copy(username);
        this.password = copy(password);
    }

    private static char[] copy(String value) {
        return value == null || value.isEmpty() ? new char[0] : value.toCharArray();
    }

    public boolean anonymous() {
        return username.length == 0 && password.length == 0;
    }

    String usernameValue() {
        return username.length == 0 ? null : new String(username);
    }

    char[] passwordValue() {
        return password.length == 0 ? null : password.clone();
    }

    List<String> redactionValues() {
        List<String> values = new ArrayList<>();
        if (username.length > 0) values.add(new String(username));
        if (password.length > 0) values.add(new String(password));
        return values;
    }

    @Override
    public String toString() {
        return anonymous() ? "credentials=anonymous" : "credentials=<redacted>";
    }

    @Override
    public void close() {
        Arrays.fill(username, '\0');
        Arrays.fill(password, '\0');
    }
}
