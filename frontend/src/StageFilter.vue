<script setup lang="ts">
import { labels } from './api';
defineProps<{ counts: Record<string, number>; states: string[] }>();
const state = defineModel<string>({ required: true });
</script>
<template>
  <div class="tab-row" role="group" aria-label="按状态筛选">
    <button
      v-for="key in ['', ...states]"
      :key="key"
      :aria-pressed="state === key"
      @click="state = key"
    >
      {{ labels[key] || '全部' }} <span>{{ counts[key] || 0 }}</span>
    </button>
  </div>
</template>
