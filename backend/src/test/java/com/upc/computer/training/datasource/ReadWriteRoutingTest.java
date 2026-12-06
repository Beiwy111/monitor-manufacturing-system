package com.upc.computer.training.datasource;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import javax.sql.DataSource;
import java.sql.Connection;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class ReadWriteRoutingTest {
    static class History {
        @ReadReplica public String read(){return ReadRoute.current();}
        @ReadReplica public String failed(){throw new IllegalStateException("fixture");}
        @ReadReplica public String async()throws Exception{return java.util.concurrent.CompletableFuture.supplyAsync(ReadRoute::current).get();}
    }
    @Test void explicitHistoryUsesReplicaButWriteTransactionAndAsyncStayPrimary()throws Exception{
        DataSource data=mock(DataSource.class);Connection connection=mock(Connection.class);when(data.getConnection()).thenReturn(connection);when(connection.getAutoCommit()).thenReturn(true);
        var tx=new DataSourceTransactionManager(data);var factory=new AspectJProxyFactory(new History());factory.addAspect(new ReadReplicaAspect(tx,()->true));History history=factory.getProxy();
        assertThat(history.read()).isEqualTo("replica");assertThat(ReadRoute.current()).isEqualTo("primary");
        String nested=new TransactionTemplate(tx).execute(s->history.read());assertThat(nested).isEqualTo("primary");
        assertThat(history.async()).isEqualTo("primary");
        assertThatThrownBy(history::failed).isInstanceOf(IllegalStateException.class);assertThat(ReadRoute.current()).isEqualTo("primary");
    }
    @Test void unhealthyReplicaFallsBackBeforeOpeningReadTransaction()throws Exception{
        DataSource data=mock(DataSource.class);Connection connection=mock(Connection.class);when(data.getConnection()).thenReturn(connection);when(connection.getAutoCommit()).thenReturn(true);
        var factory=new AspectJProxyFactory(new History());factory.addAspect(new ReadReplicaAspect(new DataSourceTransactionManager(data),()->false));History history=factory.getProxy();assertThat(history.read()).isEqualTo("primary");
    }
}
