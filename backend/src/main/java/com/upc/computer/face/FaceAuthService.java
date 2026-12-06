package com.upc.computer.face;

import com.upc.computer.entity.User;
import com.upc.computer.mapper.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import java.util.Map;
import java.util.UUID;
import java.util.Locale;
import java.util.concurrent.Semaphore;

@Service
public class FaceAuthService {
    public static final String CONSENT_VERSION = "face-demo-2026-11-v5";
    public static final String NOTICE = "仅用于本 MES 的人脸录入和账号验证。点击开始后，浏览器会间隔采集画面并交由 CompreFace 检测；绿色检测框仅表示人脸与画质符合要求。管理中心由你手动拍摄，展示实际提交的照片和目标账号，确认后才保存；管理员代录入还须取得目标本人知情同意，并明确确认目标账号。登录在检测通过后自动提交，同一张图像须先通过本地 RGB 被动活体检测再进行账号比对；匹配测试仅检查相似度，不验证活体，也不生成登录凭证。可随时停止检测。MES 和本地活体服务不保存原始图像或特征向量，CompreFace 处理并保存录入的人脸特征；其原图留存由管理员配置。你可以随时撤销绑定。RGB 活体检测不能可靠抵御所有照片、屏幕翻拍、视频或其他攻击，仍仅限演示，请保留密码登录方式。";
    private static final Logger log = LoggerFactory.getLogger(FaceAuthService.class);
    private final FaceAuthProperties properties;
    private final FaceStore store;
    private final CompreFaceClient client;
    private final FaceLivenessClient liveness;
    private final FaceImageQuality quality;
    private final FaceAttemptGuard attempts;
    private final UserMapper users;
    private final Semaphore previewSlots = new Semaphore(2);
    public FaceAuthService(FaceAuthProperties properties, FaceStore store, CompreFaceClient client,
                           FaceImageQuality quality, FaceAttemptGuard attempts, UserMapper users, FaceLivenessClient liveness) {
        this.properties = properties; this.store = store; this.client = client;
        this.quality = quality; this.attempts = attempts; this.users = users;
        this.liveness = liveness;
    }
    public Map<String, Object> capabilities() {
        boolean livenessAvailable = properties.isEnabled() && properties.configured() && liveness.available();
        return Map.of("enabled", properties.isEnabled(), "configured", properties.configured(),
                "loginAllowed", properties.isEnabled() && properties.configured() && properties.isAllowDemoLogin() && livenessAvailable,
                "demoOnly", true, "livenessAvailable", livenessAvailable, "livenessRequired", true,
                "livenessMethod", "RGB_PASSIVE", "consentVersion", CONSENT_VERSION,
                "notice", NOTICE, "maxImageBytes", FaceImageQuality.MAX_BYTES);
    }
    public String challenge(String username, String ip) {
        requireLoginEnabled();
        requireUsername(username);
        return attempts.challenge(username, ip);
    }
    public Map<String, Object> preview(String image, boolean accepted, String version, String ip) {
        properties.requireService();
        consent(accepted, version);
        attempts.preview(ip);
        if (!previewSlots.tryAcquire()) throw new FaceException(503, "PREVIEW_BUSY", "人脸检测服务繁忙，请稍后重新开始");
        try {
            FaceImageQuality.Capture capture = quality.decode(image);
            var face = quality.singleFace(client.detect(capture.jpeg()), capture);
            var box = face.path("box");
            double width = capture.image().getWidth(), height = capture.image().getHeight();
            return Map.of("ready", true, "message", "检测到清晰的单人脸，请保持稳定", "box", Map.of(
                    "x", box.path("x_min").asDouble() / width,
                    "y", box.path("y_min").asDouble() / height,
                    "width", (box.path("x_max").asDouble() - box.path("x_min").asDouble()) / width,
                    "height", (box.path("y_max").asDouble() - box.path("y_min").asDouble()) / height));
        } catch (FaceException ex) {
            if (ex.status() == 422) return Map.of("ready", false, "message", ex.getMessage());
            throw ex;
        } finally { previewSlots.release(); }
    }
    public long verify(String username, String challengeId, String image, boolean consent, String consentVersion, String ip) {
        requireUsername(username);
        Long target = null;
        try {
            requireLoginEnabled();
            attempts.beginLogin(username, ip, challengeId);
            consent(consent, consentVersion);
            User user = users.getUserByUsername(username.trim());
            if (user == null || !Integer.valueOf(1).equals(user.getStatus()) || user.getRoleId() == null) throw mismatch();
            target = user.getUserId();
            FaceStore.Binding binding = store.find(target);
            if (binding == null || !"ACTIVE".equals(binding.state()) || binding.imageId() == null) throw mismatch();
            client.validateSubject(binding.subjectId());
            FaceImageQuality.Capture capture = quality.decode(image);
            var detected = quality.singleFace(client.detect(capture.jpeg()), capture);
            liveness.requireLive(capture, detected);
            store.audit(null, target, "LOGIN_LIVENESS", "PASSED");
            var face = quality.singleFace(client.verify(binding.imageId(), capture.jpeg()), capture);
            double similarity = similarity(face);
            auditScore(null, target, "LOGIN_SCORE", similarity, binding.revision());
            if (similarity < properties.getSimilarityThreshold()) throw mismatch();
            FaceStore.Binding latest = store.find(target);
            if (latest == null || !"ACTIVE".equals(latest.state()) || latest.revision() != binding.revision()
                    || !binding.imageId().equals(latest.imageId())) throw mismatch();
            store.audit(target, target, "LOGIN", "VERIFIED");
            attempts.success(username);
            return target;
        } catch (FaceException ex) {
            store.audit(null, target, "LOGIN", ex.reason());
            throw ex;
        }
    }
    /** Authenticated diagnostic only: compares with the current binding without enrollment or a login session. */
    public Map<String, Object> testMatch(long userId, String image, boolean accepted, String version) {
        properties.requireService();
        consent(accepted, version);
        FaceStore.Binding binding = store.find(userId);
        if (binding == null || !"ACTIVE".equals(binding.state()) || binding.imageId() == null) {
            throw new FaceException(409, "NOT_ENROLLED", "请先录入本人人脸，再进行匹配测试");
        }
        client.validateSubject(binding.subjectId());
        FaceImageQuality.Capture capture = quality.decode(image);
        var face = quality.singleFace(client.verify(binding.imageId(), capture.jpeg()), capture);
        double score = similarity(face);
        FaceStore.Binding latest = store.find(userId);
        if (latest == null || !"ACTIVE".equals(latest.state()) || latest.revision() != binding.revision()
                || !binding.imageId().equals(latest.imageId())) {
            throw new FaceException(409, "CONCURRENT_CHANGE", "绑定已变化，请重新进行匹配测试");
        }
        auditScore(userId, userId, "TEST_SCORE", score, binding.revision());
        return Map.of("similarity", score, "threshold", properties.getSimilarityThreshold(),
                "matched", score >= properties.getSimilarityThreshold(), "bindingRevision", binding.revision(),
                "demoOnly", true);
    }
    private double similarity(com.fasterxml.jackson.databind.JsonNode face) {
        var value = face.path("similarity");
        if (!value.isNumber()) throw CompreFaceClient.invalidResponse();
        double score = value.doubleValue();
        if (!Double.isFinite(score) || score < 0 || score > 1) throw CompreFaceClient.invalidResponse();
        return score;
    }
    private void auditScore(Long actorId, long targetId, String event, double score, long revision) {
        store.audit(actorId, targetId, event, String.format(Locale.ROOT, "S=%.5f;T=%.5f;R%d", score, properties.getSimilarityThreshold(), revision));
    }
    public Map<String, Object> status(long userId) {
        // Local management must remain available while recognition is disabled or unconfigured.
        return store.managementStatus(userId, scope());
    }
    public Map<String, Object> directory(int page, int pageSize, String name, String username, String keyword, String department, String state, String sort) {
        pagination(page, pageSize);
        for (String value : new String[]{name, username, keyword, department}) {
            if (value != null && value.length() > 100) throw new FaceException(400, "INVALID_FILTER", "筛选条件过长");
        }
        if (state != null && !state.isBlank() && !java.util.Set.of("BOUND", "UNBOUND", "UPDATING", "ERROR").contains(state)) {
            throw new FaceException(400, "INVALID_FILTER", "人脸状态筛选无效");
        }
        if (!java.util.Set.of("updatedAtDesc", "updatedAtAsc").contains(sort)) throw new FaceException(400, "INVALID_SORT", "排序方式无效");
        return store.directory(page, pageSize, name, username, keyword, department, state, sort, scope());
    }
    public Map<String, Object> auditHistory(long targetId, int page, int pageSize) {
        pagination(page, pageSize);
        status(targetId);
        return store.auditHistory(targetId, page, pageSize);
    }
    private void pagination(int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) throw new FaceException(400, "INVALID_PAGE", "分页参数无效，每页最多100条");
    }
    private String scope() { return properties.configured() ? properties.serviceScope() : null; }
    public Map<String, Object> serviceStatus() {
        String state, message;
        if (!properties.isEnabled()) { state = "DISABLED"; message = "人脸服务未启用"; }
        else if (!properties.configured()) { state = "NOT_CONFIGURED"; message = "人脸服务尚未配置完整"; }
        else {
            try {
                client.probeRecognition(); state = "AVAILABLE";
                message = "识别服务只读接口与鉴权可用；未检测人脸检测接口、活体或识别准确率";
            } catch (FaceException ex) { state = "UNAVAILABLE"; message = ex.getMessage(); }
        }
        return Map.of("state", state, "checkedAt", java.time.LocalDateTime.now(), "message", message);
    }
    public Map<String, Object> enroll(long userId, String image, boolean accepted, String version) {
        return enrollFor(userId, userId, userId, true, false, image, accepted, version);
    }
    public Map<String, Object> enrollDelegated(long actorId, long targetId, Long explicitTarget, boolean subjectConsent,
                                              String image, boolean accepted, String version) {
        return enrollFor(actorId, targetId, explicitTarget, subjectConsent, true, image, accepted, version);
    }
    private void activeTarget(long targetId) {
        User target = users.getUserById(targetId);
        if (target == null) throw new FaceException(404, "TARGET_NOT_FOUND", "目标账号不存在");
        if (!Integer.valueOf(1).equals(target.getStatus()) || target.getRoleId() == null || !store.activeAccount(targetId)) {
            throw new FaceException(409, "TARGET_INACTIVE", "目标账号或角色已停用，无法录入");
        }
    }
    private Map<String, Object> enrollFor(long actorId, long userId, Long explicitTarget, boolean subjectConsent, boolean delegated,
                                         String image, boolean accepted, String version) {
        String subject = null;
        String event = delegated ? "ADMIN_ENROLL" : "ENROLL";
        boolean begun = false;
        boolean activated = false;
        try {
            FaceStore.Binding existing = store.find(userId);
            if (existing != null && existing.imageId() != null) event = delegated ? "ADMIN_UPDATE" : "UPDATE";
            if (explicitTarget == null || explicitTarget != userId) throw new FaceException(400, "TARGET_MISMATCH", "请明确确认当前目标账号");
            if (!subjectConsent) throw new FaceException(400, "SUBJECT_CONSENT_REQUIRED", "请确认目标用户已知情并同意采集人脸");
            activeTarget(userId);
            properties.requireService();
            consent(accepted, version);
            if (existing != null && existing.subjectId() != null) client.validateSubject(existing.subjectId());
            if (store.pending(userId) > 0) throw new FaceException(409, "CLEANUP_PENDING", "仍有远端样本待清理，请清理完成后再录入或更新");
            FaceImageQuality.Capture capture = quality.decode(image);
            quality.singleFace(client.detect(capture.jpeg()), capture);
            subject = "mes-" + userId + "-" + properties.serviceScope() + "-" + UUID.randomUUID().toString().replace("-", "");
            if (!store.beginEnrollment(userId, subject)) throw new FaceException(409, "BUSY", "当前人脸正在更新，请稍后重试");
            begun = true;
            store.audit(actorId, userId, event, "STARTED");
            String imageId = client.enroll(subject, capture.jpeg());
            activeTarget(userId);
            store.activate(userId, subject, imageId, version);
            activated = true;
            store.audit(actorId, userId, event, "ACTIVE");
        } catch (RuntimeException ex) {
            if (begun && !activated) store.enrollmentFailed(userId, subject);
            store.audit(actorId, userId, event, ex instanceof FaceException face ? face.reason() : "FAILED");
            throw ex;
        }
        cleanup(userId, actorId);
        return status(userId);
    }
    public Map<String, Object> revoke(long actorId, long targetId) {
        return revokeFor(actorId, targetId, actorId != targetId);
    }
    public Map<String, Object> revokeDelegated(long actorId, long targetId) {
        return revokeFor(actorId, targetId, true);
    }
    private Map<String, Object> revokeFor(long actorId, long targetId, boolean delegated) {
        String event = delegated ? "ADMIN_DELETE" : "DELETE";
        try {
            status(targetId);
            store.revoke(targetId);
            store.audit(actorId, targetId, event, "LOCAL_REVOKED");
        } catch (RuntimeException ex) {
            store.audit(actorId, targetId, event, ex instanceof FaceException face ? face.reason() : "FAILED");
            throw ex;
        }
        cleanup(targetId, actorId);
        return status(targetId);
    }
    public void cleanup(Long userId) { cleanup(userId, null); }
    private void cleanup(Long userId, Long actorId) {
        if (!properties.isEnabled() || !properties.configured()) return;
        int remaining = userId == null ? 20 : 1;
        for (FaceStore.Cleanup item : store.cleanups(userId)) {
            if (remaining-- <= 0) break;
            try {
                client.deleteSubject(item.subjectId());
                store.audit(actorId, item.userId(), "REMOTE_DELETE", "DELETED");
                store.cleaned(item.id());
            } catch (RuntimeException ex) {
                store.cleanupFailed(item.id());
                store.audit(actorId, item.userId(), "REMOTE_DELETE", ex instanceof FaceException face ? face.reason() : "FAILED");
            }
        }
    }
    @Scheduled(fixedDelay = 30000, initialDelay = 30000)
    public void recoverAndCleanup() {
        if (!properties.isEnabled()) return;
        try { store.recover(); cleanup(null); }
        catch (RuntimeException ex) { log.warn("Face maintenance pending: check face schema and service configuration (payload omitted)"); }
    }
    private void requireLoginEnabled() {
        properties.requireService();
        if (!properties.isAllowDemoLogin()) throw new FaceException(403, "DEMO_DISABLED", "尚未开放人脸登录，请使用密码登录");
        liveness.requireReady();
    }
    private void consent(boolean accepted, String version) {
        if (!accepted || !CONSENT_VERSION.equals(version)) throw new FaceException(400, "CONSENT_REQUIRED", "请阅读并同意当前人脸信息授权说明");
    }
    private void requireUsername(String value) {
        if (value == null || value.isBlank() || value.length() > 64) throw new FaceException(400, "USERNAME_REQUIRED", "请输入有效账号");
    }
    private FaceException mismatch() { return new FaceException(401, "NOT_VERIFIED", "人脸验证未通过，请重新采集或使用密码登录"); }
}
