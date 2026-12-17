<script setup lang="ts">
import { ref, computed, onMounted, onUnmounted, nextTick } from 'vue';
import { init, use, type ECharts } from 'echarts/core';
import { BarChart } from 'echarts/charts';
import { GridComponent, TooltipComponent } from 'echarts/components';
import { CanvasRenderer } from 'echarts/renderers';
import { Button } from '@/components/ui/button';
import { problem, api, post, poll, type Row } from './api';
use([BarChart, GridComponent, TooltipComponent, CanvasRenderer]);
const day = (n: number) =>
  new Date(Date.now() + 28800000 - 86400000 * n).toISOString().slice(0, 10);
const filters = ref({ company: '', category: '', from: day(29), to: day(0) });
const data = ref<Row>(),
  chart = ref<HTMLDivElement>(),
  ai = ref<Row>(),
  busy = ref(false);
const stages = ['浏览', '投递', '初筛通过', '已约面', '已录用'],
  keys = ['views', 'applications', 'screened', 'scheduled', 'hired'];
const fetching = ref(false),
  message = ref('');
const changed = computed(
  () => !!data.value && Object.entries(filters.value).some(([k, v]) => data.value?.[k] !== v),
);
function range(days: number) {
  filters.value.from = day(days - 1);
  filters.value.to = day(0);
  load();
}
let instance: ECharts | undefined;
async function load() {
  if (fetching.value || busy.value) return;
  message.value = '';
  if (filters.value.from > filters.value.to) {
    message.value = '开始日期不能晚于截止日期';
    return;
  }
  fetching.value = true;
  try {
    data.value = await api('/admin/funnel?' + new URLSearchParams(filters.value));
    ai.value = undefined;
    await nextTick();
    if (!chart.value) return;
    if (!data.value?.c0) return;
    instance ??= init(chart.value);
    instance.resize();
    instance.setOption({
      tooltip: {},
      grid: { left: 76, right: 40, top: 8, bottom: 8 },
      xAxis: { type: 'value', show: false },
      yAxis: {
        type: 'category',
        data: stages,
        inverse: true,
        axisLine: { show: false },
        axisTick: { show: false },
      },
      series: [
        {
          type: 'bar',
          barWidth: 20,
          itemStyle: { color: '#0071e3', borderRadius: 7 },
          label: { show: true, position: 'right' },
          data: stages.map((_, i) => data.value!['c' + i]),
        },
      ],
    });
  } catch (e) {
    message.value = problem(e);
  } finally {
    fetching.value = false;
  }
}
async function analyze() {
  busy.value = true;
  try {
    ai.value = await poll(
      await post('/admin/metric-snapshots/' + data.value!.snapshotId + '/analysis'),
    );
  } finally {
    busy.value = false;
  }
}
function resize() {
  instance?.resize();
}
onMounted(() => {
  window.addEventListener('resize', resize);
  return load();
});
onUnmounted(() => {
  window.removeEventListener('resize', resize);
  instance?.dispose();
});
</script>
<template>
  <div class="row flex-wrap">
    <div class="tab-row" role="group" aria-label="常用时间范围">
      <button
        v-for="days in [7, 30, 90]"
        :key="days"
        :disabled="busy || fetching"
        :aria-pressed="filters.from === day(days - 1) && filters.to === day(0)"
        @click="range(days)"
      >
        近 {{ days }} 天
      </button>
    </div>
    <small v-if="data"
      >统计期间　{{ data.from }} 至 {{ data.to }} {{ data.company }} {{ data.category }}</small
    >
  </div>
  <form class="grid md:grid-cols-5 gap-3 items-end panel metrics-filters" @submit.prevent="load">
    <label>开始日期<input type="date" v-model="filters.from" required /></label
    ><label>截止日期<input type="date" v-model="filters.to" required /></label
    ><label>企业<input v-model="filters.company" /></label
    ><label>岗位类别<input v-model="filters.category" /></label
    ><Button :disabled="busy || fetching">{{ fetching ? '查询中…' : '查询' }}</Button>
  </form>
  <p role="alert" v-if="message" class="danger">
    {{ message }} <button class="link" @click="load">重试</button>
  </p>
  <p v-else-if="changed" class="muted" role="status">条件已更改，点击「查询」更新统计。</p>
  <div v-if="data" class="panel indicators">
    <div v-for="(key, i) in keys" :key="key">
      <small>{{ stages[i] }}</small><strong>{{ data[key] }}</strong>
    </div>
  </div>
  <div v-if="data" class="grid lg:grid-cols-[1.7fr_1fr] gap-5">
    <div class="panel stack min-w-0">
      <h2>同批转化</h2>
      <p class="muted">按登录求职者与岗位配对去重 · 快照 #{{ data.snapshotId }}</p>
      <div
        ref="chart"
        class="h-56 w-full"
        role="img"
        aria-label="同批求职者各阶段数量，明细见下表"
        v-show="data.c0"
      />
      <p class="box muted" v-if="!data.c0">
        本期没有可追踪的首次浏览记录，暂时无法计算同批转化率。
      </p>
      <div class="row muted"><span>阶段</span><span>期间发生量 / 相邻转化率</span></div>
      <details v-for="(s, i) in stages" :key="s">
        <summary>
          {{ s }}　{{ data[keys[i]] }}　{{
            i && data['c' + (i - 1)]
              ? ((100 * data['c' + i]) / data['c' + (i - 1)]).toFixed(1) + '%'
              : '—'
          }}
        </summary>
        <p>
          同批到达 {{ data['c' + i] }} 个配对。{{
            i
              ? '取状态日志首次进入当前阶段的时间。'
              : '来自本期首次浏览事件，期间发生量包含匿名浏览。'
          }}
        </p>
      </details>
    </div>
    <div class="panel stack">
      <h2>处理效率</h2>
      <div class="box">
        <p class="muted">平均首次处理</p>
        <strong class="score">{{ data.hours == null ? '暂无数据' : data.hours + ' 小时' }}</strong>
      </div>
      <div>
        <p
          v-for="(name, key) in {
            pending: '待处理',
            interviewed: '面试完成',
            untracked: '无浏览关联',
            visitors: '去重访客',
          }"
          :key="key"
          class="row line"
        >
          <span class="muted">{{ name }}</span><strong>{{ data[key] }}</strong>
        </p>
      </div>
      <Button :disabled="busy || fetching || changed || !data.c0" @click="analyze">{{
        busy ? '分析中…' : '生成 AI 解读'
      }}</Button>
      <p v-if="ai">
        {{ stages[ai.index] }} {{ data['c' + ai.index] }} → {{ stages[ai.index + 1] }}
        {{ data['c' + (ai.index + 1)] }}。待验证原因 · {{ ai.hypothesis }}
      </p>
    </div>
  </div>
</template>
