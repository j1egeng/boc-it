package local.workflow;

import org.activiti.engine.ProcessEngine;
import org.activiti.engine.impl.interceptor.CommandContext;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.session.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.sql.*;
import java.util.Objects;
import java.util.function.Supplier;

/** Both the receipt and the Activiti mutation use the same command context and JDBC transaction. */
final class WorkflowJournal {
    private final ProcessEngine engine;

    // Use MyBatis for the INSERT so the engine session marks itself dirty even when
    // an exception occurs before Activiti flushes its own pending changes.
    public interface ReceiptMapper {
        @Insert("insert into wf_operation (request_id,phase,fingerprint,instance_id,task_id,actor,department,decision,model_key)" +
                " values (#{in.requestId},#{phase},#{in.fingerprint},#{instance},#{in.taskId},#{in.actor}," +
                "#{in.department},#{in.check},#{in.deploymentId})")
        int insert(@Param("in") WorkflowApi.Request in, @Param("phase") String phase, @Param("instance") String instance);
    }

    WorkflowJournal(ProcessEngine engine) {
        this.engine = engine;
        engine.getManagementService().executeCommand(ctx -> {
            Configuration config = ctx.getDbSqlSession().getSqlSession().getConfiguration();
            if (!config.hasMapper(ReceiptMapper.class)) config.addMapper(ReceiptMapper.class);
            return null;
        });
        try (Connection c = engine.getProcessEngineConfiguration().getDataSource().getConnection();
             Statement s = c.createStatement()) {
            s.execute("create table if not exists wf_operation (" +
                    "request_id varchar(36) not null, phase varchar(10) not null, fingerprint varchar(64) not null," +
                    "instance_id varchar(100) not null, task_id varchar(100), actor varchar(100) not null," +
                    "department varchar(100) not null, decision varchar(8), model_key varchar(100)," +
                    "created_at timestamp default current_timestamp, primary key(request_id,phase))");
        } catch (SQLException ex) {
            throw new IllegalStateException("Cannot initialize engine receipts", ex);
        }
    }

    static final class Receipt {
        final String instanceId, taskId;
        Receipt(String instanceId, String taskId) {
            this.instanceId = instanceId;
            this.taskId = taskId;
        }
    }

    Receipt find(WorkflowApi.Request in, String phase) {
        validate(in);
        return engine.getManagementService().executeCommand(ctx -> read(connection(ctx), in, phase));
    }

    Receipt record(WorkflowApi.Request in, String phase, Supplier<String> mutation) {
        validate(in);
        return engine.getManagementService().executeCommand(ctx -> {
            Connection c = connection(ctx);
            Receipt previous = read(c, in, phase);
            if (previous != null) return previous;
            String instance = mutation.get();
            ReceiptMapper receipts = ctx.getDbSqlSession().getSqlSession().getMapper(ReceiptMapper.class);
            if (receipts.insert(in, phase, instance) != 1)
                throw new IllegalStateException("Cannot record engine operation");
            return new Receipt(instance, in.taskId);
        });
    }

    private static Connection connection(CommandContext ctx) {
        return ctx.getDbSqlSession().getSqlSession().getConnection();
    }

    private static void validate(WorkflowApi.Request in) {
        if (in.requestId == null || !in.requestId.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
                || in.fingerprint == null || in.fingerprint.isEmpty() || in.actor == null || in.department == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing operation identity");
    }

    private Receipt read(Connection c, WorkflowApi.Request in, String phase) {
        try (PreparedStatement ps = c.prepareStatement("select * from wf_operation where request_id=? and phase=?")) {
            ps.setString(1, in.requestId);
            ps.setString(2, phase);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                String instance = rs.getString("instance_id");
                String task = rs.getString("task_id");
                if (!in.fingerprint.equals(rs.getString("fingerprint"))
                        || !in.actor.equals(rs.getString("actor")) || !in.department.equals(rs.getString("department"))
                        || !Objects.equals(in.deploymentId, rs.getString("model_key"))
                        || !Objects.equals(in.check, rs.getString("decision"))
                        || (in.executionId != null && !instance.equals(in.executionId))
                        || ("COMPLETE".equals(phase) && in.taskId != null && !in.taskId.equals(task)))
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Operation identity mismatch");
                return new Receipt(instance, task);
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Cannot read engine operation", ex);
        }
    }
}
