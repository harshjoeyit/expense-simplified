package io.github.harshjoeyit.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "spring.shell.interactive.enabled=false"
})
@ActiveProfiles("dev")
@TestExecutionListeners(listeners = {
        DependencyInjectionTestExecutionListener.class
})
class DevProfileDatabaseTest {

    @Value("${spring.datasource.url}")
    private String datasourceUrl;

    @Test
    void devProfile_usesLocalDevDatabase() {
        assertThat(datasourceUrl).contains("./expense-simplified-dev.db");
    }
}
