import { onBeforeUnmount, watch, type Ref } from 'vue';
import { onBeforeRouteLeave, onBeforeRouteUpdate } from 'vue-router';
import { account, type Row } from './api';

export const keyFields = ['技能', '项目', '工作', '岗位', '薪资'];
export function missingFields(fields: string[]) {
  return keyFields.filter((k) => !fields.includes(k));
}

export function fieldError(field: Row, blocks: string[]) {
  const text = field.text.trim();
  if (!text) return '请填写内容，或删除这条空白字段';
  if (text.length > 1000) return '请将长段落拆成 1000 字以内的片段';
  if (!field.block) return '';
  const src = blocks[field.block - 1] || '';
  if (!src.includes(text)) return '文字与原文不一致，请重新引用或改为「本人补充」';
  return src.indexOf(text) === src.lastIndexOf(text) ? '' : '这段文字出现多次，请带上相邻文字';
}

export function useEditGuard(dirty: Ref<boolean>) {
  const store = account();
  const before = (e: BeforeUnloadEvent) => {
    if (store.user && dirty.value) {
      e.preventDefault();
      e.returnValue = true;
    }
  };
  watch(dirty, (value) => {
    if (value) window.addEventListener('beforeunload', before);
    else window.removeEventListener('beforeunload', before);
  });
  onBeforeUnmount(() => window.removeEventListener('beforeunload', before));
  const leave = () =>
    !store.user || !dirty.value || window.confirm('有尚未保存的修改。确定放弃修改并离开吗？');
  onBeforeRouteLeave(leave);
  onBeforeRouteUpdate((to, from) => to.path === from.path || leave());
  return leave;
}

export function passwordIssue(password: string, confirm: string) {
  if (password && (Array.from(password).length < 12 || !password.trim()))
    return '密码至少需要 12 个字符';
  if (new TextEncoder().encode(password).length > 72) return '密码不能超过 72 字节，请适当缩短';
  if (confirm && password !== confirm) return '两次输入的密码不一致';
  return '';
}
