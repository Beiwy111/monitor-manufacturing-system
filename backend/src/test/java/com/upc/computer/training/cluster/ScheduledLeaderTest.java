package com.upc.computer.training.cluster;
import org.junit.jupiter.api.Test;
import org.aspectj.lang.ProceedingJoinPoint;
import javax.sql.DataSource;
import java.sql.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
class ScheduledLeaderTest {
    @Test void aLeaderRetainsItsDatabaseSessionBetweenTicksAndReleasesAtShutdown()throws Throwable{
        DataSource db=mock(DataSource.class);Connection c=mock(Connection.class);PreparedStatement statement=mock(PreparedStatement.class);ResultSet row=mock(ResultSet.class);when(db.getConnection()).thenReturn(c);when(c.prepareStatement(anyString())).thenReturn(statement);when(statement.executeQuery()).thenReturn(row);when(row.next()).thenReturn(true);when(row.getInt(1)).thenReturn(1);when(c.isValid(1)).thenReturn(true);
        var leader=new ScheduledLeader(db);ProceedingJoinPoint job=mock(ProceedingJoinPoint.class);when(job.proceed()).thenReturn("ran");assertThat(leader.run(job)).isEqualTo("ran");assertThat(leader.run(job)).isEqualTo("ran");verify(db,times(1)).getConnection();verify(c,never()).close();leader.close();verify(c).close();
    }
}
