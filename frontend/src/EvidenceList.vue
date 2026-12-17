<script setup lang="ts">
import { ref, computed, reactive, nextTick } from 'vue';
import { ChevronDown, CheckCircle2, AlertCircle, Sparkles, Files } from 'lucide-vue-next';
import { api, names, problem, type Row } from './api';
import { highlightIds, verdict, point, intent } from './report';
import EvidenceQuote from './EvidenceQuote.vue';
const props = defineProps<{ report: Row; records?: Row[] }>();
const items = computed<Row[]>(() => props.report.details.items || []);
const highlights = computed(() => highlightIds(props.report.details));
const filter = ref('全部');
const expanded = reactive(new Map<string, number>());
const evidence = reactive(new Map<number, Row>());
const failure = reactive(new Map<number, string>());
const fetching = new Set<number>();
const root = ref<HTMLElement>();
const focusId = ref('');
const needsAttention = (it: Row) =>
  (it.reason && it.value < 0.7) || ['negative', 'attention', 'neutral'].includes(verdict(it));
const filters = computed(() =>
  [
    { label: '全部', items: items.value },
    { label: '需关注', items: items.value.filter(needsAttention) },
    { label: '匹配重点', items: items.value.filter((it) => highlights.value.has(it.id)) },
  ].filter((f) => f.items.length),
);
const sections = computed(() => {
  const found = filters.value.find((f) => f.label === filter.value)?.items || items.value;
  return ['硬性条件', ...names]
    .map((name, i) => ({ name, rows: found.filter((it) => it.dimension === i - 1) }))
    .filter((s) => s.rows.length);
});
const manual = (it: Row) => props.records?.find((r) => r.id === it.verificationId);
async function getEvidence(id: number) {
  if (fetching.has(id) || evidence.has(id)) return;
  fetching.add(id);
  failure.delete(id);
  try {
    evidence.set(id, await api('/matches/' + props.report.id + '/evidence/' + id));
  } catch (e) {
    failure.set(id, problem(e));
  } finally {
    fetching.delete(id);
  }
}
function more(it: Row) {
  const size = (expanded.get(it.id) || 0) + 3;
  expanded.set(it.id, size);
  it.evidence.slice(0, size).forEach(getEvidence);
}
function toggle(it: Row) {
  if (expanded.has(it.id)) expanded.delete(it.id);
  else more(it);
}
async function locate(id: string) {
  filter.value = '全部';
  focusId.value = id;
  await nextTick();
  const target = Array.from(root.value?.querySelectorAll<HTMLElement>('[data-item]') || []).find(
    (el) => el.dataset.item === id,
  );
  target?.focus({ preventScroll: true });
  target?.scrollIntoView({ block: 'center', behavior: 'smooth' });
}
defineExpose({ locate });
</script>
<template>
  <section class="evidence-list" ref="root" v-if="items.length">
    <div class="row flex-wrap">
      <h3 class="with-icon"><Files />匹配依据</h3>
      <div v-if="filters.length > 1" class="choices" aria-label="筛选依据" role="group">
        <button
          v-for="f in filters"
          :key="f.label"
          :aria-pressed="filter === f.label"
          @click="filter = f.label"
        >
          {{ f.label }} {{ f.items.length }}
        </button>
      </div>
    </div>
    <div v-for="section in sections" :key="section.name" class="evidence-group">
      <div class="grid-row column-head">
        <strong
          >{{ section.name }}<small>{{ section.rows.length }}</small></strong
        ><span>判断结果</span><span>匹配依据</span>
      </div>
      <article
        v-for="it in section.rows"
        :key="it.id"
        :data-item="it.id"
        :class="{ focused: focusId === it.id }"
        @blur="focusId = ''"
        tabindex="-1"
      >
        <div class="grid-row">
          <div class="requirement">
            <span class="ref-code">{{ it.id }}</span>
            <div>
              <small v-if="it.dimension === 3">意向{{ intent(it) }} · </small>{{ it.requirement }}
              <Sparkles v-if="highlights.has(it.id)" aria-label="匹配重点" class="spark" :size="14" />
            </div>
          </div>
          <div class="judgment">
            <span :class="['verdict', verdict(it)]"
              ><CheckCircle2 v-if="it.value === 1" :size="14" /><AlertCircle
                v-else-if="needsAttention(it)"
                :size="14"
              />{{ it.judgment }}</span
            >
            <small class="low term" v-if="it.matchedTerm"
              >来自{{ it.matchedField }} · {{ it.matchedTerm }}</small
            >
            <small
              v-if="it.dimension >= 0 && !(it.value > 0) && !report.details.warning"
              class="low"
              >{{ it.value === 0 ? '旧版结果 · 待重评' : '暂不计分' }}</small
            >
            <small v-else-if="it.reason && it.value > 0">{{ point(it.value * 100) }} / 100</small>
            <small v-else-if="it.dimension >= 0 && it.value > 0 && !report.details.warning"
              >{{ point(it.value * 100) }}%</small
            >
          </div>
          <button
            v-if="it.evidence.length || manual(it)"
            class="open-ref"
            :aria-expanded="expanded.has(it.id)"
            :aria-label="it.id + ' 查看依据'"
            @click="toggle(it)"
          >
            {{ it.evidence.length ? it.evidence.length + ' 条依据' : '核实记录'
            }}<ChevronDown :size="15" />
          </button>
          <span v-else class="absent">{{
            it.verificationId ? '核实 #' + it.verificationId : '暂无依据'
          }}</span>
        </div>
        <p v-if="it.reason" class="ai-reason">{{ it.reason }}</p>
        <div v-if="expanded.has(it.id)" class="quotes">
          <div v-if="manual(it)" class="review-note">
            <b>核实记录 #{{ it.verificationId }}</b>
            <p>{{ manual(it)?.note }}</p>
          </div>
          <template v-for="e in it.evidence.slice(0, expanded.get(it.id))" :key="e">
            <EvidenceQuote
              v-if="evidence.has(e)"
              :evidence="evidence.get(e)!"
              :unit="report.sourceUnit"
            />
            <p v-else-if="failure.has(e)" role="alert">
              E{{ e }} · {{ failure.get(e) }} <button class="link" @click="getEvidence(e)">重试</button>
            </p>
            <small v-else role="status">正在读取 E{{ e }}…</small>
          </template>
          <button v-if="it.evidence.length > (expanded.get(it.id) || 0)" class="link" @click="more(it)">
            显示更多依据
          </button>
        </div>
      </article>
    </div>
  </section>
</template>
<style scoped>
.evidence-list {
  display: grid;
  gap: 14px;
}
h3 svg {
  color: #0066cc;
}
.choices {
  display: flex;
  background: #f0f3f8;
  border-radius: 11px;
  padding: 3px;
  flex-wrap: wrap;
}
.choices button {
  color: #53647e;
  font-size: 12px;
  padding: 6px 10px;
  border-radius: 9px;
  min-height: 32px;
}
.choices button[aria-pressed='true'] {
  background: white;
  color: #095abe;
  box-shadow: 0 1px 5px #172f5820;
  font-weight: 600;
}
.evidence-group {
  border-radius: 15px;
  overflow: hidden;
  border: 1px solid #e1e8f1;
  background: white;
}
.grid-row {
  display: grid;
  align-items: center;
  grid-template-columns: minmax(0, 1.3fr) minmax(140px, 1fr) 92px;
  gap: 10px;
  padding: 14px 15px;
}
.column-head {
  background: #f4f7fb;
  padding-block: 11px;
  font-size: 12px;
  color: #5a6c85;
}
.column-head strong {
  font-size: 14px;
  color: #253752;
  display: flex;
  align-items: center;
  gap: 8px;
}
.column-head small {
  font-size: 12px;
  font-weight: 500;
}
.column-head > span:last-child,
.absent {
  text-align: right;
}
article + article {
  border-top: 1px solid #edf0f5;
}
article:focus {
  outline: none;
}
.focused {
  box-shadow: inset 3px 0 #1479eb;
  background: #f0f7ff;
}
.requirement {
  display: flex;
  gap: 9px;
  align-items: baseline;
  color: #1b2d49;
  font-size: 14px;
  font-weight: 500;
  overflow-wrap: anywhere;
  line-height: 1.65;
}
.requirement small {
  font-size: 12px;
}
.ref-code {
  flex: none;
  font-size: 12px;
  color: #607693;
  font-weight: 500;
  min-width: 22px;
}
.spark {
  display: inline;
  vertical-align: middle;
  color: #7454d7;
  margin-left: 4px;
}
.judgment {
  display: flex;
  align-items: center;
  gap: 5px;
  flex-wrap: wrap;
}
.verdict {
  font-size: 12px;
  line-height: 1.55;
  border-radius: 7px;
  padding: 4px 7px;
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.judgment small,
.absent {
  font-size: 12px;
  color: #61718b;
}
.judgment .term {
  overflow-wrap: anywhere;
  line-height: 1.65;
}
.judgment .low {
  flex-basis: 100%;
}
.verdict.positive {
  background: #e8f7f0;
  color: #067158;
}
.verdict.attention {
  background: #fff4df;
  color: #88500c;
}
.verdict.negative {
  background: #ffedef;
  color: #a52a3d;
}
.verdict.partial {
  background: #e8f1ff;
  color: #185ab4;
}
.verdict.neutral {
  background: #eff2f8;
  color: #526078;
}
button.open-ref {
  justify-self: end;
  display: inline-flex;
  align-items: center;
  gap: 3px;
  color: #0663c4;
  font-size: 13px;
  min-height: 32px;
}
.open-ref[aria-expanded='true'] svg {
  transform: rotate(180deg);
}
.open-ref:hover {
  text-decoration: underline;
}
.ai-reason {
  margin: -5px 15px 14px;
  padding-left: 31px;
  font-size: 14px;
  line-height: 1.8;
  text-wrap: balance;
  overflow-wrap: anywhere;
  color: #435875;
}
@container (max-width:490px) {
  .ai-reason {
    margin-inline: 12px;
    padding-left: 0;
  }
}
.quotes {
  display: grid;
  gap: 10px;
  padding: 0 14px 15px;
}
.review-note {
  font-size: 14px;
  white-space: pre-line;
  background: #eef5ff;
  padding: 12px;
  border-radius: 10px;
}
.review-note p {
  margin: 5px 0 0;
}
@container (max-width:490px) {
  .grid-row {
    grid-template-columns: 1fr auto;
    gap: 6px;
    padding: 12px;
  }
  .column-head > span {
    display: none;
  }
  .requirement {
    grid-column: 1/-1;
  }
  .judgment {
    gap: 4px;
  }
  .choices button {
    padding: 5px 7px;
  }
  .quotes {
    padding-inline: 10px;
  }
}
</style>
