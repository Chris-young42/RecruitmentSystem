<script setup lang="ts">
import { computed, ref } from 'vue';
import {
  BadgeCheck,
  Building2,
  ClipboardList,
  Clock3,
  FilePenLine,
  RefreshCw,
} from 'lucide-vue-next';
import { Button } from '@/components/ui/button';
import { account, api, notify, post, type User } from './api';
import { useEditGuard } from './ux';
import axios from 'axios';

const emit = defineEmits<{ approved: [] }>();
const store = account();
const company = computed(() => store.user?.company);
const name = ref<string>(company.value?.name || '');
const description = ref<string>(company.value?.description || '');
const busy = ref(false);
const pending = computed(() => company.value?.status === 'PENDING');
const rejected = computed(() => company.value?.status === 'REJECTED');
const edited = computed(
  () =>
    !pending.value &&
    (name.value !== (company.value?.name || '') ||
      description.value !== (company.value?.description || '')),
);
useEditGuard(edited);

async function submit() {
  if (busy.value || pending.value || !name.value.trim() || !description.value.trim()) return;
  busy.value = true;
  try {
    const data = { name: name.value.trim(), description: description.value.trim() };
    await post('/companies/review-requests', data);
    if (store.user) store.user.company = { ...data, status: 'PENDING' };
    notify('企业资料已提交审核');
  } finally {
    busy.value = false;
  }
}

async function refresh() {
  if (busy.value) return;
  busy.value = true;
  try {
    const user = await api<User>('/me');
    if (!store.user) return;
    store.user = user;
    if (user.company?.status === 'APPROVED') emit('approved');
    else if (pending.value) notify('资料仍在审核中，无需重复提交');
  } catch (e) {
    if (axios.isAxiosError(e) && e.response?.status === 401) {
      window.dispatchEvent(new Event('expired'));
      notify('请重新登录，查看最新的企业认证结果');
    } else throw e;
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <div class="company-setup">
    <article class="panel stack">
      <div class="row">
        <span class="icon"><Building2 /></span>
        <span class="setup-state" :class="{ rejected }">{{
          pending ? '审核中' : rejected ? '待修改' : '待提交'
        }}</span>
      </div>
      <h1>企业认证</h1>
      <template v-if="pending">
        <p class="muted" role="status">资料已提交。审核完成后，请重新登录查看结果。</p>
        <section class="submitted">
          <h2>{{ company?.name }}</h2>
          <p>{{ company?.description }}</p>
        </section>
        <Button :disabled="busy" @click="refresh"
          ><RefreshCw :class="{ 'animate-spin': busy }" />查看审核进度</Button
        >
      </template>
      <form class="stack" v-else @submit.prevent="submit">
        <div v-if="rejected" class="return-note">
          <strong>审核意见</strong>
          <p>{{ company?.note || '请核对企业资料后重新提交。' }}</p>
        </div>
        <p v-else class="muted">提交企业基本资料，通过审核后即可创建岗位。</p>
        <label
          >企业全称<input
            v-model="name"
            required
            maxlength="120"
            autocomplete="organization"
            placeholder="请与企业登记名称保持一致"
        /></label>
        <label
          >企业介绍与认证信息<textarea
            v-model="description"
            rows="6"
            required
            maxlength="2000"
            placeholder="简要介绍主营业务、工作地点和招聘团队，提供可供核实的公开信息。"
            aria-describedby="description-help"
          />
        </label>
        <div id="description-help" class="row muted">
          <span>请勿填写密码、证件号码等敏感信息。</span
          ><span>{{ description.length }} / 2000</span>
        </div>
        <Button :disabled="busy || !name.trim() || !description.trim()">{{
          busy ? '正在提交…' : rejected ? '重新提交审核' : '提交审核'
        }}</Button>
      </form>
    </article>
    <aside class="panel">
      <h2>从认证到发布</h2>
      <ol>
        <li :aria-current="!pending ? 'step' : undefined">
          <span><FilePenLine /></span>
          <div>
            <h3>{{ rejected ? '修改企业资料' : '填写企业资料' }}</h3>
            <p>使用企业全称，写清业务范围和招聘团队，方便平台核实。</p>
          </div>
        </li>
        <li :aria-current="pending ? 'step' : undefined">
          <span><Clock3 /></span>
          <div>
            <h3>平台审核</h3>
            <p>管理员核对企业信息。资料被退回时，可在此查看原因并修改。</p>
          </div>
        </li>
        <li>
          <span><BadgeCheck /></span>
          <div>
            <h3>创建并提交岗位</h3>
            <p>填写职责与要求，核对岗位画像和匹配权重。岗位审核通过后即可接收投递。</p>
          </div>
        </li>
      </ol>
      <div class="prep">
        <h3 class="with-icon"><ClipboardList :size="17" />可以提前准备</h3>
        <p>岗位名称、工作城市、月薪范围、主要职责与必备技能。</p>
      </div>
    </aside>
  </div>
</template>
<style scoped>
.company-setup {
  display: grid;
  grid-template-columns: minmax(0, 1.4fr) minmax(300px, 1fr);
  gap: 24px;
  align-items: start;
  max-width: 1010px;
  width: 100%;
  margin-inline: auto;
}
.company-setup .panel {
  padding: clamp(22px, 3vw, 34px);
  min-width: 0;
}
.company-setup h1 {
  font-size: clamp(25px, 3vw, 34px);
}
.company-setup h2 {
  font-size: 21px;
}
.company-setup h3 {
  font-size: 16px;
}
.company-setup .icon {
  margin: 0;
}
.company-setup p {
  line-height: 1.75;
  overflow-wrap: anywhere;
  white-space: pre-line;
}
.setup-state {
  color: #175fb0;
  background: #eaf3ff;
  padding: 6px 12px;
  border-radius: 20px;
  font-size: 13px;
  font-weight: 600;
}
.setup-state.rejected,
.return-note {
  color: #89520d;
  background: #fff5e3;
}
.return-note,
.submitted,
.prep {
  border-radius: 16px;
  padding: 18px;
}
.submitted {
  background: #f6f8fb;
  overflow-wrap: anywhere;
}
.submitted p {
  margin-top: 10px;
  max-height: 17em;
  overflow: auto;
}
#description-help {
  font-size: 13px;
  margin-top: -10px;
  align-items: flex-start;
}
#description-help > span:last-child {
  white-space: nowrap;
  margin-left: auto;
}
.company-setup ol {
  margin: 24px 0;
}
.company-setup li {
  display: flex;
  position: relative;
  gap: 14px;
}
.company-setup li + li {
  padding-top: 24px;
}
.company-setup li:not(:last-child)::before {
  position: absolute;
  content: '';
  top: 38px;
  left: 18px;
  height: calc(100% - 14px);
  border-left: 1px solid #dfe6f2;
}
.company-setup li:nth-child(2)::before {
  top: 62px;
  height: calc(100% - 38px);
}
.company-setup li > span {
  display: grid;
  place-items: center;
  flex: 0 0 37px;
  height: 37px;
  background: #edf1f7;
  color: #5a6980;
  border-radius: 50%;
}
.company-setup li > span svg {
  width: 19px;
}
.company-setup li[aria-current] h3 {
  color: #096acb;
}
.company-setup li[aria-current] > span {
  background: #0873dc;
  color: white;
}
.company-setup aside p {
  font-size: 14px;
  color: #58687d;
  margin-top: 4px;
}
.prep {
  background: #f1f7ff;
  color: #215b94;
}
@media (max-width: 810px) {
  .company-setup {
    grid-template-columns: minmax(0, 1fr);
    max-width: 600px;
    gap: 16px;
  }
}
</style>
