package com.upc.computer.assistant.v2.action;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

class AgentActionExecutionArchitectureTest {

    @Test
    void confirmedExecutionMustRunInsideRollbackEnabledTransaction() throws Exception {
        Method execute = AgentActionExecutionService.class.getMethod("execute", AgentActionPlan.class,
                com.upc.computer.dto.LoginResponse.class);
        Transactional transactional = execute.getAnnotation(Transactional.class);

        assertThat(transactional).isNotNull();
        assertThat(transactional.rollbackFor()).contains(Exception.class);
    }
}
