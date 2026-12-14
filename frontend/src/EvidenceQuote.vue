<script setup lang="ts">
import { ref } from 'vue';
import { locationLabel } from './report';
import type { Row } from './api';
defineProps<{ evidence: Row; unit?: string }>();
const full = ref(false);
</script>
<template>
  <figure class="evidence-quote">
    <figcaption>
      <span class="code">E{{ evidence.id }}</span
      ><b>{{ evidence.field_name }}</b>
      <small>{{ locationLabel(evidence, unit) }}</small>
    </figcaption>
    <blockquote :class="{ short: !full && evidence.quote.length > 160 }">
      {{ evidence.quote }}
    </blockquote>
    <button v-if="evidence.quote.length > 160" class="link" :aria-expanded="full" @click="full = !full">
      {{ full ? '收起原文' : '展开完整原文' }}
    </button>
  </figure>
</template>
<style scoped>
.evidence-quote {
  background: #f5f8fc;
  border-left: 3px solid #91b9f4;
  padding: 12px 14px;
  border-radius: 4px 12px 12px 4px;
  display: grid;
  gap: 8px;
  margin: 0;
}
figcaption {
  display: flex;
  align-items: center;
  gap: 6px 10px;
  flex-wrap: wrap;
  font-size: 13px;
  color: #334660;
}
figcaption small {
  margin-left: auto;
  font-size: 12px;
  color: #566984;
}
.code {
  color: #185aae;
  background: #e1edff;
  border-radius: 5px;
  padding: 2px 6px;
  font-size: 12px;
  font-weight: 600;
}
blockquote {
  color: #263b55;
  font-size: 14px;
  line-height: 1.85;
  overflow-wrap: anywhere;
  white-space: pre-line;
  text-align: left;
  text-wrap: pretty;
}
.short {
  display: -webkit-box;
  -webkit-line-clamp: 4;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
button.link {
  justify-self: start;
  font-size: 13px;
}
@container (max-width:400px) {
  figcaption small {
    width: 100%;
    margin-left: 0;
  }
}
</style>
