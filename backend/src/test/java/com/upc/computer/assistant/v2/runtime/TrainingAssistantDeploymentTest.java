package com.upc.computer.assistant.v2.runtime;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
class TrainingAssistantDeploymentTest {
    @Test void originalDatabaseAndMissingIsolationAreRejectedBeforeAnyNetworkConnection(){
        assertThatThrownBy(()->TrainingAssistantMain.validate(Map.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->TrainingAssistantMain.validate(Map.of("MES_TRAINING_PROJECT","mes-training-20261130","MES_AGENT_JDBC_URL","jdbc:mysql://mysql-primary:3306/display_manufacturing","MES_AGENT_JDBC_USER","mes_training_read"))).isInstanceOf(IllegalArgumentException.class);
    }
}
