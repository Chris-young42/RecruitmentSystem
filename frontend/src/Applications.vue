<script setup lang="ts">
import Pager from './Pager.vue';
import { pageUrl, type PageResult } from './pages';
import { ref, onMounted, computed, onUnmounted } from 'vue';
import { Button } from '@/components/ui/button';
import { account, api, post, poll, labels, notify, time, type Row } from './api';
import {
  RefreshCw,
  ChevronRight,
  CalendarDays,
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
  job = ref(0),
  state = ref(''),
  waiting = ref(false);
const next: Record<string, string> = {
  APPLIED: 'SCREENED',
  SCREENED: 'SCHEDULED',
  SCHEDULED: 'PASSED',
  PASSED: 'HIRED',
};
const jobs = computed<Row[]>(() => result.value.extra.jobs || []);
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
async function load(background = false, page = result.value.page, size = result.value.size, focus = 0) {
  window.clearTimeout(timer);
  const requestId = ++seq;
  if (!background) turning.value = true;
  try {
    if (background && (document.hidden || editingReview.value || change.value)) return;
    const path = pageUrl(
      '/applications',
      { state: state.value, jobVersion: job.value, focus },
      page,
      size,
    );
    const list = await api<PageResult>(path, 'get', undefined, background);
    if (requestId !== seq || stopped || (background && (editingReview.value || change.value))) return;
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
function selectState(key: string) {
  state.value = key;
  return turn(1);
}
onMounted(async () => {
  const id = Number(route.query.show);
  if (!employer && Number.isSafeInteger(id) && id > 0) {
    await load(false, 1, result.value.size, id);
    await router.replace('/applications');
  } else await load();
});
onUnmounted(() => {
  stopped = true;
  window.clearTimeout(timer);
});
async function open(a: Row) {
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
  const a = active.value!;
  await post('/applications/' + a.id + '/transitions', change.value);
  change.value = undefined;
  await load();
  if (active.value) await open(active.value);
  notify('已记录处理结果');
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
  if (r) {
    (document.querySelector('[data-app="' + r.id + '"]') as HTMLElement)?.focus();
    open(r);
  }
}
</script>
<template>
  <section class="page wrap stack">
    <div class="row">
      <h1>{{ employer ? '候选人' : '投递进度' }}</h1>
      <button class="link with-icon" @click="load()"><RefreshCw />刷新</button>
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
    <div class="empty" v-else-if="!result.counts['']">
      <img src="./assets/find.svg" width="138" alt="" />
      <h3>暂无投递</h3>
      <p>
        {{
          employer
            ? '岗位发布后，新收到的简历会按岗位版本归类。'
            : '选择一份已确认的简历，在岗位详情中完成首次投递。'
        }}
      </p>
      <RouterLink class="link" :to="employer ? '/employer' : '/'"
        >{{ employer ? '管理岗位' : '寻找岗位' }} →</RouterLink
      >
    </div>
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
      <aside v-if="employer" class="stack panel">
        <h3>岗位版本</h3>
        <select v-model="job" @change="selectState('')">
          <option v-for="j in jobs" :key="j.job_version" :value="j.job_version">
            {{ j.title }} · V{{ j.version_no }}
          </option>
        </select>
        <div class="flex flex-wrap gap-2">
          <button
            v-for="s in ['', 'SCORED', 'CONFLICT', 'VERIFY', 'ERROR', 'WAITING']"
            :key="s"
            :class="['chip', { selected: state === s }]"
            @click="selectState(s)"
          >
            {{ labels[s] || '全部' }} {{ result.counts[s] || 0 }}
          </button>
        </div>
      </aside>
      <div class="panel stack app-list" data-page-top>
        <div class="empty" v-if="!result.items.length">
          暂无符合条件的{{ employer ? '候选人' : '投递'
          }}<button class="link" @click="selectState('')">查看全部</button>
        </div>
        <button
          v-for="(a, i) in result.items"
          :key="a.id"
          :data-app="a.id"
          class="line text-left"
          :class="{ selected: active?.id === a.id }"
          @click="open(a)"
          @keydown.up.prevent="move(i - 1)"
          @keydown.down.prevent="move(i + 1)"
        >
          <span class="icon"><UserRoundSearch v-if="employer" /><ClipboardList v-else /></span>
          <div class="flex-1">
            <div class="actions">
              <h3>{{ employer ? '候选人 #' + a.id : a.title }}</h3>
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
            <p class="muted mt-2">{{ !employer ? a.company + ' · ' : '' }}{{ time(a.created_at) }}</p>
            <p v-if="a.scheduled && a.status === 'SCHEDULED'" class="with-icon link mt-2">
              <CalendarDays />{{ a.scheduled.replace('T', ' ') }} · {{ a.mode }}
            </p>
          </div>
          <b class="link">{{
            a.score != null ? a.score + ' 分' : labels[a.matchStatus]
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
        :is="employer ? 'div' : Modal"
        v-if="active"
        :class="employer ? 'panel stack detail' : undefined"
        :title="active.title"
        wide
        @close="active = undefined"
      >
        <div class="row">
          <h3>{{ employer ? '候选人 #' + active.id : active.company }}</h3>
          <button class="link" @click="active = undefined">关闭</button>
        </div>
        <p v-if="active.scheduled" class="box">
          面试 · {{ active.scheduled.replace('T', ' ') }} · {{ active.mode }}
        </p>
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
        <details>
          <summary>流程记录 · {{ labels[active.status] }}</summary>
          <div class="flow-entry" v-for="e in events" :key="e.to_status">
            <b>{{ labels[e.to_status] }}</b><small>{{ time(e.occurred_at) }}</small>
            <p class="pre" v-if="e.note">{{ e.note }}</p>
          </div>
        </details>
        <Report
          v-if="active.report_id"
          :key="[active.report_id, active.matchStatus, active.verificationSeq, active.status].join('-')"
          @changed="updated"
          @editing="editingReview = $event"
          :id="active.report_id"
          :employer="employer"
        />
      </component>
      <div v-else-if="employer" class="empty">
        <FileCheck2 />
        <h3>选择候选人</h3>
        <p>查看脱敏画像、匹配依据和流程记录。</p>
      </div>
    </div>
    <Modal
      v-if="change && active"
      :title="'确认操作 · ' + labels[change.status]"
      @close="change = undefined"
      ><form class="stack" @submit.prevent="save">
        <p>{{ active.title }} · 投递 #{{ active.id }}</p>
        <template v-if="change.status === 'SCHEDULED'"
          ><label
            >时间（北京时间）<input type="datetime-local" v-model="change.scheduled" required /></label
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
        <Button>确认提交</Button>
      </form></Modal
    >
  </section>
</template>

<style scoped>
.flow-entry {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  flex-wrap: wrap;
  font-size: 14px;
  padding-block: 12px;
  border-bottom: 1px solid #e3eaf3;
}
.flow-entry small {
  font-size: 12px;
}
.flow-entry .pre {
  flex-basis: 100%;
  margin: 0;
  color: #41546d;
}
.flow-entry:last-child {
  border: 0;
}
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
