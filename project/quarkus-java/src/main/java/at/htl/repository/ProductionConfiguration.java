package at.htl.repository;

import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import org.eclipse.microprofile.config.ConfigProvider;

import java.util.List;

@ApplicationScoped
public class ProductionConfiguration {
    void verifyRequiredSettings(@Observes @Priority(50) StartupEvent startup) {
        if (LaunchMode.current() != LaunchMode.NORMAL) {
            return;
        }
        var config = ConfigProvider.getConfig();
        for (String key : List.of("SMARTSEAT_DB_URL", "SMARTSEAT_DB_USER", "SMARTSEAT_DB_PASSWORD",
                "SMARTSEAT_MQTT_HOST", "SMARTSEAT_MQTT_USER", "SMARTSEAT_MQTT_PASSWORD")) {
            if (config.getOptionalValue(key, String.class).filter(value -> !value.isBlank()).isEmpty()) {
                throw new IllegalStateException("Missing required setting " + key);
            }
        }
    }
}
