<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue';
import {
  CalendarDays,
  ChevronRight,
  ClipboardCheck,
  Send,
  Clock3,
  Inbox,
  Layers,
  RefreshCw,
  MessagesSquare,
} from 'lucide-vue-next';
import { account, api } from './api';
import { type Worklist, workItems } from './worklist';

const store = account();
const currentYear = new Intl.DateTimeFormat('en', {
  timeZone: 'Asia/Shanghai',
  year: 'numeric',
}).format(new Date());
const employer = store.user?.role === 'EMPLOYER';
const inbox = employer ? '/candidates' : '/applications';
const symbols = {
  total: Send,
  active: Layers,
  screening: Inbox,
  scheduling: Clock3,
  scheduled: CalendarDays,
  verification: MessagesSquare,
};
const data = ref<Worklist>();
const items = computed(() => (data.value ? workItems(data.value, employer) : []));
const failed = ref(false);
const busy = ref(false);
const expanded = ref(false);
let stopped = false;
let lastRead = 0;
async function load() {
  if (busy.value) return;
  busy.value = true;
  try {
    const next = await api<Worklist>('/workspace', 'get', undefined, true);
    if (stopped) return;
    data.value = next;
    store.reviewCount = next.verification.count;
    failed.value = false;
    lastRead = Date.now();
  } catch {
    failed.value = true;
  } finally {
    busy.value = false;
  }
}
function refreshIfNeeded() {
  if (!document.hidden && Date.now() - lastRead > 30000) load();
}
onMounted(() => {
  load();
  document.addEventListener('visibilitychange', refreshIfNeeded);
});
onUnmounted(() => {
  stopped = true;
  document.removeEventListener('visibilitychange', refreshIfNeeded);
});
</script>

<template>
  <section
    class="work-overview panel"
    :class="{ hiring: employer }"
    :aria-label="employer ? '招聘待办' : '求职动态'"
    :aria-busy="busy"
  >
    <div class="work-main">
      <div class="work-heading">
        <h3 class="with-icon">
          <ClipboardCheck :size="18" />{{ employer ? '招聘待办' : '求职动态' }}
        </h3>
        <span v-if="employer && data">已收 {{ data.total }} 份投递</span>
        <RouterLink v-else-if="!employer" :to="inbox" class="with-icon link"
          >投递记录<ChevronRight :size="14"
        /></RouterLink>
        <button
          v-if="employer"
          @click="load"
          class="work-refresh"
          :disabled="busy"
          aria-label="刷新招聘待办"
        >
          <RefreshCw :size="15" :class="{ 'animate-spin': busy }" />
        </button>
      </div>
      <button v-if="failed" class="link text-sm" @click="load" :disabled="busy">
        {{ data ? '更新失败，点击重试' : '暂时无法读取，点击重试' }}
      </button>
      <div
        v-if="!data && !failed"
        class="work-placeholder animate-pulse"
        aria-label="读取动态"
      ></div>
      <div class="work-items" v-if="data">
        <component
          v-for="item in items"
          :key="item.key"
          :is="item.firstId || item.key === 'total' ? 'RouterLink' : 'div'"
          :to="
            item.firstId
              ? { path: inbox, query: { show: item.firstId } }
              : item.key === 'total'
                ? inbox
                : undefined
          "
          :class="['work-item', item.key, { 'has-work': item.count > 0 }]"
          :title="
            item.firstId
              ? item.key === 'scheduled'
                ? '查看最近面试'
                : '打开最早一份' + item.label + '的投递'
              : undefined
          "
        >
          <span class="work-symbol" v-if="employer"
            ><component :is="symbols[item.key as keyof typeof symbols]" :size="19"
          /></span>
          <div>
            <small>{{ item.label }}</small><strong
              >{{ item.count }}<ChevronRight v-if="item.firstId" :size="14"
            /></strong>
          </div>
        </component>
      </div>
    </div>
    <div v-if="data && data.interviews.length" class="work-dates">
      <div class="work-heading">
        <h3>面试日程</h3>
        <span>北京时间</span>
        <button
          v-if="data.interviews.length > 1"
          class="link"
          :aria-expanded="expanded"
          @click="expanded = !expanded"
        >
          {{ expanded ? '收起' : '最近 ' + data.interviews.length + ' 场' }}
        </button>
      </div>
      <RouterLink
        v-for="meeting in data.interviews.slice(0, expanded ? 3 : 1)"
        :key="meeting.applicationId"
        :to="{ path: inbox, query: { show: meeting.applicationId } }"
        class="work-date"
      >
        <time :datetime="meeting.scheduled"
          ><small v-if="meeting.scheduled.slice(0, 4) !== currentYear"
            >{{ meeting.scheduled.slice(0, 4) }} 年</small
          ><b>{{ meeting.scheduled.slice(5, 10).replace('-', '/') }}</b
          >{{ meeting.scheduled.slice(11, 16) }}</time
        >
        <div>
          <b class="truncate block">{{ meeting.title }}</b>
          <small class="truncate block"
            >{{ employer ? '候选人 #' + meeting.applicationId : meeting.company }} ·
            {{ meeting.mode }}</small
          >
          <small v-if="meeting.past" class="work-overdue">{{
            employer ? '面试时间已到，待记录结果' : '面试时间已到，等待结果'
          }}</small>
        </div>
        <ChevronRight class="chev" :size="16" />
      </RouterLink>
    </div>
    <div v-else-if="employer && data" class="work-guide">
      <h3 class="with-icon"><CalendarDays :size="18" />面试日程</h3>
      <p>
        {{
          data.scheduling.count
            ? '有候选人已通过初筛，可选择面试时间和方式。'
            : '暂无已安排的面试。初筛通过后，可在候选人详情中约面。'
        }}
      </p>
      <RouterLink
        v-if="data.scheduling.firstId"
        :to="{ path: inbox, query: { show: data.scheduling.firstId } }"
        class="link with-icon"
        >去约面<ChevronRight :size="14"
      /></RouterLink>
    </div>
  </section>
</template>

<style scoped>
.work-overview.panel {
  padding: 20px;
  border: 1px solid #dfe9f8;
  background: linear-gradient(115deg, #fff 40%, #f2f7ff);
}
.work-overview.hiring {
  display: grid;
  grid-template-columns: minmax(0, 1.7fr) minmax(290px, 1fr);
  align-items: start;
  gap: 26px;
  padding: 22px 26px;
}
.work-heading {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 14px;
}
.work-heading h3,
.work-guide h3 {
  font-size: 16px;
  line-height: 24px;
}
.work-heading h3 svg,
.work-guide svg {
  color: var(--blue);
}
.work-heading span,
.work-heading a,
.work-heading button,
.work-guide a {
  font-size: 13px;
}
.work-heading span {
  color: var(--muted);
}
.work-heading button,
.work-heading a {
  margin-left: auto;
}
.work-refresh {
  display: grid;
  place-items: center;
  min-height: 28px;
  min-width: 28px;
  border-radius: 50%;
  color: var(--muted);
}
.work-refresh:hover {
  background: #edf5ff;
  color: var(--blue);
}
.work-items {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 4px;
}
.work-placeholder {
  height: 60px;
  border-radius: 14px;
  background: #edf3fa;
}
.work-item {
  display: flex;
  gap: 12px;
  align-items: center;
  justify-content: center;
  text-align: center;
  padding: 6px 0;
  border-radius: 12px;
}
.work-item small,
.work-date small {
  font-size: 13px;
}
.work-item strong {
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 23px;
  letter-spacing: -0.03em;
  line-height: 1.35;
}
.work-item strong svg {
  color: #597791;
}
.work-item.has-work.verification strong {
  color: #b45309;
}
.work-item.has-work.scheduled strong {
  color: var(--blue);
}
.hiring .work-item {
  text-align: left;
  justify-content: flex-start;
  padding: 6px 8px;
}
.hiring .work-item strong {
  justify-content: flex-start;
}
.work-symbol {
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  flex-shrink: 0;
  border-radius: 13px;
  background: #edf4ff;
  color: #1768d9;
}
.scheduling .work-symbol {
  background: #f1eeff;
  color: #7555c0;
}
.scheduled .work-symbol {
  background: #e2f6f1;
  color: #007a68;
}
.verification .work-symbol {
  background: #fff3dd;
  color: #a35b05;
}
.work-items a:hover,
.work-date:hover {
  background: #eaf3ff;
  color: var(--blue);
}
.work-date {
  display: flex;
  align-items: center;
  gap: 12px;
  border-radius: 12px;
  margin: 4px -6px 0;
  padding: 4px 6px;
}
.work-date time {
  display: grid;
  text-align: center;
  background: #e9f2ff;
  color: #125fbd;
  min-width: 60px;
  border-radius: 12px;
  padding: 6px 8px;
  font-size: 12px;
}
.work-date time small {
  color: inherit;
  font-size: 11px;
}
.work-date time {
  flex-shrink: 0;
}
.work-date b {
  font-size: 14px;
}
.work-date .chev {
  margin-left: auto;
  flex-shrink: 0;
}
.work-dates .work-heading {
  margin-bottom: 6px;
}
.work-overdue {
  color: #96510e;
}
.work-guide p {
  font-size: 14px;
  color: var(--muted);
  margin: 10px 0 2px;
  max-width: 28em;
  line-height: 1.7;
}
.hiring .work-dates,
.work-guide {
  border-left: 1px solid #dce5f3;
  padding-left: 26px;
}
.work-overview:not(.hiring) .work-dates {
  padding-top: 16px;
  border-top: 1px solid var(--line);
  margin-top: 12px;
}
@media (max-width: 1110px) {
  .hiring .work-item {
    gap: 7px;
    padding: 4px;
  }
  .work-overview.hiring {
    grid-template-columns: minmax(0, 1.7fr) minmax(240px, 1fr);
    gap: 14px;
    padding: 20px;
  }
  .work-symbol {
    width: 32px;
    height: 32px;
    border-radius: 11px;
  }
  .hiring .work-dates,
  .work-guide {
    padding-left: 14px;
  }
}
@media (max-width: 900px) {
  .work-overview.hiring {
    display: block;
  }
  .hiring .work-dates,
  .work-guide {
    border: 0;
    border-top: 1px solid var(--line);
    padding: 14px 0 0;
    margin-top: 12px;
  }
  .work-guide h3 {
    display: none;
  }
  .work-guide p {
    margin: 0;
    font-size: 13px;
  }
}
@media (max-width: 580px) {
  .work-overview.panel {
    padding: 15px 16px;
  }
  .hiring .work-item {
    display: block;
    padding: 0;
    text-align: center;
  }
  .work-heading {
    margin-bottom: 8px;
    gap: 7px;
  }
  .work-heading h3 {
    font-size: 15px;
  }
  .work-heading span,
  .work-heading a,
  .work-heading button {
    font-size: 12px;
  }
  .work-item strong,
  .hiring .work-item strong {
    justify-content: center;
    font-size: 21px;
  }
  .work-symbol {
    display: none;
  }
}
</style>
