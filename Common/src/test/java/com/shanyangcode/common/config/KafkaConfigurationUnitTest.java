package com.shanyangcode.common.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class KafkaConfigurationUnitTest {
    @Test
    @SuppressWarnings("unchecked")
    void allMessagingServicesShareDefaultAndEnvironmentOverride() throws Exception {
        Path root = Path.of(System.getProperty("im.projectRoot"));
        for (String module : new String[]{"UserService", "RealTimeService", "OfflineDataService", "RedPacketService"}) {
            try (var input = Files.newInputStream(root.resolve(module+"/src/main/resources/application.yml"))) {
                Map<String, Object> config = new Yaml(new SafeConstructor(new LoaderOptions())).load(input);
                Map<String, Object> spring = (Map<String, Object>) config.get("spring");
                Map<String, Object> kafka = (Map<String, Object>) spring.get("kafka");
                String bootstrap = (String) kafka.get("bootstrap-servers");
                MockEnvironment env = new MockEnvironment();
                assertEquals("127.0.0.1:9092", env.resolveRequiredPlaceholders(bootstrap), module);
                env.withProperty("KAFKA_BOOTSTRAP_SERVERS", "broker.example.invalid:29092");
                assertEquals("broker.example.invalid:29092", env.resolveRequiredPlaceholders(bootstrap), module);
            }
        }
    }
}
