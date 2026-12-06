package com.upc.computer.training.graph;
import com.upc.computer.assistant.v2.tools.graphexport.GraphExportService;
import com.upc.computer.training.security.TrainingIdentity;
import com.upc.computer.dto.LoginResponse;
import com.upc.computer.common.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class TrainingGraphControllerTest {
    @Test void permissionsAndExplicitScopeAreCheckedBeforeEitherDatabase(){
        var identity=mock(TrainingIdentity.class);var exports=mock(GraphExportService.class);var graphs=mock(TrainingGraphReader.class);var db=mock(JdbcTemplate.class);var session=new LoginResponse();session.setRoleCode("OPERATOR");when(identity.requireCurrent()).thenReturn(session);
        var api=new TrainingGraphController(identity,exports,graphs,db,"1");assertThatThrownBy(api::samples).isInstanceOf(BusinessException.class);assertThatThrownBy(()->api.graph("1")).isInstanceOf(BusinessException.class);
        session.setRoleCode("MANAGER");assertThatThrownBy(()->api.graph("2")).isInstanceOf(BusinessException.class);assertThatThrownBy(()->api.export("1")).isInstanceOf(BusinessException.class);verifyNoInteractions(exports,graphs,db);
    }
}
