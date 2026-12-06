import request from '@/utils/request'
export async function exportSavedInspection(id) {
  if (!Number.isSafeInteger(Number(id)) || Number(id) <= 0) throw new Error('请先选择已保存的检验单')
  const blob = await request.get('/training/quality/export', { params: { inspectionId: id }, responseType: 'blob', silent: true })
  if (!blob.type.includes('spreadsheetml')) throw new Error('导出失败，请核对登录权限和检验单')
  const url = URL.createObjectURL(blob), link = document.createElement('a')
  link.href = url; link.download = `inspection-${id}.xlsx`; link.click(); window.setTimeout(() => URL.revokeObjectURL(url), 1000)
}
