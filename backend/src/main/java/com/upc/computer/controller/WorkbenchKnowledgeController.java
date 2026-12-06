package com.upc.computer.controller;

import com.upc.computer.assistant.v2.runtime.KnowledgeEvidenceClient;
import com.upc.computer.assistant.v2.runtime.KnowledgeSpaceClient;
import com.upc.computer.assistant.v2.runtime.Neo4jViewClient;
import com.upc.computer.common.BusinessException;
import com.upc.computer.common.JwtUtil;
import com.upc.computer.common.Result;
import com.upc.computer.service.AuthService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.Semaphore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/assistant-v2/knowledge")
public class WorkbenchKnowledgeController {
    private final AuthService auth;
    private final JwtUtil jwt;
    private final KnowledgeEvidenceClient knowledge;
    private final KnowledgeSpaceClient semanticSpace;
    private final Neo4jViewClient neo4jView;
    private final Semaphore slots = new Semaphore(3);

    public WorkbenchKnowledgeController(AuthService auth, JwtUtil jwt,
            @Value("${MES_KNOWLEDGE_API_KEY:}") String key) {
        this.auth = auth;
        this.jwt = jwt;
        this.knowledge = KnowledgeEvidenceClient.fromEnvironment(
                Map.of("MES_KNOWLEDGE_API_KEY", key.isBlank() ? localPublicKey() : key), Clock.systemUTC());
        String privateKey=System.getenv("MES_KNOWLEDGE_INGESTION_API_KEY");
        this.semanticSpace=new KnowledgeSpaceClient(key.isBlank()?localPublicKey():key,
            privateKey==null||privateKey.isBlank()?localKey(".env.ingestion.local","MES_KNOWLEDGE_INGESTION_API_KEY"):privateKey);
        this.neo4jView=new Neo4jViewClient(key.isBlank()?localPublicKey():key,
            privateKey==null||privateKey.isBlank()?localKey(".env.ingestion.local","MES_KNOWLEDGE_INGESTION_API_KEY"):privateKey);
    }

    private static String localPublicKey() {
        return localKey(".env.knowledge.local","MES_KNOWLEDGE_API_KEY");
    }

    private static String localKey(String filename,String name) {
        for (var file : new String[]{"assistant/deploy/"+filename, "backend/assistant/deploy/"+filename}) {
            var path = Path.of(file);
            if (!Files.isRegularFile(path)) continue;
            try (var lines = Files.lines(path)) {
                String prefix = name+"=";
                return lines.map(String::strip).filter(line -> line.startsWith(prefix))
                        .map(line -> line.substring(prefix.length()).strip()).findFirst().orElse("");
            } catch (IOException unavailable) { return ""; }
        }
        return "";
    }

    public record Search(String query) {}

    @GetMapping("/neo4j")
    public ResponseEntity<Result<Map<String,Object>>> neo4j(
            @RequestHeader(value="Authorization",required=false)String authorization,
            @RequestParam org.springframework.util.MultiValueMap<String,String> parameters){
        long owner=KnowledgeSession.owner(jwt,auth,authorization);
        String scope=parameters.getFirst("scope"),documentId=parameters.getFirst("documentId");
        if(scope==null)scope="uploads";
        try{
            if(!java.util.Set.of("scope","documentId").containsAll(parameters.keySet())||parameters.values().stream().anyMatch(v->v.size()!=1))throw new IllegalArgumentException();
            Neo4jViewClient.validateRequest(scope,documentId);
        }catch(IllegalArgumentException invalid){throw new BusinessException(400,"图谱范围参数无效。");}
        if(!slots.tryAcquire())throw new BusinessException(429,"图谱读取繁忙，请稍后重试。");
        try{
            var result=neo4jView.get(scope,documentId,owner);
            KnowledgeSession.owner(jwt,auth,authorization);
            return ResponseEntity.ok().header("Cache-Control","no-store").body(Result.success(result));
        }catch(Neo4jViewClient.Missing missing){throw new BusinessException(404,"当前账号可访问的已入库文档不存在。");}
        catch(Neo4jViewClient.Changed changed){return ResponseEntity.status(409).body(Result.fail(409,"图谱数据已更新，请刷新。"));}
        catch(Neo4jViewClient.Busy busy){throw new BusinessException(429,"图谱读取繁忙，请稍后重试。");}
        catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new BusinessException(503,"图谱读取已中断。");}
        catch(IOException unavailable){throw new BusinessException(503,"Neo4j 图谱暂不可用，请检查知识服务连接。");}
        finally{slots.release();}
    }

    @GetMapping("/space")
    public ResponseEntity<Result<Map<String,Object>>> space(
            @RequestHeader(value="Authorization",required=false)String authorization,
            @RequestParam Map<String,String> parameters){
        String scope=parameters.getOrDefault("scope","public"),releaseId=parameters.get("releaseId"),jobId=parameters.get("jobId");
        long owner=requireSpaceSession(authorization,scope);
        try{
            if(!java.util.Set.of("scope","releaseId","jobId").containsAll(parameters.keySet()))throw new IllegalArgumentException();
            KnowledgeSpaceClient.validateRequest(scope,releaseId,jobId);
        }catch(IllegalArgumentException invalid){throw new BusinessException(400,"知识空间参数无效。");}
        if(!slots.tryAcquire())throw new BusinessException(429,"知识空间繁忙，请稍后重试。");
        try{
            var result=semanticSpace.space(scope,releaseId,jobId,owner);
            requireSpaceSession(authorization,scope);
            return ResponseEntity.ok().header("Cache-Control","no-store").body(Result.success(result));
        }catch(KnowledgeSpaceClient.Changed changed){
            return ResponseEntity.status(409).body(Result.fail(409,"知识空间数据已更新，请重新加载。"));
        }catch(KnowledgeSpaceClient.Missing missing){throw new BusinessException(404,"已完成的入库资料不存在。");}
        catch(KnowledgeSpaceClient.Busy busy){throw new BusinessException(429,"知识空间正在计算，请稍后重试。");}
        catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new BusinessException(503,"知识空间读取已中断。");}
        catch(IOException unavailable){throw new BusinessException(503,"真实向量空间暂不可用，请稍后重试。");}
        finally{slots.release();}
    }

    private long requireSpaceSession(String authorization,String scope){return KnowledgeSession.owner(jwt,auth,authorization);}

    @GetMapping("/catalog")
    public ResponseEntity<Result<Map<String,Object>>> catalog(
            @RequestHeader(value="Authorization", required=false) String authorization,
            @RequestParam(defaultValue="0") String offset, @RequestParam(defaultValue="100") String limit,
            @RequestParam(required=false) String releaseId) {
        requireSession(authorization);
        if (!slots.tryAcquire()) throw new BusinessException(429, "知识目录繁忙，请稍后重试。");
        try {
            return ResponseEntity.ok(Result.success(knowledge.catalog(Integer.parseInt(offset), Integer.parseInt(limit), releaseId)));
        } catch (IllegalArgumentException invalid) {
            throw new BusinessException(400, "知识目录分页参数无效。");
        } catch (KnowledgeEvidenceClient.CatalogChanged changed) {
            return ResponseEntity.status(409).body(Result.fail(409, "知识库版本已更新，请重新加载。"));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new BusinessException(503, "知识目录读取中断，请稍后重试。");
        } catch (IOException unavailable) {
            throw new BusinessException(503, "公开知识目录暂时不可用，请稍后重试。");
        } finally {
            slots.release();
        }
    }

    private void requireSession(String authorization) {
        var token = jwt.extractTokenFromHeader(authorization);
        if (token == null || !jwt.validateToken(token) || auth.getLoginSession(token) == null)
            throw new BusinessException(401, "请登录后查看知识库。");
    }

    @PostMapping("/explore")
    public Result<Map<String,Object>> explore(@RequestHeader(value="Authorization", required=false) String authorization,
                                             @RequestBody Search request) {
        requireSession(authorization);
        if (request == null || request.query() == null || request.query().isBlank() || request.query().length() > 200)
            throw new BusinessException(400, "请输入 1 至 200 字的检索词。");
        if (!slots.tryAcquire()) throw new BusinessException(429, "知识检索繁忙，请稍后重试。");
        try { return Result.success(knowledge.retrievePlanned(request.query().strip(), true)); }
        finally { slots.release(); }
    }
}
