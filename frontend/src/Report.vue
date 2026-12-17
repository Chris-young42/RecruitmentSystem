<script setup lang="ts">
import Assessment from './Assessment.vue';
import HistoryPages from './HistoryPages.vue';
import { ref, onMounted, computed } from 'vue';
import { api, labels, post, poll, notify, names, time, type Row } from './api';
import { ChevronDown, FilePenLine, Info, MessagesSquare } from 'lucide-vue-next';
import EvidenceList from './EvidenceList.vue';
import EvidenceQuote from './EvidenceQuote.vue';
import { breakdown, highlightIds, point } from './report';
import Modal from './Modal.vue';
import VerificationPanel from './VerificationPanel.vue';
import { Button } from '@/components/ui/button';
const props = defineProps<{
  id: number;
  employer?: boolean;
  historical?: boolean;
  records?: Row[];
}>();
const emit = defineEmits<{ changed: []; editing: [value: boolean] }>();
const archive = ref(0);
const data = ref<Row>(),
  list = ref<InstanceType<typeof EvidenceList>>(),
  showInfo = ref(false),
  loadError = ref(false),
  feedback = ref(''),
  loading = ref(false);
const colors = ['#1677ee', '#7361df', '#149c8d', '#dd9127'];
const scores = computed(() => (data.value?.details?.scores ? breakdown(data.value) : []));
const partial = computed(() => data.value?.status === 'PARTIAL');
const legacy = computed(() => data.value?.status === 'LEGACY' || data.value?.score === 0);
const reasons = computed(() => scores.value.filter((s) => s.reason));
const highlights = computed(() => highlightIds(data.value?.details || {}));
function requirement(id: string) {
  return data.value?.details?.items?.find((i: Row) => i.id === id)?.requirement || '查看要求';
}
async function load() {
  loadError.value = false;
  try {
    data.value = await api('/matches/' + props.id);
  } catch {
    loadError.value = true;
  }
}
onMounted(load);
async function questions() {
  loading.value = true;
  try {
    await poll(await post('/matches/' + props.id + '/questions'));
    await load();
  } finally {
    loading.value = false;
  }
}
async function save(q: Row, status: string) {
  await api('/questions/' + q.id, 'patch', { edited: q.edited ?? q.draft.question, status });
  q.status = status;
  notify('已保存面试题');
}
async function send() {
  await post('/matches/' + props.id + '/feedback', { reason: feedback.value });
  feedback.value = '';
  notify('反馈已提交');
}
</script>
<template>
  <section class="stack report" v-if="data">
    <div class="row heading-line">
      <h2>匹配报告</h2>
      <span class="score" :data-status="data.status">{{
        legacy ? labels.LEGACY : data.score > 0 ? point(data.score) + ' 分' : labels[data.status]
      }}</span>
    </div>
    <div class="versions">
      <span>岗位 V{{ data.jobVersionNo }}</span>
      <span>简历 V{{ data.resumeVersionNo }}</span>
      <span v-if="data.supplemented">已补全</span>
      <button @click="showInfo = !showInfo" :aria-expanded="showInfo">
        报告信息 <ChevronDown :size="14" />
      </button>
    </div>
    <dl v-if="showInfo" class="facts info">
      <dt>报告编号</dt>
      <dd>#{{ data.id }}</dd>
      <dt>生成时间</dt>
      <dd>{{ time(data.created_at) }}</dd>
      <dt>{{ data.details?.scoring ? '评分模型' : '向量模型' }}</dt>
      <dd>{{ data.model }}</dd>
      <template v-if="data.details?.retriever"
        ><dt>语义检索</dt>
        <dd>{{ data.details.retriever }}</dd></template
      >
      <dt>版本编号</dt>
      <dd>岗位 #{{ data.job_version }}　简历 #{{ data.resume_version }}</dd>
    </dl>
    <p
      class="muted text-sm"
      v-if="legacy || (data.score > 0 && !data.details?.scoring?.endsWith(':rubric-v2'))"
    >
      旧版评分可能将缺少依据的要求计入总分。<span
        v-if="data.current && data.canVerify && !historical"
        >点击「AI 重新匹配」可按当前简历生成新报告，原报告将保留。</span
      >
    </p>
    <Assessment v-if="employer" :report="data" :historical="historical" />
    <p v-if="data.status === 'WAITING'" class="box muted" role="status">
      正在核对条件并计算匹配度，完成后会自动更新。
    </p>
    <p v-if="data.status === 'ERROR'" class="box danger">
      {{ data.details?.warning || '本次匹配未完成' }}。综合分暂不可用。
    </p>
    <p v-if="!data.application_id && data.status === 'VERIFY'" class="box muted">
      这是投递前的试算。可先在「我的简历」补齐下列待核实项，再选用新版本试算。投递后由企业核实。
    </p>
    <div v-if="scores.length" class="summary-block">
      <div v-if="partial" class="coverage">
        <div class="row flex-wrap">
          <strong>{{
            data.details.referenceScore > 0
              ? '参考分 ' + point(data.details.referenceScore)
              : '暂无可评分的要求'
          }}</strong>
          <span>已评 {{ data.details.ratedCount }} / {{ data.details.criteriaCount }} 项</span>
        </div>
        <p>
          仅统计有依据的项目，未评项不扣分。{{
            data.details.referenceScore > 0
              ? '参考分按有分维度的相对权重计算，不参与排名。'
              : '资料不足，暂不计算综合分。'
          }}
        </p>
        <p>
          {{
            employer
              ? '请在「匹配依据」中核对待评项，可在面试时追问。'
              : data.canSupplement && !historical
                ? '可根据下方「匹配依据」补全资料并重新匹配。'
                : '请查看下方「匹配依据」了解待补充或核对的内容。'
          }}
        </p>
      </div>
      <div class="metric-heading">
        <strong>{{
          data.details.scoring ? 'DeepSeek 分项评分' : '分项得分 · 旧版规则'
        }}</strong><small>{{ partial ? '已评项均分 / 满分' : '得分 / 满分' }}</small>
      </div>
      <div
        v-for="(row, i) in scores"
        :key="row.name"
        class="metric"
        :style="{ '--accent': colors[i] }"
      >
        <span
          >{{ row.name
          }}<small v-if="partial && row.total" class="block text-left"
            >已评 {{ row.matched }}/{{ row.total }}</small
          ></span
        >
        <div
          v-if="row.score != null"
          class="track"
          role="meter"
          :aria-label="row.name"
          :aria-valuenow="row.score * 100"
        >
          <i :style="{ width: row.score * 100 + '%' }" />
        </div>
        <div v-else class="unrated" aria-hidden="true"></div>
        <div class="points" v-if="row.score != null">
          <b>{{ partial ? point(row.score * 100) : (row.score * row.weight).toFixed(2) }}</b><span
            >/ {{ partial ? 100 : row.weight }}</span
          >
        </div>
        <small v-else>{{ !row.weight ? '未计分' : partial ? '暂未评分' : '待重评' }}</small>
      </div>
      <div class="explanation" v-if="data.details.scoring">
        <p class="context">
          每项由 AI 结合简历上下文评估，按岗位权重汇总。下方「匹配依据」可查看理由和引用原文。
        </p>
        <p class="context" v-if="data.hardSkills">必备技能用于核实，技能分按加分技能计算。</p>
        <p class="context" v-if="data.details.retrievalWarning">
          {{ data.details.retrievalWarning }}
        </p>
      </div>
      <div class="explanation" v-else-if="reasons.length">
        <h4><Info :size="16" />得分说明</h4>
        <p v-if="legacy && data.fieldTypes?.length" class="context">
          已确认字段为「{{ data.fieldTypes.join('、') }}」。
        </p>
        <dl class="facts">
          <template v-for="row in reasons" :key="row.name"
            ><dt>{{ row.name }}</dt>
            <dd>{{ row.reason }}</dd></template
          >
        </dl>
      </div>
      <p
        class="muted"
        v-if="
          data.details.summary && !highlights.size && !data.details.summary.startsWith('匹配度 ')
        "
      >
        {{ data.details.summary }}
      </p>
    </div>
    <div class="share-action" v-if="data.canSupplement && !historical">
      <p>可检查简历原文中遗漏的技能并校对字段。提交后只更新本次投递。</p>
      <RouterLink :to="{ path: '/resumes', query: { report: id } }" class="link with-icon"
        ><FilePenLine />补全资料并重新匹配</RouterLink
      >
    </div>
    <VerificationPanel
      v-if="data.current && !historical"
      :report="data"
      :employer="employer"
      @changed="emit('changed')"
      @editing="emit('editing', $event)"
    />
    <EvidenceList
      v-if="data.details"
      ref="list"
      :report="data"
      :records="data.verification || records"
    />
    <details v-if="!historical && data.previousReports?.length" class="archive">
      <summary>历史报告 · {{ data.previousReports.length }}</summary>
      <HistoryPages label="历史报告" :rows="data.previousReports" v-slot="{ item: old }">
        <button class="row line w-full text-left" :key="old.id" @click="archive = old.id">
          <small>#{{ old.id }}</small
          ><time>{{ time(old.created_at) }}</time
          ><span class="link">{{ old.score > 0 ? old.score + ' 分' : labels[old.status] }} →</span>
        </button>
      </HistoryPages>
    </details>
    <Modal
      v-if="archive"
      wide
      :title="'历史报告 #' + archive"
      subtitle="此为重新匹配前的记录，仅供查阅。"
      @close="archive = 0"
    >
      <Report :id="archive" :employer="employer" :records="data.verification" historical />
    </Modal>
    <template v-if="employer">
      <details class="profile">
        <summary>查看候选人脱敏画像</summary>
        <section v-for="kind in data.fieldTypes" :key="kind">
          <h4>{{ kind }}</h4>
          <EvidenceQuote
            v-for="f in data.fields.filter((f: Row) => f.field_name === kind)"
            :key="f.id"
            :evidence="f"
            :unit="data.sourceUnit"
          />
        </section>
      </details>
      <form v-if="!historical" class="actions" @submit.prevent="send">
        <input
          v-model="feedback"
          aria-label="反馈匹配依据"
          placeholder="反馈错误或遗漏，请注明要求编号"
          required
        /><Button variant="secondary">提交反馈</Button>
      </form>
      <Button
        v-if="!historical && !data.questions.length && data.details"
        :disabled="loading"
        @click="questions"
        >{{ loading ? '正在生成…' : '生成面试问题' }}</Button
      >
      <h3 v-if="data.questions.length" class="with-icon"><MessagesSquare />面试问题</h3>
      <article class="question" v-for="(q, index) in data.questions" :key="q.id">
        <div class="row">
          <b
            ><span class="q-index">{{ String(Number(index) + 1).padStart(2, '0') }}</span
            >{{ q.draft.type }}</b
          ><span class="status" :class="{ ok: q.status === 'USED' }">{{ labels[q.status] }}</span>
        </div>
        <dl class="facts">
          <dt>提问依据</dt>
          <dd>
            <button class="link" @click="list?.locate(q.draft.ref)">
              {{ q.draft.ref }} · {{ requirement(q.draft.ref) }}
            </button>
          </dd>
        </dl>
        <p v-if="historical" class="pre">{{ q.edited || q.draft.question }}</p>
        <label v-else
          >问题<textarea
            rows="3"
            maxlength="1000"
            :value="q.edited ?? q.draft.question"
            @input="q.edited = ($event.target as HTMLTextAreaElement).value"
          />
        </label>
        <dl class="facts">
          <dt>考察点</dt>
          <dd>{{ q.draft.focus }}</dd>
          <dt>建议追问</dt>
          <dd>{{ q.draft.follow }}</dd>
        </dl>
        <div v-if="!historical" class="actions">
          <Button @click="save(q, 'USED')">采用</Button>
          <Button variant="secondary" @click="save(q, 'DRAFT')">保存修改</Button>
          <Button variant="ghost" @click="save(q, 'DISCARDED')">弃用</Button>
        </div>
      </article>
    </template>
  </section>
  <p v-else-if="loadError" role="alert" class="danger">
    报告加载失败 <button class="link" @click="load">重试</button>
  </p>
  <p v-else role="status" class="muted">正在加载报告…</p>
</template>
<style scoped>
.report {
  container-type: inline-size;
  color: #1b2b47;
}
.heading-line h2 {
  font-size: 21px;
}
.score {
  font-size: 22px;
  letter-spacing: -0.03em;
}
.score[data-status='PARTIAL'],
.score[data-status='LEGACY'],
.score[data-status='VERIFY'],
.score[data-status='ERROR'],
.score[data-status='CONFLICT'] {
  font-size: 15px;
  color: #86500a;
  padding: 6px 12px;
  border-radius: 20px;
  background: #fff2de;
}
.score[data-status='CONFLICT'],
.score[data-status='ERROR'] {
  color: #a62339;
  background: #fff0f2;
}
.versions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  margin-top: -7px;
}
.versions span {
  font-size: 12px;
  background: #f0f4fa;
  color: #506481;
  padding: 4px 8px;
  border-radius: 7px;
}
.versions button {
  margin-left: auto;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: #4f627d;
  font-size: 12px;
  min-height: 30px;
}
.versions button[aria-expanded='true'] svg {
  transform: rotate(180deg);
}
.summary-block,
.question {
  border: 1px solid #e1e8f4;
  border-radius: 17px;
  padding: 17px 18px;
  display: grid;
  gap: 14px;
}
.summary-block {
  background: linear-gradient(180deg, #f5f9ff, #fff 185px);
  font-size: 14px;
}
.metric-heading {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.metric-heading small,
.metric small {
  font-size: 12px;
  text-align: right;
}
.metric {
  display: grid;
  grid-template-columns: 5em 1fr 90px;
  gap: 13px;
  align-items: center;
}
.metric > span {
  color: #354864;
}
.metric > span small {
  text-align: left;
  color: #63748b;
}
.coverage {
  display: grid;
  gap: 5px;
  padding-bottom: 12px;
  border-bottom: 1px solid #e3eaf3;
  color: #455f7b;
  font-size: 13px;
  line-height: 1.65;
}
.coverage strong {
  font-size: 16px;
  color: #204875;
}
.unrated {
  border-top: 1px dashed #b6c7d9;
}
.track {
  height: 7px;
  border-radius: 10px;
  background: #e6ecf5;
  overflow: hidden;
}
.track i {
  display: block;
  background: var(--accent);
  border-radius: inherit;
  height: 100%;
}
.points {
  display: grid;
  grid-template-columns: 1fr 34px;
  text-align: right;
  align-items: baseline;
  color: #1f334e;
}
.points span {
  font-size: 13px;
  color: #687990;
}
.explanation {
  border-top: 1px solid #e3eaf3;
  padding-top: 14px;
  display: grid;
  gap: 10px;
}
.explanation h4 {
  display: flex;
  gap: 6px;
  align-items: center;
  font-weight: 600;
  color: #1e4277;
}
.explanation .context {
  font-size: 13px;
  color: #4c6589;
  text-wrap: pretty;
}
.facts {
  display: grid;
  grid-template-columns: 5em minmax(0, 1fr);
  gap: 10px 12px;
  align-items: baseline;
  font-size: 14px;
  line-height: 1.75;
}
.facts.info {
  font-size: 13px;
  background: #f7f9fd;
  padding: 12px;
  border-radius: 12px;
}
.facts dt {
  color: #596d88;
  font-size: 13px;
  white-space: nowrap;
}
.facts dd,
.question p,
.question textarea {
  white-space: pre-line;
  text-wrap: pretty;
  overflow-wrap: anywhere;
  line-height: 1.8;
}
.facts dd button.link {
  text-align: left;
  overflow-wrap: anywhere;
  line-height: inherit;
  display: inline;
  min-height: auto;
}
.share-action {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  background: #eef5ff;
  padding: 14px 16px;
  border-radius: 13px;
  color: #3f5678;
  font-size: 13px;
}
.share-action p {
  flex: 1 1 200px;
}
.share-action a {
  font-weight: 600;
}
.profile section {
  margin-top: 16px;
  display: grid;
  gap: 8px;
}
.profile h4 {
  font-size: 14px;
  font-weight: 600;
}
.profile .evidence-quote {
  background: white;
}
.question .q-index {
  color: #1472d4;
  margin-right: 10px;
  font-size: 14px;
}
.question .actions {
  padding-top: 12px;
  border-top: 1px solid #edf1f7;
}
.question textarea {
  min-height: 105px;
  field-sizing: content;
}
.archive button.line {
  padding: 10px 0;
  font-size: 13px;
  display: grid;
  grid-template-columns: auto 1fr auto;
}
.archive time {
  color: #627493;
}
@container (max-width:420px) {
  .metric {
    grid-template-columns: 5em 1fr 78px;
    font-size: 13px;
    gap: 8px;
  }
  .points {
    grid-template-columns: 1fr 30px;
  }
  .summary-block,
  .question {
    padding: 14px 12px;
    gap: 12px;
  }
  .facts {
    gap: 8px 10px;
    font-size: 13px;
  }
  .facts dt {
    font-size: 12px;
  }
  .question .actions {
    gap: 5px;
  }
  .question .actions [data-slot='button'] {
    padding: 8px 11px;
  }
  .archive button.line {
    gap: 5px;
    font-size: 12px;
  }
}
</style>
