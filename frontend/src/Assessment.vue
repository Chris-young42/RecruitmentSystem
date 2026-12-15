<script setup lang="ts">
import { computed, ref, onMounted } from 'vue';
import { Sparkles, LoaderCircle, ChevronDown } from 'lucide-vue-next';
import { Button } from '@/components/ui/button';
import { post, poll, problem, type Row } from './api';
import EvidenceQuote from './EvidenceQuote.vue';
const props = defineProps<{ report: Row; historical?: boolean }>();
const assessment = ref<Row | undefined>(props.report.assessment);
const loading = ref(false),
  error = ref('');
const sections = computed(() => {
  const value = assessment.value;
  if (!value) return [];
  return [
    { title: '综合评价', rows: [value.overview] },
    { title: '能力亮点', rows: value.strengths },
    { title: '待核实信息', rows: value.gaps },
    { title: '建议追问', rows: value.questions },
  ].filter((s) => s.rows?.length);
});
function references(entry: Row): Row[] {
  return entry.evidence
    .map((id: number) => props.report.fields.find((f: Row) => f.id === id))
    .filter(Boolean);
}
async function generate(taskId?: number) {
  if (loading.value) return;
  loading.value = true;
  error.value = '';
  try {
    const task = taskId ? { taskId } : await post('/matches/' + props.report.id + '/assessment');
    assessment.value = await poll(task);
  } catch (e) {
    error.value = problem(e);
  } finally {
    loading.value = false;
  }
}
onMounted(() => {
  if (props.report.assessmentTask) generate(props.report.assessmentTask);
});
</script>
<template>
  <section class="assessment" v-if="assessment || !historical">
    <div class="row flex-wrap">
      <h3 class="with-icon"><Sparkles :size="18" />AI 简历评价</h3>
      <small>仅企业可见</small>
    </div>
    <template v-if="!assessment">
      <p>结合当前岗位，阅读候选人已分享的全部脱敏字段，概括经历、能力亮点和面试中值得追问的细节。</p>
      <p v-if="report.fieldTypes.length === 1" class="limited">
        目前仅有「{{ report.fieldTypes[0] }}」字段，评价范围有限。
      </p>
      <p v-if="error" role="alert" class="danger">{{ error }}</p>
      <Button :disabled="loading || !report.fields?.length" @click="generate()"
        ><LoaderCircle v-if="loading" class="animate-spin" />{{
          loading ? '正在分析简历…' : error ? '重新生成' : '生成简历评价'
        }}</Button
      >
    </template>
    <template v-else>
      <section v-for="group in sections" :key="group.title" class="part">
        <h4>{{ group.title }}</h4>
        <article v-for="(entry, index) in group.rows" :key="index">
          <p>{{ entry.text }}</p>
          <details>
            <summary>查看依据 · {{ entry.evidence.length }} 条 <ChevronDown :size="14" /></summary>
            <EvidenceQuote
              v-for="f in references(entry)"
              :key="f.id"
              :evidence="f"
              :unit="report.sourceUnit"
            />
          </details>
        </article>
      </section>
      <small>基于简历 V{{ report.resumeVersionNo }} 已分享的资料。请结合原文和面试复核。</small>
    </template>
  </section>
</template>
<style scoped>
.assessment {
  border: 1px solid #d5e4fa;
  background: linear-gradient(150deg, #f1f7ff, #fff 220px);
  padding: 18px;
  border-radius: 18px;
  display: grid;
  gap: 12px;
}
h3 {
  font-size: 17px;
}
h3 svg {
  color: #206bd4;
}
small {
  font-size: 12px;
  color: #516581;
}
p {
  font-size: 14px;
  line-height: 1.85;
  overflow-wrap: anywhere;
  white-space: pre-line;
  text-wrap: pretty;
  margin: 0;
}
.limited {
  color: #8a590d;
}
button {
  justify-self: start;
}
.part {
  display: grid;
  gap: 10px 12px;
  grid-template-columns: 5em minmax(0, 1fr);
  align-items: baseline;
  font-size: 14px;
}
.part + .part {
  border-top: 1px solid #e6edf7;
  padding-top: 12px;
}
.part h4 {
  font-weight: 600;
  color: #2d4d7a;
}
article {
  grid-column: 2;
}
.assessment article details {
  margin-top: 5px;
  padding: 0;
  background: transparent;
}
.assessment details summary {
  display: inline-flex;
  align-items: center;
  color: #1263be;
  cursor: pointer;
  font-size: 13px;
  gap: 3px;
}
details[open] svg {
  transform: rotate(180deg);
}
.evidence-quote {
  margin-top: 8px;
}
@container (max-width:420px) {
  .assessment {
    padding: 14px;
  }
  .part {
    display: grid;
    grid-template-columns: 1fr;
    gap: 5px;
  }
  .part article {
    grid-column: 1;
  }
}
</style>
