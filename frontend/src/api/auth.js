/**
 * 认证接口（Mock 模式下由 stores/user.js 直接处理，此处预留真实后端对接）
 */
import request from '@/utils/request'

export function login(data) {
  return request.post('/auth/login', data)
}

export function register(data) {
  return request.post('/auth/register', data)
}

export function getUserInfo(config) {
  return request.get('/auth/userInfo', config)
}

export function getMenus(config) {
  return request.get('/auth/menus', config)
}

export function logout(token) {
  const config = token ? { headers: { Authorization: `Bearer ${token}` } } : {}
  return request.post('/auth/logout', null, config)
}
