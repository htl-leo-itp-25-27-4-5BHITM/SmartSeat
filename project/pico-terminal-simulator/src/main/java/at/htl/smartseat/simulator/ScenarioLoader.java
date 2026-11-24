package at.htl.smartseat.simulator;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class ScenarioLoader {
    public String load(String nameOrPath) throws IOException {
        if (nameOrPath == null || nameOrPath.isBlank()) throw new IOException("scenario is missing");
        String resourceName = nameOrPath.endsWith(".scenario") ? nameOrPath : nameOrPath + ".scenario";
        try (InputStream stream = ScenarioLoader.class.getResourceAsStream("/scenarios/" + resourceName)) {
            if (stream != null) return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        return Files.readString(Path.of(nameOrPath), StandardCharsets.UTF_8);
    }
}
