package com.upc.computer.assistant.v2.runtime;

import java.util.*;

/** Identity-only projection of already verified public evidence. Never transports source text or SQL. */
final class KnowledgeRetrievalTrace {
    static final Set<String> STAGES=Set.of("KNOWLEDGE_RETRIEVAL","VECTOR_SEARCH","ENTITY_MATCH","GRAPH_EXPANSION","EVIDENCE_SELECTION","CONTEXT_READY","ANSWER");
    private KnowledgeRetrievalTrace() { }

    static List<Map<String,Object>> receipts(Map<String,Object> bundle) {
        boolean available=Set.of("MATCHES","NO_MATCHES").contains(bundle.get("status"));
        String graphStatus=String.valueOf(bundle.get("graph_status"));
        var hits=rows(bundle.get("hits"));var paths=rows(bundle.get("graph_paths"));
        var stages=new ArrayList<Map<String,Object>>();
        List<?> vectorRefs=bundle.get("vector_evidence_refs") instanceof List<?> refs?refs:null;
        stages.add(stage("VECTOR_SEARCH",available?"COMPLETED":"FAILED",true,
            hits.stream().filter(h->vectorRefs==null?!"graph".equals(h.get("retrieval_source")):vectorRefs.contains(h.get("evidence_ref"))).toList(),List.of(),List.of()));
        boolean graphRequested="graph_assisted".equals(bundle.get("requested_mode")) || !Set.of("NOT_REQUESTED","null").contains(graphStatus);
        String graphState=!graphRequested?"SKIPPED":!available||"UNAVAILABLE_OR_STALE".equals(graphStatus)?"FAILED":"COMPLETED";
        var entities=new ArrayList<String>();
        var visible=new HashSet<String>();
        for(var path:paths)for(String role:List.of("subject","object")) {
            visible.add(String.valueOf(path.get(role+"_id")));
            if(path.get(role+"_source_entity_ids") instanceof List<?> aliases)for(Object alias:aliases)if(alias instanceof String id)visible.add(id);
        }
        if(bundle.get("resolved_entities") instanceof List<?> roots)for(Object root:roots)
            if(visible.contains(root))entities.add("entity:"+bundle.get("graph_release_id")+":"+root);
        stages.add(stage("ENTITY_MATCH",graphState,true,List.of(),List.of(),entities));
        stages.add(stage("GRAPH_EXPANSION",graphState,true,hits.stream().filter(h->paths.stream().anyMatch(p->refs(p).contains(h.get("evidence_ref")))).toList(),paths,List.of()));
        stages.add(stage("EVIDENCE_SELECTION",available?"COMPLETED":"FAILED",true,hits,paths,List.of()));
        stages.add(stage("CONTEXT_READY",available?"COMPLETED":"FAILED",false,hits,paths,List.of()));
        return stages;
    }

    static Map<String,Object> boundary(String stage,String status) {return stage(stage,status,false,List.of(),List.of(),List.of());}

    private static Map<String,Object> stage(String stage,String status,boolean receipt,List<Map<String,Object>> hits,List<Map<String,Object>> paths,List<String> entities) {
        var nodes=new LinkedHashSet<String>(entities);var evidence=new LinkedHashSet<String>();var documents=new LinkedHashSet<String>();
        var edges=new LinkedHashSet<Map<String,String>>();var claims=new LinkedHashSet<String>();var hops=new LinkedHashSet<Integer>();
        for(var hit:hits) {
            String ref=String.valueOf(hit.get("evidence_ref")),chunk="chunk:"+ref;
            String document="doc:"+hit.get("document_id")+":"+hit.get("document_version");
            evidence.add(ref);documents.add(document);nodes.add(document);nodes.add(chunk);
            edges.add(Map.of("from",document,"to",chunk,"label","包含"));
        }
        for(var path:paths) {
            String prefix=String.valueOf(path.get("graph_release_id"))+":";
            String from="entity:"+prefix+path.get("subject_id"),to="entity:"+prefix+path.get("object_id"),claim="claim:"+prefix+path.get("claim_id");
            nodes.add(from);nodes.add(claim);nodes.add(to);claims.add(claim);
            edges.add(Map.of("from",from,"to",claim,"label","主语"));edges.add(Map.of("from",claim,"to",to,"label","宾语"));
            for(Object ref:refs(path))if(evidence.contains(ref))edges.add(Map.of("from","chunk:"+ref,"to",claim,"label","支持"));
            if(path.get("hops") instanceof Number hop && hop.intValue()>=1 && hop.intValue()<=2)hops.add(hop.intValue());
        }
        var result=new LinkedHashMap<String,Object>();result.put("stage",stage);result.put("status",status);result.put("receiptOnly",receipt);
        result.put("nodeIds",List.copyOf(nodes));result.put("edges",List.copyOf(edges));result.put("evidenceIds",List.copyOf(evidence));
        result.put("documents",List.copyOf(documents));result.put("pathIds",List.copyOf(claims));result.put("hops",List.copyOf(hops));return result;
    }
    private static List<?> refs(Map<String,Object> path){return path.get("evidence_refs") instanceof List<?> refs?refs:List.of();}
    @SuppressWarnings("unchecked") private static List<Map<String,Object>> rows(Object value){return value instanceof List<?> list?list.stream().filter(Map.class::isInstance).map(v->(Map<String,Object>)v).toList():List.of();}
}
