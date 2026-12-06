package com.upc.computer.assistant.v2.runtime;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class KnowledgeRetrievalTraceTest {
    @Test void receiptsUsePublishedNodeIdentitiesAndDirectedEvidenceLinks() {
        var hit=Map.<String,Object>of("document_id","P","document_version","version","evidence_ref","release:P:c","retrieval_source","graph","text","SECRET_SOURCE_TEXT");
        var path=Map.<String,Object>of("graph_release_id","graph","claim_id","C","subject_id","METHOD","object_id","MURA","evidence_refs",List.of("release:P:c"),"hops",1);
        var bundle=Map.<String,Object>of("status","MATCHES","graph_status","MATCHES","requested_mode","graph_assisted","graph_release_id","graph",
            "hits",List.of(hit),"graph_paths",List.of(path),"resolved_entities",List.of("MURA","unverified"));
        var stages=KnowledgeRetrievalTrace.receipts(bundle);
        assertEquals(List.of("VECTOR_SEARCH","ENTITY_MATCH","GRAPH_EXPANSION","EVIDENCE_SELECTION","CONTEXT_READY"),stages.stream().map(s->s.get("stage")).toList());
        assertEquals(List.of("entity:graph:MURA"),stages.get(1).get("nodeIds"));
        assertEquals(List.of("claim:graph:C"),stages.get(2).get("pathIds"));
        assertTrue(((List<?>)stages.get(2).get("edges")).contains(Map.of("from","claim:graph:C","to","entity:graph:MURA","label","宾语")));
        assertEquals(List.of("release:P:c"),stages.get(2).get("evidenceIds"));
        assertEquals(List.of(1),stages.get(2).get("hops"));
        assertFalse(stages.toString().contains("SECRET_SOURCE_TEXT"));
        assertEquals(true,stages.get(2).get("receiptOnly"));assertEquals(false,stages.get(4).get("receiptOnly"));
    }
    @Test void absentServiceAndVectorOnlyNeverClaimSuccessfulGraphExpansion() {
        var unavailable=KnowledgeRetrievalTrace.receipts(Map.of("status","UNAVAILABLE","hits",List.of(),"graph_paths",List.of()));
        assertEquals("FAILED",unavailable.get(0).get("status"));assertEquals("FAILED",unavailable.get(4).get("status"));
        var vector=KnowledgeRetrievalTrace.receipts(Map.of("status","NO_MATCHES","graph_status","NOT_REQUESTED","requested_mode","vector","hits",List.of(),"graph_paths",List.of()));
        assertEquals("SKIPPED",vector.get(2).get("status"));assertEquals(List.of(),vector.get(2).get("nodeIds"));
        assertEquals("COMPLETED",vector.get(4).get("status"));
    }
}
