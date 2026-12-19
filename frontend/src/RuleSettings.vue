<script setup lang="ts">
import { ref, computed, onMounted } from 'vue';
import axios from 'axios';
import { History, RefreshCw } from 'lucide-vue-next';
import { Button } from '@/components/ui/button';
import { names, time, notify, post } from './api';
import { useEditGuard } from './ux';
import { usePages } from './pages';
import Pager from './Pager.vue';
import WeightPreview from './WeightPreview.vue';
import Weights from './Weights.vue';

const { result, loading, failed, fetchPage } = usePages();
const weights = ref<number[]>([]);
const saving = ref(false);
const version = ref<number>();
const conflicted = ref(false);
const savedWeights = ref<number[]>([]);
const weightChanged = computed(
  () => savedWeights.value.length > 0 && weights.value.some((w, i) => w !== savedWeights.value[i]),
);
useEditGuard(weightChanged);
const validWeights = computed(
  () =>
    weights.value.every((w) => Number.isInteger(w) && w >= 0 && w <= 100) &&
    weights.value.reduce((sum, n) => sum + n, 0) === 100,
);

async function load(page = result.page, size = result.size) {
  try {
    if (!(await fetchPage('/admin/rule-versions', {}, page, size))) return;
    const latest = result.extra.current;
    const keepDraft = weightChanged.value;
    if (keepDraft && version.value !== latest.id) conflicted.value = true;
    version.value = latest.id;
    savedWeights.value = [...latest.weights];
    if (!keepDraft || !weightChanged.value) revert();
  } catch {
    // The form stays editable while the history panel offers a retry.
  }
}
onMounted(() => load());
function revert() {
  weights.value = [...savedWeights.value];
  conflicted.value = false;
}
function usePrevious(values: number[]) {
  if (weightChanged.value && !window.confirm('用此版本替换尚未保存的试算数据？')) return;
  weights.value = [...values];
  document.querySelector<HTMLElement>('.weight-workspace input')?.focus();
  notify('已载入试算，保存新版本后才会生效');
}
async function policy() {
  if (
    saving.value ||
    loading.value ||
    failed.value ||
    !weightChanged.value ||
    !validWeights.value ||
    !version.value
  )
    return;
  saving.value = true;
  try {
    const next = await post('/admin/rule-versions?baseVersion=' + version.value, weights.value);
    version.value = next.id;
    savedWeights.value = [...weights.value];
    conflicted.value = false;
    await load(1);
    notify('已保存默认权重 V' + next.id);
  } catch (error) {
    if (!axios.isAxiosError(error) || error.response?.status !== 409) throw error;
    await load(1);
    notify('生效版本有变化，请核对后再保存', true);
  } finally {
    saving.value = false;
  }
}
</script>
<template>
  <div v-if="failed && !weights.length" class="empty">
    <button class="link" @click="load()">权重加载失败，重新加载</button>
  </div>
  <p v-else-if="!weights.length" role="status">正在加载权重…</p>
  <template v-else>
    <p v-if="conflicted" class="panel text-sm" role="alert">
      生效版本已更新，下方保留了你的修改。请与最新权重核对后再保存。
    </p>
    <div class="weight-workspace">
      <form class="panel stack" @submit.prevent="policy">
        <h2>维度分配</h2>
        <p class="muted text-sm">只对新建岗位生效，已发布岗位和历史报告保留原权重。</p>
        <fieldset class="stack" :disabled="saving">
          <Weights v-model="weights" />
          <div class="box text-sm">
            当前生效 · V{{ version }} · {{ savedWeights.map((n) => n + '%').join(' / ') }}
          </div>
          <div class="actions">
            <Button
              :disabled="!validWeights || !weightChanged || loading || failed"
              type="submit"
              >{{ saving ? '正在保存…' : '保存新版本' }}</Button
            >
            <button class="link" type="button" :disabled="!weightChanged" @click="revert()">
              撤销修改
            </button>
          </div>
        </fieldset>
      </form>
      <WeightPreview :weights="weights" :valid="validWeights" />
    </div>

    <section
      class="panel rule-history"
      data-page-top
      aria-label="权重版本记录"
      :aria-busy="loading"
    >
      <div class="row">
        <h3 class="with-icon">
          <History :size="18" />版本记录<span class="muted text-sm"
            >共 {{ result.total }} 个版本</span
          >
        </h3>
        <button class="link with-icon" :disabled="saving || loading" @click="load()">
          <RefreshCw :size="15" :class="{ 'animate-spin': loading }" />刷新
        </button>
      </div>
      <p v-if="failed" class="danger" role="alert">版本记录读取失败，请刷新后重试。</p>
      <template v-else>
        <div v-for="row in result.items" :key="row.id" class="rule-item">
          <div class="version-label">
            <b>V{{ row.id }}</b>
            <time :datetime="row.created_at">{{ time(row.created_at) }}</time>
          </div>
          <dl>
            <div v-for="(label, index) in names" :key="label">
              <dt>{{ label }}</dt>
              <dd>{{ row.weights[index] }}%</dd>
            </div>
          </dl>
          <span class="active-version" v-if="row.id === version">当前生效</span>
          <button
            v-else
            class="link"
            :disabled="saving || loading"
            @click="usePrevious(row.weights)"
          >
            载入试算
          </button>
        </div>
        <Pager :data="result" :busy="loading || saving" label="权重版本" @change="load" />
      </template>
    </section>
  </template>
</template>
<style scoped>
.rule-history {
  padding-block: 20px;
}
.rule-history h3 {
  gap: 9px;
  font-size: 18px;
}
.rule-history h3 span {
  font-weight: 400;
}
.rule-history > .row {
  margin-bottom: 5px;
}
.rule-item {
  display: grid;
  grid-template-columns: minmax(200px, 1fr) minmax(0, 2fr) 82px;
  gap: 22px;
  align-items: center;
  padding: 17px 0;
  border-top: 1px solid #e5ebf5;
  font-size: 14px;
}
.rule-item:first-of-type {
  border-top: none;
}
.rule-item:last-of-type {
  padding-bottom: 0;
}
.version-label {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.version-label b {
  font-size: 16px;
}
.rule-item time,
.rule-item dt {
  font-size: 13px;
  color: #59667a;
}
.rule-item dl {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 10px;
}
.rule-item dl > div {
  display: flex;
  align-items: baseline;
  gap: 8px;
  flex-wrap: wrap;
}
.rule-item dd {
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}
.active-version {
  color: #087361;
  background: #e4f8f2;
  text-align: center;
  padding: 5px 8px;
  border-radius: 20px;
  font-size: 13px;
}
@media (max-width: 970px) {
  .rule-item {
    grid-template-columns: 1fr auto;
    gap: 14px;
  }
  .rule-item dl {
    grid-column: 1/-1;
    grid-row: 2;
  }
  .rule-item dl > div {
    display: grid;
    gap: 3px;
  }
  .rule-item dt {
    font-size: 12px;
  }
  .version-label {
    gap: 3px 8px;
  }
}
</style>
