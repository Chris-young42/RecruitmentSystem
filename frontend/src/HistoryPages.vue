<script setup lang="ts">
import { computed, ref } from 'vue';
import Pager from './Pager.vue';
import type { Row } from './api';
const props = defineProps<{ rows: Row[]; label: string }>();
const page = ref(1),
  size = ref(5);
const current = computed(() =>
  Math.min(page.value, Math.max(1, Math.ceil(props.rows.length / size.value))),
);
const shown = computed(() =>
  props.rows.slice((current.value - 1) * size.value, current.value * size.value),
);
</script>
<template>
  <div data-page-top>
    <slot v-for="item in shown" :key="item.id" :item="item" />
    <Pager
      v-if="rows.length > 5"
      :label="label"
      :data="{ page: current, size, total: rows.length }"
      @change="
        (p, s) => {
          page = p;
          size = s;
        }
      "
    />
  </div>
</template>
