<script setup lang="ts">
import { computed, ref } from 'vue';
import { ArrowUpRight, CircleCheck, Plus, ShieldCheck, ListChecks } from 'lucide-vue-next';
import type { Row } from './api';
import { fieldKinds } from './worklist';

const props = defineProps<{ versions: Row[]; kinds: string[] }>();
defineEmits<{ locate: [id: number, kind: string] }>();
const chosen = ref<number>();
const current = computed(
  () =>
    props.versions.find((item) => item.id === chosen.value) ||
    props.versions.find((item) => item.confirmed) ||
    props.versions[0],
);
const fields = computed(() => fieldKinds(current.value?.fieldKinds));
const hints: Record<string, string> = {
  学历: '学校、专业与毕业时间',
  工作: '起止年月和负责的工作',
  项目: '个人职责与实际成果',
  技能: '使用技术解决的问题',
  证书: '与岗位相关的证书',
  岗位: '目标职位或职业方向',
  城市: '期望工作地点',
  薪资: '期望月薪或范围',
};
</script>
<template>
  <section class="panel checklist" v-if="current" aria-label="投递前自查">
    <div class="row flex-wrap">
      <h2 class="with-icon"><ListChecks :size="21" />投递前自查</h2>
      <select
        v-if="versions.length > 1"
        :value="current.id"
        @change="chosen = Number(($event.target as HTMLSelectElement).value)"
        aria-label="选择本页简历版本"
      >
        <option v-for="r in versions" :key="r.id" :value="r.id">
          {{ r.title }} · V{{ r.version_no }}
        </option>
      </select>
      <span v-else class="version-name">{{ current.title }} · V{{ current.version_no }}</span>
    </div>
    <p class="muted text-sm">
      选择一项直接查看或补充。带勾表示已填写，空白项按实际情况选填，不计为零分。
    </p>
    <div class="check-fields">
      <button
        v-for="kind in kinds"
        :key="kind"
        :class="{ present: fields.includes(kind) }"
        @click="$emit('locate', current.id, kind)"
        :aria-label="(fields.includes(kind) ? '查看' : '补充') + kind"
      >
        <span
          ><CircleCheck v-if="fields.includes(kind)" :size="17" /><Plus v-else :size="16" />{{
            kind
          }}</span
        >
        <small>{{ hints[kind] }}</small>
      </button>
    </div>
    <div class="row flex-wrap checklist-footer">
      <span><ShieldCheck :size="16" />企业仅能查看已分享的脱敏字段和主动提交的材料。</span>
      <RouterLink class="link with-icon" v-if="current.confirmed" to="/"
        >寻找岗位<ArrowUpRight :size="15"
      /></RouterLink>
    </div>
  </section>
</template>
<style scoped>
.checklist {
  display: grid;
  gap: 14px;
}
.checklist h2 {
  font-size: 20px;
}
.checklist h2 svg {
  color: var(--blue);
}
.panel.checklist select {
  width: min(100%, 320px);
  min-height: 38px;
  padding-block: 6px;
  font-size: 14px;
  text-overflow: ellipsis;
}
.version-name {
  color: var(--muted);
  font-size: 14px;
  overflow-wrap: anywhere;
}
.check-fields {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
}
.check-fields button {
  display: grid;
  gap: 4px;
  align-content: start;
  text-align: left;
  background: #f6f8fc;
  border: 1px solid transparent;
  border-radius: 14px;
  padding: 14px 16px;
}
.check-fields button.present {
  background: #f2f7ff;
}
.check-fields button:hover {
  border-color: #b6d2fb;
  background: #edf5ff;
}
.check-fields span,
.checklist-footer span {
  display: inline-flex;
  align-items: center;
  gap: 7px;
}
.check-fields span {
  font-weight: 550;
}
.check-fields span svg {
  color: #73829a;
}
.check-fields .present span svg {
  color: #087b69;
}
.check-fields small {
  font-size: 13px;
}
.checklist-footer {
  padding-top: 14px;
  border-top: 1px solid var(--line);
  font-size: 13px;
  color: var(--muted);
}
@media (max-width: 850px) {
  .check-fields {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 540px) {
  .check-fields {
    gap: 7px;
  }
  .check-fields button {
    padding: 10px;
    gap: 3px;
  }
  .check-fields small {
    font-size: 12px;
  }
  .checklist .row {
    gap: 7px;
  }
  .checklist h2 {
    font-size: 17px;
  }
  .checklist-footer span {
    align-items: flex-start;
  }
  .checklist-footer svg {
    margin-top: 2px;
  }
}
</style>
