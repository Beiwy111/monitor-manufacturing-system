package com.upc.computer.face;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.LinkedHashMap;

@Repository
public class JdbcFaceStore implements FaceStore {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final RowMapper<Binding> bindingMapper = (rs, row) -> new Binding(rs.getLong("user_id"),
            rs.getString("subject_id"), rs.getString("image_id"), rs.getString("pending_subject"),
            rs.getString("state"), rs.getLong("revision"), rs.getString("consent_version"),
            time(rs.getTimestamp("consent_at")), time(rs.getTimestamp("updated_at")));
    public JdbcFaceStore(JdbcTemplate jdbc, PlatformTransactionManager transactions) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactions);
    }
    private static LocalDateTime time(Timestamp time) { return time == null ? null : time.toLocalDateTime(); }
    @Override public Binding find(long userId) { return find(userId, false); }
    private Binding find(long userId, boolean lock) {
        List<Binding> rows = jdbc.query("SELECT * FROM mes_face_binding WHERE user_id=?" + (lock ? " FOR UPDATE" : ""), bindingMapper, userId);
        return rows.isEmpty() ? null : rows.get(0);
    }
    @Override public boolean beginEnrollment(long userId, String subject) {
        return Boolean.TRUE.equals(tx.execute(status -> {
            jdbc.update("INSERT IGNORE INTO mes_face_binding(user_id,state,revision,updated_at) VALUES (?,'NONE',0,NOW(6))", userId);
            return jdbc.update("UPDATE mes_face_binding SET state='ENROLLING',pending_subject=?,updated_at=NOW(6) "
                    + "WHERE user_id=? AND state IN ('NONE','ACTIVE')", subject, userId) == 1;
        }));
    }
    @Override public void activate(long userId, String subject, String imageId, String consentVersion) {
        tx.executeWithoutResult(status -> {
            Binding old = find(userId, true);
            if (old == null || !"ENROLLING".equals(old.state()) || !subject.equals(old.pendingSubject())) {
                throw new FaceException(409, "CONCURRENT_CHANGE", "绑定状态已变化，请重新操作");
            }
            queue(userId, old.subjectId(), 0);
            jdbc.update("UPDATE mes_face_binding SET subject_id=?,image_id=?,pending_subject=NULL,state='ACTIVE',"
                    + "revision=revision+1,consent_version=?,consent_at=NOW(6),updated_at=NOW(6) WHERE user_id=?",
                    subject, imageId, consentVersion, userId);
        });
    }
    @Override public void enrollmentFailed(long userId, String subject) {
        tx.executeWithoutResult(status -> {
            // Delay compensation after a timed-out upstream upload to allow an in-flight request to finish.
            queue(userId, subject, 120);
            Binding old = find(userId, true);
            if (old != null && subject.equals(old.pendingSubject())) {
                jdbc.update("UPDATE mes_face_binding SET pending_subject=NULL,state=?,revision=revision+1,updated_at=NOW(6) WHERE user_id=?",
                        old.imageId() == null ? "NONE" : "ACTIVE", userId);
            }
        });
    }
    @Override public void revoke(long userId) {
        tx.executeWithoutResult(status -> {
            Binding old = find(userId, true);
            if (old == null) return;
            if ("ENROLLING".equals(old.state())) throw new FaceException(409, "BUSY", "正在录入人脸，请稍后重试；中断的录入将在五分钟后恢复");
            queue(userId, old.subjectId(), 0);
            queue(userId, old.pendingSubject(), 120);
            jdbc.update("UPDATE mes_face_binding SET subject_id=NULL,image_id=NULL,pending_subject=NULL,state='NONE',"
                    + "consent_version=NULL,consent_at=NULL,revision=revision+1,updated_at=NOW(6) WHERE user_id=?", userId);
        });
    }
    private void queue(long userId, String subject, int delaySeconds) {
        if (subject == null || subject.isBlank()) return;
        CompreFaceClient.requireSubject(subject);
        jdbc.update("INSERT INTO mes_face_cleanup(user_id,subject_id,next_attempt_at,created_at) VALUES (?,?,?,NOW(6)) "
                + "ON DUPLICATE KEY UPDATE subject_id=VALUES(subject_id)", userId, subject, Timestamp.valueOf(LocalDateTime.now().plusSeconds(delaySeconds)));
    }
    @Override public int pending(long userId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM mes_face_cleanup WHERE user_id=?", Integer.class, userId);
        return count == null ? 0 : count;
    }
    @Override public List<Cleanup> cleanups(Long userId) {
        String sql = "SELECT cleanup_id,user_id,subject_id FROM mes_face_cleanup WHERE next_attempt_at<=NOW(6)"
                + (userId == null ? "" : " AND user_id=?") + " ORDER BY cleanup_id LIMIT 20";
        RowMapper<Cleanup> mapper = (rs, row) -> new Cleanup(rs.getLong(1), rs.getLong(2), rs.getString(3));
        return userId == null ? jdbc.query(sql, mapper) : jdbc.query(sql, mapper, userId);
    }
    @Override public void cleaned(long id) { jdbc.update("DELETE FROM mes_face_cleanup WHERE cleanup_id=?", id); }
    @Override public void cleanupFailed(long id) {
        jdbc.update("UPDATE mes_face_cleanup SET attempts=attempts+1,next_attempt_at=? WHERE cleanup_id=?", Timestamp.valueOf(LocalDateTime.now().plusSeconds(60)), id);
    }
    @Override public void recover() {
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(5);
        List<Long> interrupted = jdbc.queryForList("SELECT user_id FROM mes_face_binding WHERE state='ENROLLING' AND updated_at<? LIMIT 50", Long.class, Timestamp.valueOf(cutoff));
        for (Long userId : interrupted) tx.executeWithoutResult(status -> {
            Binding row = find(userId, true);
            if (row != null && "ENROLLING".equals(row.state()) && row.updatedAt().isBefore(cutoff)) {
                enrollmentFailed(userId, row.pendingSubject());
                audit(null, userId, "ENROLL_RECOVER", "INTERRUPTED");
            }
        });
        List<Long> orphaned = jdbc.queryForList("SELECT f.user_id FROM mes_face_binding f LEFT JOIN `user` u ON f.user_id=u.user_id "
                + "WHERE u.user_id IS NULL AND f.state='ACTIVE' LIMIT 50", Long.class);
        for (Long userId : orphaned) { revoke(userId); audit(null, userId, "ACCOUNT_REMOVED", "REVOKED"); }
    }
    @Override public void audit(Long actorId, Long targetId, String event, String result) {
        jdbc.update("INSERT INTO mes_face_audit(actor_user_id,target_user_id,event_type,result_code,created_at) VALUES (?,?,?,?,NOW(6))",
                actorId, targetId, event, result);
    }

    /* A single SQL projection is shared by detail, directory, filtering and summary counts. */
    private String managementProjection() {
        return "SELECT p.*, CASE WHEN state='ENROLLING' THEN 'UPDATING' "
                + "WHEN pending_cleanup>0 OR service_mismatch=1 OR (state='ACTIVE' AND image_present=0) "
                + "OR state NOT IN ('NONE','ACTIVE') THEN 'ERROR' "
                + "WHEN state='ACTIVE' THEN 'BOUND' ELSE 'UNBOUND' END AS management_state FROM ("
                + "SELECT u.user_id,u.username,u.real_name,u.department,u.status AS account_status,r.role_name,"
                + "COALESCE(f.state,'NONE') AS state,COALESCE(f.revision,0) AS revision,f.updated_at,f.consent_at,"
                + "CASE WHEN f.image_id IS NOT NULL THEN 1 ELSE 0 END AS image_present,"
                + "COALESCE(c.pending_cleanup,0) AS pending_cleanup,"
                + "CASE WHEN ? IS NOT NULL AND f.subject_id IS NOT NULL "
                + "AND f.subject_id NOT LIKE CONCAT('mes-',u.user_id,'-',?,'-%') THEN 1 ELSE 0 END AS service_mismatch "
                + "FROM `user` u LEFT JOIN `role` r ON r.role_id=u.role_id "
                + "LEFT JOIN mes_face_binding f ON f.user_id=u.user_id "
                + "LEFT JOIN (SELECT user_id,COUNT(*) AS pending_cleanup FROM mes_face_cleanup GROUP BY user_id) c ON c.user_id=u.user_id) p";
    }
    private final RowMapper<Map<String, Object>> managementMapper = (rs, row) -> {
        Map<String, Object> account = new LinkedHashMap<>();
        account.put("userId", rs.getLong("user_id")); account.put("username", rs.getString("username"));
        account.put("realName", rs.getString("real_name")); account.put("department", rs.getString("department"));
        account.put("roleName", rs.getString("role_name")); account.put("accountStatus", rs.getObject("account_status"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("account", account); result.put("state", rs.getString("state"));
        result.put("managementState", rs.getString("management_state"));
        result.put("enrolled", "ACTIVE".equals(rs.getString("state")) && rs.getInt("image_present") == 1);
        result.put("bindingRevision", rs.getLong("revision")); result.put("updatedAt", time(rs.getTimestamp("updated_at")));
        result.put("consentAt", time(rs.getTimestamp("consent_at"))); result.put("pendingCleanup", rs.getInt("pending_cleanup"));
        result.put("serviceMismatch", rs.getInt("service_mismatch") == 1); result.put("demoOnly", true);
        return result;
    };
    @Override public Map<String, Object> managementStatus(long userId, String scope) {
        var rows = jdbc.query("SELECT * FROM (" + managementProjection() + ") m WHERE user_id=?", managementMapper, scope, scope, userId);
        if (rows.isEmpty()) throw new FaceException(404, "TARGET_NOT_FOUND", "目标账号不存在");
        return rows.get(0);
    }
    @Override public boolean activeAccount(long userId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM `user` u JOIN `role` r ON r.role_id=u.role_id "
                + "WHERE u.user_id=? AND u.status=1 AND r.status=1", Long.class, userId) > 0;
    }
    @Override public Map<String, Object> directory(int page, int pageSize, String name, String username, String keyword,
                                                   String department, String state, String sort, String scope) {
        String from = " FROM (" + managementProjection() + ") m";
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>(); args.add(scope); args.add(scope);
        containsFilter(where, args, "real_name", name); containsFilter(where, args, "username", username);
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (real_name LIKE ? ESCAPE '!' OR username LIKE ? ESCAPE '!')");
            String pattern = "%" + keyword.trim().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
            args.add(pattern); args.add(pattern);
        }
        if (department != null && !department.isBlank()) { where.append(" AND department=?"); args.add(department.trim()); }
        if (state != null && !state.isBlank()) { where.append(" AND management_state=?"); args.add(state); }
        long total = jdbc.queryForObject("SELECT COUNT(*)" + from + where, Long.class, args.toArray());
        List<Object> paged = new ArrayList<>(args); paged.add(pageSize); paged.add((long) (page - 1) * pageSize);
        var items = jdbc.query("SELECT *" + from + where + " ORDER BY CASE WHEN updated_at IS NULL THEN 1 ELSE 0 END,updated_at "
                + ("updatedAtAsc".equals(sort) ? "ASC" : "DESC") + ",user_id ASC LIMIT ? OFFSET ?", managementMapper, paged.toArray());
        var summary = jdbc.queryForObject("SELECT COUNT(*) AS total,"
                + "COALESCE(SUM(CASE WHEN management_state='BOUND' THEN 1 ELSE 0 END),0) AS bound,"
                + "COALESCE(SUM(CASE WHEN management_state='UNBOUND' THEN 1 ELSE 0 END),0) AS unbound,"
                + "COALESCE(SUM(CASE WHEN management_state='ERROR' THEN 1 ELSE 0 END),0) AS abnormal" + from,
                (rs, row) -> Map.of("total", rs.getLong("total"), "bound", rs.getLong("bound"),
                        "unbound", rs.getLong("unbound"), "abnormal", rs.getLong("abnormal")), scope, scope);
        var departments = jdbc.queryForList("SELECT DISTINCT department FROM `user` WHERE department IS NOT NULL AND TRIM(department)<>'' ORDER BY department", String.class);
        return Map.of("items", items, "total", total, "page", page, "pageSize", pageSize, "summary", summary, "departments", departments);
    }
    private void containsFilter(StringBuilder sql, List<Object> args, String column, String value) {
        if (value == null || value.isBlank()) return;
        sql.append(" AND ").append(column).append(" LIKE ? ESCAPE '!'");
        args.add("%" + value.trim().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
    }
    @Override public Map<String, Object> auditHistory(long targetId, int page, int pageSize) {
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM mes_face_audit WHERE target_user_id=?", Long.class, targetId);
        var items = jdbc.query("SELECT a.audit_id,a.actor_user_id,a.target_user_id,a.event_type,a.result_code,a.created_at,"
                + "actor.real_name AS actor_name,actor.username AS actor_username,target.real_name AS target_name,target.username AS target_username "
                + "FROM mes_face_audit a LEFT JOIN `user` actor ON actor.user_id=a.actor_user_id "
                + "LEFT JOIN `user` target ON target.user_id=a.target_user_id WHERE a.target_user_id=? "
                + "ORDER BY a.created_at DESC,a.audit_id DESC LIMIT ? OFFSET ?", (rs, row) -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", rs.getLong("audit_id")); item.put("actorUserId", rs.getObject("actor_user_id"));
            item.put("actorName", rs.getString("actor_name")); item.put("actorUsername", rs.getString("actor_username"));
            item.put("targetUserId", rs.getObject("target_user_id")); item.put("targetName", rs.getString("target_name"));
            item.put("targetUsername", rs.getString("target_username")); item.put("eventType", rs.getString("event_type"));
            item.put("resultCode", rs.getString("result_code")); item.put("createdAt", time(rs.getTimestamp("created_at"))); return item;
        }, targetId, pageSize, (long) (page - 1) * pageSize);
        return Map.of("items", items, "total", total, "page", page, "pageSize", pageSize);
    }
}
