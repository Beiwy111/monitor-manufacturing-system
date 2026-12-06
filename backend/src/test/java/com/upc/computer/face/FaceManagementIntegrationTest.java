package com.upc.computer.face;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import java.util.HashMap;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises real controller, JDBC SQL and HTTP adapter against isolated synthetic fixtures. */
class FaceManagementIntegrationTest extends FaceAuthIntegrationTest {
    @Test void keywordMatchesEitherNameOrAccountAndEscapesWildcards() throws Exception {
        jdbc.update("UPDATE `user` SET real_name='Directory target',department='Office' WHERE user_id=2");
        for (String keyword : new String[]{"Directory", "bob"}) {
            JsonNode data = request("GET", "/auth/face/users?keyword=" + keyword + "&department=Office", adminToken, null).path("data");
            assertEquals(1, data.path("total").asInt());
            assertEquals(2, data.path("items").get(0).path("account").path("userId").asInt());
        }
        assertEquals(0, request("GET", "/auth/face/users?keyword=does-not-exist", adminToken, null).path("data").path("total").asInt());
        assertEquals(0, request("GET", "/auth/face/users?keyword=%25", adminToken, null).path("data").path("total").asInt());
        assertEquals(400, request("GET", "/auth/face/users?keyword=" + "a".repeat(101), adminToken, null).path("code").asInt());
        assertEquals(403, request("GET", "/auth/face/users?keyword=bob", aliceToken, null).path("code").asInt());
    }
    Map<String, Object> delegated(long target) {
        return new HashMap<>(Map.of("targetUserId", target, "subjectConsent", true, "imageBase64", aliceImage,
                "password", PASSWORD, "consent", true, "consentVersion", FaceAuthService.CONSENT_VERSION));
    }
    @Test void directoryAuditAndDelegationRequireCurrentAdminSession() throws Exception {
        for (String path : new String[]{"/auth/face/users", "/auth/face/users/2/audit", "/auth/face/service-status", "/auth/face/me/audit"}) {
            assertEquals(401, request("GET", path, null, null).path("code").asInt(), path);
        }
        assertEquals(403, request("GET", "/auth/face/users", aliceToken, null).path("code").asInt());
        assertEquals(403, request("GET", "/auth/face/users/2/audit", aliceToken, null).path("code").asInt());
        assertEquals(403, request("PUT", "/auth/face/users/2", aliceToken, delegated(2)).path("code").asInt());
        usersById.get(3L).setRoleId(1L);
        assertEquals(401, request("GET", "/auth/face/users", adminToken, null).path("code").asInt());
        assertNull(store.find(2));
    }
    @Test void directoryUsesRealCountsFiltersPaginationAndSafeConsistentStatus() throws Exception {
        enroll(aliceToken, aliceImage);
        jdbc.update("UPDATE `user` SET department='Office',real_name='Bob target' WHERE user_id=2");
        JsonNode page = request("GET", "/auth/face/users?page=1&pageSize=1", adminToken, null).path("data");
        assertEquals(3, page.path("total").asInt()); assertEquals(1, page.path("items").size());
        assertEquals(3, page.path("summary").path("total").asInt()); assertEquals(1, page.path("summary").path("bound").asInt());
        assertEquals(2, page.path("summary").path("unbound").asInt()); assertEquals(2, page.path("departments").size());
        JsonNode alice = request("GET", "/auth/face/users?username=alice&state=BOUND", adminToken, null).path("data");
        assertEquals(1, alice.path("total").asInt());
        assertEquals(request("GET", "/auth/face/users/1", adminToken, null).path("data"), alice.path("items").get(0));
        assertEquals("OPERATOR", alice.path("items").get(0).path("account").path("roleName").asText());
        JsonNode bob = request("GET", "/auth/face/users?name=Bob&department=Office&state=UNBOUND&sort=updatedAtAsc", adminToken, null).path("data");
        assertEquals(1, bob.path("total").asInt()); assertEquals(2, bob.path("items").get(0).path("account").path("userId").asInt());
        assertEquals(0, request("GET", "/auth/face/users?page=4&pageSize=1", adminToken, null).path("data").path("items").size());
        assertEquals(400, request("GET", "/auth/face/users?page=0", adminToken, null).path("code").asInt());
        assertEquals(400, request("GET", "/auth/face/users?sort=unsafe", adminToken, null).path("code").asInt());
        String output = page.toString() + alice + bob;
        for (String secret : new String[]{"password", "subjectId", "imageId", "pendingSubject", "feature", PASSWORD, "test-recognition-secret", "avatar"}) assertFalse(output.contains(secret), secret);
    }
    @Test void delegatedEnrollmentRequiresMatchingExplicitTargetConsentAndOperatorPassword() throws Exception {
        var body = delegated(2); body.remove("targetUserId");
        assertEquals(400, request("PUT", "/auth/face/users/2", adminToken, body).path("code").asInt());
        body.put("targetUserId", 1);
        assertEquals(400, request("PUT", "/auth/face/users/2", adminToken, body).path("code").asInt());
        body.put("targetUserId", 2); body.put("subjectConsent", false);
        assertEquals(400, request("PUT", "/auth/face/users/2", adminToken, body).path("code").asInt());
        body.put("subjectConsent", true); body.put("consentVersion", "old");
        assertEquals(400, request("PUT", "/auth/face/users/2", adminToken, body).path("code").asInt());
        body.put("consentVersion", FaceAuthService.CONSENT_VERSION); body.put("password", "wrong");
        assertEquals(403, request("PUT", "/auth/face/users/2", adminToken, body).path("code").asInt());
        assertNull(store.find(2)); assertTrue(examples.isEmpty());
        assertEquals(404, request("PUT", "/auth/face/users/99", adminToken, delegated(99)).path("code").asInt());
        usersById.get(2L).setStatus(0); jdbc.update("UPDATE `user` SET status=0 WHERE user_id=2");
        assertEquals(409, request("PUT", "/auth/face/users/2", adminToken, delegated(2)).path("code").asInt());
        assertTrue(jdbc.queryForObject("SELECT COUNT(*) FROM mes_face_audit WHERE actor_user_id=3 AND target_user_id=2", Integer.class) >= 6);
    }
    @Test void delegatedReplacementChangesOnlyTargetAndRetainsOldSampleOnFailure() throws Exception {
        enroll(bobToken, bobImage); String old = store.find(2).imageId(); enrollStatus.set(503);
        assertEquals(503, request("PUT", "/auth/face/users/2", adminToken, delegated(2)).path("code").asInt());
        assertEquals(old, store.find(2).imageId()); assertNull(store.find(3));
        assertEquals("ERROR", request("GET", "/auth/face/users/2", adminToken, null).path("data").path("managementState").asText());
        JsonNode audit = request("GET", "/auth/face/users/2/audit?pageSize=2", adminToken, null).path("data");
        assertTrue(audit.path("total").asInt() >= 4); assertEquals(2, audit.path("items").size());
        assertEquals(3, audit.path("items").get(0).path("actorUserId").asInt()); assertEquals(2, audit.path("items").get(0).path("targetUserId").asInt());
        assertEquals("fiction_admin", audit.path("items").get(0).path("actorUsername").asText());
        assertEquals(0, request("GET", "/auth/face/me/audit?userId=2", aliceToken, null).path("data").path("total").asInt());
    }
    @Test void delegatedEnrollmentSuccessAndCaptureDeleteFailuresAreAudited() throws Exception {
        usersById.get(2L).setPasswordHash("target-only-password");
        var body = delegated(2); body.put("imageBase64", "bad-data");
        assertEquals(422, request("PUT", "/auth/face/users/2", adminToken, body).path("code").asInt());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM mes_face_audit WHERE actor_user_id=3 AND target_user_id=2", Integer.class));
        JsonNode result = request("PUT", "/auth/face/users/2", adminToken, delegated(2));
        assertEquals(200, result.path("code").asInt(), result.toString()); assertNull(store.find(3)); assertEquals("ACTIVE", store.find(2).state());
        deleteStatus.set(503);
        request("DELETE", "/auth/face/users/2", adminToken, Map.of("password", PASSWORD));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM mes_face_audit WHERE event_type='REMOTE_DELETE' AND actor_user_id=3 AND target_user_id=2 AND result_code='UPSTREAM_FAILURE'", Integer.class));
        String subject = "mes-1-" + props.serviceScope() + "-" + "a".repeat(32); store.beginEnrollment(1, subject);
        assertEquals(409, request("DELETE", "/auth/face/users/1", adminToken, Map.of("password", PASSWORD)).path("code").asInt());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM mes_face_audit WHERE event_type='ADMIN_DELETE' AND result_code='BUSY' AND actor_user_id=3 AND target_user_id=1", Integer.class));
    }
    @Test void auditDistinguishesEnrollmentUpdateAndAdministratorOperations() throws Exception {
        assertEquals(200, enroll(aliceToken, aliceImage).path("code").asInt());
        assertEquals(200, enroll(aliceToken, bobImage).path("code").asInt());
        assertEquals(200, request("PUT", "/auth/face/users/2", adminToken, delegated(2)).path("code").asInt());
        assertEquals(200, request("PUT", "/auth/face/users/2", adminToken, delegated(2)).path("code").asInt());
        assertEquals(200, request("DELETE", "/auth/face/me", aliceToken, Map.of("password", PASSWORD)).path("code").asInt());
        assertEquals(200, request("DELETE", "/auth/face/users/2", adminToken, Map.of("password", PASSWORD)).path("code").asInt());
        for (String event : new String[]{"ENROLL", "UPDATE", "ADMIN_ENROLL", "ADMIN_UPDATE"}) {
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM mes_face_audit WHERE event_type=? AND result_code='ACTIVE'", Integer.class, event), event);
        }
        for (String event : new String[]{"DELETE", "ADMIN_DELETE"}) {
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM mes_face_audit WHERE event_type=? AND result_code='LOCAL_REVOKED'", Integer.class, event), event);
        }
        assertEquals(200, request("PUT", "/auth/face/users/3", adminToken, delegated(3)).path("code").asInt());
        assertEquals(200, request("DELETE", "/auth/face/users/3", adminToken, Map.of("password", PASSWORD)).path("code").asInt());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM mes_face_audit WHERE event_type='ADMIN_ENROLL' AND target_user_id=3 AND result_code='ACTIVE'", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM mes_face_audit WHERE event_type='ADMIN_DELETE' AND target_user_id=3 AND result_code='LOCAL_REVOKED'", Integer.class));
    }
    @Test void previousConsentVersionCannotAuthorizeNewDelegationOrCapture() throws Exception {
        var body = delegated(2); body.put("consentVersion", "face-demo-2026-11-v3");
        assertEquals(400, request("PUT", "/auth/face/users/2", adminToken, body).path("code").asInt());
        assertEquals(400, request("POST", "/auth/face/preview", null, body).path("code").asInt());
        assertNull(store.find(2)); assertTrue(examples.isEmpty());
    }
    @Test void directoryAbnormalCountsSortAndLiteralSearchFollowStoredState() throws Exception {
        enroll(aliceToken, aliceImage); enroll(bobToken, bobImage);
        jdbc.update("UPDATE mes_face_binding SET updated_at='2026-01-01 00:00:00' WHERE user_id=1");
        jdbc.update("UPDATE mes_face_binding SET updated_at='2026-02-01 00:00:00' WHERE user_id=2");
        JsonNode asc = request("GET", "/auth/face/users?sort=updatedAtAsc&pageSize=1", adminToken, null).path("data");
        JsonNode desc = request("GET", "/auth/face/users?sort=updatedAtDesc&pageSize=1", adminToken, null).path("data");
        assertEquals(1, asc.path("items").get(0).path("account").path("userId").asInt());
        assertEquals(2, desc.path("items").get(0).path("account").path("userId").asInt());
        assertEquals(0, request("GET", "/auth/face/users?username=%25", adminToken, null).path("data").path("total").asInt());
        store.beginEnrollment(2, "mes-2-" + props.serviceScope() + "-" + "b".repeat(32));
        JsonNode updating = request("GET", "/auth/face/users?state=UPDATING", adminToken, null).path("data");
        assertEquals(1, updating.path("total").asInt()); assertEquals(0, updating.path("summary").path("abnormal").asInt());
        assertEquals(request("GET", "/auth/face/users/2", adminToken, null).path("data"), updating.path("items").get(0));
        props.setRecognitionApiKey("other-scope");
        JsonNode error = request("GET", "/auth/face/users?state=ERROR", adminToken, null).path("data");
        assertEquals(1, error.path("total").asInt()); assertEquals(1, error.path("summary").path("abnormal").asInt());
        assertTrue(error.path("items").get(0).path("serviceMismatch").asBoolean());
        assertTrue(error.path("items").get(0).path("enrolled").asBoolean());
        assertEquals(400, request("GET", "/auth/face/me/audit?pageSize=101", aliceToken, null).path("code").asInt());
    }
    @Test void delegatedEnrollmentRejectsInactiveRoleAndTargetPasswordCannotAuthorizeAdmin() throws Exception {
        usersById.get(2L).setPasswordHash("target-only-password");
        var body = delegated(2); body.put("password", "target-only-password");
        assertEquals(403, request("PUT", "/auth/face/users/2", adminToken, body).path("code").asInt());
        jdbc.update("UPDATE `role` SET status=0 WHERE role_id=1");
        assertEquals(409, request("PUT", "/auth/face/users/2", adminToken, delegated(2)).path("code").asInt());
        assertNull(store.find(2)); assertTrue(examples.isEmpty());
    }
    @Test void serviceProbeChecksReadOnlyUpstreamAndDoesNotClaimDetectionHealth() throws Exception {
        JsonNode status = request("GET", "/auth/face/service-status", aliceToken, null).path("data");
        assertEquals("AVAILABLE", status.path("state").asText()); assertEquals(1, probeCalls.get());
        assertTrue(status.path("message").asText().contains("识别")); assertTrue(status.path("message").asText().contains("未"));
        assertTrue(status.hasNonNull("checkedAt")); assertTrue(examples.isEmpty());
        probeStatus.set(503); assertEquals("UNAVAILABLE", request("GET", "/auth/face/service-status", aliceToken, null).path("data").path("state").asText());
        props.setEnabled(false); assertEquals("DISABLED", request("GET", "/auth/face/service-status", aliceToken, null).path("data").path("state").asText());
        props.setEnabled(true); props.setDetectionApiKey("");
        assertEquals("NOT_CONFIGURED", request("GET", "/auth/face/service-status", aliceToken, null).path("data").path("state").asText());
        assertEquals(2, probeCalls.get());
    }
}
