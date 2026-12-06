import com.upc.computer.ComputerApplication;
import org.springframework.boot.SpringApplication;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.scheduling.config.TaskManagementConfigUtils;

/** Test-only launcher, compiled outside backend/target and never packaged in the app. */
public class CoreFlowAuditMain {
    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(ComputerApplication.class);
        app.addInitializers(context -> {
            var env = context.getEnvironment();
            String url = env.getProperty("spring.datasource.url", "");
            if (!url.matches("jdbc:mysql://127\\.0\\.0\\.1:3306/mes_core_audit_\\d{6}(\\?.*)?")
                    || !"26379".equals(env.getProperty("spring.data.redis.port"))
                    || !"28088".equals(env.getProperty("server.port"))) {
                throw new IllegalStateException("Audit requires an isolated database, Redis 26379 and HTTP 28088");
            }
            context.addBeanFactoryPostProcessor(factory -> {
                String name = TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME;
                if (factory instanceof BeanDefinitionRegistry registry && registry.containsBeanDefinition(name)) {
                    registry.removeBeanDefinition(name);
                }
                System.out.println("CORE AUDIT: scheduled jobs disabled; isolated database and Redis only");
            });
        });
        app.run(args);
    }
}
