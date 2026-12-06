package com.upc.computer.assistant.v2.runtime;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class GroundedAnalysisTest {
    @Test void versionedAnalysisWithoutFurtherRequestsDefaultsToAnEmptyRequestList() {
        String analysis=versioned("[]").replace(",\"collaborationRequests\":[]","");
        var result=GroundedAnalysis.parse("QUALITY",analysis,Set.of("q1"),Set.of());
        assertEquals("VALIDATED_REFERENCES",result.get("status"));
        assertEquals(List.of(),result.get("collaborationRequests"));
        assertEquals("INVALID_FORMAT",GroundedAnalysis.parse("QUALITY",versioned("null"),Set.of(),Set.of()).get("status"));
        assertEquals("INVALID_FORMAT",GroundedAnalysis.parse("QUALITY",analysis.replace("\"2\"","\"3\""),Set.of(),Set.of()).get("status"));
    }
    @Test void removesUnissuedReferencesAndDoesNotTurnLiteratureIntoBusinessFindings() {
        var result=GroundedAnalysis.parse("QUALITY","""
          {"summary":"需核验","findings":[{"text":"检验记录待核实","evidenceRefs":["q1"]},
          {"text":"论文证明整批合格","evidenceRefs":["r:p:c"]},
          {"text":"伪造已确认根因","evidenceRefs":["q1","invented"]}],
          "hypotheses":[{"text":"搬运可能影响外观","evidenceRefs":["q1","r:p:c"],"verification":"核对搬运记录"}],
          "actions":[],"missing":["缺历史图像"]}
          """,Set.of("q1"),Set.of("r:p:c"));
        assertEquals(1,((List<?>)result.get("findings")).size());
        assertEquals(1,((List<?>)result.get("hypotheses")).size());
        assertFalse(result.toString().contains("伪造已确认根因"));
        assertEquals("PARTIAL_INVALID_REFERENCES",result.get("status"));
        assertEquals(List.of(),result.get("collaborationRequests"));
    }
    @Test void rawProseInvalidJsonAndDuplicateKeysCannotMasqueradeAsReferencedAnalysis() {
        for(String input:List.of("该批次已经放行", "{\"summary\":\"a\",\"summary\":\"b\"}")) {
            var result=GroundedAnalysis.parse("QUALITY",input,Set.of("q1"),Set.of());
            assertEquals("INVALID_FORMAT",result.get("status"));
            assertEquals(List.of(),result.get("findings"));
            assertFalse(result.toString().contains("该批次已经放行"));
        }
    }

    @Test void acceptsOneVersionedEquipmentRequestFromQualityWithIssuedBusinessReferences() {
        var result=GroundedAnalysis.parse("QUALITY",versioned("""
            [{"targetRole":"EQUIPMENT","purpose":"CHECK_RELATED_EQUIPMENT","reason":"核对关联设备",
              "evidenceRefs":["q1"]}]
            """),Set.of("q1"),Set.of());
        assertEquals("VALIDATED_REFERENCES",result.get("status"));
        assertEquals(List.of(Map.of("targetRole","EQUIPMENT","purpose","CHECK_RELATED_EQUIPMENT",
            "reason","核对关联设备","evidenceRefs",List.of("q1"))),result.get("collaborationRequests"));
    }

    @Test void discardsRequestsThatReferToKnowledgeOrUnissuedEvidence() {
        for(String reference:List.of("r:p:c","invented")) {
            var result=GroundedAnalysis.parse("QUALITY",versioned("["+request(reference)+"]"),
                Set.of("q1"),Set.of("r:p:c"));
            assertEquals("PARTIAL_INVALID_REFERENCES",result.get("status"));
            assertEquals(List.of(),result.get("collaborationRequests"));
        }
    }

    @Test void rejectsUnsupportedRoleVersionAndRequestShape() {
        var valid=request("q1");
        assertEquals("VALIDATED_REFERENCES",GroundedAnalysis.parse("EQUIPMENT",versioned("[]"),Set.of(),Set.of()).get("status"));
        var invalid=List.of(versioned("["+valid+","+valid+"]"),versioned("["+valid+"]").replace("\"2\"","2"),
            versioned("["+valid+"]").replace("\"2\"","\"3\""),
            versioned("["+valid+"]").replace("\"EQUIPMENT\"","\"PRODUCTION\""),
            versioned("["+valid+"]").replace("CHECK_RELATED_EQUIPMENT","READ_ANY_DEVICE"),
            versioned("["+valid+"]").replace("核对关联设备"," "),
            versioned("["+valid+"]").replace("核对关联设备","x".repeat(601)),
            versioned("["+valid+"]").replace("[\"q1\"]","[]"),
            versioned("["+valid+"]").replace("[\"q1\"]","["+String.join(",",Collections.nCopies(9,"\"q1\""))+"]"),
            versioned("["+valid+"]").replace("\"reason\":","\"scope\":\"all devices\",\"reason\":"));
        for(String input:invalid) {
            var result=GroundedAnalysis.parse("QUALITY",input,Set.of("q1"),Set.of());
            assertEquals("INVALID_FORMAT",result.get("status"),input);
            assertEquals(List.of(),result.get("collaborationRequests"));
        }
        var wrongRole=GroundedAnalysis.parse("EQUIPMENT",versioned("["+valid+"]"),Set.of("q1"),Set.of());
        assertEquals("INVALID_FORMAT",wrongRole.get("status"));
        assertEquals(List.of(),wrongRole.get("collaborationRequests"));
    }

    private static String request(String reference) {
        return """
            {"targetRole":"EQUIPMENT","purpose":"CHECK_RELATED_EQUIPMENT","reason":"核对关联设备","evidenceRefs":["%s"]}
            """.formatted(reference);
    }

    private static String versioned(String requests) {
        return """
            {"summary":"需核验","findings":[],"hypotheses":[],"actions":[],"missing":[],
             "schemaVersion":"2","collaborationRequests":%s}
            """.formatted(requests);
    }
}
