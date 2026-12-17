import axios from 'axios';
import { defineStore } from 'pinia';
import { ref } from 'vue';

export type Row = Record<string, any>;
export interface User {
  id: number;
  username: string;
  role: 'CANDIDATE' | 'EMPLOYER' | 'ADMIN';
  company?: Row;
  must_change: boolean;
  expiresAt: number;
  absoluteEnd: number;
}
export const notice = ref(''),
  failure = ref(false);
let timer = 0;
export function notify(message: string, error = false) {
  failure.value = error;
  notice.value = message;
  window.clearTimeout(timer);
  timer = window.setTimeout(() => (notice.value = ''), 4800);
}
export function problem(e: unknown) {
  if (axios.isAxiosError(e))
    return (
      e.response?.data?.message ||
      ({ 401: '请重新登录', 403: '操作未获授权，请刷新后重试', 409: '记录已更新' } as Row)[
        e.response?.status || 0
      ] ||
      (
        {
          400: '请核对填写的内容',
          404: '记录不存在或已失效',
          413: '文件过大，请缩小后重试',
          429: '操作频繁，请稍后重试',
          500: '服务暂时异常，请重试',
          502: '服务暂时不可用，请稍后重试',
          503: '服务暂时不可用，请稍后重试',
        } as Row
      )[e.response?.status || 0] ||
      (e.code === 'ECONNABORTED' ? '请求超时，请检查网络后重试' : '服务连接失败，请稍后重试')
    );
  return e instanceof Error ? e.message : '操作失败';
}
const http = axios.create({ baseURL: '/api/v1', timeout: 85000 });
export async function resumePdf(id: number, signal: AbortSignal) {
  try {
    return (
      await http.get<ArrayBuffer>('/resumes/' + id + '/file?preview=true', {
        responseType: 'arraybuffer',
        signal,
      })
    ).data;
  } catch (e) {
    if (axios.isAxiosError(e) && e.response?.status === 401)
      window.dispatchEvent(new Event('expired'));
    throw e;
  }
}
let csrf: Promise<string> | null = null;
export async function api<T = any>(
  url: string,
  method = 'get',
  data?: any,
  background = false,
): Promise<T> {
  const write = method !== 'get';
  try {
    const token = write ? await (csrf ??= http.get('/auth/csrf').then((r) => r.data.token)) : null;
    return (
      await http.request({
        url,
        method,
        data,
        headers: token ? { 'X-CSRF-TOKEN': token } : background ? { 'X-Background-Poll': '1' } : {},
      })
    ).data;
  } catch (e) {
    csrf = null;
    if (
      axios.isAxiosError(e) &&
      e.response?.status === 401 &&
      url !== '/me' &&
      url !== '/auth/login'
    )
      window.dispatchEvent(new Event('expired'));
    throw e;
  } finally {
    if (url.startsWith('/auth/') && url != '/auth/renew') csrf = null;
  }
}
export const post = (path: string, data?: any) => api(path, 'post', data);
export async function poll(payload: Row) {
  for (let i = 0; i < 240; i++) {
    await new Promise((resolve) => setTimeout(resolve, 900));
    const t = await api('/tasks/' + payload.taskId);
    if (t.status === 'DONE') return t.result;
    if (t.status === 'FAILED') throw new Error(t.error);
  }
  throw new Error('任务仍在处理，可稍后查看');
}
export const account = defineStore('account', () => {
  const user = ref<User | null>(null);
  const reviewCount = ref(0);
  const bus = new BroadcastChannel('resumei-session');
  let renewing = false;
  async function sync() {
    try {
      user.value = await api<User>('/me');
    } catch {
      user.value = null;
    }
  }
  async function renew() {
    if (!user.value || renewing) return;
    renewing = true;
    try {
      user.value = await post('/auth/renew');
      bus.postMessage('renewed');
    } finally {
      renewing = false;
    }
  }
  function changed() {
    bus.postMessage('changed');
  }
  bus.onmessage = (e) => {
    if (e.data === 'changed') location.reload();
    else if (e.data === 'renewed') sync();
  };
  return { user, sync, renew, changed, reviewCount };
});
export const labels: Record<string, string> = {
  APPLIED: '已投递',
  SCREENED: '初筛通过',
  SCHEDULED: '已约面',
  PASSED: '面试通过',
  HIRED: '已录用',
  REJECTED: '未通过',
  WITHDRAWN: '已撤回',
  PENDING: '审核中',
  APPROVED: '已通过',
  DRAFT: '草稿',
  OPEN: '招聘中',
  CLOSED: '已下架',
  PAUSED: '已暂停',
  PUBLISHED: '已发布',
  WAITING: '计算中',
  SCORED: '已评分',
  PARTIAL: '待补充或核对',
  LEGACY: '待重评',
  CONFLICT: '条件冲突',
  VERIFY: '待核实',
  ERROR: '计算异常',
  USED: '已采用',
  DISCARDED: '已弃用',
};
export const names = ['技能语义', '项目相关性', '工作经历', '求职意向'];
export function money(job: Row) {
  return job.low / 1000 + '–' + job.high / 1000 + 'K';
}
export const time = (s: string) =>
  s ? new Date(s).toLocaleString('zh-CN', { hour12: false }) : '—';
export const routeHome = (u?: User | null) =>
  u?.must_change
    ? '/account'
    : u?.role === 'ADMIN'
      ? '/admin/models'
      : u?.role === 'EMPLOYER'
        ? '/employer'
        : '/';
