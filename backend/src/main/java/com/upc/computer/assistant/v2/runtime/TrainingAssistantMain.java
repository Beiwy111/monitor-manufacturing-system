package com.upc.computer.assistant.v2.runtime;
import java.net.URI;
import java.nio.file.*;
import java.time.*;
import java.util.*;
/** Explicit separate entry point. Original launchers and fixed endpoints remain unchanged. */
public final class TrainingAssistantMain {
    static void validate(Map<String,String> env){
        if(!"mes-training-20261130".equals(env.get("MES_TRAINING_PROJECT"))||!"mes_training_read".equals(env.get("MES_AGENT_JDBC_USER"))
            ||!env.getOrDefault("MES_AGENT_JDBC_URL","").startsWith("jdbc:mysql://mysql-primary:3306/mes_training?"))throw new IllegalArgumentException("Explicit isolated training reader required");
        if(!Path.of(env.getOrDefault("MES_TRAINING_DATA_ROOT","relative")).isAbsolute())throw new IllegalArgumentException("External state directory required");
        if(env.containsKey("MES_AGENT_PORT"))throw new IllegalArgumentException("Original runtime port override prohibited");
    }
    public static void main(String[] args){
        try{
            var env=System.getenv();validate(env);Clock clock=Clock.systemUTC();Path data=Path.of(env.get("MES_TRAINING_DATA_ROOT"));Files.createDirectories(data);
            var factory=WorkbenchRuntimeMain.createIdentityFactory(env);String secret=env.get("MES_AGENT_BOOTSTRAP_KEY");
            if("runtime".equals(env.get("MES_TRAINING_ASSISTANT_ROLE"))){
                // Optional knowledge group has its own binding. Never fall back to original 18081.
                var knowledge=new KnowledgeEvidenceClient(URI.create("http://127.0.0.1:28081"),env.get("MES_KNOWLEDGE_API_KEY"),"",clock,Duration.ofSeconds(3),true);
                var natural=new NaturalLanguageRuntime(clock,new ReadOnlyNaturalAccess(factory,clock),knowledge,new ConversationScopeStore(data.resolve("conversation-context"),"runtime",clock,secret));
                var server=new Stage5RuntimeServer(env,clock,new ReadOnlyDeliveryAccess(factory,clock),natural,28082,"0.0.0.0");
                Runtime.getRuntime().addShutdownHook(new Thread(server::close));server.start();System.out.println("Isolated training read runtime ready:28082");
            }else if("gateway".equals(env.get("MES_TRAINING_ASSISTANT_ROLE"))){
                if(env.getOrDefault("MES_TRAINING_DIFY_APP_ID","").isBlank())throw new IllegalArgumentException("Separate training Dify app required");
                var services=new WorkbenchHttpServices(URI.create("http://nginx"),URI.create("http://assistant-runtime:28082"),URI.create("http://host.docker.internal:18080/v1"),secret,env.get("MES_WORKBENCH_DIFY_API_KEY"),owner->WorkbenchRuntimeMain.activeRole(factory,owner,false),owner->WorkbenchRuntimeMain.activeRole(factory,owner,true),owner->WorkbenchRuntimeMain.readPolicy(factory,owner));
                var orders=new HashSet<>(Arrays.asList(env.getOrDefault("MES_AGENT_ALLOWED_ORDER_IDS","").split(",")));
                var server=new WorkbenchGatewayServer(services,orders,clock,Duration.ofMinutes(5),28083,new ConversationScopeStore(data.resolve("conversation-context"),"gateway",clock,secret),new RunAuditStore(data.resolve("run-audit"),clock,secret),"0.0.0.0");
                Runtime.getRuntime().addShutdownHook(new Thread(server::close));server.start();System.out.println("Isolated training assistant gateway ready:28083");
            }else throw new IllegalArgumentException("Explicit runtime role required");
        }catch(Exception failure){System.err.println("Isolated training assistant startup failed; inspect private configuration");System.exit(1);}
    }
}
