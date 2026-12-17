<script setup lang="ts">
import { computed } from 'vue';
import { names, type Row } from './api';
const props = defineProps<{ profile: Row; weights?: number[] }>();
const rows = computed(() => {
  const p = props.profile;
  return [
    ['必备技能', p.skills],
    ['加分技能', p.bonus],
    ['项目职责', p.projects],
    ['学历要求', p.degree],
    ['工作经验', p.months ? p.months + ' 个月' : ''],
    ['证书', p.certificate],
    ['工作城市', p.city],
    ['薪资', p.salary],
    [
      '逐项核实',
      [p.skillsRequired ? '必备技能' : '', p.cityRequired ? '工作城市' : '']
        .filter(Boolean)
        .join('、'),
    ],
  ].filter((r) => r[1]);
});
</script>
<template>
  <dl class="job-profile">
    <template v-for="[name, value] in rows" :key="name"
      ><dt>{{ name }}</dt>
      <dd>{{ value }}</dd></template
    >
    <template v-if="weights"
      ><dt>匹配权重</dt>
      <dd class="actions">
        <span v-for="(w, i) in weights" :key="i">{{ names[i] }} {{ w }}%</span>
      </dd></template
    >
  </dl>
</template>
<style scoped>
.job-profile {
  display: grid;
  grid-template-columns: 5em 1fr;
  gap: 8px 12px;
  font-size: 14px;
  line-height: 1.75;
}
dt {
  color: var(--muted);
}
dd {
  white-space: pre-line;
  overflow-wrap: anywhere;
}
</style>
