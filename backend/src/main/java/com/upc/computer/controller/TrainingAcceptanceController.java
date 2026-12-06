package com.upc.computer.controller;
import com.upc.computer.common.*;
import com.upc.computer.training.security.TrainingIdentity;
import com.upc.computer.service.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import javax.sql.DataSource;
import java.util.*;
/** Bounded, admin-only acceptance probes, absent unless explicitly enabled in the lab. */
@RestController @RequestMapping("/training/acceptance")
@ConditionalOnProperty(name="mes.training.acceptance.enabled",havingValue="true")
public class TrainingAcceptanceController {
    private final TrainingIdentity identity;private final MesRuntimeStore runtime;private final TransactionTemplate tx;private final DataSource db;
    private final ChatImageMemory images=new ChatImageMemory();
    @org.springframework.beans.factory.annotation.Autowired(required=false) private com.upc.computer.training.cluster.ScheduledLeader scheduler;
    @org.springframework.beans.factory.annotation.Autowired(required=false) private com.upc.computer.training.events.TrainingEvents events;
    @GetMapping("/leader-status") public Result<?> leaderStatus(){admin();return Result.success(Map.of("leader",scheduler!=null&&scheduler.isLeader()));}
    public TrainingAcceptanceController(TrainingIdentity identity,MesRuntimeStore runtime,PlatformTransactionManager tx,DataSource db){this.identity=identity;this.runtime=runtime;this.tx=new TransactionTemplate(tx);this.db=db;}
    private com.upc.computer.dto.LoginResponse admin(){var actor=identity.requireCurrent();if(!"ADMIN".equalsIgnoreCase(actor.getRoleCode()))throw new BusinessException(403,"仅管理员可进行实训验收");return actor;}
    private String marker(String value){if(value==null||!value.matches("[a-f0-9-]{36}"))throw new BusinessException(400,"验收标识无效");return value;}
    @PostMapping("/image") public Result<?> image(@RequestParam MultipartFile file,@RequestParam String sessionId)throws Exception{
        var actor=admin();marker(sessionId);if(file.isEmpty()||file.getSize()>1024*1024)throw new BusinessException(400,"验收图片限定1MB");byte[] bytes=file.getBytes();try(var in=new java.io.ByteArrayInputStream(bytes)){if(javax.imageio.ImageIO.read(in)==null)throw new BusinessException(400,"图片无效");}
        return Result.success(Map.of("imageRef",images.save(actor.getUserId(),sessionId,bytes,"png",null,Map.of())));
    }
    @PostMapping("/runtime/{marker}") public Result<?> runtime(@PathVariable String marker){admin();String key="training-probe:"+marker(marker);
        for(int attempt=1;attempt<=4;attempt++){
            try{int current=attempt;tx.executeWithoutResult(status->{var state=runtime.load();try{Thread.sleep(120);}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}state.getExtras().put(key,new LinkedHashMap<>(Map.of("fixture",true)));runtime.save(state);});return Result.success(Map.of("attempts",current,"key",key));}
            catch(CoreRuntimeVersionConflict|org.springframework.dao.ConcurrencyFailureException retry){if(attempt==4)throw retry;}
        }throw new IllegalStateException();
    }
    @PostMapping("/rollback/{marker}") public Result<?> rollback(@PathVariable String marker){admin();String id=marker(marker);tx.executeWithoutResult(status->{var state=runtime.load();state.getExtras().put("training-probe:"+id,new LinkedHashMap<>(Map.of("fixture",true)));runtime.save(state);events.notice("production.reported",id,"MANAGER","","验收回滚","验收回滚","/production/work-order","report",Map.of());status.setRollbackOnly();});return Result.success(Map.of("rolledBack",true));}
    @DeleteMapping("/runtime/{marker}") public Result<?> cleanup(@PathVariable String marker){admin();String key="training-probe:"+marker(marker);tx.executeWithoutResult(status->{var state=runtime.load();if(state.getExtras().containsKey(key)){state.getExtras().remove(key);runtime.save(state);}});return Result.success();}
    @PostMapping("/leader/{marker}") public Result<?> leader(@PathVariable String marker)throws Exception{
        admin();String key="mes-probe:"+marker(marker);try(var c=db.getConnection();var acquire=c.prepareStatement("SELECT GET_LOCK(?,0)")){acquire.setString(1,key);try(var row=acquire.executeQuery()){if(!row.next()||row.getInt(1)!=1)return Result.success(Map.of("executed",false));}try{Thread.sleep(750);return Result.success(Map.of("executed",true));}finally{try(var release=c.prepareStatement("SELECT RELEASE_LOCK(?)")){release.setString(1,key);release.execute();}}}
    }
    @GetMapping(value="/hold",produces="text/event-stream") public org.springframework.http.ResponseEntity<org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody> hold(){admin();return org.springframework.http.ResponseEntity.ok().header("Cache-Control","no-store").header("X-Accel-Buffering","no").body(out->{out.write("data: opened\n\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));out.flush();try{Thread.sleep(1800);}catch(InterruptedException e){Thread.currentThread().interrupt();}out.write("data: closed\n\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));out.flush();});}
}
