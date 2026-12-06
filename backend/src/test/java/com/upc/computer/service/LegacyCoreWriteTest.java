package com.upc.computer.service;

import com.upc.computer.common.BusinessException;
import com.upc.computer.controller.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import java.lang.reflect.*;
import java.util.stream.Stream;
import static org.assertj.core.api.Assertions.*;

class LegacyCoreWriteTest {
    static Stream<Method> retired() {
        return Stream.concat(Stream.of(ProductionController.class.getMethods()).filter(m ->
                m.getName().matches("(insert|update|delete)(Plan|PlanItem|WorkOrder|Dispatch|Report|Progress)")),
                Stream.of(MaterialController.class.getMethods()).filter(m -> m.getName().matches("(insert|update|delete)(Inventory|Transaction)")));
    }
    @ParameterizedTest @MethodSource("retired") void rawCoreWriterDoesNotTouchAMapper(Method m) throws Exception {
        Object service=m.getDeclaringClass().getConstructor().newInstance();
        Object arg=m.getParameterTypes()[0]==Long.class?1L:m.getParameterTypes()[0].getConstructor().newInstance();
        assertThatThrownBy(() -> {try {m.invoke(service,arg);} catch(InvocationTargetException e){throw e.getCause();}})
                .isInstanceOf(BusinessException.class).hasMessageContaining("业务流程");
    }
}
