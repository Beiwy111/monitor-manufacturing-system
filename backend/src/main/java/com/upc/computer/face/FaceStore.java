package com.upc.computer.face;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public interface FaceStore {
    record Binding(long userId, String subjectId, String imageId, String pendingSubject,
                   String state, long revision, String consentVersion, LocalDateTime consentAt, LocalDateTime updatedAt) { }
    record Cleanup(long id, long userId, String subjectId) { }
    Binding find(long userId);
    boolean beginEnrollment(long userId, String subject);
    void activate(long userId, String subject, String imageId, String consentVersion);
    void enrollmentFailed(long userId, String subject);
    void revoke(long userId);
    int pending(long userId);
    List<Cleanup> cleanups(Long userId);
    void cleaned(long id);
    void cleanupFailed(long id);
    void recover();
    void audit(Long actorId, Long targetId, String event, String result);
    Map<String, Object> managementStatus(long userId, String serviceScope);
    Map<String, Object> directory(int page, int pageSize, String name, String username, String keyword, String department, String state, String sort, String serviceScope);
    Map<String, Object> auditHistory(long targetId, int page, int pageSize);
    boolean activeAccount(long userId);
}
