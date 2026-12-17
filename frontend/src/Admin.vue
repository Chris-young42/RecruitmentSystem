<script setup lang="ts">
import Pager from './Pager.vue';
import { usePages } from './pages';
import { ref, onMounted, onUnmounted, defineAsyncComponent } from 'vue';
import { useRoute } from 'vue-router';
import { api, post, notify, time, type Row } from './api';
import { Button } from '@/components/ui/button';
import { RefreshCw, ShieldCheck } from 'lucide-vue-next';
import JobProfile from './JobProfile.vue';
import Models from './Models.vue';
import Weights from './Weights.vue';
const Metrics = defineAsyncComponent(() => import('./Metrics.vue'));
const tab = String(useRoute().params.tab),
  titles: Record<string, string> = {
    metrics: '招聘概览',
    reviews: '审核中心',
    models: '模型配置',
    rules: '默认匹配权重',
    logs: '日志与反馈',
  };
const subtitles: Record<string, string> = {
  models: '管理云端服务的访问凭据。保存后可分别测试连接。',
  metrics: '按企业、岗位类别与时间查看招聘转化和处理时长。',
  reviews: '核对企业认证资料和岗位内容，退回时请注明修改意见。',
  logs: '查看模型调用、操作审计与招聘人员提交的反馈。',
  rules: '配置技能、项目、经历和意向在综合分中的占比。',
};
const { result, loading, failed, fetchPage } = usePages();
const weights = ref<number[]>([]),
  type = ref('model-calls'),
  query = ref(''),
  ready = ref(false);
const saving = ref('');
const notes = ref<Record<string, string>>({});
let searchTimer = 0;
async function load(page = result.page, size = result.size) {
  clearTimeout(searchTimer);
  if (tab === 'rules') weights.value = await api('/rules');
  else if (tab === 'logs' || tab === 'reviews') {
    const path = tab === 'reviews' ? 'reviews' : type.value;
    if (!(await fetchPage('/admin/' + path, { q: query.value.trim() }, page, size))) return;
    if (path === 'feedback') {
      for (const row of result.items) notes.value['feedback' + row.id] ??= row.outcome || '';
    }
  }
  ready.value = true;
}
onMounted(() => load());
onUnmounted(() => clearTimeout(searchTimer));
function search() {
  clearTimeout(searchTimer);
  searchTimer = window.setTimeout(() => load(1), 280);
}
function changeType() {
  query.value = '';
  result.items = [];
  result.total = 0;
  ready.value = false;
  return load(1);
}
async function review(r: Row, approve: boolean) {
  const key = r.kind + r.id;
  if (saving.value) return;
  if (!approve && !notes.value[key]?.trim()) {
    notify('请填写退回意见', true);
    document.getElementById('note-' + key)?.focus();
    return;
  }
  saving.value = key;
  try {
    await post('/admin/reviews', { id: r.id, kind: r.kind, note: notes.value[key] || '', approve });
    delete notes.value[key];
    await load();
    notify('审核结果已保存');
  } finally {
    saving.value = '';
  }
}
async function policy() {
  if (saving.value) return;
  saving.value = 'rules';
  try {
    await post('/admin/rule-versions', weights.value);
  } finally {
    saving.value = '';
  }
  notify('已更新新岗位默认权重');
}
async function resolve(r: Row) {
  await api('/admin/feedback/' + r.id, 'put', { outcome: notes.value['feedback' + r.id] });
  notify('已保存处理结果');
}
</script>
<template>
  <section class="page wrap stack" data-page-top>
    <div class="row">
      <h1>{{ titles[tab] }}</h1>
      <button v-if="['reviews', 'logs'].includes(tab)" class="link with-icon" @click="load()">
        <RefreshCw />刷新
      </button>
    </div>
    <p class="muted subtitle">{{ subtitles[tab] }}</p>
    <Models v-if="tab === 'models'" />
    <Metrics v-else-if="tab === 'metrics'" />
    <form
      class="panel stack"
      v-else-if="tab === 'rules' && weights.length"
      @submit.prevent="policy"
    >
      <p>只对新建岗位生效，已发布岗位和历史报告保留原权重。</p>
      <Weights v-model="weights" /><Button class="self-start" :disabled="!!saving" type="submit">{{
        saving ? '正在保存…' : '保存新版本'
      }}</Button>
    </form>
    <template v-else-if="tab === 'reviews'">
      <div v-if="!result.items.length && ready && !failed" class="empty">
        <ShieldCheck />
        <h3>审核队列已清空</h3>
        <p>暂无待审企业和岗位</p>
      </div>
      <article class="panel stack review-card" v-for="r in result.items" :key="r.kind + r.id">
        <h3>
          {{ r.kind === 'company' ? '企业 · ' + r.name : '岗位 · ' + r.title + ' · ' + r.company }}
        </h3>
        <p class="pre">{{ r.description || r.original }}</p>
        <template v-if="r.profile"
          ><p>{{ r.city }} · {{ r.low }}–{{ r.high }} 元/月 · {{ r.category }}</p>
          <JobProfile class="box" :profile="r.profile" :weights="r.weights"
        /></template>
        <input
          :id="'note-' + r.kind + r.id"
          aria-label="审核意见"
          v-model="notes[r.kind + r.id]"
          placeholder="审核意见，退回时必填"
          maxlength="500"
        />
        <div class="actions">
          <Button :disabled="!!saving" @click="review(r, true)">{{
            saving === r.kind + r.id ? '正在保存…' : '审核通过'
          }}</Button><Button variant="secondary" :disabled="!!saving" @click="review(r, false)"
            >退回修改</Button
          >
        </div>
      </article></template
    >
    <template v-else-if="tab === 'logs'">
      <div class="grid md:grid-cols-[200px_1fr] gap-3">
        <select v-model="type" @change="changeType" aria-label="记录类型">
          <option value="model-calls">模型调用</option>
          <option value="audits">操作审计</option>
          <option value="feedback">解释反馈</option></select
        ><input
          type="search"
          v-model="query"
          placeholder="搜索全部记录，支持追踪号、状态、类型"
          maxlength="150"
          @input="search"
          @keydown.enter.prevent="load(1)"
        />
      </div>
      <section class="panel logs" :aria-busy="loading">
        <p class="muted" v-if="!result.items.length && ready && !failed">
          {{ query ? '没有符合条件的记录' : '暂无记录' }}
          <button
            v-if="query"
            class="link"
            @click="
              query = '';
              load(1);
            "
          >
            清空搜索
          </button>
        </p>
        <div v-for="r in result.items" :key="r.id" class="line">
          <div class="row flex-wrap">
            <b
              >{{ r.action || r.purpose || '报告反馈 #' + r.report }} ·
              {{ r.target || r.model || r.reason }}</b
            ><small>{{ time(r.created_at) }}</small>
          </div>
          <div v-if="r.status" class="actions log-data">
            <span :class="r.status === 'OK' ? 'status ok' : 'danger'">{{
              r.status === 'OK' ? '请求成功' : r.status
            }}</span>
            <small>{{ r.elapsed_ms }} ms</small><small>{{ r.tokens }} tokens</small>
          </div>
          <p class="muted" v-if="r.trace">
            追踪号 {{ r.trace }} {{ r.actor ? ' · 操作人 #' + r.actor : '' }}
          </p>
          <div class="actions" v-if="r.report">
            <input v-model="notes['feedback' + r.id]" placeholder="反馈处理结果" /><Button
              @click="resolve(r)"
              >保存</Button
            >
          </div>
        </div>
      </section>
    </template>
    <template v-if="tab === 'logs' || tab === 'reviews'">
      <p v-if="failed" class="danger">
        加载失败 <button class="link" @click="load()">重试</button>
      </p>
      <p v-else-if="loading && !ready" role="status">正在加载记录…</p>
      <Pager :label="titles[tab]" :data="result" :busy="loading" @change="load" />
    </template>
  </section>
</template>
