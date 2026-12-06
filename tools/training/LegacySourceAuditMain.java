import com.fasterxml.jackson.databind.*;
import com.upc.computer.entity.*;
import com.upc.computer.service.LegacyInboundEvidence;
import java.nio.file.*;
import java.util.*;

/** Reads a local read-only export; uses the exact production proof implementation. */
public class LegacySourceAuditMain {
    public static void main(String[] args) throws Exception {
        var json=new ObjectMapper().findAndRegisterModules().setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
        var data=json.readTree(Path.of(args[0]).toFile());
        var flows=Arrays.asList(json.treeToValue(data.get("flows"),InventoryTransaction[].class));
        var inspections=Arrays.asList(json.treeToValue(data.get("inspections"),QualityInspection[].class));
        var barcodes=Arrays.asList(json.treeToValue(data.get("barcodes"),InventoryBarcode[].class));
        @SuppressWarnings("unchecked") List<Map<String,Object>> tasks=json.convertValue(data.get("tasks"),List.class);
        var orders=new HashMap<Long,String>();data.get("workOrders").forEach(o->orders.put(o.get("work_order_id").asLong(),o.get("work_order_no").asText()));
        var rows=new ArrayList<Map<String,Object>>();
        for(var flow:flows){
            var sources=new ArrayList<LegacyInboundEvidence.Receipt>();
            for(var qi:inspections)LegacyInboundEvidence.resolve(qi,flows,barcodes,tasks,orders).filter(r->r.transactionId()==flow.getTransactionId()).ifPresent(sources::add);
            var row=new LinkedHashMap<String,Object>();rows.add(row);row.put("transactionId",flow.getTransactionId());row.put("originalTransactionNo",flow.getTransactionNo());row.put("quantity",flow.getQuantity());row.put("inventoryId",flow.getInventoryId());row.put("batchNo",flow.getBatchNo());row.put("workOrderNo",orders.get(flow.getRelatedWorkOrderId()));
            row.put("status",sources.size()==1?"VERIFIED":"NEEDS_REVIEW");
            if(sources.size()==1){var found=sources.get(0);row.put("inspectionId",found.inspectionId());row.put("inspectionNo",inspections.stream().filter(q->q.getInspectionId()==found.inspectionId()).findFirst().orElseThrow().getInspectionNo());row.put("barcodeNo",found.barcodeNo());}
        }
        boolean verified=rows.stream().allMatch(r->r.get("status").equals("VERIFIED"));
        var report=Map.of("readOnlyExport",true,"rows",rows,"total",rows.size(),"allVerified",verified,"originalRowsRewritten",false);
        json.writerWithDefaultPrettyPrinter().writeValue(Path.of(args[1]).toFile(),report);
        System.out.println("Legacy source audit: "+rows.size()+" rows, allVerified="+verified+", originalRowsRewritten=false");
        if(!verified)System.exit(2);
    }
}
