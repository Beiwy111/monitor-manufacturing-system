package com.upc.computer.assistant.v2.runtime;

import java.util.*;

/** Separate provenance contract for the authenticated user's uploaded, unapproved documents. */
final class UploadKnowledgeClient {
    interface Transport { Map<String,Object> post(String path,Map<String,Object> body,long owner) throws Exception; }
    private final Transport transport;
    UploadKnowledgeClient(Transport transport){this.transport=transport;}
    static boolean requested(String query){return query!=null&&query.matches("(?is).*(私有(?:知识|资料)?库|我的知识库|私库|我(?:刚)?上传|已上传|上传(?:的|过的|了的)?(?:资料|文档|文件|内容)|入库资料|内部知识库|uploaded|private knowledge).*");}
    static Map<String,Object> empty(String status,String reason){
        var out=new LinkedHashMap<String,Object>();out.put("status",status);out.put("authority_type","PRIVATE_UPLOAD");out.put("scope","USER_UPLOADS");
        out.put("hits",List.of());out.put("graph_paths",List.of());out.put("graph_status","NOT_REQUESTED");out.put("mode_used","vector");
        out.put("limitations",List.of(reason));out.put("missing_information",List.of("UPLOAD_"+status));return out;
    }
    Map<String,Object> retrieve(String query,boolean graph,AssistantReadPolicy policy){
        if(policy.owner()<1)return empty("FORBIDDEN","请先登录后访问自己的知识库。");
        if(transport==null)return empty("NOT_CONFIGURED","上传知识检索服务尚未配置。");
        try{
            var body=transport.post("query",Map.of("query",query,"mode",graph?"graph_assisted":"vector","top_k",4),policy.owner());
            if(!owned(body,policy)||!"USER_UPLOADS".equals(body.get("scope"))||!"PRIVATE_UPLOAD".equals(body.get("authority_type"))
                ||!Set.of("MATCHES","NO_MATCHES").contains(s(body.get("status"))))throw new IllegalArgumentException();
            var hits=new LinkedHashMap<String,Map<String,Object>>();
            for(var h:rows(body.get("hits"))){
                String doc=s(h.get("document_id")),chunk=s(h.get("chunk_id")),version=s(h.get("document_version"));
                if(hits.size()>=4||!doc.matches("[a-f0-9]{32}")||!chunk.matches("[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}")
                    ||!version.matches("[a-f0-9]{64}")||!doc.equals(h.get("release_id"))
                    ||!("upload:"+doc+":"+chunk+":"+version).equals(h.get("evidence_ref"))
                    ||!owned(h,policy)||!"PRIVATE_UPLOAD".equals(h.get("authority_type"))||!"USER_UPLOADS".equals(h.get("scope"))
                    ||s(h.get("index_revision")).isBlank()||s(h.get("index_revision")).length()>100
                    ||s(h.get("title")).isBlank()||s(h.get("title")).length()>200||s(h.get("text")).isBlank()||s(h.get("text")).length()>16000
                    ||s(h.get("location")).isBlank()||!"document".equals(h.get("location_type"))
                    ||!Set.of("vector","graph").contains(s(h.get("retrieval_source")))||h.containsKey("source_url"))throw new IllegalArgumentException();
                hits.put(s(h.get("evidence_ref")),h);
            }
            var paths=new ArrayList<Map<String,Object>>();
            for(var p:rows(body.get("graph_paths"))){
                if(!graph||paths.size()>=8||!"MATCHES".equals(body.get("graph_status"))||!"UNREVIEWED".equals(p.get("review_status"))
                    ||!owned(p,policy)||!"PRIVATE_UPLOAD".equals(p.get("authority_type"))||!"USER_UPLOADS".equals(p.get("scope"))
                    ||!Objects.equals(p.get("graph_release_id"),p.get("document_id"))||s(p.get("claim_id")).isBlank()
                    ||!(p.get("hops") instanceof Number n)||n.intValue()<1||n.intValue()>2
                    ||!(p.get("evidence_refs") instanceof List<?> refs)||refs.isEmpty()||s(p.get("quote")).isBlank())continue;
                boolean valid=true;
                for(Object ref:refs){var h=hits.get(ref);valid &= h!=null&&Objects.equals(p.get("document_id"),h.get("document_id"))
                    &&Objects.equals(p.get("document_version"),h.get("document_version"))&&s(h.get("text")).contains(s(p.get("quote")))
                    &&!s(p.get("subject_name")).isBlank()&&!s(p.get("object_name")).isBlank()
                    &&s(p.get("quote")).contains(s(p.get("subject_name")))&&s(p.get("quote")).contains(s(p.get("object_name")));}
                if(valid)paths.add(p);
            }
            var linked=new HashSet<Object>();paths.forEach(p->linked.addAll((List<?>)p.get("evidence_refs")));
            hits.entrySet().removeIf(e->"graph".equals(e.getValue().get("retrieval_source"))&&!linked.contains(e.getKey()));
            var result=empty(hits.isEmpty()?"NO_MATCHES":"MATCHES","上传资料与自动抽取关系未经审批，不能代替厂内批准的 SOP。");
            result.put("hits",List.copyOf(hits.values()));result.put("graph_paths",paths);result.put("query",query);
            result.put("owner_id",policy.owner());
            result.put("requested_mode",graph?"graph_assisted":"vector");result.put("mode_used",paths.isEmpty()?"vector":"graph_assisted");
            result.put("graph_status",paths.isEmpty()?(graph?"UNAVAILABLE_OR_STALE".equals(body.get("graph_status"))?"UNAVAILABLE_OR_STALE":"NO_MATCHES":"NOT_REQUESTED"):"MATCHES");
            result.put("missing_information",hits.isEmpty()?List.of("NO_UPLOAD_MATCHES"):List.of());return result;
        }catch(InterruptedException e){Thread.currentThread().interrupt();return empty("UNAVAILABLE","上传知识检索暂不可用。");}
        catch(Exception e){return empty("UNAVAILABLE","上传知识检索暂不可用，未使用未经核验的片段。");}
    }
    boolean validate(Map<String,Object> bundle,AssistantReadPolicy policy){
        var evidence=new ArrayList<Map<String,Object>>();
        for(var h:rows(bundle.get("hits")))if("PRIVATE_UPLOAD".equals(h.get("authority_type")))
            evidence.add(Map.of("evidence_ref",h.get("evidence_ref"),"index_revision",h.get("index_revision")));
        if(evidence.isEmpty())return true;
        if(policy.owner()<1||transport==null||rows(bundle.get("hits")).stream().anyMatch(h->"PRIVATE_UPLOAD".equals(h.get("authority_type"))&&!owned(h,policy)))return false;
        try{return Boolean.TRUE.equals(transport.post("validate",Map.of("evidence",evidence),policy.owner()).get("valid"));}
        catch(InterruptedException e){Thread.currentThread().interrupt();return false;}catch(Exception e){return false;}
    }
    @SuppressWarnings("unchecked") static List<Map<String,Object>> rows(Object value){return value instanceof List<?> list?list.stream().filter(Map.class::isInstance).map(v->(Map<String,Object>)v).toList():List.of();}
    private static String s(Object value){return value instanceof String text?text:"";}
    private static boolean owned(Map<String,Object> value,AssistantReadPolicy policy){return value.get("owner_id") instanceof Number n&&n.longValue()==policy.owner()&&n.doubleValue()==n.longValue();}
}
