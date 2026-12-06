package com.upc.computer.assistant.v2.runtime;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class QualityA2aRuntimeTest {
    @Test void disabledIntegrationDoesNotRequireNewCredentialsOrBindPorts()throws Exception{
        try(var runtime=QualityA2aRuntime.start(Map.of(),null)){assertFalse(runtime.enabled());}
    }
    @Test void enablingWithPartialConfigurationFailsWithoutPrintingSecrets(){
        var failure=assertThrows(IllegalArgumentException.class,()->QualityA2aRuntime.start(Map.of("MES_QUALITY_A2A_ENABLED","true","MES_QUALITY_A2A_TOKEN","private"),null));
        assertFalse(failure.getMessage().contains("private"));
    }
}
