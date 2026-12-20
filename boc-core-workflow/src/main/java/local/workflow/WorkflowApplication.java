package local.workflow;

import org.activiti.engine.ProcessEngine;
import org.activiti.engine.ProcessEngineConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.beans.factory.annotation.Value;

@SpringBootApplication
public class WorkflowApplication {
    public static void main(String[] args) {
        SpringApplication.run(WorkflowApplication.class, args);
    }

    @Bean(destroyMethod = "close")
    ProcessEngine engine(@Value("${BOCIT_ENGINE_PASSWORD}") String password,
                         @Value("${BOCIT_DB_PORT:13306}") int port) {
        return ProcessEngineConfiguration.createStandaloneProcessEngineConfiguration()
            .setJdbcDriver("com.mysql.cj.jdbc.Driver")
            .setJdbcUrl("jdbc:mysql://127.0.0.1:" + port + "/bocit_workflow?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai&characterEncoding=UTF-8&nullCatalogMeansCurrent=true")
            .setJdbcUsername("bocit_engine").setJdbcPassword(password)
            .setDatabaseSchemaUpdate("true").setHistory("audit")
            .setAsyncExecutorActivate(false).buildProcessEngine();
    }
}
