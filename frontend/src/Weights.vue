<script setup lang="ts">
import { computed } from 'vue';
import { names } from './api';
const w = defineModel<number[]>({ required: true });
const total = computed(() => w.value.reduce((sum, n) => sum + Number(n), 0));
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
  <p :class="total === 100 ? 'muted' : 'danger'">权重合计 {{ total }}% · 合计须为 100%</p>
</template>
