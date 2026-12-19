<script setup lang="ts">
import { computed, ref } from 'vue';
import { Calculator } from 'lucide-vue-next';
import { names } from './api';

const props = defineProps<{ weights: number[]; valid: boolean }>();
const scores = ref([90, 80, 75, 85]);
const example = computed(() => props.weights.map((weight, i) => weight * scores.value[i]));
const total = computed(() => example.value.reduce((sum, n) => sum + n, 0) / 100);
</script>
<template>
  <section class="panel weight-example">
    <div class="row">
      <h2 class="with-icon"><Calculator :size="19" />权重试算</h2>
      <span class="status">演示数据</span>
    </div>
    <p class="muted text-sm">拖动各维度的示例得分，查看权重变化对总分的影响。试算不会保存。</p>
    <div class="example-line" v-for="(name, i) in names" :key="name">
      <label :for="'example-' + i">{{ name }}</label>
      <input
        :id="'example-' + i"
        :aria-label="name + '示例得分'"
        type="range"
        min="1"
        max="100"
        step="1"
        v-model.number="scores[i]"
      />
      <span>{{ scores[i] }} × {{ weights[i] || 0 }}%</span>
      <b>{{ valid ? (example[i] / 100).toFixed(2) : '—' }}</b>
    </div>
    <div class="example-total">
      <span>{{ valid ? '示例综合分' : '请先将权重调至 100%' }}</span>
      <output>{{ valid ? total.toFixed(2) : '—' }}</output>
    </div>
    <p class="muted text-xs">
      示例假定四个维度都有充分依据。实际匹配中，无法评价的要求会提示补充或核对。
    </p>
  </section>
</template>
<style scoped>
.weight-example {
  display: grid;
  gap: 17px;
}
.weight-example h2 svg,
.example-total output {
  color: var(--blue);
}
.example-line {
  display: grid;
  align-items: center;
  grid-template-columns: 5em 1fr 5.2em 3.2em;
  gap: 12px;
  font-size: 14px;
}
.example-line span,
.example-line b {
  text-align: right;
}
.example-line span {
  font-size: 13px;
  color: var(--muted);
}
.panel .example-line input[type='range'] {
  appearance: auto;
  accent-color: var(--blue);
  min-height: 26px;
  cursor: pointer;
  padding: 0;
  box-shadow: none;
  border: 0;
  width: 100%;
  height: 26px;
}
.example-total {
  display: flex;
  justify-content: space-between;
  align-items: center;
  border-top: 1px solid var(--line);
  padding-top: 14px;
  font-weight: 600;
}
.example-total output {
  font-size: 28px;
  letter-spacing: -0.03em;
}
@media (max-width: 550px) {
  .example-line {
    grid-template-columns: 1fr 6em 4em;
    gap: 2px 6px;
  }
  .panel .example-line input[type='range'] {
    grid-column: 1/-1;
    grid-row: 2;
  }
}
</style>
