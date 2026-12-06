package com.upc.computer.service;
import com.upc.computer.entity.*;
import org.junit.jupiter.api.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
class LegacyInboundEvidenceTest {
    QualityInspection qi;InventoryTransaction flow;InventoryBarcode barcode;Map<String,Object> task;
    @BeforeEach void setup(){
        qi=new QualityInspection();qi.setInspectionId(8L);qi.setInspectionNo("QI1");qi.setWorkOrderId(3L);qi.setMaterialId(7L);qi.setBatchNo("B1");qi.setInspectionStatus("PASSED");qi.setCreatedAt(LocalDateTime.of(2026,11,1,8,0));qi.setInspectedAt(LocalDateTime.of(2026,11,1,9,0));
        flow=new InventoryTransaction();flow.setTransactionId(10L);flow.setTransactionNo("OLD-TX");flow.setTransactionType("PRODUCT_IN");flow.setInventoryId(20L);flow.setRelatedWorkOrderId(3L);flow.setMaterialId(7L);flow.setBatchNo("B1");flow.setQuantity(BigDecimal.TEN);flow.setHandledAt(LocalDateTime.of(2026,11,1,10,0));
        barcode=new InventoryBarcode();barcode.setBarcodeNo("BC1");barcode.setSourceType("PRODUCT_IN");barcode.setSourceNo("IN001");barcode.setInventoryId(20L);barcode.setRelatedWorkOrderId(3L);barcode.setMaterialId(7L);barcode.setBatchNo("B1");barcode.setQuantity(BigDecimal.TEN);barcode.setCreatedAt(flow.getHandledAt());
        task=new HashMap<>(Map.of("id","IN001","refNo","QI1","barcodeNo","BC1","status","已入库","batchNo","B1","workOrderId","WO3","quantity",10,"createdAt","2026-11-01 09:00:00"));
    }
    Optional<LegacyInboundEvidence.Receipt> resolve(){return LegacyInboundEvidence.resolve(qi,List.of(flow),List.of(barcode),List.of(task),Map.of(3L,"WO3"));}
    @Test void exactBarcodeInventoryTaskChainResolvesTheExistingReceipt(){assertThat(resolve()).contains(new LegacyInboundEvidence.Receipt(10L,8L,"BC1"));}
    @Test void reusedTaskNumberOnAnotherWorkOrderIsNeverProof(){barcode.setRelatedWorkOrderId(4L);assertThat(resolve()).isEmpty();}
    @Test void barcodeIdentityMustMatchTheRecordedTask(){task.put("barcodeNo","other");assertThat(resolve()).isEmpty();}
    @Test void inventoryIdentityCannotBeGuessedFromBatch(){flow.setInventoryId(99L);assertThat(resolve()).isEmpty();}
    @Test void materialMustMatchBothRecords(){barcode.setMaterialId(9L);assertThat(resolve()).isEmpty();}
    @Test void batchMustMatch(){flow.setBatchNo("B2");assertThat(resolve()).isEmpty();}
    @Test void fullOriginalQuantityMustAgree(){flow.setQuantity(BigDecimal.ONE);assertThat(resolve()).isEmpty();}
    @Test void recreatedInspectionNumberCannotClaimEarlierHistory(){qi.setCreatedAt(flow.getHandledAt().plusDays(1));assertThat(resolve()).isEmpty();}
    @Test void revisedDecisionAfterReceiptNeedsManualReview(){qi.setInspectedAt(flow.getHandledAt().plusSeconds(1));assertThat(resolve()).isEmpty();}
    @Test void multipleMatchingReceiptsAreAmbiguous(){var duplicate=new InventoryTransaction();duplicate.setTransactionId(11L);duplicate.setTransactionType("PRODUCT_IN");duplicate.setInventoryId(20L);duplicate.setRelatedWorkOrderId(3L);duplicate.setMaterialId(7L);duplicate.setBatchNo("B1");duplicate.setQuantity(BigDecimal.TEN);duplicate.setHandledAt(flow.getHandledAt());assertThat(LegacyInboundEvidence.resolve(qi,List.of(flow,duplicate),List.of(barcode),List.of(task),Map.of(3L,"WO3"))).isEmpty();}
    @Test void wrongTaskSourceDoesNotResolve(){barcode.setSourceNo("IN002");assertThat(resolve()).isEmpty();}
    @Test void spentBarcodeBalanceDoesNotEraseItsOriginalReceipt(){barcode.setRemainingQuantity(BigDecimal.ZERO);assertThat(resolve()).isPresent();}
    @Test void explicitDifferentInspectionIdentityOverridesLegacyInference(){flow.setTransactionNo("ITQI9");assertThat(resolve()).isEmpty();}
}
