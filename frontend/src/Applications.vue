<script setup lang="ts">
import GettingStarted from './GettingStarted.vue';
import { useMediaQuery } from '@vueuse/core';
import Timeline from './Timeline.vue';
import { downloadInterview } from './interviewCalendar';
import RecruitmentBoard from './RecruitmentBoard.vue';
import { recruitmentStages } from './worklist';
import Pager from './Pager.vue';
import { pageUrl, type PageResult } from './pages';
import { ref, onMounted, computed, onUnmounted } from 'vue';
import { Button } from '@/components/ui/button';
import { account, api, post, poll, labels, notify, time, type Row } from './api';
import {
  RefreshCw,
  ChevronRight,
  CalendarDays,
  CalendarPlus,
  FileText,
  FileCheck2,
  ClipboardList,
  UserRoundSearch,
} from 'lucide-vue-next';
import { useRoute, useRouter } from 'vue-router';
import StageFilter from './StageFilter.vue';
import Report from './Report.vue';
import Modal from './Modal.vue';
const route = useRoute(),
  router = useRouter();
const store = account();
const employer = store.user?.role === 'EMPLOYER';
const result = ref<PageResult>({ items: [], total: 0, page: 1, size: 10, counts: {}, extra: {} }),
  events = ref<Row[]>([]),
  active = ref<Row>(),
  change = ref<Row>(),
  job = ref(
    employer && /^\d{1,15}$/.test(String(route.query.version)) ? Number(route.query.version) : 0,
  ),
  stage = ref(''),
  state = ref(''),
  waiting = ref(false);
const compact = useMediaQuery('(max-width: 979px)');
const saving = ref(false);
function exportAppointment() {
  const item = active.value;
  if (!item || item.status !== 'SCHEDULED') return;
  const { id, status, title, company, scheduled, mode } = item;
  downloadInterview({ id, status, title, company, scheduled, mode }, employer);
}
function scrollToTop() {
  const pane = document.querySelector<HTMLElement>('.detail');
  pane?.scrollTo({ top: 0 });
  pane?.querySelector<HTMLElement>('.actions button')?.focus({ preventScroll: true });
}
const matchFilters = computed(() =>
  ['', 'SCORED', 'PARTIAL', 'LEGACY', 'VERIFY', 'CONFLICT', 'ERROR', 'WAITING'].filter(
    (s) => !s || s === state.value || result.value.counts[s],
  ),
);
const next: Record<string, string> = {
  APPLIED: 'SCREENED',
  SCREENED: 'SCHEDULED',
  SCHEDULED: 'PASSED',
  PASSED: 'HIRED',
};
const applicationStages = [...Object.keys(next), 'HIRED'];
const jobs = computed<Row[]>(() => result.value.extra.jobs || []);
const progression = computed(() => recruitmentStages(result.value.extra.progress || {}));
const currentJob = computed(() => jobs.value.find((item) => item.job_version === job.value));
const pending = ref(true),
  editingReview = ref(false),
  turning = ref(false),
  failed = ref(false);
const todo = computed(() => Number(result.value.extra.todoCount || 0));
const priority = computed(() => {
  const ids: number[] = result.value.extra.priorities || [];
  return ids.find((id) => id !== active.value?.id) || ids[0];
});
let timer = 0,
  seq = 0,
  stopped = false;
async function load(
  background = false,
  page = result.value.page,
  size = result.value.size,
  focus = 0,
) {
  window.clearTimeout(timer);
  if (focus) {
    stage.value = '';
    state.value = '';
  }
  const requestId = ++seq;
  if (!background) turning.value = true;
  try {
    if (background && (document.hidden || editingReview.value || change.value)) return;
    const path = pageUrl(
      '/applications',
      { stage: stage.value, state: state.value, jobVersion: job.value, focus },
      page,
      size,
    );
    const list = await api<PageResult>(path, 'get', undefined, background);
    if (requestId !== seq || stopped || (background && (editingReview.value || change.value)))
      return;
    if (
      employer &&
      job.value &&
      list.extra.jobs?.length &&
      !list.extra.jobs.some((j: Row) => j.job_version === job.value)
    ) {
      job.value = 0;
      return load(background, 1, size);
    }
    result.value = list;
    store.reviewCount = todo.value;
    job.value = list.extra.jobVersion;
    failed.value = false;
    const id = focus || active.value?.id;
    if (id) {
      const current = list.items.find((a) => a.id === id);
      if (!current && !focus && active.value) {
        // A status or rank change can move the open record outside this page.
        state.value = '';
        return await load(background, 1, size, id);
      }
      if (current && (focus || current.status !== active.value?.status)) await open(current);
      else active.value = current;
    }
  } catch (e) {
    if (!background) {
      failed.value = true;
      throw e;
    }
  } finally {
    if (!stopped && requestId === seq) {
      pending.value = false;
      turning.value = false;
      const computing = result.value.items.some((a) => a.matchStatus === 'WAITING');
      timer = window.setTimeout(() => load(true), computing ? 1300 : 10000);
    }
  }
}
function turn(page: number, size = result.value.size) {
  active.value = undefined;
  editingReview.value = false;
  return load(false, page, size);
}
function selectStage(key: string) {
  stage.value = key;
  return selectState('');
}
function selectState(key: string) {
  state.value = key;
  return turn(1);
}
onMounted(async () => {
  const id = Number(route.query.show);
  if (Number.isSafeInteger(id) && id > 0) {
    await load(false, 1, result.value.size, id);
    await router.replace(
      employer
        ? { path: '/candidates', query: { version: job.value || undefined } }
        : '/applications',
    );
  } else await load();
});
onUnmounted(() => {
  stopped = true;
  window.clearTimeout(timer);
});
async function open(a: Row) {
  if (active.value?.id !== a.id) document.querySelector('.workspace > .detail')?.scrollTo(0, 0);
  active.value = a;
  editingReview.value = false;
  events.value = [];
  const entries = await api<Row[]>('/applications/' + a.id + '/events');
  if (active.value?.id === a.id) events.value = entries;
}
function jump() {
  if (!priority.value) return;
  state.value = '';
  return load(false, 1, result.value.size, priority.value);
}
async function updated() {
  editingReview.value = false;
  await load();
}
function step(status: string) {
  change.value = { status, revision: active.value!.revision, note: '' };
}
async function save() {
  if (saving.value || !change.value) return;
  saving.value = true;
  try {
    const a = active.value!;
    await post('/applications/' + a.id + '/transitions', change.value);
    change.value = undefined;
    await load();
    if (active.value) await open(active.value);
    notify('已记录处理结果');
  } finally {
    saving.value = false;
  }
}
async function retry() {
  waiting.value = true;
  try {
    const result = await poll(await post('/applications/' + active.value?.id + '/rematch'));
    await load();
    if (result.status === 'ERROR') {
      const failedReport = await api('/matches/' + result.reportId);
      notify(
        (failedReport.details?.warning || 'AI 评分失败') +
          (active.value?.report_id !== result.reportId ? '。已保留上次报告。' : ''),
        true,
      );
    } else notify(labels[result.status]);
  } finally {
    waiting.value = false;
  }
}
function move(i: number) {
  const r = result.value.items[i];
  if (r && employer && !compact.value) {
    (document.querySelector('[data-app="' + r.id + '"]') as HTMLElement)?.focus();
    open(r);
  }
}
</script>
<template>
  <section class="page wrap stack">
    <div class="row">
      <h1>{{ employer ? '候选人' : '投递进度' }}</h1>
      <button class="link with-icon" :disabled="turning" @click="load()">
        <RefreshCw :class="{ 'animate-spin': turning }" />刷新
      </button>
    </div>
    <p class="muted subtitle">
      {{
        employer
          ? '按岗位版本查看候选人，对照原文依据安排面试。'
          : '按进度筛选投递，点开岗位查看匹配依据和处理记录。'
      }}
    </p>
    <div v-if="pending" role="status">正在加载投递…</div>
    <button class="link" v-else-if="failed" @click="load()">列表加载失败，重新加载</button>
    <GettingStarted
      v-else-if="!result.counts[''] && !stage"
      :topic="employer ? 'candidates' : 'applications'"
    >
      <Button v-if="employer" as-child
        ><RouterLink to="/employer"
          >{{ store.user?.company?.status === 'APPROVED' ? '管理岗位' : '查看企业认证'
          }}<ChevronRight /></RouterLink
      ></Button>
      <template v-else>
        <Button as-child
          ><RouterLink to="/">寻找岗位<ChevronRight /></RouterLink
        ></Button>
        <RouterLink class="link" to="/resumes">我的简历</RouterLink>
        <RouterLink class="link" to="/?saved=1">我的收藏</RouterLink>
      </template>
    </GettingStarted>
    <div v-else :class="employer ? 'workspace' : 'stack'">
      <button v-if="todo" class="review-alert" @click="jump">
        <FileCheck2 />
        <span>{{
          employer
            ? '有 ' + todo + ' 份投递已补充材料，等待复核'
            : '有 ' + todo + ' 份投递需要你补充材料'
        }}</span>
        <b>{{ employer ? '去复核' : '去补充' }} <ChevronRight :size="16" /></b>
      </button>
      <StageFilter
        v-if="!employer"
        :model-value="state"
        @update:model-value="selectState"
        :counts="result.counts"
        :states="['APPLIED', 'SCREENED', 'SCHEDULED', 'PASSED', 'HIRED', 'REJECTED', 'WITHDRAWN']"
      />
      <aside v-if="employer" class="candidate-tools panel">
        <label
          >岗位版本
          <select v-model="job" @change="selectStage('')">
            <option v-for="j in jobs" :key="j.job_version" :value="j.job_version">
              {{ j.title }} · V{{ j.version_no }}
            </option>
          </select></label
        >
        <label class="progress-select"
          >招聘进度<select
            :value="stage"
            @change="selectStage(($event.target as HTMLSelectElement).value)"
          >
            <option value="">全部进度 · {{ progression.total }}</option>
            <option v-for="item in progression.items" :key="item.key" :value="item.key">
              {{ item.label }} · {{ item.count }}
            </option>
          </select></label
        >
        <div class="tab-row" role="group" aria-label="按匹配结果筛选">
          <button
            v-for="s in matchFilters"
            :aria-pressed="state === s"
            :key="s"
            @click="selectState(s)"
          >
            {{ labels[s] || '全部' }} <span>{{ result.counts[s] || 0 }}</span>
          </button>
        </div>
      </aside>
      <div class="panel stack app-list" data-page-top>
        <div class="empty" v-if="!result.items.length">
          暂无符合条件的{{ employer ? '候选人' : '投递'
          }}<button class="link" @click="selectStage('')">查看全部</button>
        </div>
        <button
          v-for="(a, i) in result.items"
          :key="a.id"
          :data-app="a.id"
          :aria-pressed="active?.id === a.id"
          class="line text-left"
          :class="{ selected: active?.id === a.id }"
          @click="open(a)"
          @keydown.up.prevent="move(i - 1)"
          @keydown.down.prevent="move(i + 1)"
        >
          <span class="icon"><UserRoundSearch v-if="employer" /><ClipboardList v-else /></span>
          <div class="flex-1 min-w-0">
            <div class="actions">
              <h3 class="list-title" :title="!employer ? a.title : undefined">
                {{ employer ? '候选人 #' + a.id : a.title }}
              </h3>
              <span
                class="status"
                :class="{ ok: ['HIRED', 'PASSED', 'SCHEDULED'].includes(a.status) }"
                >{{ labels[a.status] }}</span
              >
            </div>
            <p v-if="a.supplemented" class="mt-1 text-xs text-blue-700">已补全匹配资料</p>
            <p v-if="next[a.status] && (a.requestCount || a.replyCount)" class="review-badges">
              <span v-if="a.requestCount"
                >{{ employer ? '等待补充' : '待我补充' }} · {{ a.requestCount }}</span
              >
              <span v-if="a.replyCount"
                >{{ employer ? '已补充待复核' : '已提交待核实' }} · {{ a.replyCount }}</span
              >
            </p>
            <p class="muted mt-2 application-byline">
              <span v-if="!employer" class="truncate" :title="a.company">{{ a.company }}</span>
              <time :datetime="a.created_at">{{ time(a.created_at) }}</time>
            </p>
            <p
              v-if="a.scheduled && a.status === 'SCHEDULED'"
              class="with-icon link mt-2 meeting-byline"
            >
              <CalendarDays /><time :datetime="a.scheduled">{{
                a.scheduled.replace('T', ' ')
              }}</time
              ><span class="truncate" :title="a.mode">{{ a.mode }}</span>
            </p>
          </div>
          <span class="used-resume" v-if="!employer && a.matchingResume">
            <small class="with-icon"
              ><FileText :size="14" />匹配简历 · V{{ a.matchingVersion }}</small
            >
            <span class="truncate block" :title="a.matchingResume">{{ a.matchingResume }}</span>
          </span>
          <span
            v-if="!employer && (next[a.status] || a.status === 'HIRED')"
            class="mini-track"
            aria-hidden="true"
          >
            <i
              v-for="(key, k) in applicationStages"
              :key="key"
              :class="{ reached: k <= applicationStages.indexOf(a.status) }"
            ></i>
          </span>
          <b class="match-badge" :data-state="a.matchStatus">{{
            a.score > 0 ? a.score + ' 分' : labels[a.matchStatus]
          }}</b><ChevronRight class="chev" :size="17" />
        </button>
        <Pager
          :label="employer ? '候选人' : '投递进度'"
          :data="result"
          :busy="turning"
          @change="turn"
        />
      </div>
      <component
        :is="employer && !compact ? 'div' : Modal"
        v-if="active"
        :class="employer && !compact ? 'panel stack detail' : undefined"
        :detail="(employer && compact) || undefined"
        :title="employer ? (compact ? '候选人 #' + active.id : undefined) : active.title"
        wide
        @close="active = undefined"
      >
        <div class="row candidate-title" v-if="employer && !compact">
          <h3>候选人 #{{ active.id }}</h3>
          <button class="link" @click="active = undefined">关闭</button>
        </div>
        <div v-if="!employer" class="muted">
          <p>{{ active.company }} · 岗位 V{{ active.version_no }}</p>
          <p class="mt-1" v-if="active.matchingResume">
            匹配简历 · {{ active.matchingResume }} · V{{ active.matchingVersion }}
          </p>
        </div>
        <Timeline :status="active.status" :events="events" />
        <section v-if="active.scheduled" class="box meeting-detail">
          <div>
            <h4 class="with-icon">
              <CalendarDays :size="17" />{{
                active.status === 'SCHEDULED' ? '面试安排' : '历史面试安排'
              }}
            </h4>
            <p>
              <time :datetime="active.scheduled">{{
                active.scheduled.replace('T', ' ')
              }}</time>（北京时间）
            </p>
            <p>{{ active.mode }}</p>
          </div>
          <Button
            type="button"
            class="calendar-export"
            variant="secondary"
            v-if="active.status === 'SCHEDULED'"
            @click="exportAppointment"
            ><CalendarPlus />下载日历文件</Button
          >
        </section>
        <div class="actions" v-if="next[active.status]">
          <template v-if="employer"
            ><Button @click="step(next[active.status])">{{ labels[next[active.status]] }}</Button
            ><Button variant="secondary" @click="step('REJECTED')">未通过</Button></template
          >
          <Button v-else variant="secondary" @click="step('WITHDRAWN')">撤回投递</Button>
          <button
            class="link with-icon"
            v-if="next[active.status] && active.matchStatus !== 'WAITING'"
            :disabled="waiting || editingReview"
            @click="retry"
          >
            <RefreshCw :size="14" :class="{ 'animate-spin': waiting }" />{{
              waiting ? '正在计算…' : 'AI 重新匹配'
            }}
          </button>
        </div>
        <Report
          v-if="active.report_id"
          :key="
            [active.report_id, active.matchStatus, active.verificationSeq, active.status].join('-')
          "
          @changed="updated"
          @editing="editingReview = $event"
          :id="active.report_id"
          :employer="employer"
        />
        <button v-if="employer" class="link self-center" @click="scrollToTop">
          返回顶部处理投递 ↑
        </button>
      </component>
      <RecruitmentBoard
        v-else-if="employer && !compact && currentJob"
        :role-name="currentJob.title"
        :version="currentJob.version_no"
        :progress="progression"
        :selected="stage"
        :first="result.items[0]"
        @filter="selectStage"
        @start="open"
      />
    </div>
    <Modal
      v-if="change && active"
      :title="'确认操作 · ' + labels[change.status]"
      @close="!saving && (change = undefined)"
      ><form class="stack" @submit.prevent="save">
        <p>{{ active.title }} · 投递 #{{ active.id }}</p>
        <template v-if="change.status === 'SCHEDULED'"
          ><label
            >时间（北京时间）<input
              type="datetime-local"
              v-model="change.scheduled"
              required /></label
          ><label>方式与地点<input v-model="change.mode" required /></label
        ></template>
        <label
          >{{
            change.status === 'REJECTED'
              ? '告知求职者的原因'
              : active.status === 'SCHEDULED'
                ? '面试结果'
                : '备注'
          }}<textarea
            v-model="change.note"
            :required="change.status === 'REJECTED' || (employer && active.status === 'SCHEDULED')"
          />
        </label>
        <div class="actions justify-end">
          <Button variant="secondary" type="button" :disabled="saving" @click="change = undefined"
            >取消</Button
          >
          <Button
            :disabled="saving"
            :variant="['REJECTED', 'WITHDRAWN'].includes(change.status) ? 'destructive' : 'default'"
            >{{ saving ? '正在保存…' : '确认提交' }}</Button
          >
        </div>
      </form></Modal
    >
  </section>
</template>

<style scoped>
.review-alert {
  grid-column: 1/-1;
  display: flex;
  align-items: center;
  text-align: left;
  gap: 12px;
  padding: 15px 20px;
  font-size: 14px;
  background: linear-gradient(115deg, #e4f0ff, #edf1ff);
  border-radius: 16px;
  border: 1px solid #d6e5fc;
  color: #15477f;
}
.review-alert > b {
  color: #0066cc;
  display: flex;
  gap: 3px;
  white-space: nowrap;
  align-items: center;
  margin-left: auto;
}
.review-badges {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
}
.review-badges span {
  font-size: 12px;
  padding: 3px 9px;
  border-radius: 8px;
  color: #8e530c;
  background: #fff2dc;
}
.review-badges span + span {
  color: #03634c;
  background: #dcf7ee;
}
@media (max-width: 767px) {
  .review-alert {
    padding: 13px 10px;
    gap: 6px;
    font-size: 13px;
  }
}
</style>
