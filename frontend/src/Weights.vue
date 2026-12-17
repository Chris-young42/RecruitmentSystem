<script setup lang="ts">
import { computed } from 'vue';
import { names } from './api';
const w = defineModel<number[]>({ required: true });
const total = computed(() => w.value.reduce((sum, n) => sum + Number(n), 0));
function balance() {
  const sum = total.value;
  if (!Number.isFinite(sum) || sum <= 0 || w.value.some((n) => n < 0)) {
    w.value = [35, 25, 20, 20];
    return;
  }
  let last = 0;
  w.value = w.value.map((n) => {
    const prev = Math.round(last);
    last += (Number(n) * 100) / sum;
    return Math.round(last) - prev;
  });
}
</script>
<template>
  <div class="weight-strip" aria-hidden="true">
    <i v-for="(n, i) in w" :key="i" :style="{ flexGrow: Math.max(n, 0) }" />
  </div>
  <div class="grid weight-fields grid-cols-2 sm:grid-cols-4 gap-3">
    <label v-for="(n, i) in names" :key="n"
      >{{ n }} %<input type="number" min="0" max="100" v-model.number="w[i]" required
    /></label>
  </div>
  <div class="row flex-wrap">
    <p role="status" :class="total === 100 ? 'success' : 'danger'">
      权重合计 {{ total }}%
      {{
        total === 100
          ? ''
          : total > 100
            ? '· 超出 ' + (total - 100) + '%'
            : '· 还差 ' + (100 - total) + '%'
      }}
    </p>
    <button v-if="total !== 100" type="button" class="link" @click="balance">
      {{ total > 0 && w.every((n) => n >= 0) ? '按比例调整至 100%' : '使用初始权重' }}
    </button>
  </div>
</template>
