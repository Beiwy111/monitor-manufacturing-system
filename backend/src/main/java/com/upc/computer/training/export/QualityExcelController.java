package com.upc.computer.training.export;
import com.upc.computer.common.BusinessException;
import com.upc.computer.training.security.TrainingIdentity;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;
@RestController @ConditionalOnProperty(name="mes.training.exports.enabled",havingValue="true")
public class QualityExcelController {
    private final TrainingIdentity identity;private final QualityExcelExporter exporter;
    public QualityExcelController(TrainingIdentity identity,QualityExcelExporter exporter){this.identity=identity;this.exporter=exporter;}
    @GetMapping("/training/quality/export") public ResponseEntity<byte[]> export(@RequestParam long inspectionId){
        var actor=identity.requireCurrent();if(!Set.of("ADMIN","MANAGER","QC").contains(actor.getRoleCode().toUpperCase(Locale.ROOT)))throw new BusinessException(403,"当前角色无权导出质检记录");
        byte[] file=exporter.export(inspectionId);return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=inspection-"+inspectionId+".xlsx").cacheControl(CacheControl.noStore()).body(file);
    }
}
