export function faceTime(value) {
  if (!value) return '—'
  // Backend LocalDateTime is already the MES server's local time, not UTC.
  const parts = String(value).match(/^(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})(?::(\d{2}))?/)
  return parts ? `${parts[1]}/${parts[2]}/${parts[3]} ${parts[4]}:${parts[5]}:${parts[6] || '00'}` : '—'
}

export function faceState(status) {
  if (!status) return { text: '读取中', type: 'info' }
  const state = status.managementState || (status.state === 'ENROLLING' ? 'UPDATING' : status.pendingCleanup || status.serviceMismatch ? 'ERROR' : status.enrolled ? 'BOUND' : 'UNBOUND')
  return ({ BOUND: { text: '已绑定', type: 'success' }, UNBOUND: { text: '未绑定', type: 'info' }, UPDATING: { text: '更新中', type: 'warning' }, ERROR: { text: '异常', type: 'danger' } })[state] || { text: '未知状态', type: 'warning' }
}

export const auditEvent = value => ({
  ENROLL: '首次录入', UPDATE: '更新人脸', ADMIN_ENROLL: '管理员录入', ADMIN_UPDATE: '管理员更新', DELETE: '删除绑定', ADMIN_DELETE: '管理员解绑',
  REMOTE_DELETE: '远端样本清理', ENROLL_RECOVER: '恢复中断录入', ACCOUNT_REMOVED: '账号删除后清理',
  ENROLL_AUTH: '录入身份验证', ADMIN_ENROLL_AUTH: '管理员录入验证', ADMIN_UPDATE_AUTH: '管理员更新验证', DELETE_AUTH: '删除身份验证', ADMIN_DELETE_AUTH: '管理员解绑验证',
  ADMIN_ACCESS: '管理员访问验证', LOGIN: '人脸登录', LOGIN_LIVENESS: '登录活体检测', LOGIN_SCORE: '登录匹配', TEST_AUTH: '匹配测试验证', TEST_SCORE: '匹配测试'
})[value] || '人脸操作'

export const auditResult = value => ({
  ACTIVE: '保存成功', STARTED: '已发起', LOCAL_REVOKED: '本地绑定已撤销', DELETED: '样本已清理', VERIFIED: '验证通过', PASSED: '检测通过',
  LIVENESS_REJECTED: '活体检测未通过', LIVENESS_UNAVAILABLE: '活体检测服务不可用', LIVENESS_NOT_CONFIGURED: '活体检测未配置', LIVENESS_INVALID_RESPONSE: '活体检测返回异常', LIVENESS_BUSY: '活体检测繁忙',
  PASSWORD_INVALID: '密码验证失败', FORBIDDEN: '无管理权限', CONSENT_REQUIRED: '缺少有效授权', SUBJECT_CONSENT_REQUIRED: '缺少目标用户授权',
  INVALID_TARGET: '目标账号无效', TARGET_MISMATCH: '目标账号不一致', TARGET_UNAVAILABLE: '目标账号不可用', USER_NOT_FOUND: '账号不存在', TARGET_NOT_FOUND: '账号不存在', TARGET_INACTIVE: '账号或角色已停用',
  BUSY: '正在更新，请稍后重试', CLEANUP_PENDING: '等待旧样本清理', UPSTREAM_FAILURE: '识别服务异常', UPSTREAM_UNAVAILABLE: '识别服务不可用',
  SERVICE_SCOPE_MISMATCH: '服务配置与绑定不一致', INTERRUPTED: '录入已中断', REVOKED: '绑定已撤销', FAILED: '操作失败', RATE_LIMITED: '操作过于频繁', IMAGE_QUALITY: '照片质量不符合要求', UPSTREAM_AUTH: '识别服务鉴权失败', NOT_CONFIGURED: '识别服务未配置'
})[value] || (/^S=/.test(value || '') ? '已记录匹配结果' : '未完成，请检查服务或授权')
